package com.kidguard.app;

import android.content.Context;
import android.os.Bundle;

import com.getcapacitor.BridgeActivity;
import com.kidguard.app.plugin.NativeScreenCapturePlugin;
import com.kidguard.app.receiver.BootCompletedReceiver;
import com.kidguard.app.service.CameraForegroundService;
import com.kidguard.app.service.CrashReporter;
import com.kidguard.app.service.HeartbeatFirebaseMessagingService;
import com.kidguard.app.service.HeartbeatForegroundService;
import com.kidguard.app.service.HeartbeatWorkScheduler;

public class MainActivity extends BridgeActivity {
  @Override
  protected void onCreate(Bundle savedInstanceState) {
    CrashReporter.install(this);
    registerPlugin(NativeScreenCapturePlugin.class);
    super.onCreate(savedInstanceState);
  }

  @Override
  public void onResume() {
    super.onResume();
    Context context = getApplicationContext();
    HeartbeatForegroundService.resumeRecovery(context);
    HeartbeatWorkScheduler.cancel(context);
    HeartbeatFirebaseMessagingService.registerCurrentToken(context);
    CameraForegroundService.onAppBecameVisible(context);
    if (HeartbeatForegroundService.hasRemoteCommandDecision(context)) {
      BootCompletedReceiver.startHeartbeatService(context, "remote-command-approval");
    }
  }
}
