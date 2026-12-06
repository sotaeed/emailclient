package ua.kpi.mailclient.autoconfig;

public record ConnectionResult(boolean success, ConnectionProblem problem, String message) {
    public static ConnectionResult ok(String message) {
        return new ConnectionResult(true, null, message);
    }

    public static ConnectionResult failure(ConnectionProblem problem, String message) {
        return new ConnectionResult(false, problem, message);
    }

    public ConnectionResult withPrefix(String prefix) {
        return new ConnectionResult(success, problem, prefix + message);
    }
}
