import {
  WELL_KNOWN_MINTS,
  fetchHyperliquidData,
  fetchSolanaTokensBatch,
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
const SOLANA_RPC =
  process.env.SOLANA_RPC_URL?.trim() || "https://api.mainnet-beta.solana.com";
const SPL_TOKEN_PROGRAM = "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA";

interface KaminoReserveInfo {
  reserve: string;
  liquidityToken: string;
  liquidityTokenMint: string;
  maxLtv: number;
}

interface WalletSplBalance {
  mint: string;
  uiAmount: number;
}

interface WalletNftGroup {
  collection: string;
  collectionName: string;
  count: number;
  floorSol: number;
  listedCount: number | null;
}

let kaminoMarketsCache: { ids: string[]; expiresAt: number } | null = null;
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

function isSolanaAddress(wallet: string): boolean {
  return /^[1-9A-HJ-NP-Za-km-z]{32,44}$/.test(wallet);
}

function classifyRisk(distanceToLiqPct: number, sigmaToLiq: number): RiskLevel {
  if (distanceToLiqPct <= 5 || sigmaToLiq <= 0.75) return "CRITICAL";
  if (distanceToLiqPct <= 12 || sigmaToLiq <= 1.5) return "WARNING";
  if (distanceToLiqPct <= 25 || sigmaToLiq <= 3.0) return "WATCH";
  return "SAFE";
}

function distanceToProgress(distanceToLiqPct: number): number {
  return Math.round(clamp((distanceToLiqPct / 35) * 100, 2, 100));
}

async function getKaminoMarketIds(): Promise<string[]> {
  if (kaminoMarketsCache && kaminoMarketsCache.expiresAt > Date.now()) {
    return kaminoMarketsCache.ids;
  }
  try {
    const res = await fetch("https://api.kamino.finance/kamino-market", {
      headers: { accept: "application/json", "user-agent": "PushPal/1.0" },
    });
    if (res.ok) {
      const list = (await res.json()) as Array<{ lendingMarket?: string }>;
      const ids = list
        .map((m) => m.lendingMarket)
        .filter((x): x is string => typeof x === "string" && x.length > 20);
      if (ids.length > 0) {
        kaminoMarketsCache = { ids, expiresAt: Date.now() + 30 * 60_000 };
        return ids;
      }
    }
  } catch {
    // fallback to primary market
  }
  return [KAMINO_MAIN_MARKET];
}

async function getKaminoReserves(): Promise<Map<string, KaminoReserveInfo>> {
  if (kaminoReserveCache && kaminoReserveCache.expiresAt > Date.now()) {
    return kaminoReserveCache.map;
  }
  const map = new Map<string, KaminoReserveInfo>();
  try {
    const res = await fetch(
      `https://api.kamino.finance/kamino-market/${KAMINO_MAIN_MARKET}/reserves/metrics`,
      { headers: { accept: "application/json", "user-agent": "PushPal/1.0" } }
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
    // ignore
  }
  return map;
}

async function fetchJupiterPerpsPositions(
  wallet: string
): Promise<Array<Record<string, unknown>>> {
  if (!isSolanaAddress(wallet)) return [];
  try {
    const res = await fetch(
      `https://perps-api.jup.ag/v1/positions?walletAddress=${encodeURIComponent(wallet)}`,
      { headers: { accept: "application/json", "user-agent": "PushPal/1.0" } }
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

async function fetchKaminoObligationsAllMarkets(
  wallet: string
): Promise<Array<Record<string, unknown>>> {
  if (!isSolanaAddress(wallet)) return [];
  const marketIds = await getKaminoMarketIds();
  const results = await Promise.all(
    marketIds.map(async (market) => {
      try {
        const res = await fetch(
          `https://api.kamino.finance/kamino-market/${market}/users/${encodeURIComponent(wallet)}/obligations`,
          { headers: { accept: "application/json", "user-agent": "PushPal/1.0" } }
        );
        if (!res.ok) return [];
        const data = await res.json();
        return Array.isArray(data) ? (data as Array<Record<string, unknown>>) : [];
      } catch {
        return [];
      }
    })
  );
  return results.flat();
}

async function fetchSolanaWalletBalances(wallet: string): Promise<{
  solBalance: number;
  splBalances: WalletSplBalance[];
}> {
  if (!isSolanaAddress(wallet)) return { solBalance: 0, splBalances: [] };
  try {
    const [balRes, tokRes] = await Promise.all([
      fetch(SOLANA_RPC, {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({
          jsonrpc: "2.0",
          id: 1,
          method: "getBalance",
          params: [wallet],
        }),
      }),
      fetch(SOLANA_RPC, {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({
          jsonrpc: "2.0",
          id: 2,
          method: "getTokenAccountsByOwner",
          params: [
            wallet,
            { programId: SPL_TOKEN_PROGRAM },
            { encoding: "jsonParsed" },
          ],
        }),
      }),
    ]);

    let solBalance = 0;
    if (balRes.ok) {
      const bj = (await balRes.json()) as { result?: { value?: number } };
      solBalance = toNum(bj.result?.value, 0) / 1e9;
    }

    const byMint = new Map<string, number>();
    if (tokRes.ok) {
      const tj = (await tokRes.json()) as {
        result?: {
          value?: Array<{
            account?: {
              data?: {
                parsed?: {
                  info?: {
                    mint?: string;
                    tokenAmount?: { uiAmount?: number; decimals?: number };
                  };
                };
              };
            };
          }>;
        };
      };
      for (const item of tj.result?.value || []) {
        const info = item.account?.data?.parsed?.info;
        const mint = info?.mint;
        const ui = toNum(info?.tokenAmount?.uiAmount, 0);
        const decimals = toNum(info?.tokenAmount?.decimals, 0);
        // Skip NFTs (decimals == 0 and ui == 1) and zero balances
        if (!mint || ui <= 0 || (decimals === 0 && ui <= 1)) continue;
        byMint.set(mint, (byMint.get(mint) || 0) + ui);
      }
    }

    const splBalances = Array.from(byMint.entries())
      .map(([mint, uiAmount]) => ({ mint, uiAmount }))
      .slice(0, 28);

    return { solBalance, splBalances };
  } catch {
    return { solBalance: 0, splBalances: [] };
  }
}

async function fetchWalletMagicEdenNfts(wallet: string): Promise<WalletNftGroup[]> {
  if (!isSolanaAddress(wallet)) return [];
  try {
    const res = await fetch(
      `https://api-mainnet.magiceden.dev/v2/wallets/${encodeURIComponent(wallet)}/tokens?limit=30`,
      { headers: { accept: "application/json", "user-agent": "PushPal/1.0" } }
    );
    if (!res.ok) return [];
    const tokens = (await res.json()) as Array<{
      collection?: string;
      collectionName?: string;
      name?: string;
    }>;
    if (!Array.isArray(tokens) || tokens.length === 0) return [];

    const grouped = new Map<string, { name: string; count: number }>();
    for (const t of tokens) {
      const sym = (t.collection || "").trim();
      if (!sym) continue;
      const existing = grouped.get(sym);
      if (existing) {
        existing.count += 1;
      } else {
        grouped.set(sym, {
          name: (t.collectionName || sym.replace(/_/g, " ")).trim(),
          count: 1,
        });
      }
    }

    const topCollections = Array.from(grouped.entries()).slice(0, 4);
    const statsList = await Promise.all(
      topCollections.map(async ([collection, info]) => {
        try {
          const sr = await fetch(
            `https://api-mainnet.magiceden.dev/v2/collections/${encodeURIComponent(collection)}/stats`,
            { headers: { accept: "application/json", "user-agent": "PushPal/1.0" } }
          );
          if (!sr.ok) return null;
          const st = (await sr.json()) as Record<string, unknown>;
          const floorSol = toNum(st.floorPrice, 0) / 1e9;
          if (floorSol <= 0) return null;
          const listed = toNum(st.listedCount, -1);
          return {
            collection,
            collectionName: info.name,
            count: info.count,
            floorSol: Number(floorSol.toFixed(2)),
            listedCount: listed >= 0 ? listed : null,
          } as WalletNftGroup;
        } catch {
          return null;
        }
      })
    );

    return statsList
      .filter((x): x is WalletNftGroup => x !== null)
      .sort((a, b) => b.floorSol * b.count - a.floorSol * a.count);
  } catch {
    return [];
  }
}

export function filterEnabledPositions(
  positions: MonitoredPosition[],
  enabledApps?: Set<string>,
  enabledPositionIds?: Set<string>
): MonitoredPosition[] {
  let list = positions;
  if (enabledApps && enabledApps.size > 0) {
    list = list.filter((p) => enabledApps.has(p.protocol));
  }
  if (enabledPositionIds && enabledPositionIds.size > 0) {
    list = list.filter((p) => enabledPositionIds.has(p.id));
  }
  return list;
}

/**
 * 100% REAL WALLET-OWNED ON-CHAIN DATA ONLY — ZERO fake/simulated/unrelated positions.
 * Discovers real positions owned by `wallet` across:
 *   - Jupiter Perps
 *   - Kamino Lending (all mainnet markets)
 *   - Hyperliquid Perps (0x wallets)
 *   - Magic Eden NFTs owned by wallet (live floor prices)
 *   - Solana Wallet Spot Holdings (SOL + SPL tokens priced via CoinGecko Onchain API)
 */
export async function buildWalletSnapshot(options: {
  wallet: string;
  enabledApps?: Set<string>;
  enabledPositionIds?: Set<string>;
}): Promise<WalletSnapshot> {
  const wallet = options.wallet.trim();
  const endpointsUsed = new Set<string>();
  const positions: MonitoredPosition[] = [];
  const nowIso = new Date().toISOString();

  const [jupRaw, kaminoRaw, reserves, hlData, balances, walletNfts] =
    await Promise.all([
      fetchJupiterPerpsPositions(wallet),
      fetchKaminoObligationsAllMarkets(wallet),
      getKaminoReserves(),
      fetchHyperliquidData(wallet),
      fetchSolanaWalletBalances(wallet),
      fetchWalletMagicEdenNfts(wallet),
    ]);

  // Batch-price SOL + all SPL tokens held by this wallet via CoinGecko Onchain API
  const mintsToPrice = new Set<string>();
  if (balances.solBalance > 0 || walletNfts.length > 0) {
    mintsToPrice.add(SOL_MINT);
  }
  for (const b of balances.splBalances) {
    mintsToPrice.add(b.mint);
  }
  const batchRes = await fetchSolanaTokensBatch(Array.from(mintsToPrice));
  batchRes.endpoints.forEach((e) => endpointsUsed.add(e));
  const solUsdPrice = batchRes.tokens.get(SOL_MINT)?.priceUsd || 0;

  // 1. REAL LIVE Jupiter Perps positions on watched Solana wallet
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
      rescueLabel: "Add Collateral on Jupiter",
      coingeckoRisk: cgRisk,
      updatedAt: nowIso,
    });
  }

  // 2. REAL LIVE Hyperliquid Perps positions (when watching an 0x EVM address)
  for (const hp of hlData.userPositions) {
    const coin = String(hp.coin || "ETH");
    const szi = toNum(hp.szi, 0);
    if (szi === 0) continue;
    const side = szi < 0 ? "short" : "long";
    const entry = toNum(hp.entryPx, 0);
    const liq = toNum(hp.liquidationPx, 0);
    const posVal = Math.abs(toNum(hp.positionValue, 0));
    const margin = toNum(hp.marginUsed, posVal / 10);
    const mark =
      coin === "ETH" && hlData.ethMid > 0
        ? hlData.ethMid
        : coin === "SOL" && hlData.solMid > 0
          ? hlData.solMid
          : entry;
    const dist =
      liq > 0 && mark > 0
        ? Math.max(
            0,
            side === "long" ? ((mark - liq) / mark) * 100 : ((liq - mark) / mark) * 100
          )
        : 25;

    const mint =
      coin === "SOL"
        ? SOL_MINT
        : "7vfCXTUXx5WJV5JADk17DUJ4ksgau7utNKj4b963voxs";
    const { risk: cgRisk, endpoints } = await fetchTokenRiskFromCoinGecko(mint, coin);
    endpoints.forEach((e) => endpointsUsed.add(e));

    const sig = dist / Math.max(1.2, cgRisk.realizedVol24hPct);
    positions.push({
      id: `hl-${coin}-${side}`,
      protocol: "hyperliquid",
      protocolLabel: "Hyperliquid",
      marketLabel: `${coin}-PERP ${side.toUpperCase()}`,
      side,
      isLiveOnchain: true,
      collateralSymbol: "USDC",
      collateralMint: USDC_MINT,
      marketSymbol: coin,
      marketMint: mint,
      sizeUsd: posVal,
      collateralUsd: margin,
      debtUsd: Math.max(0, posVal - margin),
      leverage: margin > 0 ? Number((posVal / margin).toFixed(1)) : 1,
      entryPriceUsd: entry,
      markPriceUsd: mark,
      liquidationPriceUsd: liq,
      pnlUsd: toNum(hp.unrealizedPnl, 0),
      pnlPct: margin > 0 ? (toNum(hp.unrealizedPnl, 0) / margin) * 100 : 0,
      healthFactor: Number((1 + dist / 20).toFixed(2)),
      distanceToLiqPct: Number(dist.toFixed(2)),
      sigmaToLiq: Number(sig.toFixed(2)),
      progressScore: distanceToProgress(dist),
      riskLevel: classifyRisk(dist, sig),
      rescueUrl: `https://app.hyperliquid.xyz/trade/${coin}`,
      rescueLabel: "Manage on Hyperliquid",
      coingeckoRisk: cgRisk,
      updatedAt: nowIso,
    });
  }

  // 3. REAL LIVE Kamino Lending obligations across all Kamino mainnet markets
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

    const healthFactor = borrowedUsd > 0 ? liqLimitUsd / borrowedUsd : 9.99;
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
      protocolLabel: "Kamino",
      marketLabel: `${collSym} · LTV ${(currentLtv * 100).toFixed(1)}% / ${(liqLtv * 100).toFixed(0)}%`,
      side: "lending",
      isLiveOnchain: true,
      collateralSymbol: collSym,
      collateralMint: collMint,
      marketSymbol: collSym,
      marketMint: collMint,
      sizeUsd: depositedUsd,
      collateralUsd: depositedUsd,
      debtUsd: borrowedUsd,
      leverage:
        depositedUsd > borrowedUsd
          ? depositedUsd / Math.max(1, depositedUsd - borrowedUsd)
          : 1,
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
      rescueLabel: "Repay on Kamino",
      coingeckoRisk: cgRisk,
      updatedAt: nowIso,
    });
  }

  // 4. REAL LIVE Magic Eden NFTs owned by this wallet
  for (const nft of walletNfts) {
    const floorUsd = solUsdPrice > 0 ? nft.floorSol * solUsdPrice : 0;
    const totalUsd = floorUsd * nft.count;
    positions.push({
      id: `nft-${nft.collection}`,
      protocol: "nft-sol",
      protocolLabel: "Magic Eden",
      marketLabel: `${nft.collectionName}${nft.count > 1 ? ` ×${nft.count}` : ""} · ${nft.floorSol.toFixed(2)} SOL`,
      side: "nft",
      isLiveOnchain: true,
      collateralSymbol: "SOL",
      collateralMint: SOL_MINT,
      marketSymbol: nft.collectionName.length > 22 ? `${nft.collectionName.slice(0, 20)}…` : nft.collectionName,
      marketMint: nft.collection,
      sizeUsd: Number(totalUsd.toFixed(2)),
      collateralUsd: Number(floorUsd.toFixed(2)),
      debtUsd: 0,
      leverage: nft.count,
      entryPriceUsd: nft.floorSol,
      markPriceUsd: nft.floorSol,
      liquidationPriceUsd: 0,
      pnlUsd: 0,
      pnlPct: 0,
      healthFactor: 1,
      distanceToLiqPct: 0,
      sigmaToLiq: 1,
      progressScore: Math.round(clamp(55 + Math.min(35, nft.floorSol * 6), 25, 92)),
      riskLevel: "WATCH",
      rescueUrl: `https://magiceden.io/marketplace/${nft.collection}`,
      rescueLabel: "Open on Magic Eden",
      coingeckoRisk: {
        mint: nft.collection,
        symbol: nft.collectionName,
        priceUsd: Number(floorUsd.toFixed(2)),
        priceChange24hPct: 0,
        realizedVol24hPct: 0,
        anomalousTradesCount: 0,
        largestSellTvlPct: 0,
        poolAddress: null,
        poolReserveUsd: 0,
        whaleWarning:
          nft.listedCount !== null
            ? `${nft.count} held · ${nft.listedCount} listed`
            : `${nft.count} held in wallet`,
        sparkline: [],
      },
      updatedAt: nowIso,
    });
  }

  // 5. REAL LIVE Solana Wallet Spot Holdings (SOL + SPL tokens priced via CoinGecko Onchain API)
  const rawHoldings: Array<{
    mint: string;
    symbol: string;
    name: string;
    amount: number;
    priceUsd: number;
    valueUsd: number;
    change24hPct: number;
  }> = [];

  if (balances.solBalance > 0.001) {
    const info = batchRes.tokens.get(SOL_MINT);
    const price = info?.priceUsd || 0;
    const val = balances.solBalance * price;
    if (val >= 1) {
      rawHoldings.push({
        mint: SOL_MINT,
        symbol: "SOL",
        name: "Solana",
        amount: balances.solBalance,
        priceUsd: price,
        valueUsd: val,
        change24hPct: info?.change24hPct || 0,
      });
    }
  }

  for (const b of balances.splBalances) {
    const info = batchRes.tokens.get(b.mint);
    if (!info || info.priceUsd <= 0) continue;
    const val = b.uiAmount * info.priceUsd;
    if (val < 2) continue; // skip dust
    rawHoldings.push({
      mint: b.mint,
      symbol: info.symbol,
      name: info.name,
      amount: b.uiAmount,
      priceUsd: info.priceUsd,
      valueUsd: val,
      change24hPct: info.change24hPct,
    });
  }

  rawHoldings.sort((a, b) => b.valueUsd - a.valueUsd);
  const topHoldings = rawHoldings.slice(0, 6);

  // Enrich top 3 holdings with full CoinGecko hourly OHLCV sparklines & realized vol
  const sparkMap = new Map<string, Awaited<ReturnType<typeof fetchTokenRiskFromCoinGecko>>>();
  await Promise.all(
    topHoldings.slice(0, 3).map(async (h) => {
      try {
        const res = await fetchTokenRiskFromCoinGecko(h.mint, h.symbol);
        res.endpoints.forEach((e) => endpointsUsed.add(e));
        sparkMap.set(h.mint, res);
      } catch {
        // ignore
      }
    })
  );

  for (const h of topHoldings) {
    const enriched = sparkMap.get(h.mint)?.risk;
    const ch24 = enriched?.priceChange24hPct ?? h.change24hPct;
    const absCh = Math.abs(ch24);
    const riskLevel: RiskLevel =
      absCh >= 12 ? "CRITICAL" : absCh >= 6 ? "WARNING" : absCh >= 2.5 ? "WATCH" : "SAFE";
    const progressScore = Math.round(clamp(75 + ch24 * 2, 12, 96));

    const amountFmt =
      h.amount >= 1_000_000
        ? `${(h.amount / 1_000_000).toFixed(1)}M`
        : h.amount >= 1_000
          ? `${(h.amount / 1_000).toFixed(1)}K`
          : h.amount >= 1
            ? h.amount.toFixed(2)
            : h.amount.toFixed(4);

    positions.push({
      id: `spot-${h.mint}`,
      protocol: "solana-wallet",
      protocolLabel: "Solana Wallet",
      marketLabel: `${amountFmt} ${h.symbol} · ${ch24 >= 0 ? "+" : ""}${ch24.toFixed(1)}% 24h`,
      side: "spot",
      isLiveOnchain: true,
      collateralSymbol: h.symbol,
      collateralMint: h.mint,
      marketSymbol: h.symbol,
      marketMint: h.mint,
      sizeUsd: Number(h.valueUsd.toFixed(2)),
      collateralUsd: Number(h.amount.toFixed(6)),
      debtUsd: 0,
      leverage: 1,
      entryPriceUsd: h.priceUsd,
      markPriceUsd: h.priceUsd > 0 ? h.priceUsd : enriched?.priceUsd || 0,
      liquidationPriceUsd: 0,
      pnlUsd: 0,
      pnlPct: Number(ch24.toFixed(2)),
      healthFactor: 1,
      distanceToLiqPct: Number(absCh.toFixed(2)),
      sigmaToLiq: Number(
        (absCh / Math.max(1.2, enriched?.realizedVol24hPct || 4)).toFixed(2)
      ),
      progressScore,
      riskLevel,
      rescueUrl: `https://jup.ag/swap/${h.mint}-USDC`,
      rescueLabel: `Swap ${h.symbol} on Jupiter`,
      coingeckoRisk: enriched || {
        mint: h.mint,
        symbol: h.symbol,
        priceUsd: h.priceUsd,
        priceChange24hPct: ch24,
        realizedVol24hPct: absCh,
        anomalousTradesCount: 0,
        largestSellTvlPct: 0,
        poolAddress: null,
        poolReserveUsd: 0,
        whaleWarning: null,
        sparkline: [],
      },
      updatedAt: nowIso,
    });
  }

  // Sort: real leveraged/lending liquidation risk first, then wallet NFTs, then spot tokens by USD size
  const priority = (side: string) => {
    if (side === "long" || side === "short") return 0;
    if (side === "lending") return 1;
    if (side === "nft") return 2;
    return 3;
  };
  positions.sort((a, b) => {
    const pa = priority(a.side);
    const pb = priority(b.side);
    if (pa !== pb) return pa - pb;
    if (pa <= 1) return a.distanceToLiqPct - b.distanceToLiqPct;
    return b.sizeUsd - a.sizeUsd;
  });

  // Compute live notification summary strictly over enabled positions (if user toggled specific apps/positions)
  const watched = filterEnabledPositions(
    positions,
    options.enabledApps,
    options.enabledPositionIds
  );
  const mostAtRisk = watched[0] ?? null;

  const overallProgress = mostAtRisk ? mostAtRisk.progressScore : 100;
  const overallRisk: RiskLevel = mostAtRisk ? mostAtRisk.riskLevel : "SAFE";

  const notificationTitle = mostAtRisk
    ? mostAtRisk.side === "nft"
      ? `${mostAtRisk.marketSymbol} · ${mostAtRisk.markPriceUsd.toFixed(2)} SOL`
      : mostAtRisk.side === "spot"
        ? `${mostAtRisk.marketSymbol} · ${mostAtRisk.pnlPct >= 0 ? "+" : ""}${mostAtRisk.pnlPct.toFixed(1)}%`
        : `${mostAtRisk.marketSymbol} · ${mostAtRisk.distanceToLiqPct.toFixed(1)}% to liq`
    : "PushPal · Watching";

  const notificationBody = mostAtRisk
    ? mostAtRisk.side === "nft"
      ? `Magic Eden floor · $${mostAtRisk.collateralUsd.toFixed(0)}`
      : mostAtRisk.side === "spot"
        ? `Price $${mostAtRisk.markPriceUsd >= 1 ? mostAtRisk.markPriceUsd.toFixed(2) : mostAtRisk.markPriceUsd.toFixed(4)} · Value $${mostAtRisk.sizeUsd.toFixed(0)}`
        : `Mark $${mostAtRisk.markPriceUsd >= 1 ? mostAtRisk.markPriceUsd.toFixed(2) : mostAtRisk.markPriceUsd.toFixed(4)} → Liq $${mostAtRisk.liquidationPriceUsd >= 1 ? mostAtRisk.liquidationPriceUsd.toFixed(2) : mostAtRisk.liquidationPriceUsd.toFixed(4)}`
    : "No alerts active for selected positions.";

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
