class IceServerConfig {
  static const _expressTurnUsername =
      String.fromEnvironment('EXPRESSTURN_USERNAME');
  static const _expressTurnPassword =
      String.fromEnvironment('EXPRESSTURN_PASSWORD');

  static const List<Map<String, dynamic>> iceServers = [
    {
      'urls': [
        'stun:stun.cloudflare.com:3478',
        'stun:stun.l.google.com:19302',
        'stun:stun1.l.google.com:19302',
      ],
    },
    if (_expressTurnUsername != '' && _expressTurnPassword != '')
      {
        'urls': [
          'turn:free.expressturn.com:3478',
          'turn:free.expressturn.com:3478?transport=tcp',
        ],
        'username': _expressTurnUsername,
        'credential': _expressTurnPassword,
      },
  ];
}
