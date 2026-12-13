export type ProtocolKind =
  | "kamino"
  | "save"
  | "jupiter-perps"
  | "hyperliquid"
  | "raydium-lp"
  | "orca-lp"
  | "nft-sol"
  | "nft-opensea"
  | "solana-wallet";
export type PositionSide = "long" | "short" | "lending" | "lp" | "nft" | "spot";
export type RiskLevel = "SAFE" | "WATCH" | "WARNING" | "CRITICAL";

export interface CoinGeckoTokenRisk {
  mint: string;
  symbol: string;
  priceUsd: number;
  priceChange24hPct: number;
  realizedVol24hPct: number;
  anomalousTradesCount: number;
  largestSellTvlPct: number;
  poolAddress: string | null;
  poolReserveUsd: number;
  whaleWarning: string | null;
  sparkline: number[];
}

export interface MonitoredPosition {
  id: string;
  protocol: ProtocolKind;
  protocolLabel: string;
  marketLabel: string;
  side: PositionSide;
  isLiveOnchain: boolean;
  collateralSymbol: string;
  collateralMint: string;
  marketSymbol: string;
  marketMint: string;
  sizeUsd: number;
  collateralUsd: number;
  debtUsd: number;
  leverage: number;
  entryPriceUsd: number;
  markPriceUsd: number;
  liquidationPriceUsd: number;
  pnlUsd: number;
  pnlPct: number;
  /** Kamino lending health factor (>1.0 safe) or derived ratio for perps */
  healthFactor: number;
  /** Exact % price move required to hit liquidation */
  distanceToLiqPct: number;
  /** Number of 24h volatility standard deviations away (powered by CoinGecko OHLCV) */
  sigmaToLiq: number;
  /** 0 (liquidated) to 100 (very safe) — directly drives Android Notification Progress Bar */
  progressScore: number;
  riskLevel: RiskLevel;
  rescueUrl: string;
  rescueLabel: string;
  coingeckoRisk: CoinGeckoTokenRisk | null;
  updatedAt: string;
  /** Kamino lending structured telemetry */
  currentLtvPct?: number;
  liquidationLtvPct?: number;
  borrowLimitUsd?: number;
  borrowSymbol?: string;
  /** Magic Eden active NFT listing structured telemetry (ONLY listed NFTs) */
  listedPriceSol?: number;
  floorPriceSol?: number;
  spreadToFloorPct?: number;
  nftMint?: string;
  collectionName?: string;
}

export interface WalletSnapshot {
  wallet: string;
  fetchedAt: string;
  apiTier: "demo" | "pro";
  positions: MonitoredPosition[];
  mostAtRisk: MonitoredPosition | null;
  overallProgress: number;
  overallRisk: RiskLevel;
  notificationTitle: string;
  notificationBody: string;
  endpointsUsed: string[];
}

export interface LiquidationAlertEvent {
  alertId: string;
  wallet: string;
  positionId: string;
  protocolLabel: string;
  marketLabel: string;
  severity: "WARNING" | "CRITICAL";
  title: string;
  body: string;
  progressScore: number;
  distanceToLiqPct: number;
  sigmaToLiq: number;
  rescueUrl: string;
  createdAt: string;
}
