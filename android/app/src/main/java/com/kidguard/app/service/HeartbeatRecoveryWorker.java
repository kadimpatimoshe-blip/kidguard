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
                !HeartbeatRecoveryManager.isRecoveryEnabled(context) ||
                HeartbeatRecoveryManager.isRecoveryPaused(context)) {
            return Result.success();
        }
        if (!HeartbeatRecoveryManager.hasValidRecoverySession(context)) {
            return Result.success();
        }

        String commandId = getInputData().getString(KEY_COMMAND_ID);
        if (!HeartbeatRecoveryManager.runOneShotSync(context, commandId)) {
            Log.w(TAG, "One-shot heartbeat sync failed; scheduling a retry.");
            return Result.retry();
        }
        boolean foregroundServiceStartFailed = false;
        if (!isStopped() &&
                HeartbeatRecoveryManager.isRecoveryEnabled(context) &&
                !HeartbeatRecoveryManager.isRecoveryPaused(context) &&
                HeartbeatRecoveryManager.hasValidRecoverySession(context)) {
            try {
                if (!HeartbeatForegroundService.start(getApplicationContext())) {
                    foregroundServiceStartFailed = true;
                    Log.w(TAG, "Heartbeat sync succeeded, but the foreground service could not be started.");
                }
            } catch (RuntimeException error) {
                foregroundServiceStartFailed = true;
                Log.w(TAG, "Heartbeat sync succeeded, but foreground-service startup failed.", error);
            }
        }
        if (foregroundServiceStartFailed && (commandId == null || commandId.trim().isEmpty())) {
            Log.w(TAG, "Retrying periodic heartbeat recovery after foreground-service startup failure.");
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
