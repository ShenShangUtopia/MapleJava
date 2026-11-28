package com.maplecraft;

/** UI-thread state for a friend join that first needs the game installer. */
public final class FriendInstallRequest {
    private ServerAddress endpoint;
    private Object page;
    private Object task;

    public void begin(ServerAddress address) {
        clear();
        endpoint = address;
    }

    public void selectPage(Object selected) {
        if (endpoint != null && page == null) page = selected;
    }

    public void start(Object selected, Object installation) {
        if (page != null && page == selected && task == null) task = installation;
    }

    public ServerAddress finish(Object installation) {
        if (task == null || task != installation) return null;
        ServerAddress result = endpoint;
        clear();
        return result;
    }

    public void leavePage(Object removed) {
        if (page == removed) clear();
    }

    public void clear() {
        endpoint = null;
        page = null;
        task = null;
    }
}
