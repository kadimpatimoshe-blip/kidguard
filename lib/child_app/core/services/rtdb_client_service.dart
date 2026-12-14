import 'dart:async';
import 'dart:convert';
import 'package:flutter/foundation.dart';
import 'package:http/http.dart' as http;
import '../../../auth/auth_service.dart';

/// Standalone Firebase Realtime Database Client for Child Mobile Application
class RtdbClientService {
  final String databaseUrl;
  final String wakeEndpointUrl;
  final http.Client _httpClient;

  RtdbClientService({
    this.databaseUrl = 'https://kidguard-3b499-default-rtdb.asia-southeast1.firebasedatabase.app',
    this.wakeEndpointUrl = const String.fromEnvironment('KIDGUARD_WAKE_API_URL'),
    http.Client? httpClient,
  }) : _httpClient = httpClient ?? http.Client();

  static const Set<String> _wakeCommands = {
    'startstream', 'stopstream', 'startcamera', 'stopcamera', 'switchcamera',
    'cameraon', 'cameraoff', 'opencamera', 'closecamera',
    'startaudio', 'stopaudio', 'startaudiostream', 'stopaudiostream',
    'startmic', 'stopmic', 'audioon', 'audiooff', 'micon', 'micoff',
    'startscreenshare', 'stopscreenshare', 'startscreen', 'stopscreen',
    'startmirror', 'stopmirror', 'synclocation', 'getlocation',
    'startlocation', 'stoplocation',
  };

  static String _normalizeCommand(String command) =>
      command.trim().toLowerCase().replaceAll(RegExp(r'[\s_-]'), '');

  Future<Map<String, String>> _authHeaders() async {
    final user = await AuthService().ensureAuthenticatedUser();
    final token = await user.getIdToken();
    if (token == null || token.isEmpty) {
      throw StateError('Firebase Auth did not provide an ID token for RTDB access.');
    }
    return {
      'Content-Type': 'application/json',
      'Authorization': 'Bearer $token',
    };
  }

  /// Updates or writes data at a specific path under Firebase RTDB
  Future<bool> updatePath(String path, Map<String, dynamic> data) async {
    try {
      final cleanPath = path.startsWith('/') ? path.substring(1) : path;
      final uri = Uri.parse('$databaseUrl/$cleanPath.json');
      
      final response = await _httpClient.patch(
        uri,
        headers: await _authHeaders(),
        body: jsonEncode(data),
      );

      return response.statusCode >= 200 && response.statusCode < 300;
    } catch (e) {
      debugPrint('RTDB authenticated update failed: $e');
      return false;
    }
  }

  /// Writes a remote command and wakes the child only for media and location commands.
  Future<bool> sendControlCommand(
    String deviceId,
    Map<String, dynamic> payload,
  ) async {
    final cleanDeviceId = deviceId.trim().toUpperCase();
    if (cleanDeviceId.isEmpty || cleanDeviceId.contains('/')) return false;
    final user = await AuthService().ensureAuthenticatedUser();
    final commandPayload = <String, dynamic>{
      ...payload,
      'parentUid': user.uid,
      'deviceId': cleanDeviceId,
    };

    final command = (commandPayload['command'] ?? commandPayload['cmd'])
            ?.toString()
            .trim() ??
        '';
    final isWakeCommand = _wakeCommands.contains(_normalizeCommand(command));
    if (isWakeCommand) {
      commandPayload['requestedAt'] ??=
          commandPayload['ts'] ?? DateTime.now().millisecondsSinceEpoch;
    }

    final updated = await updatePath(
      'devices/$cleanDeviceId/control',
      commandPayload,
    );
    if (!updated) return false;

    if (!isWakeCommand) return true;
    final commandId =
        (commandPayload['commandId'] ?? commandPayload['id'])?.toString().trim() ?? '';
    if (commandId.isEmpty) {
      debugPrint('Child wake skipped: remote command is missing commandId.');
      return false;
    }
    return wakeChildDevice(
      deviceId: cleanDeviceId,
      command: command,
      commandId: commandId,
    );
  }

  Future<bool> wakeChildDevice({
    required String deviceId,
    required String command,
    required String commandId,
  }) async {
    final baseUrl = wakeEndpointUrl.trim().replaceFirst(RegExp(r'/+$'), '');
    if (baseUrl.isEmpty) {
      debugPrint(
        'Child wake failed: configure KIDGUARD_WAKE_API_URL with the wake server URL.',
      );
      return false;
    }
    try {
      final response = await _httpClient.post(
        Uri.parse('$baseUrl/wake'),
        headers: await _authHeaders(),
        body: jsonEncode({
          'deviceId': deviceId,
          'command': command,
          'commandId': commandId,
        }),
      );
      if (response.statusCode < 200 ||
          response.statusCode >= 300) {
        debugPrint('Child wake request failed: HTTP ${response.statusCode}.');
        return false;
      }

      final dynamic result;
      try {
        result = jsonDecode(response.body);
      } on FormatException {
        debugPrint(
          'Child wake request returned a non-JSON response (HTTP ${response.statusCode}).',
        );
        return false;
      }
      if (result is! Map ||
          result['name'] is! String ||
          (result['name'] as String).isEmpty) {
        debugPrint(
          'Child wake request returned an invalid success response (HTTP ${response.statusCode}).',
        );
        return false;
      }
      return true;
    } catch (error) {
      debugPrint('Child wake request failed: $error');
      return false;
    }
  }

  /// Sets / overwrites data at a specific path under Firebase RTDB
  Future<bool> setPath(String path, dynamic data) async {
    try {
      final cleanPath = path.startsWith('/') ? path.substring(1) : path;
      final uri = Uri.parse('$databaseUrl/$cleanPath.json');
      
      final response = await _httpClient.put(
        uri,
        headers: await _authHeaders(),
        body: jsonEncode(data),
      );

      return response.statusCode >= 200 && response.statusCode < 300;
    } catch (e) {
      debugPrint('RTDB authenticated write failed: $e');
      return false;
    }
  }

  /// Reads data from a specific path under Firebase RTDB
  Future<dynamic> getPath(String path, {Map<String, String>? queryParams}) async {
    try {
      final cleanPath = path.startsWith('/') ? path.substring(1) : path;
      var urlStr = '$databaseUrl/$cleanPath.json';
      
      if (queryParams != null && queryParams.isNotEmpty) {
        final query = queryParams.entries
            .map((e) => '${e.key}=${Uri.encodeComponent('"${e.value}"')}')
            .join('&');
        urlStr += '?$query';
      }

      final uri = Uri.parse(urlStr);
      final response = await _httpClient.get(uri, headers: await _authHeaders());
      
      if (response.statusCode >= 200 && response.statusCode < 300) {
        return jsonDecode(response.body);
      }
      return null;
    } catch (e) {
      debugPrint('RTDB authenticated read failed: $e');
      return null;
    }
  }

  /// Deletes data at a specific path under Firebase RTDB
  Future<bool> deletePath(String path) async {
    try {
      final cleanPath = path.startsWith('/') ? path.substring(1) : path;
      final uri = Uri.parse('$databaseUrl/$cleanPath.json');
      
      final response = await _httpClient.delete(uri, headers: await _authHeaders());
      return response.statusCode >= 200 && response.statusCode < 300;
    } catch (e) {
      debugPrint('RTDB authenticated delete failed: $e');
      return false;
    }
  }

  void dispose() {
    _httpClient.close();
  }
}
