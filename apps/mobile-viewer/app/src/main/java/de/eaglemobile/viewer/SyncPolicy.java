package de.eaglemobile.viewer;

/** One schedule per active pairing. A ping is not a request to synchronize. */
final class SyncPolicy {
    private static final long INTERVAL = 120000;
    private boolean opening, reconnecting, continuous;
    private boolean awaitingOpen, awaitingReconnect, lost;
    private long last = -1;

    void configure(boolean open, boolean reconnect, boolean periodic) {
        opening = open;
        reconnecting = reconnect;
        continuous = periodic;
        awaitingOpen &= open;
        awaitingReconnect &= reconnect;
    }
    void opened() { awaitingOpen = opening; }
    void offline() { lost = true; }
    void online() {
        if (lost && reconnecting) awaitingReconnect = true;
        lost = false;
    }
    void edited() { if (continuous) last = -1; }
    boolean due(long now) {
        return awaitingOpen || awaitingReconnect ||
               (continuous && (last < 0 || now - last >= INTERVAL));
    }
    void started(long now) {
        awaitingOpen = awaitingReconnect = false;
        last = now;
    }
    static boolean held(long down, long up, int timeout) {
        return up - down >= timeout;
    }
    static boolean allowImports(boolean manual, boolean approved, boolean connected,
                                boolean canEdit, boolean canImport) {
        return manual && approved && connected && canEdit && canImport;
    }
}
