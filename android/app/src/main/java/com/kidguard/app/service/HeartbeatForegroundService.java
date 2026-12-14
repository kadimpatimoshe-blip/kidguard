package com.kidguard.app.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

public final class HeartbeatForegroundService extends Service {
    public static final String ACTION_WAKE_HEARTBEAT = "WAKE_HEARTBEAT";
    public static final String EXTRA_ACTION = "action";
    public static final String EXTRA_DEVICE_ID = "deviceId";
    public static final String EXTRA_COMMAND_ID = "commandId";
    public static final String EXTRA_COMMAND = "command";

    private static final String TAG = "HeartbeatForegroundService";
    private static final String CHANNEL_ID = "kidguard_heartbeat";
    private static final int NOTIFICATION_ID = 1044;

    private ExecutorService executor;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        executor = Executors.newSingleThreadExecutor();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            startForegroundWithNotification();
        } catch (RuntimeException error) {
            Log.e(TAG, "Unable to promote the heartbeat wake service to the foreground.", error);
            stopSelfResult(startId);
            return START_NOT_STICKY;
        }

        try {
            executor.execute(() -> {
                try {
                    handleWake(intent);
                } catch (RuntimeException error) {
                    Log.e(TAG, "Heartbeat wake processing failed.", error);
                } finally {
                    stopSelfResult(startId);
                }
            });
        } catch (RejectedExecutionException error) {
            Log.e(TAG, "Heartbeat wake processing could not be queued.", error);
            stopSelfResult(startId);
        }
        return START_NOT_STICKY;
    }

    private void handleWake(Intent intent) {
        if (intent == null ||
                !ACTION_WAKE_HEARTBEAT.equals(intent.getStringExtra(EXTRA_ACTION))) {
            Log.w(TAG, "Ignoring an unsupported heartbeat wake action.");
            return;
        }

        String deviceId = intent.getStringExtra(EXTRA_DEVICE_ID);
        String commandId = intent.getStringExtra(EXTRA_COMMAND_ID);
        String command = intent.getStringExtra(EXTRA_COMMAND);
        if (deviceId == null ||
                !deviceId.trim().equalsIgnoreCase(HeartbeatRecoveryManager.getDeviceId(this)) ||
                commandId == null || commandId.trim().isEmpty() ||
                command == null || command.trim().isEmpty() ||
                !HeartbeatRecoveryManager.isRecoveryEnabled(this) ||
                HeartbeatRecoveryManager.isRecoveryPaused(this) ||
                !HeartbeatRecoveryManager.hasValidRecoverySession(this)) {
            Log.w(TAG, "Ignoring a heartbeat wake without a matching paired session.");
            return;
        }

        if (!HeartbeatRecoveryManager.runOneShotSync(this, commandId)) {
            Log.w(TAG, "Foreground heartbeat wake sync failed for commandId=" + commandId + ".");
            return;
        }
        CameraForegroundService.onHeartbeat(this, null);
    }

    private void startForegroundWithNotification() {
        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("KidGuard")
                .setContentText("Syncing child device status")
                .setOngoing(true)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .build();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            );
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;

        NotificationManager manager =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "KidGuard Heartbeat",
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setSound(null, null);
            channel.enableVibration(false);
            channel.setShowBadge(false);
            channel.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
            manager.createNotificationChannel(channel);
        }
    }

    @Override
    public void onDestroy() {
        if (executor != null) executor.shutdownNow();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } else {
            stopForeground(true);
        }
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
