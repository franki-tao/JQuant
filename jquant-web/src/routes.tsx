import React from 'react';
import { Link } from 'react-router-dom';
import { BondWorkbench } from './components/BondWorkbench';
import { FrnWorkbench } from './components/FrnWorkbench';
import { CdsWorkbench } from './components/CdsWorkbench';
import { ConvertibleCallableLab } from './components/ConvertibleCallableLab';
import { EquityTrsWorkbench } from './components/EquityTrsWorkbench';
import { FxForwardWorkbench } from './components/FxForwardWorkbench';
import { FxSwapWorkbench } from './components/FxSwapWorkbench';
import { NdfWorkbench } from './components/NdfWorkbench';
import { FxOptionWorkbench } from './components/FxOptionWorkbench';
import { OisWorkbench } from './components/OisWorkbench';
import { OptionLab } from './components/OptionLab';
import { SofrCapFloorWorkbench } from './components/SofrCapFloorWorkbench';
import { SwaptionWorkbench } from './components/SwaptionWorkbench';
import { XccyWorkbench } from './components/XccyWorkbench';
import { YieldCurveWorkbench } from './components/YieldCurveWorkbench';
import type { ActiveTab } from './nav/groups';
import { useShellContext } from './nav/shell';

const YieldCurvesRoute: React.FC = () => {
  const {
    bootstrappedUsdCurve,
    bootstrappedEurCurve,
    onCurveBootstrapped,
  } = useShellContext();
  return (
    <YieldCurveWorkbench
      bootstrappedUsdCurve={bootstrappedUsdCurve}
      bootstrappedEurCurve={bootstrappedEurCurve}
      onCurveBootstrapped={onCurveBootstrapped}
    />
  );
};

const BondsRoute: React.FC = () => {
  const { bootstrappedUsdCurve } = useShellContext();
  return <BondWorkbench sharedCurve={bootstrappedUsdCurve} />;
};


const FrnRoute: React.FC = () => {
  const { bootstrappedUsdCurve } = useShellContext();
  return <FrnWorkbench sharedCurve={bootstrappedUsdCurve} />;
};

const SwaptionsRoute: React.FC = () => {
  const { bootstrappedUsdCurve } = useShellContext();
  return <SwaptionWorkbench sharedCurve={bootstrappedUsdCurve} />;
};

const SofrCapFloorRoute: React.FC = () => {
  const { bootstrappedUsdCurve } = useShellContext();
  return <SofrCapFloorWorkbench sharedCurve={bootstrappedUsdCurve} />;
};

const CdsRoute: React.FC = () => {
  const { bootstrappedUsdCurve } = useShellContext();
  return <CdsWorkbench sharedCurve={bootstrappedUsdCurve} />;
};

const EquityTrsRoute: React.FC = () => {
  const { bootstrappedUsdCurve } = useShellContext();
  return <EquityTrsWorkbench sharedCurve={bootstrappedUsdCurve} />;
};

const XccyRoute: React.FC = () => {
  const { bootstrappedUsdCurve, bootstrappedEurCurve } = useShellContext();
  return (
    <XccyWorkbench
      sharedUsdCurve={bootstrappedUsdCurve}
      sharedEurCurve={bootstrappedEurCurve}
    />
  );
};

const FxForwardRoute: React.FC = () => {
  const { bootstrappedUsdCurve, bootstrappedEurCurve } = useShellContext();
  return (
    <FxForwardWorkbench
      sharedUsdCurve={bootstrappedUsdCurve}
      sharedEurCurve={bootstrappedEurCurve}
    />
  );
};

const FxSwapRoute: React.FC = () => {
  const { bootstrappedUsdCurve, bootstrappedEurCurve } = useShellContext();
  return (
    <FxSwapWorkbench
      sharedUsdCurve={bootstrappedUsdCurve}
      sharedEurCurve={bootstrappedEurCurve}
    />
  );
};

const NdfRoute: React.FC = () => {
  const { bootstrappedUsdCurve } = useShellContext();
  return <NdfWorkbench sharedUsdCurve={bootstrappedUsdCurve} />;
};

const FxOptionRoute: React.FC = () => {
  const { bootstrappedUsdCurve, bootstrappedEurCurve } = useShellContext();
  return (
    <FxOptionWorkbench
      sharedUsdCurve={bootstrappedUsdCurve}
      sharedEurCurve={bootstrappedEurCurve}
    />
  );
};

const OisRoute: React.FC = () => {
  const { bootstrappedUsdCurve, bootstrappedEurCurve } = useShellContext();
  return (
    <OisWorkbench
      sharedUsdCurve={bootstrappedUsdCurve}
      sharedEurCurve={bootstrappedEurCurve}
    />
  );
};

const ConvertiblesRoute: React.FC = () => <ConvertibleCallableLab />;

const OptionsRoute: React.FC = () => <OptionLab />;

const PortfolioWorkbench = React.lazy(() => import('./components/PortfolioWorkbench'));
const ChinaWorkbench = React.lazy(() => import('./components/ChinaWorkbench'));

/** Route element per catalog tab. The Record makes a dropped tab a type error. */
export const ROUTE_ELEMENTS: Record<ActiveTab, React.ReactElement> = {
  'cny-curves': (
    <React.Suspense fallback={<div className="panel">Loading CNY curves…</div>}>
      <ChinaWorkbench key="curves" mode="curves" />
    </React.Suspense>
  ),
  'cgb-futures': (
    <React.Suspense fallback={<div className="panel">Loading CGB futures…</div>}>
      <ChinaWorkbench key="futures" mode="futures" />
    </React.Suspense>
  ),
  portfolio: (
    <React.Suspense fallback={<div className="panel">Loading portfolio…</div>}>
      <PortfolioWorkbench />
    </React.Suspense>
  ),
  curves: <YieldCurvesRoute />,
  bonds: <BondsRoute />,
  frn: <FrnRoute />,
  swaptions: <SwaptionsRoute />,
  'sofr-capfloor': <SofrCapFloorRoute />,
  ois: <OisRoute />,
  cds: <CdsRoute />,
  'equity-trs': <EquityTrsRoute />,
  xccy: <XccyRoute />,
  'fx-forward': <FxForwardRoute />,
  'fx-swap': <FxSwapRoute />,
  'fx-ndf': <NdfRoute />,
  'fx-option': <FxOptionRoute />,
  convertibles: <ConvertiblesRoute />,
  options: <OptionsRoute />,
};

export const NotFoundRoute: React.FC = () => (
  <div className="panel empty-state home-not-found">
    <div className="empty-kicker">404</div>
    <h3>No workbench at this path</h3>
    <p>
      The URL does not match a registered workbench. Use the menu to pick a
      desk.
    </p>
    <Link to="/" className="home-back-link">
      Back to the menu
    </Link>
  </div>
);
