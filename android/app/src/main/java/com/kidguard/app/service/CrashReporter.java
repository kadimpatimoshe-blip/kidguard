package com.kidguard.app.service;

import android.content.Context;
import android.os.Process;
import android.util.Log;

import org.json.JSONObject;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public final class CrashReporter {
    private static final String TAG = "KidGuardCrashReporter";
    private static final long UPLOAD_TIMEOUT_MS = 20_000L;

    private CrashReporter() {}

    public static void install(Context context) {
        Context appContext = context.getApplicationContext();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            ExecutorService uploadExecutor = Executors.newSingleThreadExecutor();
            Future<?> upload = uploadExecutor.submit(() -> uploadCrashReport(appContext, throwable));
            uploadExecutor.shutdown();
            try {
                upload.get(UPLOAD_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                Log.w(TAG, "Interrupted while waiting for the crash report upload.", error);
            } catch (ExecutionException error) {
                Log.e(TAG, "Unable to upload the crash report.", error.getCause());
            } catch (TimeoutException error) {
                Log.w(TAG, "Crash report upload timed out.", error);
                upload.cancel(true);
            } finally {
                uploadExecutor.shutdownNow();
                Process.killProcess(Process.myPid());
                System.exit(10);
            }
        });
    }

    private static void uploadCrashReport(Context context, Throwable throwable) {
        try {
            if (!HeartbeatForegroundService.hasValidRecoverySession(context)) {
                Log.w(TAG, "Skipping crash upload because no authenticated session is available.");
                return;
            }
            String uid = HeartbeatForegroundService.getUid(context);
            FirebaseRtdbRestClient database = new FirebaseRtdbRestClient(
                    HeartbeatForegroundService.getApiKey(context),
                    HeartbeatForegroundService.getDatabaseURL(context),
                    HeartbeatForegroundService.getRefreshToken(context),
                    uid,
                    1,
                    4_000,
                    4_000
            );
            try {
                JSONObject crashLog = new JSONObject()
                        .put("message", truncate(throwable.toString(), 2_000))
                        .put("stack", truncate(Log.getStackTraceString(throwable), 20_000))
                        .put("time", System.currentTimeMillis());
                database.post("crash_logs/" + uid, crashLog);
            } finally {
                String refreshedToken = database.getRefreshToken();
                if (!refreshedToken.isEmpty()) {
                    HeartbeatForegroundService.saveRefreshToken(context, refreshedToken);
                }
                database.clearCredentials();
            }
        } catch (Exception error) {
            throw new IllegalStateException("Crash report upload failed.", error);
        }
    }

    private static String truncate(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
