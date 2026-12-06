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

export interface Ir01Bucket {
  tenor: string;
  ir01: number;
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
  /** +1bp continuous zero-spread IR01 on settlementValue (distinct from quoteBump). */
  ir01: number;
  /** Key-rate IR01 buckets on OIS; null in FLAT mode. */
  bucketedIr01: Ir01Bucket[] | null;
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
  /** +1bp continuous zero-spread IR01 on NPV (USD). */
  ir01: number;
  /** Key-rate IR01 buckets (12 tenors). */
  bucketedIr01: Ir01Bucket[] | null;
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

export type CdsCreditMode = 'PAR_SPREADS' | 'FLAT_HAZARD';

export type CdsSide = 'BUY_PROTECTION' | 'SELL_PROTECTION';

export type CdsQuoteConvention = 'STANDARD_UPFRONT' | 'PAR_SPREAD';

export type CdsEngine = 'ISDA' | 'MIDPOINT';

export type CdsDateGenerationRule = 'CDS' | 'CDS2015';

export interface CdsPillar {
  tenor: string;
  /** Decimal par spread (0.0090 = 90 bp). */
  parSpread: number;
}

export interface CdsCreditCurveSpec {
  currency?: string | null;
  recoveryRate?: number | null;
  dayCounter?: string | null;
  interpolation?: string | null;
  /** Required and non-empty in PAR_SPREADS mode; ignored for FLAT_HAZARD. */
  pillars?: CdsPillar[] | null;
}

export interface CdsSingleNameRequest {
  evaluationDate: string;
  /** Presets omit the curve; the workbench always attaches the session curve. */
  discountCurve?: OisBootstrapRequest | null;
  creditMode?: CdsCreditMode | string;
  creditCurve?: CdsCreditCurveSpec | null;
  flatHazardRate?: number | null;
  side?: CdsSide | string;
  notional: number;
  tenor?: string | null;
  maturityDate?: string | null;
  runningCoupon?: number | null;
  upfront?: number | null;
  quoteConvention?: CdsQuoteConvention | string;
  recoveryRate?: number | null;
  engine?: CdsEngine | string;
  dateGenerationRule?: CdsDateGenerationRule | string;
}

export interface CdsDiscountCurveSummary {
  currency: string;
  overnightIndex: string;
  interpolation: string;
  interpolatorTrait: string;
  evaluationDate: string;
  referenceDate: string;
  curveEnd: string;
  settlementDays: number;
  curveDayCounter: string;
  curveReused: boolean;
}

export interface CdsCreditCurveSummary {
  creditMode: string;
  currency: string;
  recoveryRate: number;
  interpolation: string;
  dayCounter: string;
  evaluationDate: string;
  referenceDate: string;
  /** Null for an unbounded flat hazard. */
  curveEnd: string | null;
  pillarCount: number;
  flatHazardRate: number | null;
  creditCurveReused: boolean;
}

export interface CdsPillarRow {
  tenor: string;
  parSpread: number;
}

export interface CdsHazardNode {
  date: string;
  hazardRate: number;
}

export interface CdsCashFlowRow {
  index: number;
  paymentDate: string;
  type: 'PREMIUM' | 'UPFRONT' | 'ACCRUAL_REBATE' | string;
  amount: number;
  discountFactor: number;
  survivalProbability: number;
  presentValue: number;
}

export interface CdsSingleNameResponse {
  evaluationDate: string;
  side: string;
  notional: number;
  tenor: string | null;
  maturityDate: string;
  runningCoupon: number;
  upfront: number;
  quoteConvention: string;
  recoveryRate: number;
  /** Human label from the service: "ISDA" or "Mid-point". */
  engine: string;
  dateGenerationRule: string;

  npv: number;
  fairSpread: number;
  fairUpfront: number;
  couponLegNpv: number;
  defaultLegNpv: number;
  upfrontNpv: number;
  accrualRebateNpv: number;
  riskyPv01: number;
  /** Null in FLAT_HAZARD mode: there is no par-spread pillar to bump. */
  cs01: number | null;
  conventionalSpread: number | null;

  discountCurve: CdsDiscountCurveSummary;
  creditCurve: CdsCreditCurveSummary;
  pillars: CdsPillarRow[];
  hazardNodes: CdsHazardNode[];
  cashFlows: CdsCashFlowRow[];
  elapsedMs: number;
}

export interface CdsPreset {
  id: string;
  name: string;
  description: string;
  currency: string;
  overnightIndex: string;
  creditMode: string;
  request: CdsSingleNameRequest;
}

export type EquityTrsSide = 'RECEIVE_EQUITY' | 'PAY_EQUITY';

export type EquityTrsPaymentFrequency = 'ONCE' | 'QUARTERLY';

export interface EquityTrsEquitySpec {
  name?: string | null;
  /** Optional; defaults to the discount-curve currency and must match it. */
  currency?: string | null;
  calendar?: string | null;
  /** Required and strictly positive. */
  spot?: number | null;
  /** Required explicit decimal; 0 is valid. Forecasts the equity forward. */
  dividendYield?: number | null;
  dividendDayCounter?: string | null;
}

export interface EquityTrsRequest {
  evaluationDate: string;
  /** Presets omit the curve; the workbench always attaches the session curve. */
  discountCurve?: OisBootstrapRequest | null;
  equity?: EquityTrsEquitySpec | null;
  side?: EquityTrsSide | string;
  notional: number;
  startDate?: string | null;
  endDate?: string | null;
  tenor?: string | null;
  /** Decimal funding margin over compounded overnight (0.0035 = 35 bp). */
  margin?: number | null;
  gearing?: number | null;
  equityPaymentFrequency?: EquityTrsPaymentFrequency | string;
  fundingDayCounter?: string | null;
  paymentConvention?: string | null;
  paymentDelay?: number | null;
}

export interface EquityTrsDiscountCurveSummary {
  currency: string;
  overnightIndex: string;
  interpolation: string;
  interpolatorTrait: string;
  evaluationDate: string;
  referenceDate: string;
  curveEnd: string;
  settlementDays: number;
  curveDayCounter: string;
  curveReused: boolean;
}

export interface EquityTrsEquityProvenance {
  indexName: string;
  calendar: string;
  currency: string;
  evaluationDate: string;
  spot: number;
  dividendYield: number;
  dividendDayCounter: string;
  dividendCompounding: string;
}

export interface EquityTrsCashFlowRow {
  index: number;
  paymentDate: string;
  type: 'EQUITY' | 'FUNDING' | string;
  /** Unsigned library amount. The UI applies the ticket side in the tables. */
  amount: number;
  discountFactor: number;
  /** Unsigned library present value. */
  presentValue: number;
  periodStart: string | null;
  periodEnd: string | null;
  startLevel: number | null;
  endLevel: number | null;
}

export interface EquityTrsResponse {
  evaluationDate: string;
  side: string;
  notional: number;
  startDate: string;
  endDate: string;
  tenor: string | null;
  margin: number;
  gearing: number;
  equityPaymentFrequency: string;
  fundingDayCounter: string;
  fundingIndex: string;
  paymentConvention: string;
  paymentDelay: number;
  equityName: string;
  equityCalendar: string;
  equityCurrency: string;
  spot: number;
  dividendYield: number;
  dividendDayCounter: string;

  npv: number;
  equityLegNpv: number;
  interestRateLegNpv: number;
  /** Decimal funding margin that reprices the ticket to zero NPV. */
  fairMargin: number;
  equityStartLevel: number;
  equityEndLevel: number;
  startLevelSource: string;
  endLevelSource: string;
  impliedEquityReturn: number | null;
  /** Human label from the service: "Discounting". */
  engine: string;

  discountCurve: EquityTrsDiscountCurveSummary;
  equity: EquityTrsEquityProvenance;
  equityCashFlows: EquityTrsCashFlowRow[];
  fundingCashFlows: EquityTrsCashFlowRow[];
  elapsedMs: number;
}

export interface EquityTrsPreset extends PresetItem<EquityTrsRequest> {
  currency: string;
  overnightIndex: string;
}

export type XccySide = 'PAY_FOREIGN' | 'PAY_DOMESTIC';

export type XccyMode = 'CONSTANT_NOTIONAL' | 'MARK_TO_MARKET';

export interface XccyRequest {
  evaluationDate: string;
  /** Presets omit the domestic curve; the workbench attaches the session curve. */
  domesticCurve?: OisBootstrapRequest | null;
  /** Standalone EUR ESTR demo OIS curve, not a cross-currency implied discount. */
  foreignCurve?: OisBootstrapRequest | null;
  /** Required strictly positive USD per EUR spot. */
  fxSpot?: number | null;
  fxQuoteConvention?: string;
  side?: XccySide | string;
  /** CONSTANT_NOTIONAL (default when omitted) or MARK_TO_MARKET (USD resets). */
  mode?: XccyMode | string;
  domesticNotional?: number | null;
  /** Omitted means the service derives it as domesticNotional / fxSpot. */
  foreignNotional?: number | null;
  tenor?: string | null;
  /** Never sent by the workbench; the service locks the start to spot T+2. */
  startDate?: string | null;
  endDate?: string | null;
  /** Decimal EUR basis spread (-0.0025 = -25 bp). */
  foreignSpread?: number | null;
  domesticSpread?: number | null;
  gearing?: number | null;
}

export interface XccyCurveProvenance {
  currency: string;
  overnightIndex: string;
  interpolation: string;
  interpolatorTrait: string;
  evaluationDate: string;
  referenceDate: string;
  curveEnd: string;
  settlementDays: number;
  curveDayCounter: string;
  curveReused: boolean;
  fxSpot: number;
  fxQuoteConvention: string;
}

export interface XccyCashFlowRow {
  index: number;
  paymentDate: string;
  type: 'INTEREST' | 'NOTIONAL_EXCHANGE' | string;
  currency: string;
  /** Signed API amount; the pay leg's initial exchange is negative. */
  amount: number;
  discountFactor: number;
  presentValue: number;
  presentValueUsd: number;
}

export interface XccyFxResetRow {
  index: number;
  /** Fixing date of the projected USD reset. */
  resetDate: string;
  valueDate: string;
  /** Projected FX rate in USD per EUR. */
  fxRate: number;
  /** Reset USD notional for the following period. */
  notionalUsd: number;
}

export interface XccyResponse {
  evaluationDate: string;
  side: string;
  domesticNotional: number;
  foreignNotional: number;
  startDate: string;
  endDate: string;
  tenor: string | null;
  foreignSpread: number;
  domesticSpread: number;
  gearing: number;
  fxSpot: number;
  fxQuoteConvention: string;
  domesticCurrency: string;
  foreignCurrency: string;
  domesticIndex: string;
  foreignIndex: string;

  npv: number;
  payLegNpvUsd: number;
  receiveLegNpvUsd: number;
  payLegNpvInCcy: number;
  receiveLegNpvInCcy: number;
  /** Decimal rate; multiply by 10,000 for the fair EUR basis in bp. */
  fairForeignSpread: number;
  /** Decimal rate; multiply by 10,000 for the fair USD basis in bp. */
  fairDomesticSpread: number;
  /** Human label from the service: "Discounting" or "Discounting MtM". */
  engine: string;
  mode: XccyMode | string;
  /** "DOMESTIC" in mark-to-market mode; null in constant-notional mode. */
  resettableLeg?: string | null;
  fxResetFixingDays?: number | null;
  /** Empty in constant-notional mode. */
  fxResets?: XccyFxResetRow[] | null;

  domesticCurve: XccyCurveProvenance;
  foreignCurve: XccyCurveProvenance;
  payLegCashFlows: XccyCashFlowRow[];
  receiveLegCashFlows: XccyCashFlowRow[];
  elapsedMs: number;
  /** USD IR01 per +1bp on USD SOFR (USD). */
  usdIr01: number;
  /** EUR IR01 per +1bp on EUR ESTR (USD). */
  eurIr01: number;
  /** FX delta per +1% relative spot (USD). */
  fxDeltaUsd: number;
  /** USD SOFR key-rate IR01 buckets. */
  usdBucketedIr01: Ir01Bucket[];
  /** EUR ESTR key-rate IR01 buckets. */
  eurBucketedIr01: Ir01Bucket[];
}

export interface XccyPreset extends PresetItem<XccyRequest> {
  domesticCurrency: string;
  domesticOvernightIndex: string;
  foreignCurrency: string;
  foreignOvernightIndex: string;
}

export type FxForwardSide = 'BUY_EUR' | 'SELL_EUR';

export interface FxForwardRequest {
  evaluationDate: string;
  /** Presets omit the USD curve; the workbench attaches the session curve. */
  usdCurve?: OisBootstrapRequest | null;
  /** Standalone EUR ESTR demo OIS curve, not a cross-currency implied discount. */
  eurCurve?: OisBootstrapRequest | null;
  /** Required strictly positive USD per EUR spot. */
  fxSpot?: number | null;
  fxQuoteConvention?: string;
  /** BUY_EUR = buy EUR / sell USD (default); SELL_EUR = sell EUR / buy USD. */
  side?: FxForwardSide | string;
  usdNotional?: number | null;
  /** Omitted means the service derives it as usdNotional / contractedForward. */
  eurNotional?: number | null;
  tenor?: string | null;
  /** Never sent by the workbench; the service locks spot T+2 + tenor. */
  valueDate?: string | null;
  /** Required strictly positive contracted outright in USD per EUR. */
  contractedForward?: number | null;
}

export interface FxForwardCurveProvenance {
  currency: string;
  overnightIndex: string;
  interpolation: string;
  interpolatorTrait: string;
  evaluationDate: string;
  referenceDate: string;
  curveEnd: string;
  settlementDays: number;
  curveDayCounter: string;
  curveReused: boolean;
}

export interface FxForwardFxProvenance {
  sourceCurrency: string;
  targetCurrency: string;
  quote: string;
  spot: number;
  quoteConvention: string;
  spotDate: string;
  valueDate: string;
}

export interface FxForwardDeliveryRow {
  index: number;
  currency: string;
  direction: 'PAY' | 'RECEIVE' | string;
  notional: number;
  valueDate: string;
  discountFactor: number;
  presentValue: number;
  presentValueUsd: number;
}

export interface FxForwardResponse {
  evaluationDate: string;
  side: string;
  sideLabel: string;
  usdNotional: number;
  eurNotional: number;
  spotDate: string;
  valueDate: string;
  tenor: string;
  fxSpot: number;
  fxQuoteConvention: string;
  contractedForward: number;
  fairForward: number;
  /** (fairForward - fxSpot) * 10,000, signed EURUSD pips. */
  forwardPoints: number;
  usdCurrency: string;
  eurCurrency: string;

  /** Book NPV in USD from the official target-currency value. */
  npvUsd: number;
  /** Source-currency NPV in EUR. */
  npvEur: number;
  /** Human label from the service: "Discounting". */
  engine: string;

  usdCurve: FxForwardCurveProvenance;
  eurCurve: FxForwardCurveProvenance;
  fx: FxForwardFxProvenance;
  deliveries: FxForwardDeliveryRow[];
  elapsedMs: number;
  /** FX delta per +1% relative spot on book NPV (USD). */
  fxDeltaUsd: number;
}

export interface FxForwardPreset extends PresetItem<FxForwardRequest> {
  usdCurrency: string;
  usdOvernightIndex: string;
  eurCurrency: string;
  eurOvernightIndex: string;
}

export type FxSwapSide =
  | 'BUY_EUR_NEAR_SELL_EUR_FAR'
  | 'SELL_EUR_NEAR_BUY_EUR_FAR';

export interface FxSwapRequest {
  evaluationDate: string;
  /** Presets omit the USD curve; the workbench attaches the session curve. */
  usdCurve?: OisBootstrapRequest | null;
  /** Standalone EUR ESTR demo OIS curve, not a cross-currency implied discount. */
  eurCurve?: OisBootstrapRequest | null;
  /** Required strictly positive USD per EUR spot. */
  fxSpot?: number | null;
  fxQuoteConvention?: string;
  /** Default BUY_EUR_NEAR_SELL_EUR_FAR; the opposite code flips both legs. */
  side?: FxSwapSide | string;
  /** EUR source notional, the primary ticket size. */
  eurNotional?: number | null;
  /** Required strictly positive near outright in USD per EUR. */
  nearOutright?: number | null;
  /** Points-primary far input in signed EURUSD pips; default 0. */
  farPoints?: number | null;
  /** Explicit far outright override; when present it wins. */
  farOutright?: number | null;
  /** Closed far-tenor list; defaults to 3M. */
  farTenor?: string | null;
}

export interface FxSwapCurveProvenance {
  currency: string;
  overnightIndex: string;
  interpolation: string;
  interpolatorTrait: string;
  evaluationDate: string;
  referenceDate: string;
  curveEnd: string;
  settlementDays: number;
  curveDayCounter: string;
  curveReused: boolean;
}

export interface FxSwapFxProvenance {
  sourceCurrency: string;
  targetCurrency: string;
  quote: string;
  spot: number;
  quoteConvention: string;
  spotDate: string;
  nearDate: string;
  farDate: string;
}

export interface FxSwapDeliveryRow {
  index: number;
  leg: 'NEAR' | 'FAR' | string;
  currency: string;
  direction: 'PAY' | 'RECEIVE' | string;
  notional: number;
  valueDate: string;
  discountFactor: number;
  presentValue: number;
  presentValueUsd: number;
}

export interface FxSwapResponse {
  evaluationDate: string;
  side: string;
  sideLabel: string;
  eurNotional: number;
  nearUsdNotional: number;
  farUsdNotional: number;
  spotDate: string;
  nearDate: string;
  farDate: string;
  farTenor: string;
  fxSpot: number;
  fxQuoteConvention: string;
  contractedNearOutright: number;
  contractedFarOutright: number;
  /** (contractedFar - contractedNear) * 10,000, signed EURUSD pips. */
  contractedSwapPoints: number;
  fairNearOutright: number;
  fairFarOutright: number;
  /** (fairFar - fairNear) * 10,000, signed EURUSD pips. */
  fairSwapPoints: number;
  usdCurrency: string;
  eurCurrency: string;

  /** Book NPV in USD: the sum of both legs' official target-currency values. */
  npvUsd: number;
  /** Source-currency NPV in EUR: the sum of both legs' official values. */
  npvEur: number;
  nearPvUsd: number;
  farPvUsd: number;
  nearPvEur: number;
  farPvEur: number;
  /** Human label from the service: "Discounting × 2". */
  engine: string;

  usdCurve: FxSwapCurveProvenance;
  eurCurve: FxSwapCurveProvenance;
  fx: FxSwapFxProvenance;
  deliveries: FxSwapDeliveryRow[];
  disclaimer: string;
  elapsedMs: number;
  /** FX delta per +1% relative spot on book NPV (USD). */
  fxDeltaUsd: number;
}

export interface FxSwapPreset extends PresetItem<FxSwapRequest> {
  usdCurrency: string;
  usdOvernightIndex: string;
  eurCurrency: string;
  eurOvernightIndex: string;
}

export type SofrCapFloorType = 'CAP' | 'FLOOR';

export type SofrCapFloorSide = 'BUY' | 'SELL';

export type SofrCapFloorStrikeSource =
  | 'EXPLICIT'
  | 'ATM_PLUS_100BP'
  | 'ATM_MINUS_100BP';

/**
 * Spot-starting USD SOFR compounded Cap/Floor ticket. The current design
 * wraps each official overnight-indexed coupon in a naked capped/floored
 * coupon priced by the Black compounding overnight pricer; it is not a
 * classic Ibor CapFloor.
 *
 * `usdCurve` is required by the service but omitted from the curated preset,
 * which the web ticket attaches from the Yield Curves session. `strike` is
 * omitted when the ticket uses the ATM +/- 100 bp default.
 */
export interface SofrCapFloorRequest {
  evaluationDate: string;
  type: SofrCapFloorType;
  side: SofrCapFloorSide;
  notional: number;
  /** Closed list: 1Y, 2Y, 3Y, 5Y, 7Y, 10Y. */
  tenor: string;
  /** Absolute strike as a decimal rate. Omit for ATM +/- 100 bp. */
  strike?: number;
  /** Flat Black (shifted-lognormal) optionlet vol as a decimal, not live. */
  flatVol: number;
  usdCurve?: OisBootstrapRequest;
}

export interface SofrCapFloorCurveProvenance {
  currency: string;
  overnightIndex: string;
  interpolation: string;
  interpolatorTrait: string;
  evaluationDate: string;
  referenceDate: string;
  curveEnd: string;
  settlementDays: number;
  curveDayCounter: string;
  curveReused: boolean;
}

export interface SofrCapFloorVolatilityProvenance {
  flatVol: number;
  /** Human label from the service: "Black". */
  model: string;
  /** Human label from the service: "SHIFTED_LOGNORMAL". */
  volatilityType: string;
  displacement: number;
  live: boolean;
  note: string;
}

export interface SofrCapFloorCashFlowRow {
  index: number;
  paymentDate: string;
  accrualStart: string;
  accrualEnd: string;
  fixingDate: string;
  rate: number;
  discountFactor: number;
  /** Buy-perspective PV. Sell flips only headline NPV and premium. */
  presentValue: number;
}

export interface SofrCapFloorResponse {
  evaluationDate: string;
  type: SofrCapFloorType;
  side: SofrCapFloorSide;
  notional: number;
  tenor: string;
  startDate: string;
  endDate: string;
  /** ATM rate from CashFlows.atmRate on the uncapped overnight leg. */
  atmRate: number;
  /** Absolute strike actually used by the naked optionlet coupons. */
  strike: number;
  strikeSource: SofrCapFloorStrikeSource;
  flatVol: number;
  /** Exact engine label: Black compounding overnight (experimental). */
  engine: string;
  /** NPV in USD. Sell flips the sign. */
  npvUsd: number;
  /** npvUsd / notional * 10,000. */
  premiumBp: number;
  conventions: string;
  usdCurve: SofrCapFloorCurveProvenance;
  volatility: SofrCapFloorVolatilityProvenance;
  cashFlows: SofrCapFloorCashFlowRow[];
  disclaimer: string;
  elapsedMs: number;
  /** +1bp continuous zero-spread IR01 on signed headline NPV (USD). */
  ir01: number;
  /** Key-rate IR01 buckets on signed NPV. */
  bucketedIr01: Ir01Bucket[] | null;
}

export interface SofrCapFloorPreset extends PresetItem<SofrCapFloorRequest> {
  currency: string;
  overnightIndex: string;
  demoFlatVol: number;
}

export type NdfSide = 'BUY_USD' | 'SELL_USD';

export type NdfPair = 'USD/CNY' | 'USD/KRW' | 'USD/TWD' | 'USD/BRL';

/**
 * Cash-settled USD NDF ticket for USD/CNY, USD/KRW, USD/TWD or USD/BRL.
 * Spot and NDF outrights are quote currency per USD for the selected pair.
 * The workbench attaches the USD SOFR session and never copies curve pillars
 * from the preset. EUR is not required. Omitted pair defaults to USD/CNY.
 */
export interface NdfRequest {
  evaluationDate: string;
  /** Preset embeds a demo USD curve for API/Swagger; workbench replaces with session. */
  usdCurve?: OisBootstrapRequest | null;
  pair?: NdfPair | string | null;
  settlementCurrency?: string | null;
  quoteConvention?: string | null;
  /** Required strictly positive quote-currency-per-USD spot. */
  fxSpot?: number | null;
  /** Required strictly positive contracted NDF outright in quote currency per USD. */
  contractedNdf?: number | null;
  /** Required strictly positive market NDF outright in quote currency per USD. */
  marketNdf?: number | null;
  side?: NdfSide | string;
  usdNotional?: number | null;
  tenor?: string | null;
  /** Never sent by the workbench; the service locks spot T+2 + tenor. */
  valueDate?: string | null;
  fixingLagDays?: number | null;
}

export interface NdfCurveProvenance {
  currency: string;
  overnightIndex: string;
  interpolation: string;
  interpolatorTrait: string;
  evaluationDate: string;
  referenceDate: string;
  curveEnd: string;
  settlementDays: number;
  curveDayCounter: string;
  curveReused: boolean;
}

export interface NdfSettlementRow {
  index: number;
  fixingDate: string;
  valueDate: string;
  contractedNdf: number;
  marketNdf: number;
  settlementAmountUsd: number;
}

export interface NdfResponse {
  evaluationDate: string;
  pair: string;
  settlementCurrency: string;
  quoteConvention: string;
  side: string;
  sideLabel: string;
  usdNotional: number;
  tenor: string;
  spotDate: string;
  fixingDate: string;
  valueDate: string;
  fixingLagDays: number;
  fxSpot: number;
  contractedNdf: number;
  marketNdf: number;
  /** (contractedNdf - fxSpot) * pipScale, dimensionless pip count. */
  contractedPoints: number;
  /** (marketNdf - fxSpot) * pipScale, dimensionless pip count. */
  marketPoints: number;
  npvUsd: number;
  undiscountedSettlementUsd: number;
  usdDiscountFactor: number;
  /** Exact engine label: "Cash Settlement". */
  engine: string;
  usdCurve: NdfCurveProvenance;
  settlements: NdfSettlementRow[];
  elapsedMs: number;
  /** FX delta per +1% relative market NDF on book NPV (USD). */
  fxDeltaUsd: number;
  /** Parallel USD IR01 per +1bp continuous zero spread. */
  ir01: number;
  /** Pair pip scale (CNY/BRL 10000, TWD 1000, KRW 100). */
  pipScale: number;
  /** Human joint-calendar label. */
  calendarName: string;
  /** Optional holiday-table caveat; empty when none. */
  holidayCaveat?: string | null;
}

export interface NdfPreset extends PresetItem<NdfRequest> {
  usdCurrency: string;
  usdOvernightIndex: string;
}

export type OisCurrency = 'USD' | 'EUR';
export type OisSide = 'PAY_FIXED' | 'RECEIVE_FIXED';

/**
 * Session-curve overnight-indexed swap ticket. The workbench attaches the
 * matching USD SOFR or EUR ESTR session and never copies curve pillars from
 * the preset.
 */
export interface OisRequest {
  evaluationDate: string;
  /** Preset embeds a demo curve for API/Swagger; workbench replaces with session. */
  curve?: OisBootstrapRequest | null;
  currency: OisCurrency | string;
  side?: OisSide | string;
  notional?: number | null;
  tenor?: string | null;
  fixedRate?: number | null;
  solvePar?: boolean | null;
}

export interface OisCurveProvenance {
  currency: string;
  overnightIndex: string;
  interpolation: string;
  interpolatorTrait: string;
  evaluationDate: string;
  referenceDate: string;
  curveEnd: string;
  settlementDays: number;
  curveDayCounter: string;
  curveReused: boolean;
}

export interface OisCashFlowRow {
  index: number;
  paymentDate: string;
  accrualStart: string | null;
  accrualEnd: string | null;
  type: string;
  rate: number | null;
  amount: number;
  discountFactor: number;
  presentValue: number;
}

export interface OisResponse {
  evaluationDate: string;
  currency: string;
  overnightIndex: string;
  side: string;
  sideLabel: string;
  notional: number;
  tenor: string;
  startDate: string;
  maturityDate: string;
  fixedRate: number;
  fairRate: number;
  npv: number;
  fixedLegNpv: number;
  floatingLegNpv: number;
  /** Exact engine label: "Discounting". */
  engine: string;
  curve: OisCurveProvenance;
  fixedFrequency: string;
  floatingFrequency: string;
  fixedDayCounter: string;
  calendar: string;
  businessDayConvention: string;
  cashFlows: OisCashFlowRow[];
  disclaimer: string;
  elapsedMs: number;
  /** Parallel IR01 per +1bp continuous zero spread with frozen fixed rate. */
  ir01: number;
  /** Key-rate IR01 buckets (12 tenors). */
  bucketedIr01: Ir01Bucket[] | null;
}

export interface OisPreset extends PresetItem<OisRequest> {
  currency: string;
  overnightIndex: string;
}

/**
 * Session-curve USD SOFR compounded FRN ticket. The workbench attaches the
 * USD SOFR session and never copies curve pillars from the preset.
 */
export interface FrnRequest {
  evaluationDate: string;
  /** Preset embeds a demo curve for API/Swagger; workbench replaces with session. */
  curve?: OisBootstrapRequest | null;
  issueDate?: string | null;
  maturityDate?: string | null;
  tenor?: string | null;
  faceAmount?: number | null;
  spread?: number | null;
  solveFairSpread?: boolean | null;
  settlementDays?: number | null;
}

export interface FrnCurveProvenance {
  currency: string;
  overnightIndex: string;
  interpolation: string;
  interpolatorTrait: string;
  evaluationDate: string;
  referenceDate: string;
  curveEnd: string;
  settlementDays: number;
  curveDayCounter: string;
  curveReused: boolean;
}

export interface FrnCashFlowRow {
  index: number;
  paymentDate: string;
  accrualStart: string | null;
  accrualEnd: string | null;
  type: string;
  rate: number | null;
  amount: number;
  discountFactor: number;
  presentValue: number;
}

export interface FrnResponse {
  evaluationDate: string;
  currency: string;
  overnightIndex: string;
  issueDate: string;
  maturityDate: string;
  tenor: string;
  faceAmount: number;
  /** Applied coupon spread / margin (decimal). */
  spread: number;
  /** Fair spread that makes dirty settlement ≈ face. */
  fairSpread: number;
  /** Dirty settlement value in currency units (money NPV). */
  npv: number;
  cleanPrice: number;
  dirtyPrice: number;
  accruedAmount: number;
  /** Exact engine label: "Discounting". */
  engine: string;
  paymentFrequency: string;
  dayCounter: string;
  calendar: string;
  businessDayConvention: string;
  paymentLag: number;
  lookbackDays: number;
  lockoutDays: number;
  observationShift: boolean;
  averagingMethod: string;
  telescopicValueDates: boolean;
  curve: FrnCurveProvenance;
  cashFlows: FrnCashFlowRow[];
  disclaimer: string;
  elapsedMs: number;
  /** Parallel IR01 per +1bp continuous zero spread with frozen spread. */
  ir01: number;
  /** Key-rate IR01 buckets (12 tenors). */
  bucketedIr01: Ir01Bucket[] | null;
}

export interface FrnPreset extends PresetItem<FrnRequest> {
  currency: string;
  overnightIndex: string;
}

/**
 * Session-curve USD/EUR European FX option (Garman–Kohlhagen). The workbench
 * attaches USD SOFR + EUR ESTR sessions and never copies preset pillars.
 * Side BUY/SELL refers to the option. Volatility is absolute (e.g. 0.10).
 */
export type FxOptionType = 'CALL' | 'PUT';
export type FxOptionSide = 'BUY' | 'SELL';

export interface FxOptionRequest {
  evaluationDate: string;
  usdCurve?: OisBootstrapRequest | null;
  eurCurve?: OisBootstrapRequest | null;
  optionType?: FxOptionType | string;
  side?: FxOptionSide | string;
  tenor?: string | null;
  expiryDate?: string | null;
  deliveryDate?: string | null;
  eurNotional?: number | null;
  fxSpot?: number | null;
  strike?: number | null;
  /** Absolute Black vol (0.10 = 10%). */
  volatility?: number | null;
  fxQuoteConvention?: string | null;
}

export interface FxOptionCurveProvenance {
  currency: string;
  overnightIndex: string;
  interpolation: string;
  interpolatorTrait: string;
  evaluationDate: string;
  referenceDate: string;
  curveEnd: string;
  settlementDays: number;
  curveDayCounter: string;
  curveReused: boolean;
}

export interface FxOptionFxProvenance {
  pair: string;
  quote: string;
  spot: number;
  quoteConvention: string;
  spotDate: string;
  expiryDate: string;
  deliveryDate: string;
}

export interface FxOptionResponse {
  evaluationDate: string;
  optionType: string;
  side: string;
  sideLabel: string;
  eurNotional: number;
  impliedUsdNotional: number;
  spotDate: string;
  expiryDate: string;
  deliveryDate: string;
  tenor: string;
  fxSpot: number;
  strike: number;
  volatility: number;
  fxQuoteConvention: string;
  fairForward: number;
  moneyness: number;
  npvUsd: number;
  unitPremiumUsd: number;
  /** Scaled analytic spot delta (USD per 1.00 spot). */
  delta: number;
  /** Unscaled analytic spot delta. */
  unitDelta: number;
  gamma: number;
  /** Scaled analytic vega per 1.00 absolute vol. */
  vega: number;
  theta: number;
  rhoUsd: number;
  rhoEur: number;
  fxDeltaUsd: number;
  ir01Usd: number;
  ir01Eur: number;
  /** Exact engine label: "GarmanKohlhagen". */
  engine: string;
  usdCurve: FxOptionCurveProvenance;
  eurCurve: FxOptionCurveProvenance;
  fx: FxOptionFxProvenance;
  elapsedMs: number;
  disclaimer: string;
}

export interface FxOptionPreset extends PresetItem<FxOptionRequest> {
  usdCurrency: string;
  usdOvernightIndex: string;
  eurCurrency: string;
  eurOvernightIndex: string;
}

