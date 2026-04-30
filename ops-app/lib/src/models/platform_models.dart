class UserProfile {
  UserProfile({
    required this.user,
    required this.displayName,
    required this.roles,
    required this.projects,
  });

  final String user;
  final String displayName;
  final List<String> roles;
  final List<String> projects;
}

class AuthSession {
  AuthSession({
    required this.token,
    required this.expiresAt,
    required this.profile,
  });

  final String token;
  final DateTime expiresAt;
  final UserProfile profile;
}

class OverviewData {
  OverviewData({
    required this.todayKwh,
    required this.baselineDeltaPercent,
    required this.openAlarmCount,
    required this.highAlarmCount,
  });

  final double todayKwh;
  final double baselineDeltaPercent;
  final int openAlarmCount;
  final int highAlarmCount;
}

class AlarmItem {
  AlarmItem({
    required this.id,
    required this.title,
    required this.message,
    required this.severity,
    required this.status,
  });

  final String id;
  final String title;
  final String message;
  final String severity;
  final String status;

  bool get actionable => status == 'OPEN';
}

class RecommendationItem {
  RecommendationItem({
    required this.id,
    required this.title,
    required this.summary,
    required this.expectedBenefit,
  });

  final String id;
  final String title;
  final String summary;
  final String expectedBenefit;
}

class WorkOrderItem {
  WorkOrderItem({
    required this.id,
    required this.title,
    required this.assignee,
    required this.status,
    required this.createdAtLabel,
  });

  final String id;
  final String title;
  final String assignee;
  final String status;
  final String createdAtLabel;

  bool get canStart => status == 'OPEN';
  bool get canComplete => status == 'IN_PROGRESS';
}

class PatrolTaskItem {
  PatrolTaskItem({
    required this.id,
    required this.title,
    required this.routeName,
    required this.assignee,
    required this.status,
    required this.plannedAtLabel,
  });

  final String id;
  final String title;
  final String routeName;
  final String assignee;
  final String status;
  final String plannedAtLabel;

  bool get canStart => status == 'PENDING';
  bool get canComplete => status == 'IN_PROGRESS';
}

class MobileFeed {
  MobileFeed({
    required this.overview,
    required this.alarms,
    required this.recommendations,
    required this.workOrders,
    required this.patrolTasks,
  });

  final OverviewData overview;
  final List<AlarmItem> alarms;
  final List<RecommendationItem> recommendations;
  final List<WorkOrderItem> workOrders;
  final List<PatrolTaskItem> patrolTasks;

  factory MobileFeed.fallback() {
    return MobileFeed(
      overview: OverviewData(
        todayKwh: 2488.4,
        baselineDeltaPercent: 6.8,
        openAlarmCount: 12,
        highAlarmCount: 4,
      ),
      alarms: [
        AlarmItem(
          id: 'alarm-lighting-l1',
          title: 'Lighting load still high after business hours',
          message: 'Power draw remains elevated after the expected shutdown window.',
          severity: 'MEDIUM',
          status: 'OPEN',
        ),
        AlarmItem(
          id: 'alarm-ahu-temp',
          title: 'AHU supply temperature above threshold',
          message: 'Current value exceeds the configured nighttime target band.',
          severity: 'HIGH',
          status: 'OPEN',
        ),
      ],
      recommendations: [
        RecommendationItem(
          id: 'rec-lighting',
          title: 'Confirm lighting schedule for Zone L1',
          summary: 'Review the time schedule and occupancy override before dispatching a technician.',
          expectedBenefit: 'Expected savings: 18-25 kWh during nightly idle hours',
        ),
      ],
      workOrders: [
        WorkOrderItem(
          id: 'wo-1001',
          title: 'Verify after-hours lighting override for Zone L1',
          assignee: 'Li Wei',
          status: 'IN_PROGRESS',
          createdAtLabel: '30 min ago',
        ),
      ],
      patrolTasks: [
        PatrolTaskItem(
          id: 'pt-2001',
          title: 'Night mechanical room patrol',
          routeName: 'B1 mechanical route',
          assignee: 'Zhang Min',
          status: 'PENDING',
          plannedAtLabel: 'In 20 min',
        ),
      ],
    );
  }
}
