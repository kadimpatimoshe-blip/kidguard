package com.kidguard.app.service;

import android.content.Context;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

public class HeartbeatRecoveryWorker extends Worker {
    public HeartbeatRecoveryWorker(Context context, WorkerParameters parameters) {
        super(context, parameters);
    }

    @Override
    public Result doWork() {
        HeartbeatWorkScheduler.cancel(getApplicationContext());
        return Result.success();
    }
}
