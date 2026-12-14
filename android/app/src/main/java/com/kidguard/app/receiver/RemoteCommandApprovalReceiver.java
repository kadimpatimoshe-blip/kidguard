package com.kidguard.app.receiver;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.kidguard.app.MainActivity;
import com.kidguard.app.service.HeartbeatForegroundService;
import com.kidguard.app.service.HeartbeatWorkScheduler;
import com.kidguard.app.service.RemoteCommandApprovalNotification;

public class RemoteCommandApprovalReceiver extends BroadcastReceiver {
    private static final String TAG = "RemoteCommandApproval";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;

        String deviceId = intent.getStringExtra(RemoteCommandApprovalNotification.EXTRA_DEVICE_ID);
        String commandId = intent.getStringExtra(RemoteCommandApprovalNotification.EXTRA_COMMAND_ID);
        if (deviceId == null ||
                !deviceId.equals(HeartbeatForegroundService.getDeviceId(context)) ||
                commandId == null || commandId.trim().isEmpty()) {
            Log.w(TAG, "Ignoring an approval action that does not match the paired device.");
            return;
        }

        String action = intent.getAction();
        if (RemoteCommandApprovalNotification.ACTION_APPROVE.equals(action)) {
            RemoteCommandApprovalNotification.setPermanentApproval(context, deviceId, true);
            HeartbeatForegroundService.setRemoteCommandDecision(context, commandId, true);
        } else if (RemoteCommandApprovalNotification.ACTION_DECLINE.equals(action)) {
            HeartbeatForegroundService.setRemoteCommandDecision(context, commandId, false);
        } else {
            return;
        }

        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.cancel(RemoteCommandApprovalNotification.notificationId(commandId));
        }

        HeartbeatForegroundService.resumeRecovery(context);
        if (!HeartbeatWorkScheduler.enqueueWake(context, commandId)) {
            Log.e(TAG, "Could not queue recovery for remote command " + commandId + ".");
        }
        if (RemoteCommandApprovalNotification.ACTION_APPROVE.equals(action)) {
            Intent launchIntent = new Intent(context, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            try {
                context.startActivity(launchIntent);
            } catch (RuntimeException error) {
                Log.e(TAG, "Unable to open KidGuard after the child approved the request.", error);
            }
        }
    }
}
