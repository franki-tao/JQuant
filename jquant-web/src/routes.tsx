import React from 'react';
import { Link } from 'react-router-dom';
import { BondWorkbench } from './components/BondWorkbench';
import { CdsWorkbench } from './components/CdsWorkbench';
import { ConvertibleCallableLab } from './components/ConvertibleCallableLab';
import { EquityTrsWorkbench } from './components/EquityTrsWorkbench';
import { FxForwardWorkbench } from './components/FxForwardWorkbench';
import { FxSwapWorkbench } from './components/FxSwapWorkbench';
import { OptionLab } from './components/OptionLab';
import { SofrCapFloorWorkbench } from './components/SofrCapFloorWorkbench';
import { SwaptionWorkbench } from './components/SwaptionWorkbench';
import { XccyWorkbench } from './components/XccyWorkbench';
import { YieldCurveWorkbench } from './components/YieldCurveWorkbench';
import type { ActiveTab } from './nav/groups';
import { useShellContext } from './nav/shell';

const YieldCurvesRoute: React.FC = () => {
  const { onCurveBootstrapped } = useShellContext();
  return <YieldCurveWorkbench onCurveBootstrapped={onCurveBootstrapped} />;
};

const BondsRoute: React.FC = () => {
  const { bootstrappedCurve } = useShellContext();
  return <BondWorkbench sharedCurve={bootstrappedCurve} />;
};

const SwaptionsRoute: React.FC = () => {
  const { bootstrappedCurve } = useShellContext();
  return <SwaptionWorkbench sharedCurve={bootstrappedCurve} />;
};

const SofrCapFloorRoute: React.FC = () => {
  const { bootstrappedCurve } = useShellContext();
  return <SofrCapFloorWorkbench sharedCurve={bootstrappedCurve} />;
};

const CdsRoute: React.FC = () => {
  const { bootstrappedCurve } = useShellContext();
  return <CdsWorkbench sharedCurve={bootstrappedCurve} />;
};

const EquityTrsRoute: React.FC = () => {
  const { bootstrappedCurve } = useShellContext();
  return <EquityTrsWorkbench sharedCurve={bootstrappedCurve} />;
};

const XccyRoute: React.FC = () => {
  const { bootstrappedCurve } = useShellContext();
  return <XccyWorkbench sharedCurve={bootstrappedCurve} />;
};

const FxForwardRoute: React.FC = () => {
  const { bootstrappedCurve } = useShellContext();
  return <FxForwardWorkbench sharedCurve={bootstrappedCurve} />;
};

const FxSwapRoute: React.FC = () => {
  const { bootstrappedCurve } = useShellContext();
  return <FxSwapWorkbench sharedCurve={bootstrappedCurve} />;
};

const ConvertiblesRoute: React.FC = () => <ConvertibleCallableLab />;

const OptionsRoute: React.FC = () => <OptionLab />;

/** Route element per catalog tab. The Record makes a dropped tab a type error. */
export const ROUTE_ELEMENTS: Record<ActiveTab, React.ReactElement> = {
  curves: <YieldCurvesRoute />,
  bonds: <BondsRoute />,
  swaptions: <SwaptionsRoute />,
  'sofr-capfloor': <SofrCapFloorRoute />,
  cds: <CdsRoute />,
  'equity-trs': <EquityTrsRoute />,
  xccy: <XccyRoute />,
  'fx-forward': <FxForwardRoute />,
  'fx-swap': <FxSwapRoute />,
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
