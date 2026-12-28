package jp.wolfx.seisjs;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

public final class NativeWebSocketClient {
    private static final String TAG = "WolfxSeisSocket";
    private static final int MAX_EVENTS = 32;
    private static final long[] RECONNECT_DELAYS_MS = {
            5_000L, 10_000L, 20_000L, 30_000L, 60_000L};

    public interface Listener {
        void onStateChanged(String state);
        void onError(String message);
    }

    private static final String URL = "wss://seisjs.wolfx.jp/seis_push";
    private static final String ORIGIN = "https://seis.wolfx.jp";
    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/147.0.0.0 Mobile Safari/537.36";
    private final OkHttpClient client = new OkHttpClient.Builder()
            .pingInterval(20, TimeUnit.SECONDS)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Context context;
    private final Listener listener;
    private final Object lock = new Object();
    private final Deque<String> events = new ArrayDeque<>();
    private WebSocket socket;
    private boolean open;
    private boolean disposed;
    private boolean rejected;
    private Runnable pendingReconnect;
    private long connectCount;
    private long reconnectCount;
    private int reconnectAttempts;
    private long sendAttempts;
    private long sendSuccesses;
    private long sendSkippedNotOpen;
    private long sendSkippedQueue;
    private long sendFailures;
    private long lastPayloadBytes;
    private long maximumPayloadBytes;
    private long lastQueueBytes;
    private long maximumQueueBytes;
    private long lastSendAtMillis;
    private long lastStateAtMillis;
    private long lastOpenAtMillis;
    private long lastCloseAtMillis;
    private int lastCloseCode;
    private String lastCloseReason = "";
    private String lastFailure = "";
    private int lastFailureResponseCode;
    private String lastState = "Disconnect";

    public NativeWebSocketClient(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    public void connect() {
        synchronized (lock) {
            if (disposed || socket != null || pendingReconnect != null) {
                return;
            }
            if (rejected && maxReconnectAttempts() > 0
                    && reconnectAttempts >= maxReconnectAttempts()) {
                return;
            }
            rejected = false;
            Request request = new Request.Builder()
                    .url(URL)
                    .header("Origin", ORIGIN)
                    .header("User-Agent", USER_AGENT)
                    .build();
            socket = client.newWebSocket(request, new SocketListener());
            connectCount++;
            setStateLocked("Connecting");
            recordEventLocked("connect");
            Log.i(TAG, "connecting " + URL + " attempt=" + connectCount);
        }
    }

    public boolean isOpen() {
        synchronized (lock) {
            return open;
        }
    }

    public boolean send(String payload) {
        synchronized (lock) {
            sendAttempts++;
            if (!open || socket == null) {
                sendSkippedNotOpen++;
                recordEventLocked("send-skipped-not-open");
                return false;
            }
            long payloadBytes = payload == null
                    ? 0L : payload.getBytes(StandardCharsets.UTF_8).length;
            lastPayloadBytes = payloadBytes;
            maximumPayloadBytes = Math.max(maximumPayloadBytes, payloadBytes);
            long queueBytes = socket.queueSize();
            lastQueueBytes = queueBytes;
            maximumQueueBytes = Math.max(maximumQueueBytes, queueBytes);
            if (queueBytes > 0L) {
                sendSkippedQueue++;
                recordEventLocked("send-skipped-queue=" + queueBytes);
                Log.w(TAG, "upload skipped because websocket queue is not empty bytes="
                        + queueBytes);
                return false;
            }
            if (!socket.send(payload)) {
                sendFailures++;
                open = false;
                recordEventLocked("send-failed bytes=" + payloadBytes);
                return false;
            }
            sendSuccesses++;
            lastSendAtMillis = System.currentTimeMillis();
            recordEventLocked("send bytes=" + payloadBytes);
            if (sendSuccesses == 1L) {
                Log.i(TAG, "first upload queued after handshake bytes=" + payloadBytes);
            }
            return true;
        }
    }

    public String getDiagnosticsJson() {
        synchronized (lock) {
            try {
                JSONObject result = new JSONObject();
                result.put("url", URL);
                result.put("state", lastState);
                result.put("rejected", rejected);
                result.put("connectCount", connectCount);
                result.put("reconnectCount", reconnectCount);
                result.put("reconnectAttempts", reconnectAttempts);
                result.put("maxReconnectAttempts", maxReconnectAttempts());
                result.put("sendAttempts", sendAttempts);
                result.put("sendSuccesses", sendSuccesses);
                result.put("sendSkippedNotOpen", sendSkippedNotOpen);
                result.put("sendSkippedQueue", sendSkippedQueue);
                result.put("sendFailures", sendFailures);
                result.put("lastPayloadBytes", lastPayloadBytes);
                result.put("maximumPayloadBytes", maximumPayloadBytes);
                result.put("lastQueueBytes", lastQueueBytes);
                result.put("maximumQueueBytes", maximumQueueBytes);
                result.put("lastSendAtMillis", lastSendAtMillis);
                result.put("lastStateAtMillis", lastStateAtMillis);
                result.put("lastOpenAtMillis", lastOpenAtMillis);
                result.put("lastCloseAtMillis", lastCloseAtMillis);
                result.put("lastCloseCode", lastCloseCode);
                result.put("lastCloseReason", lastCloseReason);
                result.put("lastFailure", lastFailure);
                result.put("lastFailureResponseCode", lastFailureResponseCode);
                JSONArray eventArray = new JSONArray();
                for (String event : events) {
                    eventArray.put(event);
                }
                result.put("events", eventArray);
                return result.toString();
            } catch (Exception exception) {
                return "{\"error\":" + JSONObject.quote(exception.toString()) + "}";
            }
        }
    }

    public void disconnect() {
        WebSocket old;
        synchronized (lock) {
            if (pendingReconnect != null) {
                handler.removeCallbacks(pendingReconnect);
                pendingReconnect = null;
            }
            old = socket;
            socket = null;
            open = false;
            setStateLocked("Disconnect");
            recordEventLocked("disconnect");
        }
        if (old != null) {
            old.close(1000, "stop");
        }
    }

    public void dispose() {
        synchronized (lock) {
            disposed = true;
            disconnect();
        }
        client.dispatcher().executorService().shutdown();
        client.connectionPool().evictAll();
    }

    private int maxReconnectAttempts() {
        return context.getSharedPreferences(MainActivity.PREFERENCES, Context.MODE_PRIVATE)
                .getInt(MainActivity.PREF_MAX_RECONNECT_ATTEMPTS, 0);
    }

    private void scheduleReconnectLocked() {
        if (disposed || pendingReconnect != null) {
            return;
        }
        int maximum = maxReconnectAttempts();
        if (maximum > 0 && reconnectAttempts >= maximum) {
            rejected = true;
            recordEventLocked("reconnect-limit-reached attempts=" + reconnectAttempts);
            setStateLocked("ConnectError");
            listener.onError("已达到最大重连次数（" + maximum + "）");
            return;
        }
        long delay = RECONNECT_DELAYS_MS[Math.min(
                reconnectAttempts, RECONNECT_DELAYS_MS.length - 1)];
        reconnectAttempts++;
        reconnectCount++;
        recordEventLocked("reconnect-scheduled attempt=" + reconnectAttempts
                + " delayMs=" + delay);
        pendingReconnect = new Runnable() {
            @Override
            public void run() {
                synchronized (lock) {
                    if (pendingReconnect != this) {
                        return;
                    }
                    pendingReconnect = null;
                    connect();
                }
            }
        };
        handler.postDelayed(pendingReconnect, delay);
    }

    private void reportRejectedLocked(int code, String reason) {
        lastCloseCode = code;
        lastCloseReason = reason == null ? "" : reason;
        recordEventLocked("rejected code=" + code + " reason=" + lastCloseReason);
        setStateLocked("ConnectError");
        String message = "服务器拒收（" + code + "）";
        if (!lastCloseReason.isEmpty()) {
            message += "：" + lastCloseReason;
        }
        listener.onError(message + "，准备重连");
    }

    private void setStateLocked(String state) {
        lastState = state;
        lastStateAtMillis = System.currentTimeMillis();
        listener.onStateChanged(state);
    }

    private void recordEventLocked(String event) {
        String value = System.currentTimeMillis() + " " + event;
        if (events.size() >= MAX_EVENTS) {
            events.removeFirst();
        }
        events.addLast(value);
    }

    private final class SocketListener extends WebSocketListener {
        @Override
        public void onOpen(WebSocket webSocket, Response response) {
            synchronized (lock) {
                if (socket != webSocket) {
                    return;
                }
                open = true;
                rejected = false;
                reconnectAttempts = 0;
                lastFailure = "";
                lastFailureResponseCode = response.code();
                lastOpenAtMillis = System.currentTimeMillis();
                recordEventLocked("open http=" + response.code());
                setStateLocked("ConnectOpen");
                Log.i(TAG, "connected HTTP " + response.code());
            }
        }

        @Override
        public void onClosing(WebSocket webSocket, int code, String reason) {
            synchronized (lock) {
                if (socket != webSocket) {
                    return;
                }
                open = false;
                lastCloseCode = code;
                lastCloseReason = reason == null ? "" : reason;
                lastCloseAtMillis = System.currentTimeMillis();
                recordEventLocked("closing code=" + code + " reason=" + lastCloseReason);
                Log.w(TAG, "closing code=" + code + " reason=" + lastCloseReason);
                if (code == 1008 || code == 1009) {
                    reportRejectedLocked(code, reason);
                }
            }
            webSocket.close(code == 1005 ? 1000 : code, null);
        }

        @Override
        public void onClosed(WebSocket webSocket, int code, String reason) {
            synchronized (lock) {
                if (socket != webSocket) {
                    return;
                }
                open = false;
                socket = null;
                lastCloseCode = code;
                lastCloseReason = reason == null ? "" : reason;
                lastCloseAtMillis = System.currentTimeMillis();
                recordEventLocked("closed code=" + code + " reason=" + lastCloseReason);
                Log.i(TAG, "closed code=" + code + " reason=" + lastCloseReason
                        + " sends=" + sendSuccesses + " queued=" + lastQueueBytes);
                if (code == 1008 || code == 1009) {
                    reportRejectedLocked(code, reason);
                    scheduleReconnectLocked();
                } else {
                    setStateLocked("ConnectClose");
                    scheduleReconnectLocked();
                }
            }
        }

        @Override
        public void onFailure(WebSocket webSocket, Throwable throwable, Response response) {
            synchronized (lock) {
                if (socket != webSocket) {
                    return;
                }
                open = false;
                socket = null;
                lastFailure = throwable == null
                        ? "unknown" : throwable.getClass().getSimpleName()
                        + ":" + String.valueOf(throwable.getMessage());
                lastFailureResponseCode = response == null ? 0 : response.code();
                recordEventLocked("failure " + lastFailure
                        + " response=" + lastFailureResponseCode);
                Log.e(TAG, "failure response=" + lastFailureResponseCode, throwable);
                if (rejected) {
                    return;
                }
                setStateLocked("ConnectError");
                listener.onError(lastFailure);
                scheduleReconnectLocked();
            }
        }
    }
}
