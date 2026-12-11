package com.kidguard.app.service;

import android.content.Context;
import android.util.Log;

import androidx.work.WorkManager;

public final class HeartbeatWorkScheduler {
    private static final String TAG = "HeartbeatWorkScheduler";
    private static final String RECOVERY_WORK = "kidguard-heartbeat-recovery";
    private static final String PERIODIC_WORK = "kidguard-heartbeat-periodic";

    private HeartbeatWorkScheduler() {}

    public static void cancel(Context context) {
        if (context == null) return;
        try {
            WorkManager workManager = WorkManager.getInstance(context.getApplicationContext());
            workManager.cancelUniqueWork(RECOVERY_WORK);
            workManager.cancelUniqueWork(PERIODIC_WORK);
        } catch (RuntimeException error) {
            Log.w(TAG, "Unable to cancel child-service recovery work.", error);
        }
    }
}
