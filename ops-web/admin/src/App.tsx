import { type FormEvent, useCallback, useEffect, useMemo, useRef, useState } from "react";

type Profile = {
  user: string;
  displayName: string;
  roles: string[];
  projects: string[];
};

type Overview = {
  profile: Profile;
  alarmOverview: { open: number; high: number; critical: number };
  energy: { todayKwh: number; monthKwh: number; baselineDeltaPercent: number };
  hourlyTrend: Array<{ hour: number; value: number }>;
  workOrderCount: number;
  patrolCount: number;
};

type Alarm = {
  id: string;
  title: string;
  severity: string;
  status: string;
  message: string;
};

type Recommendation = {
  id: string;
  title: string;
  summary: string;
  expectedBenefit: string;
};

type WorkOrder = {
  id: string;
  title: string;
  assignee: string;
  status: string;
};

type PatrolTask = {
  id: string;
  title: string;
  routeName: string;
  assignee: string;
  status: string;
};

type GatewayCollectorPoint = {
  pointCode: string;
  address: string;
  unit: string;
  scale: number;
  dataType: string;
  attribute: string;
};

type GatewayCollector = {
  collectorId: string;
  protocol: string;
  projectId: string;
  deviceId: string;
  endpoint: string;
  unitId: number | null;
  username: string;
  password: string;
  enabled: boolean;
  pollIntervalMillis: number;
  notes: string;
  updatedAt: number;
  points: GatewayCollectorPoint[];
};

type GatewayRuntimeStatus = {
  gatewayId: string;
  mode: string;
  configuredCollectors: number;
  activeCollectors: number;
  lastPublishedAt: number;
  configSync: {
    source: string;
    state: string;
    lastSyncedAt: number;
    lastError: string;
  };
  collectors: Array<{
    collectorId: string;
    protocol: string;
    enabled: boolean;
    state: string;
    lastCollectedAt: number;
    lastPublishedAt: number;
    pointCount: number;
    lastError: string;
  }>;
};

type LoginResponse = {
  token: string;
  expiresAt: number;
  profile: Profile;
};

type SaveGatewayResponse = {
  accepted: boolean;
  issues?: string[];
  collector?: GatewayCollector;
};

type AdminView = "dashboard" | "gateway";

const apiBase = import.meta.env.VITE_API_BASE ?? "http://localhost:8080/api";
const tokenStorageKey = "smartops.admin.token";
const neuronExDataTypes = ["BOOL", "INT16", "UINT16", "INT32", "UINT32", "FLOAT", "DOUBLE"] as const;
const neuronExAttributes = ["READ", "READ_WRITE"] as const;

async function requestJson<T>(path: string, token: string, init?: RequestInit): Promise<T> {
  const response = await fetch(`${apiBase}${path}`, {
    ...init,
    headers: {
      Authorization: `Bearer ${token}`,
      "Content-Type": "application/json",
      ...(init?.headers ?? {}),
    },
  });

  if (response.status === 401 || response.status === 403) {
    throw new Error("unauthorized");
  }

  if (!response.ok) {
    throw new Error(`request-failed:${response.status}`);
  }

  return (await response.json()) as T;
}

function cloneCollector(collector: GatewayCollector): GatewayCollector {
  return {
    ...collector,
    points: collector.points.map((point) => ({ ...point })),
  };
}

function createEmptyCollector(projectId: string): GatewayCollector {
  return {
    collectorId: "",
    protocol: "MODBUS_TCP",
    projectId,
    deviceId: "",
    endpoint: "",
    unitId: 1,
    username: "",
    password: "",
    enabled: false,
    pollIntervalMillis: 30000,
    notes: "",
    updatedAt: Date.now(),
    points: [
      {
        pointCode: "",
        address: "",
        unit: "",
        scale: 1,
        dataType: "FLOAT",
        attribute: "READ",
      },
    ],
  };
}

function formatTimestamp(value: number): string {
  if (!value) {
    return "Not available";
  }

  return new Date(value).toLocaleString();
}

function runtimeBadgeClass(state: string): string {
  if (state === "SYNCED") {
    return "badge badge-soft";
  }
  if (state === "FALLBACK") {
    return "badge badge-neutral";
  }
  return "badge badge-critical";
}

function collectorRuntimeBadgeClass(state: string): string {
  const normalized = state.toUpperCase();
  if (normalized === "RUNNING" || normalized === "SYNCED") {
    return "badge badge-soft";
  }
  if (normalized === "ERROR" || normalized === "FAILED") {
    return "badge badge-critical";
  }
  return "badge badge-neutral";
}

export function App() {
  const [token, setToken] = useState(() => window.localStorage.getItem(tokenStorageKey) ?? "");
  const [profile, setProfile] = useState<Profile | null>(null);
  const [view, setView] = useState<AdminView>("dashboard");
  const [overview, setOverview] = useState<Overview | null>(null);
  const [alarms, setAlarms] = useState<Alarm[]>([]);
  const [recommendations, setRecommendations] = useState<Recommendation[]>([]);
  const [workOrders, setWorkOrders] = useState<WorkOrder[]>([]);
  const [patrolTasks, setPatrolTasks] = useState<PatrolTask[]>([]);
  const [gatewayCollectors, setGatewayCollectors] = useState<GatewayCollector[]>([]);
  const [gatewayStatus, setGatewayStatus] = useState<GatewayRuntimeStatus | null>(null);
  const [selectedCollectorId, setSelectedCollectorId] = useState<string>("");
  const [draftCollector, setDraftCollector] = useState<GatewayCollector | null>(null);
  const [loading, setLoading] = useState(false);
  const [loadError, setLoadError] = useState("");
  const [gatewayError, setGatewayError] = useState("");
  const [saveMessage, setSaveMessage] = useState("");
  const [authenticating, setAuthenticating] = useState(false);
  const [savingGateway, setSavingGateway] = useState(false);
  const [syncingGatewayRuntime, setSyncingGatewayRuntime] = useState(false);
  const [loginError, setLoginError] = useState("");
  const [credentials, setCredentials] = useState({
    username: "ops.admin",
    password: "smartops123",
  });

  const loggedIn = Boolean(token);
  const projectLabel = useMemo(
    () => profile?.projects[0]?.replace("project-", "").split("-").join(" ") ?? "shanghai mall",
    [profile],
  );

  useEffect(() => {
    if (!token) {
      setOverview(null);
      setProfile(null);
      setAlarms([]);
      setRecommendations([]);
      setWorkOrders([]);
      setPatrolTasks([]);
      setGatewayCollectors([]);
      setGatewayStatus(null);
      setDraftCollector(null);
      return;
    }

    setLoading(true);
    setLoadError("");
    setGatewayError("");

    Promise.all([
      requestJson<Overview>("/overview", token),
      requestJson<Alarm[]>("/alarms", token),
      requestJson<Recommendation[]>("/recommendations", token),
      requestJson<WorkOrder[]>("/work-orders", token),
      requestJson<PatrolTask[]>("/patrol-tasks", token),
      requestJson<GatewayCollector[]>("/gateway/collectors", token),
      requestJson<GatewayRuntimeStatus>("/gateway/status", token),
    ])
      .then(
        ([
          overviewData,
          alarmsData,
          recommendationsData,
          workOrdersData,
          patrolData,
          collectorsData,
          gatewayStatusData,
        ]) => {
          setOverview(overviewData);
          setProfile(overviewData.profile);
          setAlarms(alarmsData);
          setRecommendations(recommendationsData);
          setWorkOrders(workOrdersData);
          setPatrolTasks(patrolData);
          setGatewayCollectors(collectorsData);
          setGatewayStatus(gatewayStatusData);

          if (collectorsData.length > 0) {
            const nextCollectorId =
              selectedCollectorId && collectorsData.some((item) => item.collectorId === selectedCollectorId)
                ? selectedCollectorId
                : collectorsData[0].collectorId;
            setSelectedCollectorId(nextCollectorId);
            setDraftCollector(cloneCollector(collectorsData.find((item) => item.collectorId === nextCollectorId)!));
          } else {
            setSelectedCollectorId("");
            setDraftCollector(createEmptyCollector(overviewData.profile.projects[0] ?? "project-shanghai-mall"));
          }
        },
      )
      .catch((error: Error) => {
        if (error.message === "unauthorized") {
          handleLogout("Session expired. Please sign in again.");
          return;
        }
        setLoadError("Platform data is temporarily unavailable. Please verify the backend services.");
      })
      .finally(() => setLoading(false));
  }, [token]);

  // Auto-refresh data every 30 seconds while logged in
  useEffect(() => {
    if (!token) return;
    const id = setInterval(() => {
      Promise.all([
        requestJson<Overview>("/overview", token),
        requestJson<Alarm[]>("/alarms", token),
        requestJson<Recommendation[]>("/recommendations", token),
        requestJson<WorkOrder[]>("/work-orders", token),
        requestJson<PatrolTask[]>("/patrol-tasks", token),
      ])
        .then(([ov, al, rc, wo, pt]) => {
          setOverview(ov);
          setAlarms(al);
          setRecommendations(rc);
          setWorkOrders(wo);
          setPatrolTasks(pt);
        })
        .catch(() => {}); // silent on refresh failure
    }, 30_000);
    return () => clearInterval(id);
  }, [token]);

  async function handleLogin(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setAuthenticating(true);
    setLoginError("");

    try {
      const response = await fetch(`${apiBase}/auth/login`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
        },
        body: JSON.stringify(credentials),
      });

      if (!response.ok) {
        throw new Error("bad-credentials");
      }

      const payload = (await response.json()) as LoginResponse;
      window.localStorage.setItem(tokenStorageKey, payload.token);
      setProfile(payload.profile);
      setToken(payload.token);
    } catch {
      setLoginError("Invalid credentials. Demo account: ops.admin / smartops123");
    } finally {
      setAuthenticating(false);
    }
  }

  function handleLogout(message?: string) {
    window.localStorage.removeItem(tokenStorageKey);
    setToken("");
    setProfile(null);
    setOverview(null);
    setAlarms([]);
    setRecommendations([]);
    setWorkOrders([]);
    setPatrolTasks([]);
    setGatewayCollectors([]);
    setGatewayStatus(null);
    setDraftCollector(null);
    setLoadError("");
    setGatewayError("");
    setSaveMessage("");
    if (message) {
      setLoginError(message);
    }
  }

  function selectCollector(collector: GatewayCollector) {
    setSelectedCollectorId(collector.collectorId);
    setDraftCollector(cloneCollector(collector));
    setGatewayError("");
    setSaveMessage("");
  }

  function startNewCollector() {
    const projectId = profile?.projects[0] ?? "project-shanghai-mall";
    setSelectedCollectorId("");
    setDraftCollector(createEmptyCollector(projectId));
    setGatewayError("");
    setSaveMessage("");
  }

  function updateDraft(patch: Partial<GatewayCollector>) {
    setDraftCollector((current) => (current ? { ...current, ...patch } : current));
  }

  function updateDraftPoint(index: number, patch: Partial<GatewayCollectorPoint>) {
    setDraftCollector((current) => {
      if (!current) {
        return current;
      }

      const points = current.points.map((point, pointIndex) =>
        pointIndex === index ? { ...point, ...patch } : point,
      );

      return {
        ...current,
        points,
      };
    });
  }

  function addPointRow() {
    setDraftCollector((current) =>
      current
        ? {
            ...current,
            points: [
              ...current.points,
              { pointCode: "", address: "", unit: "", scale: 1, dataType: "FLOAT", attribute: "READ" },
            ],
          }
        : current,
    );
  }

  function removePointRow(index: number) {
    setDraftCollector((current) => {
      if (!current || current.points.length <= 1) {
        return current;
      }

      return {
        ...current,
        points: current.points.filter((_, pointIndex) => pointIndex !== index),
      };
    });
  }

  async function saveGatewayCollector() {
    if (!draftCollector || !token) {
      return;
    }

    setSavingGateway(true);
    setGatewayError("");
    setSaveMessage("");

    try {
      const payload: GatewayCollector = {
        ...draftCollector,
        protocol: draftCollector.protocol.trim().toUpperCase(),
        collectorId: draftCollector.collectorId.trim(),
        projectId: draftCollector.projectId.trim(),
        deviceId: draftCollector.deviceId.trim(),
        endpoint: draftCollector.endpoint.trim(),
        username: draftCollector.username.trim(),
        points: draftCollector.points.map((point) => ({
          ...point,
          pointCode: point.pointCode.trim(),
          address: point.address.trim(),
          unit: point.unit.trim(),
          dataType: point.dataType.trim().toUpperCase(),
          attribute: point.attribute.trim().toUpperCase(),
        })),
      };

      const response = await requestJson<SaveGatewayResponse>("/gateway/collectors", token, {
        method: "POST",
        body: JSON.stringify(payload),
      });

      if (!response.accepted || !response.collector) {
        setGatewayError((response.issues ?? ["Collector validation failed."]).join(" "));
        return;
      }

      setGatewayCollectors((current) => {
        const withoutCurrent = current.filter((item) => item.collectorId !== response.collector!.collectorId);
        return [...withoutCurrent, response.collector!].sort((left, right) =>
          left.collectorId.localeCompare(right.collectorId),
        );
      });
      setSelectedCollectorId(response.collector.collectorId);
      setDraftCollector(cloneCollector(response.collector));
      setSaveMessage("Collector configuration saved.");
    } catch (error) {
      const message = error instanceof Error ? error.message : "save-failed";
      if (message === "unauthorized") {
        handleLogout("Session expired. Please sign in again.");
        return;
      }
      setGatewayError("Saving failed. Please verify the input and try again.");
    } finally {
      setSavingGateway(false);
    }
  }

  async function toggleCollectorEnabled(collectorId: string, enabled: boolean) {
    if (!token) {
      return;
    }

    try {
      const updated = await requestJson<GatewayCollector>(
        `/gateway/collectors/${collectorId}/enabled/${enabled}`,
        token,
        { method: "POST", body: JSON.stringify({}) },
      );

      setGatewayCollectors((current) =>
        current.map((item) => (item.collectorId === collectorId ? updated : item)),
      );

      if (selectedCollectorId === collectorId) {
        setDraftCollector(cloneCollector(updated));
      }
    } catch (error) {
      const message = error instanceof Error ? error.message : "";
      if (message === "unauthorized") {
        handleLogout("Session expired. Please sign in again.");
        return;
      }
      setGatewayError("Enable/disable action failed. Please try again.");
    }
  }

  async function syncGatewayRuntime() {
    if (!token) {
      return;
    }

    setSyncingGatewayRuntime(true);
    setGatewayError("");
    setSaveMessage("");

    try {
      const status = await requestJson<GatewayRuntimeStatus>("/gateway/status/sync", token, {
        method: "POST",
        body: JSON.stringify({}),
      });
      setGatewayStatus(status);
      setSaveMessage("NeuronEX sync completed.");
    } catch (error) {
      const message = error instanceof Error ? error.message : "";
      if (message === "unauthorized") {
        handleLogout("Session expired. Please sign in again.");
        return;
      }
      setGatewayError("NeuronEX sync failed. Please verify the NeuronEX runtime and try again.");
    } finally {
      setSyncingGatewayRuntime(false);
    }
  }

  if (!loggedIn) {
    return (
      <main className="login-shell">
        <section className="login-panel">
          <div className="login-copy">
            <p className="eyebrow">SmartOps Admin</p>
            <h1>Property operations command desk.</h1>
            <p className="lede">
              A private deployment workspace for alarms, energy, work orders, patrols,
              and low-risk building control.
            </p>
            <div className="hero-tags">
              <span>Private deployment</span>
              <span>Alarm loop</span>
              <span>Low-risk writeback</span>
            </div>
          </div>

          <form className="auth-card" onSubmit={handleLogin}>
            <div>
              <p className="eyebrow">Sign In</p>
              <h2>Operations console login</h2>
            </div>
            <label className="field">
              <span>Username</span>
              <input
                value={credentials.username}
                onChange={(event) =>
                  setCredentials((current) => ({
                    ...current,
                    username: event.target.value,
                  }))
                }
                placeholder="ops.admin"
              />
            </label>
            <label className="field">
              <span>Password</span>
              <input
                type="password"
                value={credentials.password}
                onChange={(event) =>
                  setCredentials((current) => ({
                    ...current,
                    password: event.target.value,
                  }))
                }
                placeholder="smartops123"
              />
            </label>
            {loginError ? <p className="form-error">{loginError}</p> : null}
            <button className="primary-button" type="submit" disabled={authenticating}>
              {authenticating ? "Signing in..." : "Sign in"}
            </button>
            <p className="helper-text">Demo account: ops.admin / smartops123</p>
          </form>
        </section>
      </main>
    );
  }

  return (
    <main className="app-shell">
      <header className="topbar">
        <div>
          <p className="eyebrow">SmartOps Admin</p>
          <strong>{profile?.displayName ?? "Operations Admin"}</strong>
          <p className="topbar-meta">
            {projectLabel} · {(profile?.roles ?? []).join(" / ")}
          </p>
        </div>
        <div className="topbar-actions">
          <button className="ghost-button" onClick={() => window.location.reload()} disabled={loading}>
            {loading ? "Refreshing..." : "Refresh"}
          </button>
          <button className="ghost-button" onClick={() => handleLogout()}>
            Sign out
          </button>
        </div>
      </header>

      <section className="view-switcher">
        <button
          className={view === "dashboard" ? "switch-pill active" : "switch-pill"}
          onClick={() => setView("dashboard")}
        >
          Operations dashboard
        </button>
        <button
          className={view === "gateway" ? "switch-pill active" : "switch-pill"}
          onClick={() => setView("gateway")}
        >
          Edge config
        </button>
      </section>

      {loadError ? <div className="banner banner-danger">{loadError}</div> : null}

      {view === "dashboard" ? (
        <>
          <section className="hero">
            <div>
              <p className="eyebrow">SmartOps Admin</p>
              <h1>Commercial property operations, energy, and control in one desk.</h1>
              <p className="lede">
                Built for mall engineering teams with alarm triage, energy intelligence,
                patrol execution, and low-risk writeback governance.
              </p>
              <div className="hero-tags">
                <span>BMS + Energy</span>
                <span>Alarm-to-order loop</span>
                <span>Private deployment</span>
              </div>
            </div>
            <div className="hero-panel">
              <span>Today energy</span>
              <strong>{overview?.energy.todayKwh ?? "--"} kWh</strong>
              <small>Baseline delta {overview?.energy.baselineDeltaPercent ?? "--"}%</small>
              <dl className="hero-stats">
                <div>
                  <dt>Open alarms</dt>
                  <dd>{overview?.alarmOverview.open ?? 0}</dd>
                </div>
                <div>
                  <dt>Work orders</dt>
                  <dd>{overview?.workOrderCount ?? 0}</dd>
                </div>
                <div>
                  <dt>Patrols</dt>
                  <dd>{overview?.patrolCount ?? 0}</dd>
                </div>
              </dl>
            </div>
          </section>

          <section className="grid">
            <article className="card">
              <h2>Alarm Center</h2>
              <div className="metric">{overview?.alarmOverview.open ?? 0}</div>
              <p>Open alarms currently waiting for confirmation or dispatch.</p>
            </article>
            <article className="card">
              <h2>High Severity</h2>
              <div className="metric">{overview?.alarmOverview.high ?? 0}</div>
              <p>High-risk issues that may impact energy or comfort.</p>
            </article>
            <article className="card">
              <h2>Gateway Collectors</h2>
              <div className="metric">{gatewayCollectors.length}</div>
              <p>Platform-managed collector templates ready for NeuronEX edge rollout.</p>
            </article>
          </section>

          <section className="detail-layout">
            <article className="trend-card">
              <div className="section-head">
                <div>
                  <p className="eyebrow">Energy Trend</p>
                  <h2>Hourly Energy Profile</h2>
                </div>
                <span className="section-pill">Rule-based anomaly baseline</span>
              </div>
              <div className="bars">
                {overview?.hourlyTrend.length ? (
                  overview.hourlyTrend.map((row) => (
                    <div key={row.hour} className="bar-group">
                      <div className="bar" style={{ height: `${Math.max(row.value / 2, 12)}px` }} />
                      <strong>{row.value}</strong>
                      <span>{row.hour}:00</span>
                    </div>
                  ))
                ) : (
                  <p>No data yet. Trigger the gateway simulator or polling job to populate readings.</p>
                )}
              </div>
            </article>

            <article className="card stack-card">
              <div className="section-head">
                <div>
                  <p className="eyebrow">Recommendations</p>
                  <h2>Scene Playbooks</h2>
                </div>
              </div>
              <div className="list-stack">
                {recommendations.map((item) => (
                  <div key={item.id} className="list-item emphasis">
                    <div>
                      <strong>{item.title}</strong>
                      <p>{item.summary}</p>
                    </div>
                    <small>{item.expectedBenefit}</small>
                  </div>
                ))}
              </div>
            </article>
          </section>

          <section className="three-column">
            <article className="card stack-card">
              <div className="section-head">
                <div>
                  <p className="eyebrow">Alarms</p>
                  <h2>Latest Issues</h2>
                </div>
              </div>
              <div className="list-stack">
                {alarms.slice(0, 4).map((alarm) => (
                  <div key={alarm.id} className="list-item">
                    <div>
                      <strong>{alarm.title}</strong>
                      <p>{alarm.message}</p>
                    </div>
                    <span className={`badge badge-${alarm.severity.toLowerCase()}`}>{alarm.severity}</span>
                  </div>
                ))}
              </div>
            </article>

            <article className="card stack-card">
              <div className="section-head">
                <div>
                  <p className="eyebrow">Work Orders</p>
                  <h2>Execution Loop</h2>
                </div>
              </div>
              <div className="list-stack">
                {workOrders.map((item) => (
                  <div key={item.id} className="list-item">
                    <div>
                      <strong>{item.title}</strong>
                      <p>{item.assignee}</p>
                    </div>
                    <span className="badge badge-neutral">{item.status}</span>
                  </div>
                ))}
              </div>
            </article>

            <article className="card stack-card">
              <div className="section-head">
                <div>
                  <p className="eyebrow">Patrols</p>
                  <h2>Field Verification</h2>
                </div>
              </div>
              <div className="list-stack">
                {patrolTasks.map((task) => (
                  <div key={task.id} className="list-item">
                    <div>
                      <strong>{task.title}</strong>
                      <p>{task.routeName}</p>
                    </div>
                    <span className="badge badge-soft">{task.status}</span>
                  </div>
                ))}
              </div>
            </article>
          </section>
        </>
      ) : (
        <section className="gateway-layout">
          <article className="card gateway-list-card">
            <div className="section-head">
              <div>
                <p className="eyebrow">Gateway Config</p>
                <h2>NeuronEX-backed collectors</h2>
              </div>
              <div className="header-actions">
                <button className="ghost-button" onClick={syncGatewayRuntime} disabled={syncingGatewayRuntime}>
                  {syncingGatewayRuntime ? "Syncing..." : "Sync NeuronEX"}
                </button>
                <button className="ghost-button" onClick={startNewCollector}>
                  Create Collector
                </button>
              </div>
            </div>

            {gatewayStatus ? (
              <div className="gateway-runtime-card">
                <div className="runtime-head">
                  <div>
                    <strong>{gatewayStatus.gatewayId}</strong>
                    <p>
                      Mode {gatewayStatus.mode} · {gatewayStatus.activeCollectors}/{gatewayStatus.configuredCollectors} active
                    </p>
                  </div>
                  <span className={runtimeBadgeClass(gatewayStatus.configSync.state)}>
                    {gatewayStatus.configSync.state}
                  </span>
                </div>
                <div className="runtime-meta">
                  <span>Runtime source {gatewayStatus.configSync.source}</span>
                  <span>Last sync {formatTimestamp(gatewayStatus.configSync.lastSyncedAt)}</span>
                  <span>Last publish {formatTimestamp(gatewayStatus.lastPublishedAt)}</span>
                </div>
                {gatewayStatus.configSync.lastError ? (
                  <p className="runtime-error">{gatewayStatus.configSync.lastError}</p>
                ) : null}
              </div>
            ) : null}

            {gatewayStatus?.collectors.length ? (
              <div className="runtime-collector-stack">
                <div className="section-head">
                  <div>
                    <p className="eyebrow">Runtime State</p>
                    <h2>Collector execution state</h2>
                  </div>
                </div>
                <div className="list-stack">
                  {gatewayStatus.collectors.map((collector) => (
                    <div key={`runtime-${collector.collectorId}`} className="list-item">
                      <div>
                        <strong>{collector.collectorId}</strong>
                        <p>
                          {collector.protocol} | {collector.pointCount} points
                        </p>
                        <p>
                          Last collect {formatTimestamp(collector.lastCollectedAt)} | Last publish{" "}
                          {formatTimestamp(collector.lastPublishedAt)}
                        </p>
                        {collector.lastError ? <p className="runtime-error">{collector.lastError}</p> : null}
                      </div>
                      <span className={collectorRuntimeBadgeClass(collector.state)}>{collector.state}</span>
                    </div>
                  ))}
                </div>
              </div>
            ) : null}

            <div className="list-stack">
              {gatewayCollectors.map((collector) => (
                <button
                  key={collector.collectorId}
                  className={selectedCollectorId === collector.collectorId ? "collector-card selected" : "collector-card"}
                  onClick={() => selectCollector(collector)}
                >
                  <div>
                    <strong>{collector.collectorId}</strong>
                    <p>
                      {collector.protocol} · {collector.deviceId}
                    </p>
                  </div>
                  <span className={collector.enabled ? "badge badge-soft" : "badge badge-neutral"}>
                    {collector.enabled ? "Enabled" : "Disabled"}
                  </span>
                </button>
              ))}
            </div>
          </article>

          <article className="card gateway-editor-card">
            <div className="section-head">
              <div>
                <p className="eyebrow">Collector Editor</p>
                <h2>{draftCollector?.collectorId || "New Collector"}</h2>
              </div>
              {draftCollector?.collectorId ? (
                <button
                  className="ghost-button"
                  onClick={() => toggleCollectorEnabled(draftCollector.collectorId, !draftCollector.enabled)}
                >
                  {draftCollector.enabled ? "Disable collector" : "Enable collector"}
                </button>
              ) : null}
            </div>

            {gatewayError ? <div className="banner banner-danger">{gatewayError}</div> : null}
            {saveMessage ? <div className="banner banner-success">{saveMessage}</div> : null}

            {draftCollector ? (
              <div className="gateway-form">
                <div className="form-grid">
                  <label className="field">
                    <span>Collector ID</span>
                    <input
                      value={draftCollector.collectorId}
                      onChange={(event) => updateDraft({ collectorId: event.target.value })}
                      placeholder="lighting-modbus-demo"
                    />
                  </label>
                  <label className="field">
                    <span>Protocol</span>
                    <select
                      value={draftCollector.protocol}
                      onChange={(event) => updateDraft({ protocol: event.target.value })}
                    >
                      <option value="MODBUS_TCP">MODBUS_TCP</option>
                      <option value="OPC_UA">OPC_UA</option>
                      <option value="BACNET">BACNET</option>
                      <option value="MQTT_BRIDGE" disabled>MQTT_BRIDGE (coming soon)</option>
                    </select>
                  </label>
                  <label className="field">
                    <span>Project ID</span>
                    <input
                      value={draftCollector.projectId}
                      onChange={(event) => updateDraft({ projectId: event.target.value })}
                      placeholder="project-shanghai-mall"
                    />
                  </label>
                  <label className="field">
                    <span>Device ID</span>
                    <input
                      value={draftCollector.deviceId}
                      onChange={(event) => updateDraft({ deviceId: event.target.value })}
                      placeholder="light-panel-01"
                    />
                  </label>
                  <label className="field field-span-2">
                    <span>Endpoint</span>
                    <input
                      value={draftCollector.endpoint}
                      onChange={(event) => updateDraft({ endpoint: event.target.value })}
                      placeholder="modbus-tcp://127.0.0.1:502"
                    />
                  </label>
                  <label className="field">
                    <span>Unit ID</span>
                    <input
                      type="number"
                      value={draftCollector.unitId ?? ""}
                      onChange={(event) =>
                        updateDraft({
                          unitId: event.target.value ? Number(event.target.value) : null,
                        })
                      }
                      placeholder="1"
                    />
                  </label>
                  <label className="field">
                    <span>Poll interval (ms)</span>
                    <input
                      type="number"
                      value={draftCollector.pollIntervalMillis}
                      onChange={(event) => updateDraft({ pollIntervalMillis: Number(event.target.value) })}
                      placeholder="30000"
                    />
                  </label>
                  <label className="field">
                    <span>Username</span>
                    <input
                      value={draftCollector.username}
                      onChange={(event) => updateDraft({ username: event.target.value })}
                      placeholder="opc-user"
                    />
                  </label>
                  <label className="field">
                    <span>Password</span>
                    <input
                      type="password"
                      value={draftCollector.password}
                      onChange={(event) => updateDraft({ password: event.target.value })}
                      placeholder="optional"
                    />
                  </label>
                  <label className="field field-span-2">
                    <span>Notes</span>
                    <textarea
                      value={draftCollector.notes}
                      onChange={(event) => updateDraft({ notes: event.target.value })}
                      placeholder="Record scope, risk notes, and field remarks for delivery teams."
                    />
                  </label>
                </div>

                <div className="point-editor">
                  <div className="section-head">
                    <div>
                      <p className="eyebrow">Point Bindings</p>
                      <h2>Collector points</h2>
                    </div>
                    <button className="ghost-button" onClick={addPointRow}>
                      Add point
                    </button>
                  </div>
                  <div className="point-table">
                    <div className="point-row point-row-head">
                      <span>Point Code</span>
                      <span>Address</span>
                      <span>Unit</span>
                      <span>Scale</span>
                      <span>Data Type</span>
                      <span>Attribute</span>
                      <span>Action</span>
                    </div>
                    {draftCollector.points.map((point, index) => (
                      <div key={`${point.pointCode}-${index}`} className="point-row">
                        <input
                          value={point.pointCode}
                          onChange={(event) => updateDraftPoint(index, { pointCode: event.target.value })}
                          placeholder="ahu_supply_temp"
                        />
                        <input
                          value={point.address}
                          onChange={(event) => updateDraftPoint(index, { address: event.target.value })}
                          placeholder="1!400001 or ns=2;s=Demo.Dynamic.Scalar.Double"
                        />
                        <input
                          value={point.unit}
                          onChange={(event) => updateDraftPoint(index, { unit: event.target.value })}
                          placeholder="C"
                        />
                        <input
                          type="number"
                          step="0.1"
                          value={point.scale}
                          onChange={(event) => updateDraftPoint(index, { scale: Number(event.target.value) })}
                          placeholder="1"
                        />
                        <select
                          value={point.dataType}
                          onChange={(event) => updateDraftPoint(index, { dataType: event.target.value })}
                        >
                          {neuronExDataTypes.map((item) => (
                            <option key={item} value={item}>
                              {item}
                            </option>
                          ))}
                        </select>
                        <select
                          value={point.attribute}
                          onChange={(event) => updateDraftPoint(index, { attribute: event.target.value })}
                        >
                          {neuronExAttributes.map((item) => (
                            <option key={item} value={item}>
                              {item}
                            </option>
                          ))}
                        </select>
                        <button className="ghost-button small-button" onClick={() => removePointRow(index)}>
                          Remove
                        </button>
                      </div>
                    ))}
                  </div>
                </div>

                <div className="editor-actions">
                  <label className="toggle-row">
                    <input
                      type="checkbox"
                      checked={draftCollector.enabled}
                      onChange={(event) => updateDraft({ enabled: event.target.checked })}
                    />
                    <span>Enable this collector after save</span>
                  </label>
                  <button className="primary-button" onClick={saveGatewayCollector} disabled={savingGateway}>
                    {savingGateway ? "Saving..." : "Save collector"}
                  </button>
                </div>
              </div>
            ) : (
              <p>Loading collector configuration...</p>
            )}
          </article>
        </section>
      )}
    </main>
  );
}
