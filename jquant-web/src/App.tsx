import React, { useEffect, useState } from 'react';
import { api } from './api/client';
import type { HealthResponse, OisBootstrapRequest } from './types/api';
import { BondWorkbench } from './components/BondWorkbench';
import { CdsWorkbench } from './components/CdsWorkbench';
import { EquityTrsWorkbench } from './components/EquityTrsWorkbench';
import { FxForwardWorkbench } from './components/FxForwardWorkbench';
import { OptionLab } from './components/OptionLab';
import { SofrCapFloorWorkbench } from './components/SofrCapFloorWorkbench';
import { SwaptionWorkbench } from './components/SwaptionWorkbench';
import { YieldCurveWorkbench } from './components/YieldCurveWorkbench';
import { ConvertibleCallableLab } from './components/ConvertibleCallableLab';
import { XccyWorkbench } from './components/XccyWorkbench';

type ActiveTab =
  | 'curves'
  | 'convertibles'
  | 'bonds'
  | 'swaptions'
  | 'cds'
  | 'equity-trs'
  | 'xccy'
  | 'fx-forward'
  | 'sofr-capfloor'
  | 'options';

export const App: React.FC = () => {
  const [tab, setTab] = useState<ActiveTab>('curves');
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

  return (
    <div className="app-shell">
      <header className="topbar">
        <div className="brand">
          <div className="brand-mark">JQ</div>
          <div>
            <div className="brand-title">JQuant Workbench</div>
            <div className="brand-sub">Quantitative Pricing &amp; Risk Studio · Powered by JQuanlib</div>
          </div>
        </div>

        <nav className="nav-tabs" aria-label="Pricing modules">
          <button
            type="button"
            className={`nav-tab ${tab === 'curves' ? 'active' : ''}`}
            onClick={() => setTab('curves')}
          >
            Yield Curves
          </button>
          <button
            type="button"
            className={`nav-tab ${tab === 'convertibles' ? 'active' : ''}`}
            onClick={() => setTab('convertibles')}
          >
            Convertibles
          </button>
          <button
            type="button"
            className={`nav-tab ${tab === 'bonds' ? 'active' : ''}`}
            onClick={() => setTab('bonds')}
          >
            Fixed-Rate Bonds
          </button>
          <button
            type="button"
            className={`nav-tab ${tab === 'swaptions' ? 'active' : ''}`}
            onClick={() => setTab('swaptions')}
          >
            Swaptions
          </button>
          <button
            type="button"
            className={`nav-tab ${tab === 'cds' ? 'active' : ''}`}
            onClick={() => setTab('cds')}
          >
            CDS
          </button>
          <button
            type="button"
            className={`nav-tab ${tab === 'equity-trs' ? 'active' : ''}`}
            onClick={() => setTab('equity-trs')}
          >
            Equity TRS
          </button>
          <button
            type="button"
            className={`nav-tab ${tab === 'xccy' ? 'active' : ''}`}
            onClick={() => setTab('xccy')}
          >
            XCCY
          </button>
          <button
            type="button"
            className={`nav-tab ${tab === 'fx-forward' ? 'active' : ''}`}
            onClick={() => setTab('fx-forward')}
          >
            FX Forward
          </button>
          <button
            type="button"
            className={`nav-tab ${tab === 'sofr-capfloor' ? 'active' : ''}`}
            onClick={() => setTab('sofr-capfloor')}
          >
            SOFR Cap/Floor
          </button>
          <button
            type="button"
            className={`nav-tab ${tab === 'options' ? 'active' : ''}`}
            onClick={() => setTab('options')}
          >
            Option Engine Lab
          </button>
        </nav>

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
        {tab === 'curves' ? (
          <YieldCurveWorkbench onCurveBootstrapped={handleCurveBootstrapped} />
        ) : tab === 'convertibles' ? (
          <ConvertibleCallableLab />
        ) : tab === 'bonds' ? (
          <BondWorkbench sharedCurve={bootstrappedCurve} />
        ) : tab === 'swaptions' ? (
          <SwaptionWorkbench sharedCurve={bootstrappedCurve} />
        ) : tab === 'cds' ? (
          <CdsWorkbench sharedCurve={bootstrappedCurve} />
        ) : tab === 'equity-trs' ? (
          <EquityTrsWorkbench sharedCurve={bootstrappedCurve} />
        ) : tab === 'xccy' ? (
          <XccyWorkbench sharedCurve={bootstrappedCurve} />
        ) : tab === 'fx-forward' ? (
          <FxForwardWorkbench sharedCurve={bootstrappedCurve} />
        ) : tab === 'sofr-capfloor' ? (
          <SofrCapFloorWorkbench sharedCurve={bootstrappedCurve} />
        ) : (
          <OptionLab />
        )}
      </main>
    </div>
  );
};

export default App;
