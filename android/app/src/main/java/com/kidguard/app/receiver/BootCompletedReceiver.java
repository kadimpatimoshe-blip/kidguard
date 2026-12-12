package com.kidguard.app.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

import androidx.core.content.ContextCompat;

import com.kidguard.app.service.HeartbeatForegroundService;
import com.kidguard.app.service.HeartbeatWorkScheduler;

public class BootCompletedReceiver extends BroadcastReceiver {
    private static final String TAG = "BootCompletedReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        boolean lockedBoot = Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action);
        boolean bootAction = lockedBoot ||
                Intent.ACTION_BOOT_COMPLETED.equals(action) ||
                "android.intent.action.QUICKBOOT_POWERON".equals(action) ||
                Intent.ACTION_REBOOT.equals(action);
        if (bootAction) {
            if (lockedBoot) return;
            if (HeartbeatForegroundService.isRecoveryEnabled(context) &&
                    !HeartbeatForegroundService.isRecoveryPaused(context) &&
                    HeartbeatForegroundService.hasValidRecoverySession(context)) {
                HeartbeatWorkScheduler.ensureScheduled(context);
            } else {
                HeartbeatWorkScheduler.cancel(context);
            }
            return;
        }
    }

    public static boolean startHeartbeatService(Context context, String action) {
        if (context == null || action == null ||
                !HeartbeatForegroundService.isRecoveryEnabled(context) ||
                HeartbeatForegroundService.isRecoveryPaused(context)) return false;

        String deviceId = HeartbeatForegroundService.getDeviceId(context);
        String uid = HeartbeatForegroundService.getUid(context);
        boolean validDeviceId = deviceId.matches("[A-Z0-9_-]{4,128}");
        boolean validUid = uid.matches("[A-Za-z0-9_-]{1,128}");
        boolean hasRefreshToken = !HeartbeatForegroundService.getRefreshToken(context).isEmpty();
        if (!validDeviceId || !validUid || !hasRefreshToken) {
            Log.w(TAG, "Skipping service start on action=" + action +
                    ": deviceIdValid=" + validDeviceId + ", uidValid=" + validUid +
                    ", refreshTokenPresent=" + hasRefreshToken + ".");
            return false;
        }

        Context appContext = context.getApplicationContext();
        Intent serviceIntent = new Intent(appContext, HeartbeatForegroundService.class)
                .setAction(HeartbeatForegroundService.ACTION_START)
                .putExtra(HeartbeatForegroundService.EXTRA_DEVICE_ID, deviceId)
                .putExtra(HeartbeatForegroundService.EXTRA_UID, uid)
                .putExtra(
                        HeartbeatForegroundService.EXTRA_PARENT_UID,
                        HeartbeatForegroundService.getParentUid(context)
                )
                .putExtra(
                        HeartbeatForegroundService.EXTRA_TOKEN,
                        HeartbeatForegroundService.getToken(context)
                )
                .putExtra(
                        HeartbeatForegroundService.EXTRA_REFRESH_TOKEN,
                        HeartbeatForegroundService.getRefreshToken(context)
                )
                .putExtra(
                        HeartbeatForegroundService.EXTRA_API_KEY,
                        HeartbeatForegroundService.getApiKey(context)
                )
                .putExtra(
                        HeartbeatForegroundService.EXTRA_DATABASE_URL,
                        HeartbeatForegroundService.getDatabaseURL(context)
                );
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(appContext, serviceIntent);
            } else {
                appContext.startService(serviceIntent);
            }
            Log.i(TAG, "HeartbeatForegroundService start requested on action=" + action +
                    " for deviceId=" + deviceId);
            return true;
        } catch (RuntimeException error) {
            Log.w(TAG, "Failed to start HeartbeatForegroundService on action=" + action +
                    "; preserving recovery state for a later retry.", error);
            return false;
        }
    }
}
