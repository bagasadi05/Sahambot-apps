export interface HealthResponse {
  status?: string;
  service?: string;
  version?: string;
  syariahCount?: number;
  serverTimeWib?: string;
}

export interface RegimeResponse {
  status?: string;
  label?: string;
  exposureScale?: number;
  close?: number;
  sma50?: number;
  sma200?: number;
  gapPct?: number;
  vol20Pct?: number;
  asOf?: string;
  reason?: string;
}

export interface ScreenerItem {
  ticker: string;
  name?: string;
  sector?: string;
  board?: string;
  isSyariah: boolean;
  price?: number;
  changePercent?: number;
  asOf?: string;
  isIntradayBar?: boolean;
  verdict?: string;
  powerScore?: number;
  rawPower?: number;
  vetoCapped?: boolean;
  vetoReasons?: string[];
  entryPrice?: number;
  stopLoss?: number;
  takeProfit1?: number;
  rsIhsg20d?: number;
  netRiskReward?: number;
  candlePattern?: string;
  probTpPct?: number;
  probSlPct?: number;
  expectedR?: number;
  sparklinePrices?: number[];
}

export interface ScreenerResponse {
  updatedAt?: string;
  regime?: string;
  items: ScreenerItem[];
}

export interface PillarScores {
  trendMtf: number;
  momentum: number;
  bandarmologi: number;
  fundamental?: number | null;
  riskReward: number;
  dominantSignal?: string;
}

export interface TripleBarrierForecast {
  horizonDays: number;
  probTpPct: number;
  probSlPct: number;
  probTimeoutPct: number;
  expectedR: number;
  rawSampleCount: number;
  medianResolveDays: number;
  matchTier?: string;
  confidenceTier?: string;
}

export interface LevelsDto {
  swingSupport?: number;
  swingResistance?: number;
  poc60d?: number;
  entryPullbackMa20?: number;
  sl1xAtr?: number;
  tp1?: number;
  tp2?: number;
  bepAfterTp1?: number;
  trailingStopChandelier?: number;
  netRiskRewardRatio?: number;
  arbLimitPct?: number;
  arbGapRisk?: boolean;
  tripleBarrier?: TripleBarrierForecast;
}

export interface CandleDto {
  timestamp: string;
  open?: number;
  high?: number;
  low?: number;
  close?: number;
  volume?: number;
  sma20?: number;
  sma50?: number;
  vwap20?: number;
  rsi14?: number;
}

export interface StockDetailResponse {
  ticker: string;
  name?: string;
  sector?: string;
  board?: string;
  isSyariah: boolean;
  asOf?: string;
  isIntradayBar?: boolean;
  price?: number;
  changePercent?: number;
  powerScore?: {
    pct?: number;
    rawPower?: number;
    rating?: string;
    vetoCapped?: boolean;
    vetoReasons?: string[];
  };
  pillarScores?: PillarScores;
  cek?: {
    verdict?: string;
    points?: number;
    bullPoints?: string[];
    bearPoints?: string[];
    warnings?: string[];
  };
  levels?: LevelsDto;
  fundamental?: {
    per?: number;
    pbv?: number;
    roePct?: number;
    derRatio?: number;
    dividendYieldPct?: number;
    npmPct?: number;
    scorePct?: number;
  };
  multiTimeframe?: {
    weeklyTrend?: string;
    dailyTrend?: string;
    alignment?: string;
    alignmentLabel?: string;
  };
  oscillators?: {
    adx14?: number;
    stochK?: number;
    stochZone?: string;
    isBollingerSqueeze?: boolean;
    candlePattern?: string;
  };
  bandarmologi?: {
    phase?: string;
    vwap20?: number;
    cmf20?: number;
    volumeSpikeRatio?: number;
  };
  candles: CandleDto[];
}

export interface StockbitBrokerRow {
  code: string;
  lots: number;
  value: number;
  avgPrice?: number;
  type?: string;
}

export interface StockbitEnrichment {
  ticker: string;
  available: boolean;
  reason?: string;
  bandar?: {
    sessionDate?: string;
    brokerAccDist?: string;
    top1AccDist?: string;
    top3AccDist?: string;
    top5AccDist?: string;
    totalBuyer?: number;
    totalSeller?: number;
    average?: number;
    netForeignValue?: number;
    brokersBuy?: StockbitBrokerRow[];
    brokersSell?: StockbitBrokerRow[];
  };
  orderbook?: {
    lastPrice?: number;
    ara?: number;
    arb?: number;
    netForeign?: number;
    bids?: Array<{ price: number; volume: number }>;
    offers?: Array<{ price: number; volume: number }>;
  };
  overlayWarning?: string;
}

export interface ForensicFundamental {
  ticker: string;
  sector?: string;
  dataStatus?: string;
  availableMetricsCount: number;
  totalMetricsCount: number;
  ocfToNetIncomeRatio?: number;
  interestCoverageRatio?: number;
  netDebtToEbitda?: number;
  roePct?: number;
  per?: number;
  pbv?: number;
  sectorMedianPer?: number;
  relativePerDiscountPct?: number;
}

export interface StockCalendarEvents {
  ticker: string;
  dataStatus?: string;
  exDividendDate?: string;
  dividendDate?: string;
  earningsDateStart?: string;
  corporateActions?: Array<{
    type?: string;
    title?: string;
    date?: string;
    severity?: string;
  }>;
}

export interface MlShadowRankingItem {
  ticker: string;
  signalDate?: string;
  csRankPct: number;
  beatIhsgProbPct: number;
  shadowTier: string;
  v1Decision?: string;
  catalystVerdict?: string;
}

export interface MlShadowRankingsResponse {
  status: string;
  signalDate?: string;
  count: number;
  rankings: MlShadowRankingItem[];
}

export interface MlShadowTickerResponse {
  status: string;
  ticker: string;
  prediction?: {
    signalDate?: string;
    csRankPct: number;
    beatIhsgProbPct: number;
    shadowTier: string;
    topDrivers?: Array<{ label: string; direction: string; impact: number }>;
  };
  catalystAudit?: {
    verdict: string;
    confidencePct: number;
    sentimentBias: string;
    bullPoints?: string[];
    bearPoints?: string[];
    riskFlags?: string[];
    catalystSummary?: string;
  };
}

export interface AlphaLiveProgress {
  status: string;
  contract_version?: string;
  distinct_live_days: number;
  distinct_live_tickers: number;
  paper_portfolio_active: number;
  target_1_pillar_calibration?: {
    goal_effective_n: number;
    raw_collected: number;
    effective_mature: number;
    pct_complete: number;
    est_ready_date_wib?: string;
  };
  target_2_decision_edge?: {
    goal_effective_n: number;
    raw_collected: number;
    effective_mature: number;
    pct_complete: number;
  };
}

export interface AlphaWarehouseStatus {
  broker_snapshots: number;
  daily_extremes_days: number;
  foreign_flow_rows: number;
  broker_flow_rows: number;
  macro_rows: number;
  news_sentiment_rows: number;
  fca_flagged_count: number;
  active_arb_rule?: { arb_pct: number };
  stockbit_cron_session?: {
    configured: boolean;
    refreshValid: boolean;
    refreshRemainingHours?: number;
    needsRenewalSoon: boolean;
  };
}

export interface ShadowV2Report {
  status: string;
  primaryExitRule?: string;
  engines: Record<
    string,
    {
      engineVersion: string;
      distinctTradingDays: number;
      liveEvaluation?: {
        matureRows: number;
        meanRankIc?: number;
        matureTopAlphaTrades: number;
        topAlphaHold20WinRatePct?: number;
        topAlphaHold20MeanRetPct?: number;
        topAlphaHold20ProfitFactor?: number;
      };
    }
  >;
  headToHeadLive?: Record<
    string,
    {
      matureRows: number;
      meanRankIc?: number;
      topAlphaHold20MeanRetPct?: number;
    }
  >;
}

export interface PostFreezeReadiness {
  status: string;
  readyForPostFreezePromotion: boolean;
  recommendedExitStandard?: string;
  promotionChecks: Array<{
    id: string;
    label: string;
    passed: boolean;
    current?: number | null;
    target?: number | null;
  }>;
  mlV3WarehouseReadiness?: {
    readyToTrain: boolean;
    minTradingDaysRequired: number;
    minFundamentalDaysRequired: number;
    minMatureSamplesRequired: number;
    estimatedTradingDaysRemaining: number;
    matureMlShadowRows: number;
    featureCount: number;
    coverageDays?: {
      brokerFlow: number;
      foreignFlow: number;
      marketExtremes: number;
      fundamentals: number;
    };
  };
}

export interface AiCompactBrief {
  verdict: string;
  confidencePct: number;
  plan: string;
  bulls: string[];
  risks: string[];
  model?: string;
}

export interface PortfolioPosition {
  id: string;
  ticker: string;
  name: string;
  isSyariah: boolean;
  status: 'OPEN' | 'MATCHED';
  orderValidity: 'DAY' | 'GTC';
  lots: number;
  entryPrice: number;
  stopLoss: number;
  takeProfit1: number;
  orderDateWib: string;
  lastPrice?: number;
  notes?: string;
  createdAt: number;
}

export interface RealizedTrade {
  id: string;
  ticker: string;
  name: string;
  isSyariah: boolean;
  lots: number;
  entryPrice: number;
  exitPrice: number;
  buyCostIdr: number;
  sellProceedsNetIdr: number;
  realizedPnlIdr: number;
  realizedPnlPct: number;
  buyDateWib: string;
  sellDateWib: string;
  closedAt: number;
}

export interface PriceAlarm {
  id: string;
  ticker: string;
  condition: 'ABOVE' | 'BELOW';
  targetPrice: number;
  isActive: boolean;
  triggeredAt?: number;
  createdAt: number;
}

export interface LiteSettings {
  baseUrl: string;
  apiKey: string;
  syariahOnly: boolean;
  capitalIdr: number;
  riskPct: number;
  hideBalance: boolean;
  theme: 'dark' | 'light';
}
