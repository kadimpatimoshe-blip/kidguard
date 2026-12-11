const { initializeApp } = require("firebase-admin/app");
const { getDatabase } = require("firebase-admin/database");
const { getMessaging } = require("firebase-admin/messaging");
const { logger } = require("firebase-functions");
const { onValueWritten } = require("firebase-functions/v2/database");

initializeApp({
  databaseURL:
    "https://kidguard-3b499-default-rtdb.asia-southeast1.firebasedatabase.app",
});

const supportedCommands = new Set([
  "startstream",
  "start_stream",
  "stopstream",
  "stop_stream",
  "switchcamera",
  "switch_camera",
  "toggleaudiomute",
  "startscreenshare",
  "stopscreenshare",
  "startaudio",
  "startaudiostream",
  "stopaudio",
  "stopaudiostream",
  "synclocation",
  "sync_location",
  "get_location",
  "start_location",
  "stop_location",
  "sync_app_usage",
  "syncappusage",
  "sync_call_logs",
  "synccalllogs",
  "start_camera",
  "stop_camera",
  "start_audio",
  "stop_audio",
]);
const maxCommandAgeMs = 5 * 60 * 1000;
const maxFutureSkewMs = 60 * 1000;

function isAcknowledged(command) {
  const hasBothFields =
    Object.prototype.hasOwnProperty.call(command, "ack") &&
    Object.prototype.hasOwnProperty.call(command, "acknowledged");
  return hasBothFields
    ? command.ack === true && command.acknowledged === true
    : command.ack === true || command.acknowledged === true;
}

exports.dispatchHeartbeatWake = onValueWritten(
  {
    ref: "/devices/{deviceId}/control",
    region: "asia-southeast1",
    retry: true,
  },
  async (event) => {
    const before = event.data.before.val() || {};
    const command = event.data.after.val();
    if (!command || isAcknowledged(command)) return;

    const commandId = String(
      command.commandId || command.id || command.requestedAt || command.ts || ""
    ).trim();
    const previousCommandId = String(
      before.commandId || before.id || before.requestedAt || before.ts || ""
    ).trim();
    if (!commandId || commandId === previousCommandId) return;

    const commandName = String(command.command || command.cmd || "")
      .trim()
      .toLowerCase();
    if (!supportedCommands.has(commandName)) return;

    const requestedAt = Number(command.requestedAt || command.ts || 0);
    const now = Date.now();
    if (!Number.isFinite(requestedAt) ||
        requestedAt < now - maxCommandAgeMs ||
        requestedAt > now + maxFutureSkewMs) {
      logger.info("Skipping stale or invalid remote command.", {
        deviceId: event.params.deviceId,
        commandId,
      });
      return;
    }

    const deviceId = String(event.params.deviceId || "").trim().toUpperCase();
    const parentUid = String(command.parentUid || command.sentBy || "").trim();
    if (!/^[A-Z0-9_-]{4,128}$/.test(deviceId) ||
        !/^[A-Za-z0-9_-]{1,128}$/.test(parentUid)) {
      logger.warn("Skipping a remote command with invalid device or parent identifiers.", {
        deviceId,
        commandId,
      });
      return;
    }

    const database = getDatabase();
    const deviceSnapshot = await database.ref(`devices/${deviceId}`).get();
    const device = deviceSnapshot.val();
    if (!device || device.parentUid !== parentUid) {
      logger.warn("Skipping a remote command not owned by the paired parent.", {
        deviceId,
        commandId,
      });
      return;
    }

    const tokenSnapshot = await database.ref(`devices/${deviceId}/fcmToken`).get();
    const tokenRecord = tokenSnapshot.val();
    const token = tokenRecord && typeof tokenRecord.token === "string"
      ? tokenRecord.token.trim()
      : "";
    if (!token) {
      logger.info("No FCM token is registered for the child device.", {
        deviceId,
        commandId,
      });
      return;
    }

    try {
      await getMessaging().send({
        token,
        data: {
          action: "WAKE_HEARTBEAT",
          deviceId,
          commandId,
          command: String(command.command || command.cmd),
        },
        android: {
          priority: "high",
          ttl: maxCommandAgeMs,
        },
      });
    } catch (error) {
      if (error && error.code === "messaging/registration-token-not-registered") {
        await database.ref(`devices/${deviceId}/fcmToken`).remove();
        logger.info("Removed an expired child FCM token.", { deviceId });
        return;
      }
      logger.error("Unable to deliver the heartbeat wake message.", {
        deviceId,
        commandId,
        error,
      });
      throw error;
    }
  }
);
