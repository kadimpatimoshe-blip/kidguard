package com.kidguard.app.service;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;

import androidx.core.content.ContextCompat;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;
import com.kidguard.app.receiver.BootCompletedReceiver;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class HeartbeatFirebaseMessagingService extends FirebaseMessagingService {
    private static final String TAG = "HeartbeatFcmService";
    private static final String ACTION_WAKE_HEARTBEAT = "WAKE_HEARTBEAT";
    private static final ExecutorService tokenWriter = Executors.newSingleThreadExecutor();

    @Override
    public void onNewToken(String token) {
        HeartbeatForegroundService.saveFcmToken(this, token);
        registerToken(this, token);
    }

    @Override
    public void onMessageReceived(RemoteMessage message) {
        if (message.getPriority() != RemoteMessage.PRIORITY_HIGH) {
            Log.w(TAG, "Ignoring a non-high-priority heartbeat wake message.");
            return;
        }

        Map<String, String> data = message.getData();
        if (!ACTION_WAKE_HEARTBEAT.equals(data.get("action"))) return;

        String deviceId = data.get("deviceId");
        String commandId = data.get("commandId");
        String command = data.get("command");
        if (deviceId == null ||
                !deviceId.equals(HeartbeatForegroundService.getDeviceId(this)) ||
                commandId == null || commandId.trim().isEmpty() ||
                command == null || command.trim().isEmpty() ||
                !HeartbeatForegroundService.isRecoveryEnabled(this) ||
                !HeartbeatForegroundService.hasValidRecoverySession(this)) {
            Log.w(TAG, "Ignoring a heartbeat wake message without a matching paired session.");
            return;
        }

        if (isMediaStartCommand(command)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                            != PackageManager.PERMISSION_GRANTED) {
                Log.w(TAG, "Cannot show the child approval request because notifications are disabled.");
            } else {
                RemoteCommandApprovalNotification.show(this, deviceId, commandId, command);
            }
        }

        if (!BootCompletedReceiver.startHeartbeatService(this, "fcm-wake")) {
            Log.w(TAG, "Heartbeat wake was not started for commandId=" + commandId + ".");
        }
        HeartbeatForegroundService.runOneShotSync(getApplicationContext());
    }

    public static void registerCurrentToken(Context context) {
        if (context == null) return;
        try {
            com.google.firebase.messaging.FirebaseMessaging.getInstance().getToken()
                    .addOnSuccessListener(token -> registerToken(context, token))
                    .addOnFailureListener(error ->
                            Log.w(TAG, "Unable to retrieve the FCM registration token.", error));
        } catch (RuntimeException error) {
            Log.w(TAG, "Firebase Messaging is not configured for this Android app.", error);
        }
    }

    public static void registerCachedToken(Context context) {
        if (context == null) return;
        registerToken(context, HeartbeatForegroundService.getFcmToken(context));
    }

    private static void registerToken(Context context, String token) {
        if (context == null || token == null || token.trim().isEmpty()) return;
        HeartbeatForegroundService.saveFcmToken(context, token);
        if (!HeartbeatForegroundService.hasValidRecoverySession(context)) return;

        try {
            tokenWriter.execute(() -> {
                String deviceId = HeartbeatForegroundService.getDeviceId(context);
                try {
                    FirebaseRtdbRestClient client = new FirebaseRtdbRestClient(
                            HeartbeatForegroundService.getApiKey(context),
                            HeartbeatForegroundService.getDatabaseURL(context),
                            HeartbeatForegroundService.getRefreshToken(context),
                            HeartbeatForegroundService.getUid(context)
                    );
                    JSONObject tokenRecord = new JSONObject()
                            .put("token", token)
                            .put("updatedAt", System.currentTimeMillis());
                    client.put("devices/" + deviceId + "/fcmToken", tokenRecord);
                    String rotatedRefreshToken = client.getRefreshToken();
                    if (!rotatedRefreshToken.isEmpty()) {
                        HeartbeatForegroundService.saveRefreshToken(context, rotatedRefreshToken);
                    }
                } catch (IOException | JSONException | IllegalArgumentException error) {
                    Log.e(TAG, "Unable to register the FCM token for the paired child device.", error);
                }
            });
        } catch (RuntimeException error) {
            Log.e(TAG, "FCM token registration could not be queued.", error);
        }
    }

    private static boolean isMediaStartCommand(String command) {
        String normalized = command.trim().replace('-', '_').toUpperCase(java.util.Locale.ROOT);
        return "START_CAMERA".equals(normalized) ||
                "START_STREAM".equals(normalized) ||
                "STARTCAMERA".equals(normalized) ||
                "STARTSTREAM".equals(normalized) ||
                "CAMERA_ON".equals(normalized) ||
                "OPEN_CAMERA".equals(normalized) ||
                "STARTAUDIO".equals(normalized) ||
                "START_AUDIO".equals(normalized) ||
                "START_AUDIO_STREAM".equals(normalized) ||
                "STARTAUDIOSTREAM".equals(normalized) ||
                "START_MIC".equals(normalized) ||
                "AUDIO_ON".equals(normalized) ||
                "MIC_ON".equals(normalized);
    }
}
