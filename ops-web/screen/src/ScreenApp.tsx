export function ScreenApp() {
  return (
    <main className="screen">
      <header>
        <p>SmartOps Situation Screen</p>
        <h1>Shanghai Mall Night Shift Snapshot</h1>
      </header>
      <section className="kpi-row">
        <article>
          <span>Open alarms</span>
          <strong>12</strong>
        </article>
        <article>
          <span>Energy anomaly points</span>
          <strong>4</strong>
        </article>
        <article>
          <span>Pending work orders</span>
          <strong>7</strong>
        </article>
      </section>
      <section className="bottom-grid">
        <article>
          <h2>Priority Scenes</h2>
          <ul>
            <li>Lighting Zone L1 after-hours load still active</li>
            <li>AHU supply temperature above normal nighttime band</li>
            <li>Chiller meter trend exceeds weekday baseline</li>
          </ul>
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
