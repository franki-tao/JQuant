/**
 * Single source of truth for the workbench catalog: desk groups, visible
 * product labels, existing ActiveTab ids and URL paths. WorkbenchNav, the
 * menu home and the route table all import this module.
 */

export type ActiveTab =
  | 'cny-curves'
  | 'cgb-futures'
  | 'portfolio'
  | 'curves'
  | 'convertibles'
  | 'bonds'
  | 'frn'
  | 'swaptions'
  | 'cds'
  | 'equity-trs'
  | 'xccy'
  | 'fx-forward'
  | 'fx-swap'
  | 'fx-ndf'
  | 'fx-option'
  | 'sofr-capfloor'
  | 'ois'
  | 'options';

export interface NavItem {
  tab: ActiveTab;
  label: string;
  path: string;
  /** Factual one-liner shown on the menu home. */
  description: string;
}

export interface NavGroup {
  id: string;
  label: string;
  /** One item navigates directly; more than one opens a dropdown. */
  items: NavItem[];
}

export const NAV_GROUPS: NavGroup[] = [
  {
    id: 'curves',
    label: 'Curves',
    items: [
      {
        tab: 'curves',
        label: 'Yield Curves',
        path: '/curves',
        description: 'Session USD SOFR OIS bootstrap',
      },
    ],
  },
  {
    id: 'rates',
    label: 'Rates',
    items: [
      {
        tab: 'bonds',
        label: 'Fixed-Rate Bonds',
        path: '/rates/bonds',
        description: 'SOFR-discounted fixed-rate bonds',
      },
      {
        tab: 'frn',
        label: 'FRN',
        path: '/rates/frn',
        description: 'USD SOFR compounded floating-rate note',
      },
      {
        tab: 'ois',
        label: 'OIS',
        path: '/rates/ois',
        description: 'USD SOFR / EUR ESTR overnight-indexed swap',
      },
      {
        tab: 'swaptions',
        label: 'Swaptions',
        path: '/rates/swaptions',
        description: 'European OIS swaptions',
      },
      {
        tab: 'sofr-capfloor',
        label: 'SOFR Cap/Floor',
        path: '/rates/sofr-capfloor',
        description: 'Compounded overnight cap or floor',
      },
    ],
  },
  {
    id: 'china',
    label: 'China',
    items: [
      {
        tab: 'cny-curves',
        label: 'CNY Swap Curves',
        path: '/china/curves',
        description: 'FR007 and Shibor 3M discount factors, zero rates and forwards',
      },
      {
        tab: 'cgb-futures',
        label: 'CGB Futures',
        path: '/china/futures',
        description: 'TS, TF, T and TL delivery baskets, basis and implied repo',
      },
    ],
  },
  {
    id: 'credit',
    label: 'Credit',
    items: [
      {
        tab: 'cds',
        label: 'CDS',
        path: '/credit/cds',
        description: 'SNAC-style credit default swaps',
      },
    ],
  },
  {
    id: 'equity',
    label: 'Equity',
    items: [
      {
        tab: 'equity-trs',
        label: 'Equity TRS',
        path: '/equity/equity-trs',
        description: 'Equity total return swaps',
      },
    ],
  },
  {
    id: 'fx',
    label: 'FX',
    items: [
      {
        tab: 'xccy',
        label: 'XCCY',
        path: '/fx/xccy',
        description: 'Constant-notional or mark-to-market USD/EUR overnight basis',
      },
      {
        tab: 'fx-forward',
        label: 'FX Forward',
        path: '/fx/fx-forward',
        description: 'Spot-starting USD/EUR outright forward',
      },
      {
        tab: 'fx-swap',
        label: 'FX Swap',
        path: '/fx/fx-swap',
        description: 'Spot-starting USD/EUR near+far forward swap',
      },
      {
        tab: 'fx-ndf',
        label: 'NDF',
        path: '/fx/ndf',
        description: 'Cash-settled USD NDF (CNY, KRW, TWD, BRL)',
      },
      {
        tab: 'fx-option',
        label: 'FX Option',
        path: '/fx/fx-option',
        description: 'USD/EUR European FX option (Garman–Kohlhagen)',
      },
    ],
  },
  {
    id: 'risk',
    label: 'Risk',
    items: [
      {
        tab: 'portfolio',
        label: 'Portfolio Risk',
        path: '/risk/portfolio',
        description: 'Snapshot replay, position risk and stress P&L',
      },
    ],
  },
  {
    id: 'labs',
    label: 'Labs',
    items: [
      {
        tab: 'convertibles',
        label: 'Convertibles',
        path: '/labs/convertibles',
        description: 'Convertible / callable lab',
      },
      {
        tab: 'options',
        label: 'Option Engine Lab',
        path: '/labs/options',
        description: 'Vanilla option engines',
      },
    ],
  },
];

const ALL_ITEMS = NAV_GROUPS.flatMap((group) => group.items);

export const NAV_ITEMS_BY_PATH: Record<string, NavItem> = ALL_ITEMS.reduce<
  Record<string, NavItem>
>((byPath, item) => {
  byPath[item.path] = item;
  return byPath;
}, {});

export const NAV_ITEMS_BY_TAB: Record<ActiveTab, NavItem> = ALL_ITEMS.reduce<
  Record<ActiveTab, NavItem>
>((byTab, item) => {
  byTab[item.tab] = item;
  return byTab;
}, {} as Record<ActiveTab, NavItem>);

/** Trims a trailing slash so `/rates/bonds/` matches `/rates/bonds`. */
export const normalizePath = (pathname: string): string => {
  if (pathname.length > 1 && pathname.endsWith('/')) {
    return pathname.replace(/\/+$/, '') || '/';
  }
  return pathname;
};
