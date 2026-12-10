package com.flymeclose.s24.aidl;

import com.flymeclose.s24.aidl.FreeformWindowInfo;
import com.flymeclose.s24.aidl.IFreeformCallback;

interface IFreeformService {
    void destroy();
    void registerCallback(IFreeformCallback callback);
    void unregisterCallback(IFreeformCallback callback);
    FreeformWindowInfo queryCurrentState();
    boolean closeTask(int taskId);
    void setFallbackPollIntervalMs(long intervalMs);
    void setPollingPaused(boolean paused);
    void setLogStreamingEnabled(boolean enabled);
    List<String> getRecentLogs();
    String dumpDiagnostics();
}
