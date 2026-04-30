import { useEffect, useState, useCallback } from "react";

const apiBase = import.meta.env.VITE_API_BASE ?? "http://localhost:8080/api";
const token = import.meta.env.VITE_SCREEN_TOKEN ?? "";

interface Overview {
  alarmOverview: { critical: number; high: number; open: number; updatedAt: string };
  energy: { todayKwh: number; monthKwh: number; baselineDeltaPercent: number; anomalyCount: number };
  hourlyTrend: Array<{ hour: number; value: number }>;
  workOrderCount: number;
  patrolCount: number;
}

interface AlarmEvent {
  id: string;
  title: string;
  severity: string;
  status: string;
  message: string;
  openedAt: number;
}

interface WorkOrder {
  id: string;
  title: string;
  assignee: string;
  status: string;
  createdAt: number;
}

interface PatrolTask {
  id: string;
  title: string;
  routeName: string;
  assignee: string;
  status: string;
  plannedAt: number;
}

interface Recommendation {
  id: string;
  title: string;
  summary: string;
  expectedBenefit: string;
  sceneCode: string;
}

async function api<T>(path: string): Promise<T> {
  const res = await fetch(`${apiBase}${path}`, {
    headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
  });
  if (!res.ok) throw new Error(`${res.status} ${res.statusText}`);
  return res.json();
}

function formatTime(ts: number): string {
  const d = new Date(ts);
  return `${d.getMonth() + 1}/${d.getDate()} ${d.getHours().toString().padStart(2, "0")}:${d.getMinutes().toString().padStart(2, "0")}`;
}

const severityColor: Record<string, string> = {
  CRITICAL: "#ef4444",
  HIGH: "#f97316",
  MEDIUM: "#eab308",
  LOW: "#3b82f6",
};

export function ScreenApp() {
  const [overview, setOverview] = useState<Overview | null>(null);
  const [alarms, setAlarms] = useState<AlarmEvent[]>([]);
  const [workOrders, setWorkOrders] = useState<WorkOrder[]>([]);
  const [patrols, setPatrols] = useState<PatrolTask[]>([]);
  const [recommendations, setRecommendations] = useState<Recommendation[]>([]);
  const [error, setError] = useState("");

  const refresh = useCallback(async () => {
    try {
      const [ov, al, wo, pt, rc] = await Promise.all([
        api<Overview>("/overview"),
        api<AlarmEvent[]>("/alarms"),
        api<WorkOrder[]>("/work-orders"),
        api<PatrolTask[]>("/patrol-tasks"),
        api<Recommendation[]>("/recommendations"),
      ]);
      setOverview(ov);
      setAlarms(al);
      setWorkOrders(wo);
      setPatrols(pt);
      setRecommendations(rc);
      setError("");
    } catch (e: unknown) {
      setError(e instanceof Error ? e.message : "Failed to load data");
    }
  }, []);

  useEffect(() => {
    refresh();
    const id = setInterval(refresh, 30_000);
    return () => clearInterval(id);
  }, [refresh]);

  const openAlarms = overview?.alarmOverview.open ?? 0;
  const anomalyCount = overview?.energy.anomalyCount ?? 0;
  const pendingWO = workOrders.filter((w) => w.status !== "DONE").length;
  const maxTrend = Math.max(1, ...(overview?.hourlyTrend.map((h) => h.value) ?? [1]));

  return (
    <main className="screen">
      <header>
        <p>SmartOps Situation Screen</p>
        <h1>Shanghai Mall Night Shift Snapshot</h1>
        {error && <span className="screen-error">API: {error}</span>}
      </header>

      <section className="kpi-row">
        <article>
          <span>Open alarms</span>
          <strong>{openAlarms}</strong>
        </article>
        <article>
          <span>Energy anomaly points</span>
          <strong>{anomalyCount}</strong>
        </article>
        <article>
          <span>Pending work orders</span>
          <strong>{pendingWO}</strong>
        </article>
      </section>

      {overview && (
        <section className="trend-row">
          <article className="trend-card">
            <h2>Today: {overview.energy.todayKwh.toFixed(1)} kWh</h2>
            <p>
              Month: {overview.energy.monthKwh.toFixed(0)} kWh &middot; Baseline delta:{" "}
              {overview.energy.baselineDeltaPercent.toFixed(1)}%
            </p>
            <div className="hourly-bars">
              {overview.hourlyTrend.map((h) => (
                <div key={h.hour} className="bar-col">
                  <div
                    className="bar"
                    style={{ height: `${(h.value / maxTrend) * 100}%` }}
                    title={`${h.hour}:00 — ${h.value.toFixed(1)} kWh`}
                  />
                  <span className="bar-label">{h.hour}</span>
                </div>
              ))}
            </div>
          </article>
        </section>
      )}

      <section className="bottom-grid">
        <article>
          <h2>Recent Alarms</h2>
          {alarms.length === 0 ? (
            <p className="empty">No alarms</p>
          ) : (
            <ul>
              {alarms.slice(0, 6).map((a) => (
                <li key={a.id}>
                  <span
                    className="severity-dot"
                    style={{ background: severityColor[a.severity] ?? "#888" }}
                  />
                  <span className="alarm-title">{a.title}</span>
                  <span className="alarm-time">{formatTime(a.openedAt)}</span>
                </li>
              ))}
            </ul>
          )}
        </article>

        <article>
          <h2>Priority Scenes</h2>
          {recommendations.length === 0 ? (
            <p className="empty">No recommendations</p>
          ) : (
            <ul>
              {recommendations.slice(0, 5).map((r) => (
                <li key={r.id}>
                  <strong>{r.title}</strong>
                  <span>{r.summary}</span>
                </li>
              ))}
            </ul>
          )}
        </article>
      </section>

      <section className="bottom-grid triple">
        <article>
          <h2>Work Orders</h2>
          {workOrders.length === 0 ? (
            <p className="empty">No work orders</p>
          ) : (
            <ul>
              {workOrders.slice(0, 4).map((w) => (
                <li key={w.id}>
                  <span className={`wo-status wo-${w.status.toLowerCase()}`}>{w.status}</span>
                  {w.title}
                </li>
              ))}
            </ul>
          )}
        </article>

        <article>
          <h2>Patrol Tasks</h2>
          {patrols.length === 0 ? (
            <p className="empty">No patrol tasks</p>
          ) : (
            <ul>
              {patrols.slice(0, 4).map((p) => (
                <li key={p.id}>
                  <span className={`wo-status wo-${p.status.toLowerCase()}`}>{p.status}</span>
                  {p.title} — {p.assignee}
                </li>
              ))}
            </ul>
          )}
        </article>

        <article>
          <h2>Control Guardrails</h2>
          <ul>
            <li>Low-risk writeback enabled for lighting schedules</li>
            <li>HVAC still requires engineer confirmation</li>
            <li>All actions recorded for audit and rollback</li>
          </ul>
        </article>
      </section>
    </main>
  );
}
