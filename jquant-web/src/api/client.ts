import type {
  CallableAnalyzeRequest,
  CallableAnalyzeResponse,
  CdsPreset,
  CdsSingleNameRequest,
  CdsSingleNameResponse,
  ConvertibleAnalyzeRequest,
  ConvertibleAnalyzeResponse,
  EquityTrsPreset,
  FrnPreset,
  FrnRequest,
  FrnResponse,
  EquityTrsRequest,
  EquityTrsResponse,
  EuropeanSwaptionRequest,
  EuropeanSwaptionResponse,
  FixedRateBondRequest,
  FixedRateBondResponse,
  FxForwardPreset,
  FxForwardRequest,
  FxForwardResponse,
  FxOptionPreset,
  FxOptionRequest,
  FxOptionResponse,
  FxSwapPreset,
  FxSwapRequest,
  FxSwapResponse,
  HealthResponse,
  NdfPreset,
  NdfRequest,
  NdfResponse,
  OisPreset,
  OisRequest,
  OisResponse,
  HybridBondPresets,
  OisBootstrapRequest,
  OisBootstrapResponse,
  OisCurvePreset,
  PresetItem,
  SofrCapFloorPreset,
  SofrCapFloorRequest,
  SofrCapFloorResponse,
  SwapAnalyzeRequest,
  SwapAnalyzeResponse,
  SwapPreset,
  SwaptionPreset,
  VanillaOptionRequest,
  VanillaOptionResponse,
  XccyPreset,
  XccyRequest,
  XccyResponse,
} from '../types/api';

export async function requestJson<T>(url: string, init?: RequestInit): Promise<T> {
  const res = await fetch(url, {
    headers: { 'Content-Type': 'application/json' },
    ...init,
  });
  if (!res.ok) {
    let detail = `HTTP ${res.status}`;
    try {
      const err = await res.json();
      detail = err.message || err.error || detail;
    } catch {
      // ignore parse failure
    }
    throw new Error(detail);
  }
  return res.json() as Promise<T>;
}

export const api = {
  getHealth: () => requestJson<HealthResponse>('/api/v1/system/health'),

  getBondPresets: () =>
    requestJson<PresetItem<FixedRateBondRequest>[]>('/api/v1/bonds/presets'),

  analyzeFixedRateBond: (payload: FixedRateBondRequest) =>
    requestJson<FixedRateBondResponse>('/api/v1/bonds/fixed-rate/analyze', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  getOptionPresets: () =>
    requestJson<PresetItem<VanillaOptionRequest>[]>('/api/v1/options/presets'),

  compareVanillaOptions: (payload: VanillaOptionRequest) =>
    requestJson<VanillaOptionResponse>('/api/v1/options/vanilla/compare', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  getCurvePresets: () => requestJson<OisCurvePreset[]>('/api/v1/curves/presets'),

  bootstrapOisCurve: (payload: OisBootstrapRequest) =>
    requestJson<OisBootstrapResponse>('/api/v1/curves/ois/bootstrap', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  getConvertiblePresets: () => requestJson<HybridBondPresets>('/api/v1/cbonds/presets'),

  analyzeConvertible: (payload: ConvertibleAnalyzeRequest) =>
    requestJson<ConvertibleAnalyzeResponse>('/api/v1/cbonds/convertible/analyze', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  analyzeCallable: (payload: CallableAnalyzeRequest) =>
    requestJson<CallableAnalyzeResponse>('/api/v1/cbonds/callable/analyze', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  getSwapPresets: () => requestJson<SwapPreset[]>('/api/v1/swaps/presets'),

  analyzeSwap: (payload: SwapAnalyzeRequest) =>
    requestJson<SwapAnalyzeResponse>('/api/v1/swaps/analyze', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  getSwaptionPresets: () =>
    requestJson<SwaptionPreset[]>('/api/v1/swaptions/presets'),

  analyzeEuropeanSwaption: (payload: EuropeanSwaptionRequest) =>
    requestJson<EuropeanSwaptionResponse>('/api/v1/swaptions/european/analyze', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  getCdsPresets: () => requestJson<CdsPreset[]>('/api/v1/cds/presets'),

  analyzeSingleNameCds: (payload: CdsSingleNameRequest) =>
    requestJson<CdsSingleNameResponse>('/api/v1/cds/single-name/analyze', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  getEquityTrsPresets: () =>
    requestJson<EquityTrsPreset[]>('/api/v1/equity-trs/presets'),

  analyzeEquityTrs: (payload: EquityTrsRequest) =>
    requestJson<EquityTrsResponse>('/api/v1/equity-trs/analyze', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  getXccyPresets: () => requestJson<XccyPreset[]>('/api/v1/xccy/presets'),

  analyzeXccy: (payload: XccyRequest) =>
    requestJson<XccyResponse>('/api/v1/xccy/analyze', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  getFxForwardPresets: () =>
    requestJson<FxForwardPreset[]>('/api/v1/fx-forward/presets'),

  analyzeFxForward: (payload: FxForwardRequest) =>
    requestJson<FxForwardResponse>('/api/v1/fx-forward/analyze', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  getFxSwapPresets: () =>
    requestJson<FxSwapPreset[]>('/api/v1/fx-swap/presets'),

  analyzeFxSwap: (payload: FxSwapRequest) =>
    requestJson<FxSwapResponse>('/api/v1/fx-swap/analyze', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  getNdfPresets: () =>
    requestJson<NdfPreset[]>('/api/v1/fx-ndf/presets'),

  analyzeNdf: (payload: NdfRequest) =>
    requestJson<NdfResponse>('/api/v1/fx-ndf/analyze', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  getSofrCapFloorPresets: () =>
    requestJson<SofrCapFloorPreset[]>('/api/v1/sofr-capfloor/presets'),

  analyzeSofrCapFloor: (payload: SofrCapFloorRequest) =>
    requestJson<SofrCapFloorResponse>('/api/v1/sofr-capfloor/analyze', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  getOisPresets: () => requestJson<OisPreset[]>('/api/v1/ois/presets'),

  analyzeOis: (payload: OisRequest) =>
    requestJson<OisResponse>('/api/v1/ois/analyze', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  getFrnPresets: () => requestJson<FrnPreset[]>('/api/v1/frn/presets'),

  analyzeFrn: (payload: FrnRequest) =>
    requestJson<FrnResponse>('/api/v1/frn/analyze', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  getFxOptionPresets: () =>
    requestJson<FxOptionPreset[]>('/api/v1/fx-option/presets'),

  analyzeFxOption: (payload: FxOptionRequest) =>
    requestJson<FxOptionResponse>('/api/v1/fx-option/analyze', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
};
