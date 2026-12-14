package com.kidguard.app.service;

import android.content.Context;
import android.util.Log;

import androidx.work.Worker;
import androidx.work.WorkerParameters;

public class HeartbeatRecoveryWorker extends Worker {
    private static final String TAG = "HeartbeatRecoveryWorker";
    public static final String KEY_COMMAND_ID = "commandId";

    public HeartbeatRecoveryWorker(Context context, WorkerParameters parameters) {
        super(context, parameters);
    }

    @Override
    public Result doWork() {
        Context context = getApplicationContext();
        if (isStopped() ||
                !HeartbeatForegroundService.isRecoveryEnabled(context) ||
                HeartbeatForegroundService.isRecoveryPaused(context)) {
            return Result.success();
        }
        if (!HeartbeatForegroundService.hasValidRecoverySession(context)) {
            return Result.success();
        }

        String commandId = getInputData().getString(KEY_COMMAND_ID);
        if (!HeartbeatForegroundService.runOneShotSync(context, commandId)) {
            Log.w(TAG, "One-shot heartbeat sync failed; scheduling a retry.");
            return Result.retry();
        }
        CameraForegroundService.onHeartbeat(context, null);

        // Command wakes dispatch only their matching RTDB command; stream restoration is periodic recovery.
        if (commandId != null && !commandId.trim().isEmpty()) {
            return Result.success();
        }
        if (!CameraForegroundService.restartSavedStream(context, "camera") ||
                !CameraForegroundService.restartSavedStream(context, "audio")) {
            return Result.retry();
        }
        return Result.success();
    }
}
