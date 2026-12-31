import { lazy, Suspense, useEffect, useMemo, useState, type FormEvent } from "react";
import { createRoot } from "react-dom/client";
import {
  dashboardSummaryUrl,
  dashboardCsvUrl,
  dashboardTimeRangeDescriptions,
  dashboardTimeRangeLabels,
  dashboardTimeRanges,
  isDashboardTimeRange,
  parseDashboardSummary,
  verdictColors,
  verdicts,
  type DashboardTimeRange,
  type DecisionVerdict,
  type DashboardSummary,
} from "./dashboardData";
import "./style.css";

const DecisionChart = lazy(() => import("./DecisionChart"));
const DecisionTrendChart = lazy(() => import("./DecisionTrendChart"));

function App() {
  const [tokenInput, setTokenInput] = useState("");
  const [token, setToken] = useState("");
  const [summary, setSummary] = useState<DashboardSummary | null>(null);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);
  const [lastUpdated, setLastUpdated] = useState<Date | null>(null);
  const [selectedVerdict, setSelectedVerdict] = useState<DecisionVerdict | "ALL">("ALL");
  const [selectedTimeRange, setSelectedTimeRange] = useState<DashboardTimeRange>("ALL_TIME");
  const [refreshKey, setRefreshKey] = useState(0);
  const [exporting, setExporting] = useState(false);

  useEffect(() => {
    if (!token) return undefined;

    const controller = new AbortController();
    setLoading(true);
    setError("");

    void fetch(dashboardSummaryUrl(selectedTimeRange), {
      headers: { Authorization: `Bearer ${token}` },
      signal: controller.signal,
    })
      .then(async (response) => {
        if (!response.ok) {
          if (response.status === 401) {
            throw new Error("Dashboard token was rejected. Check the configured read-only token.");
          }
          throw new Error(`Dashboard API returned HTTP ${response.status}.`);
        }
        const parsed = parseDashboardSummary(await response.json());
        if (!parsed) {
          throw new Error("Dashboard API returned data in an unexpected format.");
        }
        setSummary(parsed);
        setLastUpdated(new Date());
      })
      .catch((requestError: unknown) => {
        if (controller.signal.aborted) return;
        setSummary(null);
        setError(requestError instanceof Error ? requestError.message : "Dashboard request failed.");
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });

    return () => controller.abort();
  }, [token, refreshKey, selectedTimeRange]);

  const visibleDecisions = useMemo(
    () => (summary?.recentDecisions ?? []).filter(
      (decision) => selectedVerdict === "ALL" || decision.verdict === selectedVerdict,
    ),
    [summary, selectedVerdict],
  );
  const passRate = summary && summary.totalDecisions > 0
    ? (summary.verdictCounts.PASS / summary.totalDecisions) * 100
    : 0;
  const timeRangeLabel = dashboardTimeRangeLabels[selectedTimeRange];

  function connect(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const suppliedToken = tokenInput.trim();
    if (!suppliedToken) {
      setError("Enter the dashboard read-only token.");
      return;
    }
    setSummary(null);
    setToken(suppliedToken);
  }

  function disconnect() {
    setToken("");
    setTokenInput("");
    setSummary(null);
    setLastUpdated(null);
    setError("");
  }

  async function exportCsv() {
    if (!token || exporting) return;
    setExporting(true);
    setError("");
    try {
      const response = await fetch(dashboardCsvUrl(selectedTimeRange), {
        headers: { Authorization: `Bearer ${token}` },
      });
      if (!response.ok) {
        if (response.status === 401) {
          throw new Error("Dashboard token was rejected. Check the configured read-only token.");
        }
        throw new Error(`CSV export returned HTTP ${response.status}.`);
      }
      const blob = await response.blob();
      const downloadUrl = URL.createObjectURL(blob);
      const link = document.createElement("a");
      link.href = downloadUrl;
      link.download = `koi-koi-decisions-${selectedTimeRange.toLowerCase()}.csv`;
      document.body.appendChild(link);
      link.click();
      link.remove();
      URL.revokeObjectURL(downloadUrl);
    } catch (exportError) {
      setError(exportError instanceof Error ? exportError.message : "CSV export failed.");
    } finally {
      setExporting(false);
    }
  }

  return (
    <main className="app-shell">
      <header className="topbar">
        <a className="brand" href="/dashboard/" aria-label="Koi-Koi Gate dashboard home">
          <span className="brand-mark" aria-hidden="true">K</span>
          <span>Koi-Koi <strong>Gate</strong></span>
        </a>
        {token ? (
          <div className="header-actions">
            <button className="button button-outline" onClick={() => void exportCsv()} disabled={exporting}>
              {exporting ? "Exporting…" : "Export CSV"}
            </button>
            <button className="button button-quiet" onClick={() => setRefreshKey((key) => key + 1)}>
              Refresh data
            </button>
            <button className="button button-outline" onClick={disconnect}>Disconnect</button>
          </div>
        ) : (
          <span className="local-label"><span className="status-dot" /> LOCAL DASHBOARD</span>
        )}
      </header>

      <section className="page-heading">
        <div>
          <p className="eyebrow">TRAFFIC OVERVIEW</p>
          <h1>Decision dashboard</h1>
          <p className="subtitle">A clear view of how Koi-Koi Gate is evaluating recent traffic.</p>
        </div>
        {token && (
          <div className="heading-tools">
            <label className="filter-control" htmlFor="decision-time-range">
              <span>Time range</span>
              <select
                id="decision-time-range"
                value={selectedTimeRange}
                onChange={(event) => {
                  const value = event.currentTarget.value;
                  if (isDashboardTimeRange(value)) {
                    setSummary(null);
                    setLastUpdated(null);
                    setSelectedTimeRange(value);
                  }
                }}
              >
                {dashboardTimeRanges.map((range) => (
                  <option key={range} value={range}>{dashboardTimeRangeLabels[range]}</option>
                ))}
              </select>
            </label>
            {lastUpdated && (
              <p className="updated-at">Updated {lastUpdated.toLocaleTimeString()}</p>
            )}
          </div>
        )}
      </section>

      {!token ? (
        <section className="access-card">
          <div className="access-icon" aria-hidden="true">↗</div>
          <div>
            <h2>Connect to decision data</h2>
            <p>Enter the read-only dashboard token configured for this environment. It stays in memory and is cleared when you disconnect or close this page.</p>
            {error && <div className="error-banner" role="alert">{error}</div>}
            <form className="access-form" onSubmit={connect}>
              <label htmlFor="dashboard-token">Dashboard token</label>
              <div className="input-row">
                <input
                  id="dashboard-token"
                  type="password"
                  autoComplete="off"
                  value={tokenInput}
                  onChange={(event) => setTokenInput(event.target.value)}
                  placeholder="Paste read-only token"
                />
                <button className="button button-primary" type="submit">Connect</button>
              </div>
            </form>
          </div>
        </section>
      ) : (
        <>
          {error && <div className="error-banner" role="alert">{error}</div>}
          {loading && !summary && <div className="loading-panel">Loading decision data…</div>}
          {summary && (
            <>
              <section className="metric-grid" aria-label="Decision metrics">
                <article className="metric-card">
                  <span className="metric-label">TOTAL DECISIONS</span>
                  <strong>{summary.totalDecisions.toLocaleString()}</strong>
                  <span className="metric-note">{dashboardTimeRangeDescriptions[selectedTimeRange]}</span>
                </article>
                <article className="metric-card">
                  <span className="metric-label">AVERAGE BOT SCORE</span>
                  <strong>{summary.averageBotScore.toFixed(3)}</strong>
                  <span className="metric-note">Scale from 0 to 1 · selected range</span>
                </article>
                <article className="metric-card">
                  <span className="metric-label">PASS RATE</span>
                  <strong>{passRate.toFixed(1)}%</strong>
                  <span className="metric-note">Share of decisions in this range</span>
                </article>
                <article className="metric-card metric-card-accent">
                  <span className="metric-label">CHALLENGES</span>
                  <strong>{summary.verdictCounts.CHALLENGE.toLocaleString()}</strong>
                  <span className="metric-note">In the selected range</span>
                </article>
              </section>

              <section className="content-grid">
                <article className="panel verdict-panel">
                  <div className="panel-heading">
                    <div>
                      <p className="eyebrow">BREAKDOWN</p>
                      <h2>Decision outcomes</h2>
                    </div>
                    <span className="subtle-label">{timeRangeLabel.toUpperCase()}</span>
                  </div>
                  <Suspense fallback={<div className="chart-wrap chart-loading">Preparing chart…</div>}>
                    <DecisionChart counts={summary.verdictCounts} />
                  </Suspense>
                </article>

                <article className="panel guidance-panel">
                  <div className="panel-heading">
                    <div>
                      <p className="eyebrow">HOW TO READ THIS</p>
                      <h2>Decision signals</h2>
                    </div>
                  </div>
                  <ul className="legend-list">
                    {verdicts.map((verdict) => (
                      <li key={verdict}>
                        <span className="legend-swatch" style={{ background: verdictColors[verdict] }} />
                        <span><strong>{verdict}</strong><small>{verdictDescription[verdict]}</small></span>
                        <b>{summary.verdictCounts[verdict].toLocaleString()}</b>
                      </li>
                    ))}
                  </ul>
                </article>
              </section>

              <section className="panel trend-panel">
                <div className="panel-heading">
                  <div>
                    <p className="eyebrow">VOLUME OVER TIME</p>
                    <h2>Decision trend</h2>
                  </div>
                  <span className="subtle-label">
                    {selectedTimeRange === "LAST_24_HOURS" ? "HOURLY" : "DAILY"}
                  </span>
                </div>
                <Suspense fallback={<div className="trend-chart-wrap chart-loading">Preparing trend…</div>}>
                  <DecisionTrendChart points={summary.trendPoints} range={selectedTimeRange} />
                </Suspense>
              </section>

              <section className="panel table-panel">
                <div className="panel-heading table-heading">
                  <div>
                    <p className="eyebrow">LATEST ACTIVITY</p>
                    <h2>Recent decisions</h2>
                    <p className="panel-caption">
                      Showing up to 100 decisions from {dashboardTimeRangeDescriptions[selectedTimeRange]}. Identity fingerprints are not exposed here.
                    </p>
                  </div>
                  <label className="filter-control">
                    <span>Filter</span>
                    <select
                      value={selectedVerdict}
                      onChange={(event) => {
                        const value = event.target.value;
                        setSelectedVerdict(
                          value === "ALL" ? "ALL" : verdicts.find((verdict) => verdict === value) ?? "ALL",
                        );
                      }}
                    >
                      <option value="ALL">All outcomes</option>
                      {verdicts.map((verdict) => <option key={verdict} value={verdict}>{verdict}</option>)}
                    </select>
                  </label>
                </div>
                <div className="table-scroll">
                  <table>
                    <thead>
                      <tr>
                        <th>TIME</th>
                        <th>OUTCOME</th>
                        <th>BOT SCORE</th>
                        <th>DECIDER</th>
                        <th>TOP REASONS</th>
                      </tr>
                    </thead>
                    <tbody>
                      {visibleDecisions.map((decision) => (
                        <tr key={decision.decisionId}>
                          <td className="timestamp-cell">
                            {new Date(decision.timestamp).toLocaleString()}
                          </td>
                          <td><span className={`verdict-pill verdict-${decision.verdict.toLowerCase()}`}>{decision.verdict}</span></td>
                          <td><span className="score-value">{decision.botScore.toFixed(3)}</span></td>
                          <td>{decision.decider}</td>
                          <td className="reason-cell">{decision.topReasons.join(" · ") || "—"}</td>
                        </tr>
                      ))}
                      {visibleDecisions.length === 0 && (
                        <tr><td className="empty-table" colSpan={5}>No decisions match this filter.</td></tr>
                      )}
                    </tbody>
                  </table>
                </div>
              </section>
            </>
          )}
        </>
      )}
      <footer className="footer">
        <span>KOI-KOI GATE</span>
        <span>Decision analytics · Read-only view</span>
      </footer>
    </main>
  );
}

const verdictDescription: Record<DecisionVerdict, string> = {
  PASS: "Request allowed",
  CHALLENGE: "Game verification requested",
  THROTTLE: "Request slowed down",
  BLOCK: "Request denied",
};

createRoot(document.getElementById("root")!).render(<App />);
