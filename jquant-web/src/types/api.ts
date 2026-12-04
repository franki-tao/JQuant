export interface HealthResponse {
  status: string;
  service: string;
  engine: string;
  javaVersion: string;
  timestamp: string;
  modules: string[];
}

export type DiscountMode = 'FLAT' | 'OIS_CURVE';

export interface FixedRateBondRequest {
  evaluationDate: string;
  issueDate: string;
  maturityDate: string;
  faceAmount: number;
  couponRate: number;
  discountRate: number;
  settlementDays: number;
  redemption: number;
  frequency: string;
  dayCounter: string;
  calendar: string;
  compounding: string;
  businessDayConvention: string;
  /** FLAT uses discountRate; OIS_CURVE uses discountCurve. */
  discountMode?: DiscountMode;
  /** Last successfully bootstrapped curve from the Yield Curves tab. */
  discountCurve?: OisBootstrapRequest;
  /** Optional observed clean price; produces marketZSpreadBps. */
  marketCleanPrice?: number;
}

export interface QuoteBumpSummary {
  bumpBps: number;
  baseSettlementValue: number;
  upSettlementValue: number;
  downSettlementValue: number;
  centralPvChange: number;
  upDelta: number;
  downDelta: number;
}

export interface CashFlowRow {
  index: number;
  paymentDate: string;
  type: 'COUPON' | 'REDEMPTION' | string;
  amount: number;
  discountFactor: number;
  presentValue: number;
}

export interface PriceYieldPoint {
  yieldPct: number;
  cleanPrice: number;
  dirtyPrice: number;
}

export interface DiscountCurveSummary {
  currency: string;
  overnightIndex: string;
  interpolation: OisInterpolation | string;
  interpolatorTrait: string;
  evaluationDate: string;
  referenceDate: string;
  curveEnd: string;
  settlementDays: number;
  curveDayCounter: string;
  curveReused: boolean;
}

export interface FixedRateBondResponse {
  evaluationDate: string;
  settlementDate: string;
  maturityDate: string;
  faceAmount: number;
  cleanPrice: number;
  dirtyPrice: number;
  accruedAmount: number;
  settlementValue: number;
  npv: number;
  yieldToMaturity: number;
  macaulayDuration: number;
  modifiedDuration: number;
  convexity: number;
  basisPointValue: number;
  yieldValueBasisPoint: number;
  zSpreadBps: number;
  quoteBump: QuoteBumpSummary;
  cashFlows: CashFlowRow[];
  priceYieldCurve: PriceYieldPoint[];
  elapsedMs: number;
  discountMode: DiscountMode | string;
  /** Curve provenance in OIS_CURVE mode; null in FLAT mode. */
  discountCurve: DiscountCurveSummary | null;
  parZSpreadBps: number;
  marketCleanPrice: number | null;
  marketZSpreadBps: number | null;
  dv01Method: string;
}

export interface VanillaOptionRequest {
  optionType: 'CALL' | 'PUT';
  exerciseStyle: 'EUROPEAN' | 'AMERICAN';
  evaluationDate: string;
  maturityDate: string;
  spot: number;
  strike: number;
  riskFreeRate: number;
  dividendYield: number;
  volatility: number;
  binomialSteps: number;
  fdmTimeGrid: number;
  fdmSpaceGrid: number;
}

export interface EngineResult {
  engineName: string;
  category: string;
  npv: number;
  diffVsBenchmark: number | null;
  delta: number | null;
  gamma: number | null;
  vega: number | null;
  theta: number | null;
  rho: number | null;
  elapsedMs: number;
}

export interface SpotProfilePoint {
  spot: number;
  optionValue: number;
  intrinsicValue: number;
  delta: number | null;
  gamma: number | null;
}

export interface VanillaOptionResponse {
  optionType: string;
  exerciseStyle: string;
  evaluationDate: string;
  maturityDate: string;
  timeToMaturityYears: number;
  spot: number;
  strike: number;
  benchmarkNpv: number;
  benchmarkEngine: string;
  engines: EngineResult[];
  spotProfile: SpotProfilePoint[];
  totalElapsedMs: number;
}

export interface PresetItem<T> {
  id: string;
  name: string;
  description: string;
  request: T;
}

export type OisInterpolation =
  | 'LOG_LINEAR_DISCOUNT'
  | 'CUBIC_SPLINE'
  | 'CONVEX_MONOTONE';

export interface OisQuote {
  tenor: string;
  rate: number;
}

export interface OisBootstrapRequest {
  evaluationDate: string;
  currency: string;
  overnightIndex: string;
  interpolation: OisInterpolation;
  settlementDays: number;
  quotes: OisQuote[];
}

export interface OisPillarPoint {
  tenor: string;
  pillarDate: string;
  yearFraction: number;
  marketRate: number;
  impliedRate: number;
  quoteError: number;
  zeroRate: number;
  forwardRate: number;
  discountFactor: number;
}

export interface OisCurveSample {
  date: string;
  yearFraction: number;
  zeroRate: number;
  forwardRate: number;
  discountFactor: number;
}

export interface OisBootstrapResponse {
  evaluationDate: string;
  referenceDate: string;
  currency: string;
  overnightIndex: string;
  interpolation: OisInterpolation;
  interpolatorTrait: string;
  curveDayCounter: string;
  zeroRateCompounding: string;
  zeroRateDayCounter: string;
  forwardTenor: string;
  forwardCompounding: string;
  forwardDayCounter: string;
  settlementDays: number;
  maxAbsQuoteError: number;
  pillars: OisPillarPoint[];
  samples: OisCurveSample[];
  elapsedMs: number;
}

export interface OisCurvePreset extends PresetItem<OisBootstrapRequest> {
  currency: string;
  overnightIndex: string;
}




export type SwapProductType = 'OIS' | 'VANILLA_IRS';

export type SwapSide = 'PAY_FIXED' | 'RECEIVE_FIXED';

export interface SwapAnalyzeRequest {
  evaluationDate: string;
  productType: SwapProductType | string;
  currency: string;
  overnightIndex: string;
  interpolation: OisInterpolation | string;
  settlementDays: number;
  quotes: OisQuote[];
  tenor?: string;
  startDate?: string | null;
  endDate?: string | null;
  notional: number;
  fixedRate?: number | null;
  solvePar?: boolean;
  side: SwapSide | string;
  fixedFrequency?: string | null;
  floatingFrequency?: string | null;
  fixedDayCounter?: string | null;
  calendar?: string | null;
  businessDayConvention?: string | null;
  iborTenor?: string | null;
  dv01BumpBps?: number;
}

export interface SwapCashFlowRow {
  index: number;
  paymentDate: string;
  accrualStart: string | null;
  accrualEnd: string | null;
  type: 'FIXED' | 'OVERNIGHT' | 'FLOATING' | string;
  rate: number | null;
  amount: number;
  discountFactor: number;
  presentValue: number;
}

export interface SwapAnalyzeResponse {
  evaluationDate: string;
  referenceDate: string;
  startDate: string;
  maturityDate: string;
  productType: string;
  currency: string;
  overnightIndex: string;
  floatingIndex: string;
  curveAssumption: string;
  interpolation: string;
  side: string;
  notional: number;
  fixedRate: number;
  fairRate: number;
  npv: number;
  fixedLegNpv: number;
  floatingLegNpv: number;
  pv01: number;
  dv01: number;
  dv01BumpBps: number;
  dv01Method: string;
  fixedFrequency: string;
  floatingFrequency: string;
  fixedDayCounter: string;
  calendar: string;
  businessDayConvention: string;
  settlementDays: number;
  cashFlows: SwapCashFlowRow[];
  elapsedMs: number;
}

export interface SwapPreset {
  id: string;
  name: string;
  description: string;
  currency: string;
  overnightIndex: string;
  productType: string;
  request: SwapAnalyzeRequest;
}

export interface ConvertibleAnalyzeRequest {
  evaluationDate: string;
  issueDate: string;
  maturityDate: string;
  spot: number;
  conversionRatio: number;
  couponRate: number;
  riskFreeRate: number;
  dividendYield: number;
  volatility: number;
  creditSpread: number;
  settlementDays: number;
  redemption: number;
  frequency: string;
  dayCounter: string;
  calendar: string;
  exerciseStyle: 'AMERICAN' | 'EUROPEAN' | string;
  treeType: string;
  timeSteps: number;
  spotPoints: number;
  spotMin: number;
  spotMax: number;
}

export interface ConvertibleSpotPoint {
  spot: number;
  convertiblePrice: number;
  bondFloor: number;
  conversionParity: number;
}

export interface ConvertibleAnalyzeResponse {
  evaluationDate: string;
  settlementDate: string;
  maturityDate: string;
  spot: number;
  conversionRatio: number;
  conversionParity: number;
  conversionParityConvention: string;
  convertibleNpv: number;
  convertibleCleanPrice: number;
  bondFloor: number;
  bondFloorCleanPrice: number;
  premiumOverParity: number;
  premiumOverFloor: number;
  engine: string;
  treeType: string;
  exerciseStyle: string;
  timeSteps: number;
  profile: ConvertibleSpotPoint[];
  elapsedMs: number;
}

export interface CallabilitySpec {
  date: string;
  type: 'CALL' | 'PUT' | string;
  price: number;
  priceType: 'CLEAN' | 'DIRTY' | string;
}

export interface CallableAnalyzeRequest {
  evaluationDate: string;
  issueDate: string;
  maturityDate: string;
  couponRate: number;
  discountRate: number;
  hullWhiteMeanReversion: number;
  hullWhiteVolatility: number;
  settlementDays: number;
  faceAmount: number;
  redemption: number;
  frequency: string;
  dayCounter: string;
  curveDayCounter: string;
  calendar: string;
  businessDayConvention: string;
  compounding: string;
  oasFrequency: string;
  marketCleanPrice: number;
  durationBump: number;
  timeSteps: number;
  yieldPoints: number;
  yieldMin: number;
  yieldMax: number;
  callSchedule: CallabilitySpec[];
}

export interface CallableYieldPoint {
  yield: number;
  callableCleanPrice: number;
  optionFreeCleanPrice: number;
}

export interface CallableAnalyzeResponse {
  evaluationDate: string;
  settlementDate: string;
  maturityDate: string;
  modelCleanPrice: number;
  modelDirtyPrice: number;
  accruedAmount: number;
  optionFreeCleanPrice: number;
  optionValue: number;
  marketCleanPrice: number;
  oas: number;
  oasBps: number;
  effectiveDuration: number;
  effectiveConvexity: number;
  durationBump: number;
  hullWhiteMeanReversion: number;
  hullWhiteVolatility: number;
  discountRate: number;
  callPriceLevel: number | null;
  engine: string;
  shortRateModel: string;
  oasCompounding: string;
  oasFrequency: string;
  timeSteps: number;
  yieldProfile: CallableYieldPoint[];
  elapsedMs: number;
}

export interface HybridBondPreset<T> {
  id: string;
  name: string;
  description: string;
  request: T;
}

export interface HybridBondPresets {
  convertibles: HybridBondPreset<ConvertibleAnalyzeRequest>[];
  callables: HybridBondPreset<CallableAnalyzeRequest>[];
}

export type VolMode = 'ATM_MATRIX' | 'CONSTANT';

export type SwaptionVolatilityType = 'NORMAL' | 'SHIFTED_LOGNORMAL';

export type SwaptionSide = 'PAYER' | 'RECEIVER';

export interface SwaptionVolQuote {
  optionTenor: string;
  swapTenor: string;
  /** Decimal vol on the wire (0.0090 = 90 bp normal vol). */
  volatility: number;
}

export interface SwaptionVolSurfaceSpec {
  evaluationDate?: string | null;
  currency?: string | null;
  volatilityType?: SwaptionVolatilityType | string | null;
  interpolation?: string | null;
  dayCounter?: string | null;
  calendar?: string | null;
  businessDayConvention?: string | null;
  optionTenors?: string[] | null;
  swapTenors?: string[] | null;
  quotes?: SwaptionVolQuote[] | null;
  /** Dense row-major grid: volatilities[optionIndex][swapIndex]. */
  volatilities?: number[][] | null;
  shift?: number | null;
  shifts?: number[][] | null;
  flatExtrapolation?: boolean | null;
}

export interface EuropeanSwaptionRequest {
  evaluationDate: string;
  /** Presets omit the curve; the workbench always attaches the session curve. */
  discountCurve?: OisBootstrapRequest;
  volMode?: VolMode | string;
  volSurface?: SwaptionVolSurfaceSpec | null;
  constantVolatility?: number | null;
  optionTenor?: string | null;
  exerciseDate?: string | null;
  swapTenor: string;
  side?: SwaptionSide | string;
  notional: number;
  strike?: number | null;
  marketPremium?: number | null;
}

export interface SwaptionVolLookup {
  optionTime: number;
  swapLength: number;
  optionOnGrid: boolean;
  swapOnGrid: boolean;
  exactNode: boolean;
  interpolation: string;
  volatility: number;
  volatilityBps: number | null;
}

export interface SwaptionVolQuoteRow {
  optionTenor: string;
  swapTenor: string;
  optionTime: number;
  swapLength: number;
  volatility: number;
  volatilityBps: number | null;
  pricedCell: boolean;
}

export interface SwaptionVolProvenance {
  currency: string;
  volatilityType: SwaptionVolatilityType | string;
  interpolation: string;
  dayCounter: string;
  calendar: string;
  businessDayConvention: string;
  evaluationDate: string;
  referenceDate: string;
  maxOptionDate: string;
  maxSwapTenor: string;
  optionTenors: string[];
  swapTenors: string[];
  gridSize: number;
  flatExtrapolation: boolean;
  shift: number | null;
  shiftMatrix: boolean;
  volReused: boolean;
  lookup: SwaptionVolLookup;
  quotes: SwaptionVolQuoteRow[];
}

export interface SwaptionCashFlowRow {
  index: number;
  paymentDate: string;
  accrualStart: string | null;
  accrualEnd: string | null;
  type: 'FIXED' | 'OVERNIGHT' | string;
  rate: number | null;
  amount: number;
  discountFactor: number;
  presentValue: number;
}

export interface EuropeanSwaptionResponse {
  evaluationDate: string;
  side: string;
  notional: number;
  optionTenor: string | null;
  exerciseDate: string;
  swapTenor: string;
  swapStartDate: string;
  swapMaturityDate: string;
  strike: number;
  strikeWasAtm: boolean;
  npv: number;
  underlyingSwapNpv: number;
  annuity: number;
  atmForward: number;
  /** Interpolated input vol at the ticket; not the solver result. */
  interpolatedVolatility: number;
  /** Populated when the convention is Normal. */
  interpolatedVolatilityBps: number | null;
  vega: number;
  delta: number;
  timeToExpiry: number;
  swapLength: number;
  volMode: string;
  volatilityType: string;
  engine: string;
  discountCurve: DiscountCurveSummary;
  volSurface: SwaptionVolProvenance;
  marketPremium: number | null;
  impliedVolatility: number | null;
  /** Populated when the convention is Normal. */
  impliedVolatilityBps: number | null;
  cashFlows: SwaptionCashFlowRow[];
  settlementType: string;
  settlementMethod: string;
  elapsedMs: number;
}

export interface SwaptionPreset {
  id: string;
  name: string;
  description: string;
  currency: string;
  overnightIndex: string;
  volMode: VolMode | string;
  volatilityType: SwaptionVolatilityType | string;
  request: EuropeanSwaptionRequest;
}
