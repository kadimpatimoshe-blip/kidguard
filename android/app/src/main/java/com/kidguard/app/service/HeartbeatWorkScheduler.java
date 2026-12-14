package com.kidguard.app.service;

import android.content.Context;
import android.util.Log;

import androidx.work.BackoffPolicy;
import androidx.work.Data;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.OutOfQuotaPolicy;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public final class HeartbeatWorkScheduler {
    private static final String TAG = "HeartbeatWorkScheduler";
    private static final String WORK_TAG = "kidguard-heartbeat-sync";
    private static final String RECOVERY_WORK = "kidguard-heartbeat-recovery";
    private static final String PERIODIC_WORK = "kidguard-heartbeat-periodic";

    private HeartbeatWorkScheduler() {}

    public static void ensureScheduled(Context context) {
        if (context == null) return;
        try {
            WorkManager workManager = WorkManager.getInstance(context.getApplicationContext());
            PeriodicWorkRequest periodic = new PeriodicWorkRequest.Builder(
                    HeartbeatRecoveryWorker.class,
                    15,
                    TimeUnit.MINUTES
            ).addTag(WORK_TAG)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build();
            workManager.enqueueUniquePeriodicWork(
                    PERIODIC_WORK,
                    ExistingPeriodicWorkPolicy.KEEP,
                    periodic
            );

            OneTimeWorkRequest recovery = new OneTimeWorkRequest.Builder(
                    HeartbeatRecoveryWorker.class
            ).addTag(WORK_TAG)
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build();
            workManager.enqueueUniqueWork(RECOVERY_WORK, ExistingWorkPolicy.KEEP, recovery);
        } catch (RuntimeException error) {
            Log.w(TAG, "Unable to schedule child-service recovery work.", error);
        }
    }

    public static void cancel(Context context) {
        if (context == null) return;
        try {
            WorkManager workManager = WorkManager.getInstance(context.getApplicationContext());
            workManager.cancelUniqueWork(RECOVERY_WORK);
            workManager.cancelUniqueWork(PERIODIC_WORK);
            workManager.cancelAllWorkByTag(WORK_TAG);
        } catch (RuntimeException error) {
            Log.w(TAG, "Unable to cancel child-service recovery work.", error);
        }
    }

    public static boolean enqueueWake(Context context, String commandId) {
        if (context == null || commandId == null || commandId.trim().isEmpty()) return false;
        try {
            String normalizedCommandId = commandId.trim();
            String uniqueName = RECOVERY_WORK + "-wake-" + UUID.nameUUIDFromBytes(
                    normalizedCommandId.getBytes(StandardCharsets.UTF_8)
            );
            OneTimeWorkRequest wake = new OneTimeWorkRequest.Builder(
                    HeartbeatRecoveryWorker.class
            ).addTag(WORK_TAG)
                    .setInputData(new Data.Builder()
                    .putString(HeartbeatRecoveryWorker.KEY_COMMAND_ID, normalizedCommandId)
                    .build())
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build();
            WorkManager.getInstance(context.getApplicationContext())
                    .enqueueUniqueWork(uniqueName, ExistingWorkPolicy.KEEP, wake);
            return true;
        } catch (RuntimeException error) {
            Log.e(TAG, "Unable to enqueue the FCM heartbeat wake work.", error);
            return false;
        }
    }
}
