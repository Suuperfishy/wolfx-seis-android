package jp.wolfx.seisjs;

public final class ConnectionState {
    public final String state;
    public final String error;
    public final long updatedAtMillis;

    public ConnectionState(String state, String error, long updatedAtMillis) {
        this.state = state == null ? "Disconnect" : state;
        this.error = error == null ? "" : error;
        this.updatedAtMillis = updatedAtMillis;
    }

    public boolean isOpen() {
        return "ConnectOpen".equals(state);
    }
}
