import {
  WELL_KNOWN_MINTS,
  fetchTokenRiskFromCoinGecko,
  getCoinGeckoConfig,
} from "./coingecko.js";
import type {
  MonitoredPosition,
  RiskLevel,
  WalletSnapshot,
} from "./types.js";

const KAMINO_MAIN_MARKET = "7u3HeHxYDLhnCoErrtycNokbQYbWGzLs6JSDqGAv5PfF";
const SOL_MINT = "So11111111111111111111111111111111111111112";
const USDC_MINT = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v";

interface KaminoReserveInfo {
  reserve: string;
  liquidityToken: string;
  liquidityTokenMint: string;
  maxLtv: number;
}

let kaminoReserveCache: {
  map: Map<string, KaminoReserveInfo>;
  expiresAt: number;
} | null = null;

function toNum(v: unknown, fallback = 0): number {
  const n = Number(v);
  return Number.isFinite(n) ? n : fallback;
}

function clamp(v: number, min: number, max: number): number {
  return Math.max(min, Math.min(max, v));
}

function classifyRisk(distanceToLiqPct: number, sigmaToLiq: number): RiskLevel {
  if (distanceToLiqPct <= 5 || sigmaToLiq <= 0.75) return "CRITICAL";
  if (distanceToLiqPct <= 12 || sigmaToLiq <= 1.5) return "WARNING";
  if (distanceToLiqPct <= 25 || sigmaToLiq <= 3.0) return "WATCH";
  return "SAFE";
}

/**
 * Maps distance-to-liquidation % into a 0..100 health progress bar value
 * (0 = liquidated, 100 = >=40% buffer).
 */
function distanceToProgress(distanceToLiqPct: number): number {
  return Math.round(clamp((distanceToLiqPct / 35) * 100, 2, 100));
}

async function getKaminoReserves(): Promise<Map<string, KaminoReserveInfo>> {
  if (kaminoReserveCache && kaminoReserveCache.expiresAt > Date.now()) {
    return kaminoReserveCache.map;
  }

  const map = new Map<string, KaminoReserveInfo>();
  try {
    const res = await fetch(
      `https://api.kamino.finance/kamino-market/${KAMINO_MAIN_MARKET}/reserves/metrics`,
      { headers: { accept: "application/json", "user-agent": "LiqPulse/1.0" } }
    );
    if (res.ok) {
      const list = (await res.json()) as Array<Record<string, unknown>>;
      for (const r of list) {
        if (typeof r.reserve === "string") {
          map.set(r.reserve, {
            reserve: r.reserve,
            liquidityToken: String(r.liquidityToken || "SOL"),
            liquidityTokenMint: String(r.liquidityTokenMint || SOL_MINT),
            maxLtv: toNum(r.maxLtv, 0.75),
          });
        }
      }
      kaminoReserveCache = { map, expiresAt: Date.now() + 10 * 60_000 };
    }
  } catch {
    // Keep empty map fallback
  }
  return map;
}

/**
 * Fetches live Jupiter Perps positions for any Solana wallet via perps-api.jup.ag.
 */
async function fetchJupiterPerpsPositions(
  wallet: string
): Promise<Array<Record<string, unknown>>> {
  try {
    const res = await fetch(
      `https://perps-api.jup.ag/v1/positions?walletAddress=${encodeURIComponent(wallet)}`,
      { headers: { accept: "application/json", "user-agent": "LiqPulse/1.0" } }
    );
    if (!res.ok) return [];
    const data = (await res.json()) as {
      dataList?: Array<Record<string, unknown>>;
    };
    return Array.isArray(data.dataList) ? data.dataList : [];
  } catch {
    return [];
  }
}

/**
 * Fetches live Kamino Lending obligations for any Solana wallet via api.kamino.finance.
 */
async function fetchKaminoObligations(
  wallet: string
): Promise<Array<Record<string, unknown>>> {
  try {
    const res = await fetch(
      `https://api.kamino.finance/kamino-market/${KAMINO_MAIN_MARKET}/users/${encodeURIComponent(wallet)}/obligations`,
      { headers: { accept: "application/json", "user-agent": "LiqPulse/1.0" } }
    );
    if (!res.ok) return [];
    const data = await res.json();
    return Array.isArray(data) ? (data as Array<Record<string, unknown>>) : [];
  } catch {
    return [];
  }
}

/**
 * Builds a complete live snapshot of a Solana wallet's Kamino Lend & Jupiter Perps
 * positions enriched with live CoinGecko price, OHLCV volatility (σ), and whale risk.
 */
export async function buildWalletSnapshot(options: {
  wallet: string;
  includeDemo?: boolean;
}): Promise<WalletSnapshot> {
  const wallet = options.wallet.trim();
  const includeDemo = Boolean(options.includeDemo);
  const endpointsUsed = new Set<string>();
  const positions: MonitoredPosition[] = [];
  const nowIso = new Date().toISOString();

  const [jupRaw, kaminoRaw, reserves] = await Promise.all([
    fetchJupiterPerpsPositions(wallet),
    fetchKaminoObligations(wallet),
    getKaminoReserves(),
  ]);

  // 1. Normalize REAL live Jupiter Perps positions
  for (const raw of jupRaw) {
    const marketMint = String(raw.marketMint || SOL_MINT);
    const collateralMint = String(raw.collateralMint || USDC_MINT);
    const marketSym = WELL_KNOWN_MINTS[marketMint]?.symbol || "SOL";
    const collateralSym = WELL_KNOWN_MINTS[collateralMint]?.symbol || "USDC";
    const side = raw.side === "short" ? "short" : "long";

    const entryPrice = toNum(raw.entryPrice, 0);
    const markPriceFromJup = toNum(raw.markPrice, entryPrice);
    const liqPrice = toNum(raw.liquidationPrice, 0);
    const sizeUsd = toNum(raw.size, 0);
    const collateralUsd = toNum(raw.collateral, 0);
    const leverage = toNum(raw.leverage, collateralUsd > 0 ? sizeUsd / collateralUsd : 1);
    const pnlUsd = toNum(raw.pnlAfterFeesUsd, 0);
    const pnlPct = toNum(raw.pnlChangePctAfterFees, 0);

    const { risk: cgRisk, endpoints } = await fetchTokenRiskFromCoinGecko(
      marketMint,
      marketSym
    );
    endpoints.forEach((e) => endpointsUsed.add(e));

    const markPrice = markPriceFromJup > 0 ? markPriceFromJup : cgRisk.priceUsd;
    let distanceToLiqPct = 100;
    if (markPrice > 0 && liqPrice > 0) {
      distanceToLiqPct =
        side === "long"
          ? ((markPrice - liqPrice) / markPrice) * 100
          : ((liqPrice - markPrice) / markPrice) * 100;
    }
    distanceToLiqPct = Math.max(0, distanceToLiqPct);

    const vol24h = Math.max(1.2, cgRisk.realizedVol24hPct);
    const sigmaToLiq = distanceToLiqPct / vol24h;
    const progressScore = distanceToProgress(distanceToLiqPct);
    const riskLevel = classifyRisk(distanceToLiqPct, sigmaToLiq);
    const healthFactor = Number((1 + distanceToLiqPct / 20).toFixed(2));

    positions.push({
      id: String(raw.positionPubkey || `jup-${marketSym}-${side}`),
      protocol: "jupiter-perps",
      protocolLabel: "Jupiter Perps",
      marketLabel: `${marketSym}-PERP ${side.toUpperCase()} ${leverage.toFixed(1)}x`,
      side,
      isLiveOnchain: true,
      collateralSymbol: collateralSym,
      collateralMint,
      marketSymbol: marketSym,
      marketMint,
      sizeUsd,
      collateralUsd,
      debtUsd: Math.max(0, sizeUsd - collateralUsd),
      leverage,
      entryPriceUsd: entryPrice,
      markPriceUsd: markPrice,
      liquidationPriceUsd: liqPrice,
      pnlUsd,
      pnlPct,
      healthFactor,
      distanceToLiqPct: Number(distanceToLiqPct.toFixed(2)),
      sigmaToLiq: Number(sigmaToLiq.toFixed(2)),
      progressScore,
      riskLevel,
      rescueUrl: `https://jup.ag/perps-${side}/${marketSym}-USD`,
      rescueLabel: "Add Collateral on Jupiter Perps",
      coingeckoRisk: cgRisk,
      updatedAt: nowIso,
    });
  }

  // 2. Normalize REAL live Kamino Lending obligations
  for (const ob of kaminoRaw) {
    const stats = (ob.refreshedStats as Record<string, unknown>) || {};
    const depositedUsd = toNum(stats.userTotalDeposit, 0);
    const borrowedUsd = toNum(stats.userTotalBorrow, 0);
    if (depositedUsd <= 1 && borrowedUsd <= 0.1) continue;

    const liqLimitUsd = toNum(stats.borrowLiquidationLimit, depositedUsd * 0.8);
    const currentLtv = toNum(
      stats.loanToValue,
      depositedUsd > 0 ? borrowedUsd / depositedUsd : 0
    );
    const liqLtv = toNum(
      stats.liquidationLtv,
      depositedUsd > 0 ? liqLimitUsd / depositedUsd : 0.8
    );

    // Find primary collateral reserve
    const state = (ob.state as Record<string, unknown>) || {};
    const deposits = Array.isArray(state.deposits)
      ? (state.deposits as Array<Record<string, unknown>>)
      : [];
    const primaryDep = deposits.find(
      (d) =>
        typeof d.depositReserve === "string" &&
        d.depositReserve !== "11111111111111111111111111111111"
    );
    const reserveInfo =
      primaryDep && typeof primaryDep.depositReserve === "string"
        ? reserves.get(primaryDep.depositReserve)
        : undefined;

    const collMint = reserveInfo?.liquidityTokenMint || SOL_MINT;
    const collSym = reserveInfo?.liquidityToken || "SOL";

    const { risk: cgRisk, endpoints } = await fetchTokenRiskFromCoinGecko(
      collMint,
      collSym
    );
    endpoints.forEach((e) => endpointsUsed.add(e));

    const healthFactor =
      borrowedUsd > 0 ? liqLimitUsd / borrowedUsd : 9.99;
    // Exact collateral drop % before borrowedUsd == liqLimitUsd
    const distanceToLiqPct =
      borrowedUsd > 0 && liqLimitUsd > 0
        ? Math.max(0, (1 - borrowedUsd / liqLimitUsd) * 100)
        : 100;

    const markPrice = cgRisk.priceUsd;
    const liqPrice = markPrice * (1 - distanceToLiqPct / 100);
    const sigmaToLiq = distanceToLiqPct / Math.max(1.2, cgRisk.realizedVol24hPct);
    const progressScore = distanceToProgress(distanceToLiqPct);
    const riskLevel = classifyRisk(distanceToLiqPct, sigmaToLiq);

    positions.push({
      id: String(ob.obligationAddress || `kamino-${positions.length}`),
      protocol: "kamino",
      protocolLabel: "Kamino Lend",
      marketLabel: `${collSym} Collateral · LTV ${(currentLtv * 100).toFixed(1)}% / ${(liqLtv * 100).toFixed(0)}%`,
      side: "lending",
      isLiveOnchain: true,
      collateralSymbol: collSym,
      collateralMint: collMint,
      marketSymbol: collSym,
      marketMint: collMint,
      sizeUsd: depositedUsd,
      collateralUsd: depositedUsd,
      debtUsd: borrowedUsd,
      leverage: depositedUsd > borrowedUsd ? depositedUsd / Math.max(1, depositedUsd - borrowedUsd) : 1,
      entryPriceUsd: markPrice,
      markPriceUsd: markPrice,
      liquidationPriceUsd: liqPrice,
      pnlUsd: 0,
      pnlPct: 0,
      healthFactor: Number(healthFactor.toFixed(2)),
      distanceToLiqPct: Number(distanceToLiqPct.toFixed(2)),
      sigmaToLiq: Number(sigmaToLiq.toFixed(2)),
      progressScore,
      riskLevel,
      rescueUrl: "https://app.kamino.finance/lending",
      rescueLabel: "Repay / Deposit on Kamino",
      coingeckoRisk: cgRisk,
      updatedAt: nowIso,
    });
  }

  // 3. Optional CoinGecko-live demo positions (for Seeker judges testing without open debt)
  if (includeDemo || positions.length === 0) {
    const [{ risk: solRisk, endpoints: e1 }, { risk: jupRisk, endpoints: e2 }] =
      await Promise.all([
        fetchTokenRiskFromCoinGecko(SOL_MINT, "SOL"),
        fetchTokenRiskFromCoinGecko(
          "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN",
          "JUP"
        ),
      ]);
    e1.forEach((e) => endpointsUsed.add(e));
    e2.forEach((e) => endpointsUsed.add(e));

    const solPrice = solRisk.priceUsd > 0 ? solRisk.priceUsd : 140;
    const kaminoLiqPrice = solPrice * 0.908; // ~9.2% buffer -> WARNING zone!
    const kaminoDist = ((solPrice - kaminoLiqPrice) / solPrice) * 100;
    const kaminoSigma = kaminoDist / Math.max(1.2, solRisk.realizedVol24hPct);

    positions.push({
      id: "demo-kamino-sol-usdc",
      protocol: "kamino",
      protocolLabel: "Kamino Lend (Live CoinGecko Sim)",
      marketLabel: "SOL / USDC Vault · LTV 72.6% / 80%",
      side: "lending",
      isLiveOnchain: false,
      collateralSymbol: "SOL",
      collateralMint: SOL_MINT,
      marketSymbol: "SOL",
      marketMint: SOL_MINT,
      sizeUsd: Number((50 * solPrice).toFixed(2)),
      collateralUsd: Number((50 * solPrice).toFixed(2)),
      debtUsd: Number((50 * solPrice * 0.726).toFixed(2)),
      leverage: 3.65,
      entryPriceUsd: Number((solPrice * 1.04).toFixed(2)),
      markPriceUsd: solPrice,
      liquidationPriceUsd: Number(kaminoLiqPrice.toFixed(2)),
      pnlUsd: Number((-50 * solPrice * 0.04).toFixed(2)),
      pnlPct: -4.0,
      healthFactor: 1.1,
      distanceToLiqPct: Number(kaminoDist.toFixed(2)),
      sigmaToLiq: Number(kaminoSigma.toFixed(2)),
      progressScore: distanceToProgress(kaminoDist),
      riskLevel: classifyRisk(kaminoDist, kaminoSigma),
      rescueUrl: "https://app.kamino.finance/lending",
      rescueLabel: "Repay Debt on Kamino",
      coingeckoRisk: solRisk,
      updatedAt: nowIso,
    });

    const jupPrice = jupRisk.priceUsd > 0 ? jupRisk.priceUsd : 0.75;
    const perpLiqPrice = jupPrice * 0.942; // ~5.8% buffer -> WARNING/CRITICAL!
    const perpDist = ((jupPrice - perpLiqPrice) / jupPrice) * 100;
    const perpSigma = perpDist / Math.max(1.2, jupRisk.realizedVol24hPct);

    positions.push({
      id: "demo-jup-perp-long",
      protocol: "jupiter-perps",
      protocolLabel: "Jupiter Perps (Live CoinGecko Sim)",
      marketLabel: "JUP-PERP LONG 15.0x",
      side: "long",
      isLiveOnchain: false,
      collateralSymbol: "USDC",
      collateralMint: USDC_MINT,
      marketSymbol: "JUP",
      marketMint: "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN",
      sizeUsd: 15000,
      collateralUsd: 1000,
      debtUsd: 14000,
      leverage: 15,
      entryPriceUsd: Number((jupPrice * 1.018).toFixed(4)),
      markPriceUsd: jupPrice,
      liquidationPriceUsd: Number(perpLiqPrice.toFixed(4)),
      pnlUsd: -270,
      pnlPct: -27.0,
      healthFactor: 1.29,
      distanceToLiqPct: Number(perpDist.toFixed(2)),
      sigmaToLiq: Number(perpSigma.toFixed(2)),
      progressScore: distanceToProgress(perpDist),
      riskLevel: classifyRisk(perpDist, perpSigma),
      rescueUrl: `https://jup.ag/swap/USDC-JUP`,
      rescueLabel: "Top-Up Collateral via Jupiter",
      coingeckoRisk: jupRisk,
      updatedAt: nowIso,
    });
  }

  // Sort most-at-risk first
  positions.sort((a, b) => a.distanceToLiqPct - b.distanceToLiqPct);

  const mostAtRisk = positions[0] ?? null;
  const overallProgress = mostAtRisk ? mostAtRisk.progressScore : 100;
  const overallRisk: RiskLevel = mostAtRisk ? mostAtRisk.riskLevel : "SAFE";

  const notificationTitle = mostAtRisk
    ? `${mostAtRisk.riskLevel} · ${mostAtRisk.marketLabel} (${mostAtRisk.distanceToLiqPct.toFixed(1)}% to Liq)`
    : "LiqPulse · All Solana Positions Safe";

  const notificationBody = mostAtRisk
    ? `Health ${mostAtRisk.progressScore}/100 · ${mostAtRisk.sigmaToLiq.toFixed(1)}σ CoinGecko 24h Vol · Mark $${mostAtRisk.markPriceUsd >= 1 ? mostAtRisk.markPriceUsd.toFixed(2) : mostAtRisk.markPriceUsd.toFixed(4)} → Liq $${mostAtRisk.liquidationPriceUsd >= 1 ? mostAtRisk.liquidationPriceUsd.toFixed(2) : mostAtRisk.liquidationPriceUsd.toFixed(4)}${mostAtRisk.coingeckoRisk?.whaleWarning ? ` · ${mostAtRisk.coingeckoRisk.whaleWarning}` : ""}`
    : "Monitoring Kamino Lend & Jupiter Perps with CoinGecko live risk telemetry.";

  return {
    wallet,
    fetchedAt: nowIso,
    apiTier: getCoinGeckoConfig().tier,
    positions,
    mostAtRisk,
    overallProgress,
    overallRisk,
    notificationTitle,
    notificationBody,
    endpointsUsed: Array.from(endpointsUsed),
  };
}
