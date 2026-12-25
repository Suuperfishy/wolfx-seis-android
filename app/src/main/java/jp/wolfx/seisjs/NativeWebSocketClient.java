package jp.wolfx.seisjs;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

import java.util.concurrent.TimeUnit;

public final class NativeWebSocketClient {
    private static final String TAG = "WolfxSeisSocket";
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
    private final Listener listener;
    private final Object lock = new Object();
    private WebSocket socket;
    private boolean open;
    private boolean disposed;
    private boolean rejected;
    private Runnable pendingReconnect;
    private int queued;

    public NativeWebSocketClient(Listener listener) {
        this.listener = listener;
    }

    public void connect() {
        synchronized (lock) {
            if (disposed || rejected || socket != null || pendingReconnect != null) {
                return;
            }
            Request request = new Request.Builder()
                    .url(URL)
                    .header("Origin", ORIGIN)
                    .header("User-Agent", USER_AGENT)
                    .build();
            socket = client.newWebSocket(request, new SocketListener());
            Log.i(TAG, "connecting " + URL);
            listener.onStateChanged("Connecting");
        }
    }

    public boolean isOpen() {
        synchronized (lock) {
            return open;
        }
    }

    public boolean send(String payload) {
        synchronized (lock) {
            if (!open || socket == null) {
                return false;
            }
            if (!socket.send(payload)) {
                open = false;
                return false;
            }
            if (++queued == 1) {
                Log.i(TAG, "first upload queued after handshake");
            }
            return true;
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
            listener.onStateChanged("Disconnect");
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

    private void scheduleReconnectLocked() {
        if (disposed || rejected || pendingReconnect != null) {
            return;
        }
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
        handler.postDelayed(pendingReconnect, 5000L);
    }

    private void rejectLocked() {
        if (!rejected) {
            rejected = true;
            listener.onStateChanged("ConnectError");
            listener.onError("服务器拒收（1008），已暂停上报");
        }
    }

    private final class SocketListener extends WebSocketListener {
        @Override
        public void onOpen(WebSocket webSocket, Response response) {
            synchronized (lock) {
                if (socket != webSocket) {
                    return;
                }
                open = true;
                queued = 0;
                Log.i(TAG, "connected HTTP " + response.code());
                listener.onStateChanged("ConnectOpen");
            }
        }

        @Override
        public void onClosing(WebSocket webSocket, int code, String reason) {
            synchronized (lock) {
                if (socket != webSocket) {
                    return;
                }
                open = false;
                if (code == 1008) {
                    rejectLocked();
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
                Log.i(TAG, "closed code=" + code + " queued=" + queued);
                if (code == 1008) {
                    rejectLocked();
                } else {
                    listener.onStateChanged("ConnectClose");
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
                if (rejected) {
                    return;
                }
                Log.e(TAG, "failure", throwable);
                listener.onStateChanged("ConnectError");
                listener.onError(throwable.getClass().getSimpleName());
                scheduleReconnectLocked();
            }
        }
    }
}
