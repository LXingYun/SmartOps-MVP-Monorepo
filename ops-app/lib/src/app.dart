import 'package:flutter/material.dart';
import 'package:smartops_app/src/models/platform_models.dart';
import 'package:smartops_app/src/services/platform_api.dart';

class SmartOpsApp extends StatelessWidget {
  const SmartOpsApp({super.key});

  @override
  Widget build(BuildContext context) {
    final colorScheme = ColorScheme.fromSeed(
      seedColor: const Color(0xFF14532D),
      secondary: const Color(0xFFD97706),
      brightness: Brightness.light,
    );

    return MaterialApp(
      debugShowCheckedModeBanner: false,
      title: 'SmartOps Duty Desk',
      theme: ThemeData(
        colorScheme: colorScheme,
        scaffoldBackgroundColor: const Color(0xFFF4EFE6),
        useMaterial3: true,
        appBarTheme: const AppBarTheme(
          backgroundColor: Colors.transparent,
          foregroundColor: Color(0xFF17212B),
          elevation: 0,
        ),
      ),
      home: const DutyDeskPage(),
    );
  }
}

class DutyDeskPage extends StatefulWidget {
  const DutyDeskPage({super.key});

  @override
  State<DutyDeskPage> createState() => _DutyDeskPageState();
}

class _DutyDeskPageState extends State<DutyDeskPage> {
  final PlatformApi _api = PlatformApi();
  final TextEditingController _usernameController = TextEditingController(
    text: 'ops.admin',
  );
  final TextEditingController _passwordController = TextEditingController(
    text: 'smartops123',
  );

  int _selectedIndex = 0;
  Future<MobileFeed>? _feedFuture;
  UserProfile? _profile;
  bool _loggingIn = false;
  String? _loginError;

  Future<void> _refresh() async {
    if (!_api.isAuthenticated) {
      return;
    }

    final future = _api.loadMobileFeed();
    setState(() {
      _feedFuture = future;
    });

    try {
      await future;
      setState(() {
        _profile = _api.currentProfile;
      });
    } on PlatformApiException catch (error) {
      if (!mounted) {
        return;
      }
      if (error.unauthorized) {
        await _logout(message: '登录已过期，请重新登录。');
      } else {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text(error.message)),
        );
      }
    }
  }

  Future<void> _login() async {
    setState(() {
      _loggingIn = true;
      _loginError = null;
    });

    try {
      final session = await _api.login(
        _usernameController.text.trim(),
        _passwordController.text,
      );
      final future = _api.loadMobileFeed();
      setState(() {
        _profile = session.profile;
        _feedFuture = future;
      });
      await future;
      if (!mounted) {
        return;
      }
      setState(() {
        _profile = _api.currentProfile;
      });
    } on PlatformApiException catch (error) {
      setState(() {
        _loginError = error.message;
      });
    } finally {
      if (mounted) {
        setState(() {
          _loggingIn = false;
        });
      }
    }
  }

  Future<void> _logout({String? message}) async {
    await _api.logout();
    if (!mounted) {
      return;
    }
    setState(() {
      _profile = null;
      _feedFuture = null;
      _selectedIndex = 0;
      _loginError = message;
    });
  }

  @override
  void dispose() {
    _usernameController.dispose();
    _passwordController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    if (!_api.isAuthenticated || _feedFuture == null) {
      return _LoginPage(
        usernameController: _usernameController,
        passwordController: _passwordController,
        loggingIn: _loggingIn,
        errorMessage: _loginError,
        onLogin: _login,
      );
    }

    return FutureBuilder<MobileFeed>(
      future: _feedFuture,
      builder: (context, snapshot) {
        final feed = snapshot.data ?? MobileFeed.fallback();
        final loading = snapshot.connectionState == ConnectionState.waiting;
        final loadFailed = snapshot.hasError;
        final body = [
          _OverviewTab(feed: feed, loading: loading, onRefresh: _refresh),
          _AlarmTab(alarms: feed.alarms, api: _api, onChanged: _refresh),
          _WorkOrderTab(workOrders: feed.workOrders, api: _api, onChanged: _refresh),
          _PatrolTab(tasks: feed.patrolTasks, api: _api, onChanged: _refresh),
        ][_selectedIndex];

        return Scaffold(
          appBar: AppBar(
            title: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                const Text('SmartOps Duty Desk'),
                Text(
                  _profile == null
                      ? '值班工作台'
                      : '${_profile!.displayName} · ${_profile!.projects.join(", ")}',
                  style: Theme.of(context).textTheme.bodySmall,
                ),
              ],
            ),
            actions: [
              IconButton(
                onPressed: _refresh,
                tooltip: 'Refresh',
                icon: const Icon(Icons.refresh),
              ),
              IconButton(
                onPressed: () => _logout(),
                tooltip: 'Logout',
                icon: const Icon(Icons.logout),
              ),
            ],
          ),
          body: SafeArea(
            child: Column(
              children: [
                if (loadFailed)
                  const Padding(
                    padding: EdgeInsets.fromLTRB(16, 0, 16, 12),
                    child: _Banner(
                      message: '平台数据暂时不可用，已展示本地演示数据。',
                    ),
                  ),
                Expanded(child: body),
              ],
            ),
          ),
          bottomNavigationBar: NavigationBar(
            selectedIndex: _selectedIndex,
            onDestinationSelected: (index) {
              setState(() {
                _selectedIndex = index;
              });
            },
            destinations: const [
              NavigationDestination(icon: Icon(Icons.dashboard_outlined), label: 'Overview'),
              NavigationDestination(icon: Icon(Icons.warning_amber_rounded), label: 'Alarms'),
              NavigationDestination(icon: Icon(Icons.assignment_outlined), label: 'Orders'),
              NavigationDestination(icon: Icon(Icons.route_outlined), label: 'Patrol'),
            ],
          ),
        );
      },
    );
  }
}

class _LoginPage extends StatelessWidget {
  const _LoginPage({
    required this.usernameController,
    required this.passwordController,
    required this.loggingIn,
    required this.errorMessage,
    required this.onLogin,
  });

  final TextEditingController usernameController;
  final TextEditingController passwordController;
  final bool loggingIn;
  final String? errorMessage;
  final VoidCallback onLogin;

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: SafeArea(
        child: Center(
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 540),
            child: Card(
              margin: const EdgeInsets.all(20),
              elevation: 0,
              shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(28)),
              child: Padding(
                padding: const EdgeInsets.all(24),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      'SmartOps Duty Desk',
                      style: Theme.of(context).textTheme.headlineMedium?.copyWith(
                        fontWeight: FontWeight.w800,
                      ),
                    ),
                    const SizedBox(height: 12),
                    const Text(
                      '登录物业运维值班台，查看告警、工单、巡检和节能联动场景。',
                    ),
                    const SizedBox(height: 20),
                    TextField(
                      controller: usernameController,
                      decoration: const InputDecoration(
                        labelText: '用户名',
                        border: OutlineInputBorder(),
                      ),
                    ),
                    const SizedBox(height: 12),
                    TextField(
                      controller: passwordController,
                      obscureText: true,
                      decoration: const InputDecoration(
                        labelText: '密码',
                        border: OutlineInputBorder(),
                      ),
                    ),
                    const SizedBox(height: 12),
                    if (errorMessage != null)
                      Padding(
                        padding: const EdgeInsets.only(bottom: 12),
                        child: Text(
                          errorMessage!,
                          style: const TextStyle(color: Color(0xFF991B1B)),
                        ),
                      ),
                    FilledButton.icon(
                      onPressed: loggingIn ? null : onLogin,
                      icon: loggingIn
                          ? const SizedBox(
                              height: 18,
                              width: 18,
                              child: CircularProgressIndicator(
                                strokeWidth: 2,
                                color: Colors.white,
                              ),
                            )
                          : const Icon(Icons.login),
                      label: Text(loggingIn ? '登录中...' : '登录进入平台'),
                    ),
                    const SizedBox(height: 12),
                    Text(
                      '演示账号：ops.admin / smartops123',
                      style: Theme.of(context).textTheme.bodySmall,
                    ),
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _Banner extends StatelessWidget {
  const _Banner({required this.message});

  final String message;

  @override
  Widget build(BuildContext context) {
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: const Color(0xFFFEE2E2),
        borderRadius: BorderRadius.circular(18),
      ),
      child: Text(
        message,
        style: const TextStyle(
          color: Color(0xFF991B1B),
          fontWeight: FontWeight.w600,
        ),
      ),
    );
  }
}

class _OverviewTab extends StatelessWidget {
  const _OverviewTab({
    required this.feed,
    required this.loading,
    required this.onRefresh,
  });

  final MobileFeed feed;
  final bool loading;
  final Future<void> Function() onRefresh;

  @override
  Widget build(BuildContext context) {
    return RefreshIndicator(
      onRefresh: onRefresh,
      child: ListView(
        padding: const EdgeInsets.fromLTRB(16, 8, 16, 24),
        children: [
          _HeroCard(feed: feed, loading: loading),
          const SizedBox(height: 16),
          Row(
            children: [
              Expanded(
                child: _MetricCard(
                  title: 'Open alarms',
                  value: '${feed.overview.openAlarmCount}',
                  caption: 'Need confirmation or dispatch',
                  tone: const Color(0xFF8A2D1D),
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: _MetricCard(
                  title: 'Night work orders',
                  value: '${feed.workOrders.length}',
                  caption: 'Engineering actions in progress',
                  tone: const Color(0xFF14532D),
                ),
              ),
            ],
          ),
          const SizedBox(height: 12),
          Row(
            children: [
              Expanded(
                child: _MetricCard(
                  title: 'Patrol routes',
                  value: '${feed.patrolTasks.length}',
                  caption: 'Scheduled for this shift',
                  tone: const Color(0xFF1D4ED8),
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: _MetricCard(
                  title: 'Recommendations',
                  value: '${feed.recommendations.length}',
                  caption: 'Energy or control playbooks',
                  tone: const Color(0xFFD97706),
                ),
              ),
            ],
          ),
          const SizedBox(height: 20),
          const _SectionTitle(
            title: 'Recommended Scenes',
            subtitle: 'Rule-driven playbooks for energy and low-risk writeback',
          ),
          const SizedBox(height: 8),
          ...feed.recommendations.map((item) => _RecommendationTile(item: item)),
          const SizedBox(height: 20),
          const _SectionTitle(
            title: 'Recent Alarm Focus',
            subtitle: 'The top operational issues from the current shift',
          ),
          const SizedBox(height: 8),
          ...feed.alarms.take(3).map((alarm) => _AlarmTile(alarm: alarm)),
        ],
      ),
    );
  }
}

class _AlarmTab extends StatelessWidget {
  const _AlarmTab({
    required this.alarms,
    required this.api,
    required this.onChanged,
  });

  final List<AlarmItem> alarms;
  final PlatformApi api;
  final Future<void> Function() onChanged;

  @override
  Widget build(BuildContext context) {
    return ListView(
      padding: const EdgeInsets.fromLTRB(16, 8, 16, 24),
      children: [
        const _SectionTitle(
          title: 'Alarm Center',
          subtitle: 'Prioritized by severity and response urgency',
        ),
        const SizedBox(height: 8),
        ...alarms.map(
          (alarm) => Card(
            margin: const EdgeInsets.only(bottom: 12),
            child: ListTile(
              contentPadding: const EdgeInsets.all(16),
              title: Text(alarm.title),
              subtitle: Padding(
                padding: const EdgeInsets.only(top: 8),
                child: Text('${alarm.severity} · ${alarm.status}\n${alarm.message}'),
              ),
              isThreeLine: true,
              trailing: const Icon(Icons.chevron_right),
              onTap: () async {
                await Navigator.of(context).push(
                  MaterialPageRoute<void>(
                    builder: (_) => AlarmDetailPage(alarm: alarm, api: api),
                  ),
                );
                await onChanged();
              },
            ),
          ),
        ),
      ],
    );
  }
}

class _WorkOrderTab extends StatelessWidget {
  const _WorkOrderTab({
    required this.workOrders,
    required this.api,
    required this.onChanged,
  });

  final List<WorkOrderItem> workOrders;
  final PlatformApi api;
  final Future<void> Function() onChanged;

  @override
  Widget build(BuildContext context) {
    return ListView(
      padding: const EdgeInsets.fromLTRB(16, 8, 16, 24),
      children: [
        const _SectionTitle(
          title: 'Work Orders',
          subtitle: 'Closed-loop execution generated from alarms and scene guidance',
        ),
        const SizedBox(height: 8),
        ...workOrders.map(
          (item) => Card(
            margin: const EdgeInsets.only(bottom: 12),
            child: ListTile(
              contentPadding: const EdgeInsets.all(16),
              title: Text(item.title),
              subtitle: Padding(
                padding: const EdgeInsets.only(top: 8),
                child: Text('${item.assignee} · ${item.status} · ${item.createdAtLabel}'),
              ),
              trailing: const Icon(Icons.chevron_right),
              onTap: () async {
                await Navigator.of(context).push(
                  MaterialPageRoute<void>(
                    builder: (_) => WorkOrderDetailPage(workOrder: item, api: api),
                  ),
                );
                await onChanged();
              },
            ),
          ),
        ),
      ],
    );
  }
}

class _PatrolTab extends StatelessWidget {
  const _PatrolTab({
    required this.tasks,
    required this.api,
    required this.onChanged,
  });

  final List<PatrolTaskItem> tasks;
  final PlatformApi api;
  final Future<void> Function() onChanged;

  @override
  Widget build(BuildContext context) {
    return ListView(
      padding: const EdgeInsets.fromLTRB(16, 8, 16, 24),
      children: [
        const _SectionTitle(
          title: 'Patrol Tasks',
          subtitle: 'Field verification routes with shift-ready visibility',
        ),
        const SizedBox(height: 8),
        ...tasks.map(
          (task) => Card(
            margin: const EdgeInsets.only(bottom: 12),
            child: ListTile(
              contentPadding: const EdgeInsets.all(16),
              title: Text(task.title),
              subtitle: Padding(
                padding: const EdgeInsets.only(top: 8),
                child: Text('${task.routeName} · ${task.assignee} · ${task.status}'),
              ),
              trailing: Text(task.plannedAtLabel),
              onTap: () async {
                await Navigator.of(context).push(
                  MaterialPageRoute<void>(
                    builder: (_) => PatrolTaskDetailPage(task: task, api: api),
                  ),
                );
                await onChanged();
              },
            ),
          ),
        ),
      ],
    );
  }
}

class AlarmDetailPage extends StatefulWidget {
  const AlarmDetailPage({
    super.key,
    required this.alarm,
    required this.api,
  });

  final AlarmItem alarm;
  final PlatformApi api;

  @override
  State<AlarmDetailPage> createState() => _AlarmDetailPageState();
}

class _AlarmDetailPageState extends State<AlarmDetailPage> {
  bool _submitting = false;

  Future<void> _acknowledge() async {
    setState(() {
      _submitting = true;
    });
    try {
      await widget.api.acknowledgeAlarm(widget.alarm.id);
      if (!mounted) {
        return;
      }
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Alarm acknowledged.')),
      );
      Navigator.of(context).pop();
    } on PlatformApiException catch (error) {
      if (!mounted) {
        return;
      }
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(error.message)),
      );
    } finally {
      if (mounted) {
        setState(() {
          _submitting = false;
        });
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Alarm Detail')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          _DetailHeader(title: widget.alarm.title, subtitle: widget.alarm.severity),
          _DetailCard(
            title: 'Current status',
            content: widget.alarm.status,
          ),
          _DetailCard(
            title: 'Message',
            content: widget.alarm.message,
          ),
          _DetailCard(
            title: 'Suggested handling',
            content:
                'Check schedule overrides, validate sensor quality, and dispatch a work order if field action is required.',
          ),
          const SizedBox(height: 12),
          FilledButton.icon(
            onPressed: widget.alarm.actionable && !_submitting ? _acknowledge : null,
            icon: _submitting
                ? const SizedBox(
                    height: 18,
                    width: 18,
                    child: CircularProgressIndicator(strokeWidth: 2, color: Colors.white),
                  )
                : const Icon(Icons.done),
            label: const Text('Acknowledge alarm'),
          ),
        ],
      ),
    );
  }
}

class WorkOrderDetailPage extends StatefulWidget {
  const WorkOrderDetailPage({
    super.key,
    required this.workOrder,
    required this.api,
  });

  final WorkOrderItem workOrder;
  final PlatformApi api;

  @override
  State<WorkOrderDetailPage> createState() => _WorkOrderDetailPageState();
}

class _WorkOrderDetailPageState extends State<WorkOrderDetailPage> {
  bool _submitting = false;

  Future<void> _update(String status, String toast) async {
    setState(() {
      _submitting = true;
    });
    try {
      await widget.api.updateWorkOrderStatus(widget.workOrder.id, status);
      if (!mounted) {
        return;
      }
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(toast)));
      Navigator.of(context).pop();
    } on PlatformApiException catch (error) {
      if (!mounted) {
        return;
      }
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(error.message)),
      );
    } finally {
      if (mounted) {
        setState(() {
          _submitting = false;
        });
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Work Order Detail')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          _DetailHeader(title: widget.workOrder.title, subtitle: widget.workOrder.status),
          _DetailCard(title: 'Assignee', content: widget.workOrder.assignee),
          _DetailCard(title: 'Created', content: widget.workOrder.createdAtLabel),
          const _DetailCard(
            title: 'Execution steps',
            content:
                '1. Confirm on-site condition.\n2. Follow scene playbook.\n3. Record findings and close the loop.',
          ),
          const SizedBox(height: 12),
          FilledButton.icon(
            onPressed: widget.workOrder.canStart && !_submitting
                ? () => _update('IN_PROGRESS', 'Work order started.')
                : null,
            icon: const Icon(Icons.play_arrow),
            label: const Text('Start work order'),
          ),
          const SizedBox(height: 10),
          FilledButton.tonalIcon(
            onPressed: widget.workOrder.canComplete && !_submitting
                ? () => _update('DONE', 'Work order completed.')
                : null,
            icon: const Icon(Icons.task_alt),
            label: const Text('Complete work order'),
          ),
        ],
      ),
    );
  }
}

class PatrolTaskDetailPage extends StatefulWidget {
  const PatrolTaskDetailPage({
    super.key,
    required this.task,
    required this.api,
  });

  final PatrolTaskItem task;
  final PlatformApi api;

  @override
  State<PatrolTaskDetailPage> createState() => _PatrolTaskDetailPageState();
}

class _PatrolTaskDetailPageState extends State<PatrolTaskDetailPage> {
  bool _submitting = false;

  Future<void> _update(String status, String toast) async {
    setState(() {
      _submitting = true;
    });
    try {
      await widget.api.updatePatrolTaskStatus(widget.task.id, status);
      if (!mounted) {
        return;
      }
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(toast)));
      Navigator.of(context).pop();
    } on PlatformApiException catch (error) {
      if (!mounted) {
        return;
      }
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(error.message)),
      );
    } finally {
      if (mounted) {
        setState(() {
          _submitting = false;
        });
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Patrol Task Detail')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          _DetailHeader(title: widget.task.title, subtitle: widget.task.status),
          _DetailCard(title: 'Route', content: widget.task.routeName),
          _DetailCard(title: 'Assignee', content: widget.task.assignee),
          _DetailCard(title: 'Schedule', content: widget.task.plannedAtLabel),
          const _DetailCard(
            title: 'Checklist',
            content:
                'Check equipment status, capture abnormal readings, and confirm schedule execution on site.',
          ),
          const SizedBox(height: 12),
          FilledButton.icon(
            onPressed: widget.task.canStart && !_submitting
                ? () => _update('IN_PROGRESS', 'Patrol task started.')
                : null,
            icon: const Icon(Icons.play_arrow),
            label: const Text('Start patrol'),
          ),
          const SizedBox(height: 10),
          FilledButton.tonalIcon(
            onPressed: widget.task.canComplete && !_submitting
                ? () => _update('COMPLETED', 'Patrol task completed.')
                : null,
            icon: const Icon(Icons.verified),
            label: const Text('Complete patrol'),
          ),
        ],
      ),
    );
  }
}

class _HeroCard extends StatelessWidget {
  const _HeroCard({required this.feed, required this.loading});

  final MobileFeed feed;
  final bool loading;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.all(20),
      decoration: BoxDecoration(
        borderRadius: BorderRadius.circular(28),
        gradient: const LinearGradient(
          colors: [Color(0xFF163826), Color(0xFF214A35), Color(0xFFB45309)],
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
        ),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              const Expanded(
                child: Text(
                  'Night shift status for Shanghai Mall',
                  style: TextStyle(
                    color: Colors.white,
                    fontSize: 26,
                    fontWeight: FontWeight.w700,
                  ),
                ),
              ),
              if (loading)
                const SizedBox(
                  height: 20,
                  width: 20,
                  child: CircularProgressIndicator(strokeWidth: 2, color: Colors.white),
                ),
            ],
          ),
          const SizedBox(height: 12),
          Text(
            'Today ${feed.overview.todayKwh.toStringAsFixed(1)} kWh · baseline ${feed.overview.baselineDeltaPercent.toStringAsFixed(1)}%',
            style: const TextStyle(color: Colors.white70, fontSize: 16),
          ),
          const SizedBox(height: 18),
          Wrap(
            spacing: 10,
            runSpacing: 10,
            children: [
              _HeroChip(label: 'High alarms ${feed.overview.highAlarmCount}'),
              _HeroChip(label: 'Patrol ${feed.patrolTasks.length}'),
              const _HeroChip(label: 'Writeback guardrail active'),
            ],
          ),
        ],
      ),
    );
  }
}

class _HeroChip extends StatelessWidget {
  const _HeroChip({required this.label});

  final String label;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
      decoration: BoxDecoration(
        color: Colors.white.withValues(alpha: 0.14),
        borderRadius: BorderRadius.circular(999),
      ),
      child: Text(label, style: const TextStyle(color: Colors.white)),
    );
  }
}

class _MetricCard extends StatelessWidget {
  const _MetricCard({
    required this.title,
    required this.value,
    required this.caption,
    required this.tone,
  });

  final String title;
  final String value;
  final String caption;
  final Color tone;

  @override
  Widget build(BuildContext context) {
    return Card(
      elevation: 0,
      color: Colors.white,
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(24)),
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(title, style: TextStyle(color: tone, fontWeight: FontWeight.w700)),
            const SizedBox(height: 8),
            Text(value, style: const TextStyle(fontSize: 28, fontWeight: FontWeight.w800)),
            const SizedBox(height: 8),
            Text(caption, style: const TextStyle(color: Color(0xFF5B6470))),
          ],
        ),
      ),
    );
  }
}

class _SectionTitle extends StatelessWidget {
  const _SectionTitle({required this.title, required this.subtitle});

  final String title;
  final String subtitle;

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(title, style: const TextStyle(fontSize: 20, fontWeight: FontWeight.w700)),
        const SizedBox(height: 4),
        Text(subtitle, style: const TextStyle(color: Color(0xFF5B6470))),
      ],
    );
  }
}

class _RecommendationTile extends StatelessWidget {
  const _RecommendationTile({required this.item});

  final RecommendationItem item;

  @override
  Widget build(BuildContext context) {
    return Card(
      margin: const EdgeInsets.only(bottom: 12),
      color: const Color(0xFFFFFBF2),
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(24)),
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(item.title, style: const TextStyle(fontWeight: FontWeight.w700, fontSize: 16)),
            const SizedBox(height: 8),
            Text(item.summary),
            const SizedBox(height: 10),
            Text(
              item.expectedBenefit,
              style: const TextStyle(color: Color(0xFF14532D), fontWeight: FontWeight.w600),
            ),
          ],
        ),
      ),
    );
  }
}

class _AlarmTile extends StatelessWidget {
  const _AlarmTile({required this.alarm});

  final AlarmItem alarm;

  @override
  Widget build(BuildContext context) {
    final tone = switch (alarm.severity) {
      'CRITICAL' => const Color(0xFF991B1B),
      'HIGH' => const Color(0xFFB45309),
      'MEDIUM' => const Color(0xFF1D4ED8),
      _ => const Color(0xFF475569),
    };

    return Card(
      margin: const EdgeInsets.only(bottom: 12),
      child: ListTile(
        contentPadding: const EdgeInsets.all(16),
        title: Text(alarm.title),
        subtitle: Padding(
          padding: const EdgeInsets.only(top: 8),
          child: Text(alarm.message),
        ),
        trailing: Container(
          padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
          decoration: BoxDecoration(
            color: tone.withValues(alpha: 0.12),
            borderRadius: BorderRadius.circular(999),
          ),
          child: Text(
            alarm.severity,
            style: TextStyle(color: tone, fontWeight: FontWeight.w700),
          ),
        ),
      ),
    );
  }
}

class _DetailHeader extends StatelessWidget {
  const _DetailHeader({required this.title, required this.subtitle});

  final String title;
  final String subtitle;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(title, style: const TextStyle(fontSize: 24, fontWeight: FontWeight.w800)),
          const SizedBox(height: 6),
          Text(subtitle, style: const TextStyle(color: Color(0xFF5B6470))),
        ],
      ),
    );
  }
}

class _DetailCard extends StatelessWidget {
  const _DetailCard({required this.title, required this.content});

  final String title;
  final String content;

  @override
  Widget build(BuildContext context) {
    return Card(
      margin: const EdgeInsets.only(bottom: 12),
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(title, style: const TextStyle(fontWeight: FontWeight.w700)),
            const SizedBox(height: 8),
            Text(content),
          ],
        ),
      ),
    );
  }
}
