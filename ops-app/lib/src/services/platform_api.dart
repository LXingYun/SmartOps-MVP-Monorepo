import 'dart:convert';

import 'package:http/http.dart' as http;
import 'package:smartops_app/src/models/platform_models.dart';

class PlatformApiException implements Exception {
  PlatformApiException(this.message, {this.unauthorized = false});

  final String message;
  final bool unauthorized;

  @override
  String toString() => message;
}

class PlatformApi {
  PlatformApi({http.Client? client}) : _client = client ?? http.Client();

  final http.Client _client;
  String? _token;
  UserProfile? _profile;

  static const String _baseUrl = String.fromEnvironment(
    'SMARTOPS_API_BASE',
    defaultValue: 'http://localhost:8080/api',
  );

  bool get isAuthenticated => _token != null && _token!.isNotEmpty;
  UserProfile? get currentProfile => _profile;

  Future<AuthSession> login(String username, String password) async {
    final response = await _client.post(
      Uri.parse('$_baseUrl/auth/login'),
      headers: {'Content-Type': 'application/json'},
      body: jsonEncode({
        'username': username,
        'password': password,
      }),
    );

    if (response.statusCode >= 400) {
      throw PlatformApiException(
        '账号或密码错误，请重试。',
        unauthorized: response.statusCode == 401 || response.statusCode == 403,
      );
    }

    final payload = jsonDecode(response.body) as Map<String, dynamic>;
    final profile = _parseProfile(payload['profile'] as Map<String, dynamic>);
    final session = AuthSession(
      token: payload['token'] as String? ?? '',
      expiresAt: DateTime.fromMillisecondsSinceEpoch(
        (payload['expiresAt'] as num?)?.toInt() ?? 0,
      ),
      profile: profile,
    );

    _token = session.token;
    _profile = session.profile;
    return session;
  }

  Future<MobileFeed> loadMobileFeed() async {
    if (!isAuthenticated) {
      throw PlatformApiException('尚未登录。', unauthorized: true);
    }

    final responses = await Future.wait([
      _get('/overview'),
      _get('/alarms'),
      _get('/recommendations'),
      _get('/work-orders'),
      _get('/patrol-tasks'),
    ]);

    final overviewJson = jsonDecode(responses[0].body) as Map<String, dynamic>;
    final alarmJson = jsonDecode(responses[1].body) as List<dynamic>;
    final recommendationJson = jsonDecode(responses[2].body) as List<dynamic>;
    final workOrderJson = jsonDecode(responses[3].body) as List<dynamic>;
    final patrolJson = jsonDecode(responses[4].body) as List<dynamic>;
    final energy = overviewJson['energy'] as Map<String, dynamic>;
    final alarmOverview = overviewJson['alarmOverview'] as Map<String, dynamic>;
    _profile = _parseProfile(overviewJson['profile'] as Map<String, dynamic>);

    return MobileFeed(
      overview: OverviewData(
        todayKwh: _asDouble(energy['todayKwh']),
        baselineDeltaPercent: _asDouble(energy['baselineDeltaPercent']),
        openAlarmCount: _asInt(alarmOverview['open']),
        highAlarmCount: _asInt(alarmOverview['high']),
      ),
      alarms: alarmJson
          .map((item) => item as Map<String, dynamic>)
          .map(
            (item) => AlarmItem(
              id: item['id'] as String? ?? 'unknown',
              title: item['title'] as String? ?? 'Untitled alarm',
              message: item['message'] as String? ?? '',
              severity: item['severity'] as String? ?? 'LOW',
              status: item['status'] as String? ?? 'OPEN',
            ),
          )
          .toList(),
      recommendations: recommendationJson
          .map((item) => item as Map<String, dynamic>)
          .map(
            (item) => RecommendationItem(
              id: item['id'] as String? ?? 'unknown',
              title: item['title'] as String? ?? 'Recommendation',
              summary: item['summary'] as String? ?? '',
              expectedBenefit: item['expectedBenefit'] as String? ?? '',
            ),
          )
          .toList(),
      workOrders: workOrderJson
          .map((item) => item as Map<String, dynamic>)
          .map(
            (item) => WorkOrderItem(
              id: item['id'] as String? ?? 'unknown',
              title: item['title'] as String? ?? 'Work order',
              assignee: item['assignee'] as String? ?? 'Unassigned',
              status: item['status'] as String? ?? 'OPEN',
              createdAtLabel: _relativeMinutesLabel(item['createdAt']),
            ),
          )
          .toList(),
      patrolTasks: patrolJson
          .map((item) => item as Map<String, dynamic>)
          .map(
            (item) => PatrolTaskItem(
              id: item['id'] as String? ?? 'unknown',
              title: item['title'] as String? ?? 'Patrol task',
              routeName: item['routeName'] as String? ?? '',
              assignee: item['assignee'] as String? ?? 'Unassigned',
              status: item['status'] as String? ?? 'PENDING',
              plannedAtLabel: _relativeMinutesLabel(item['plannedAt']),
            ),
          )
          .toList(),
    );
  }

  Future<void> acknowledgeAlarm(String alarmId) async {
    await _post('/alarms/$alarmId/ack');
  }

  Future<void> updateWorkOrderStatus(String workOrderId, String status) async {
    await _post('/work-orders/$workOrderId/status/$status');
  }

  Future<void> updatePatrolTaskStatus(String patrolTaskId, String status) async {
    await _post('/patrol-tasks/$patrolTaskId/status/$status');
  }

  Future<void> logout() async {
    if (!isAuthenticated) {
      return;
    }

    try {
      await _post('/auth/logout');
    } catch (_) {
      // Best-effort session revoke for demo app.
    } finally {
      _token = null;
      _profile = null;
    }
  }

  Future<http.Response> _get(String path) async {
    final response = await _client.get(
      Uri.parse('$_baseUrl$path'),
      headers: _headers(),
    );
    _throwIfFailed(response);
    return response;
  }

  Future<http.Response> _post(String path) async {
    final response = await _client.post(
      Uri.parse('$_baseUrl$path'),
      headers: _headers(),
    );
    _throwIfFailed(response);
    return response;
  }

  Map<String, String> _headers() {
    if (!isAuthenticated) {
      return const {};
    }
    return {
      'Authorization': 'Bearer $_token',
    };
  }

  void _throwIfFailed(http.Response response) {
    if (response.statusCode == 401 || response.statusCode == 403) {
      throw PlatformApiException('登录已失效，请重新登录。', unauthorized: true);
    }
    if (response.statusCode >= 400) {
      throw PlatformApiException('平台请求失败: ${response.statusCode}');
    }
  }

  static UserProfile _parseProfile(Map<String, dynamic> json) {
    final roles = (json['roles'] as List<dynamic>? ?? const []).cast<String>();
    final projects = (json['projects'] as List<dynamic>? ?? const []).cast<String>();
    return UserProfile(
      user: json['user'] as String? ?? 'unknown',
      displayName: json['displayName'] as String? ?? 'Operations Admin',
      roles: roles,
      projects: projects,
    );
  }

  static double _asDouble(Object? value) {
    if (value is num) {
      return value.toDouble();
    }
    return 0;
  }

  static int _asInt(Object? value) {
    if (value is num) {
      return value.toInt();
    }
    return 0;
  }

  static String _relativeMinutesLabel(Object? epochMillis) {
    if (epochMillis is! num) {
      return 'Unknown';
    }

    final delta = DateTime.now().difference(
      DateTime.fromMillisecondsSinceEpoch(epochMillis.toInt()),
    );
    if (delta.inMinutes < 0) {
      return 'In ${delta.inMinutes.abs()} min';
    }
    if (delta.inHours >= 1) {
      return '${delta.inHours} h ago';
    }
    return '${delta.inMinutes} min ago';
  }
}
