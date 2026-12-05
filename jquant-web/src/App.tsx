import React, { useEffect, useState } from 'react';
import { Link, Outlet } from 'react-router-dom';
import { api } from './api/client';
import { WorkbenchNav } from './components/WorkbenchNav';
import type { ShellContext } from './nav/shell';
import type { HealthResponse, OisBootstrapRequest } from './types/api';

/**
 * App layout shell: brand, grouped menu and the Swagger / JVM cluster stay
 * mounted across route changes. The session curve and health state therefore
 * survive navigation and are handed to child routes through the Outlet.
 */
export const App: React.FC = () => {
  const [health, setHealth] = useState<HealthResponse | null>(null);
  const [offline, setOffline] = useState(false);
  // Last curve definition that actually bootstrapped successfully in the
  // Yield Curves tab. Only a successful POST updates this session curve;
  // dirty, un-bootstrapped edits never replace it.
  const [bootstrappedCurve, setBootstrappedCurve] =
    useState<OisBootstrapRequest | null>(null);

  const handleCurveBootstrapped = (request: OisBootstrapRequest) => {
    setBootstrappedCurve(JSON.parse(JSON.stringify(request)) as OisBootstrapRequest);
  };

  useEffect(() => {
    api
      .getHealth()
      .then((res) => {
        setHealth(res);
        setOffline(false);
      })
      .catch(() => setOffline(true));
  }, []);

  const shellContext: ShellContext = {
    bootstrappedCurve,
    onCurveBootstrapped: handleCurveBootstrapped,
  };

  return (
    <div className="app-shell">
      <header className="topbar">
        <Link
          to="/"
          className="brand"
          aria-label="JQuant Workbench — menu home"
        >
          <div className="brand-mark">JQ</div>
          <div>
            <div className="brand-title">JQuant Workbench</div>
            <div className="brand-sub">Quantitative Pricing &amp; Risk Studio · Powered by JQuanlib</div>
          </div>
        </Link>

        <WorkbenchNav />

        <div className="topbar-right">
          <a
            href="/swagger-ui.html"
            target="_blank"
            rel="noreferrer"
            className="swagger-link"
          >
            Swagger / OpenAPI ↗
          </a>
          <span className={`status-pill ${offline ? 'down' : 'up'}`}>
            <span className="status-dot" />
            {offline ? 'API Offline' : `JVM ${health?.javaVersion ?? '17'} · UP`}
          </span>
        </div>
      </header>

      <main className="main-content">
        <Outlet context={shellContext} />
      </main>
    </div>
  );
};

export default App;
