package com.flymeclose.s24.aidl;

import com.flymeclose.s24.aidl.FreeformWindowInfo;
import com.flymeclose.s24.aidl.IFreeformCallback;

interface IFreeformService {
    void destroy();
    void registerCallback(IFreeformCallback callback);
    void unregisterCallback(IFreeformCallback callback);
    FreeformWindowInfo queryCurrentState();
    boolean closeTask(int taskId);
    boolean dismissTask(int taskId, int actionMode);
    oneway void setFallbackPollIntervalMs(long intervalMs);
    oneway void setPollingPaused(boolean paused);
    oneway void setLogStreamingEnabled(boolean enabled);
    oneway void notifyFreeformInteraction();
    List<String> getRecentLogs();
    String dumpDiagnostics();
}
