package dev.diktovka27;

/** Read-only interpretation of the app’s own service state. Never changes permissions. */
final class ServiceStatus {
    enum State { DISABLED, WAITING, READY, UNKNOWN }
    static State state(String enabled, String fullId, String shortId, boolean connected) {
        if(enabled == null) return connected ? State.READY : State.UNKNOWN;
        for(String component : enabled.split(":")) {
            if(component.equals(fullId) || component.equals(shortId))
                return connected ? State.READY : State.WAITING;
        }
        return State.DISABLED;
    }
}
