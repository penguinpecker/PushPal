import type { CoinGeckoTokenRisk } from "./types.js";

interface CacheEntry<T> {
  value: T;
  expiresAt: number;
}

const cache = new Map<string, CacheEntry<unknown>>();

export const WELL_KNOWN_MINTS: Record<string, { symbol: string; cgId: string }> = {
  So11111111111111111111111111111111111111112: {
    symbol: "SOL",
    cgId: "solana",
  },
  "3NZ9JMVBmGAqocybic2c7LQCJScmgsAZ6vQqTDzcqmJh": {
    symbol: "BTC",
    cgId: "bitcoin",
  },
  "7vfCXTUXx5WJV5JADk17DUJ4ksgau7utNKj4b963voxs": {
    symbol: "ETH",
    cgId: "ethereum",
  },
  EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v: {
    symbol: "USDC",
    cgId: "usd-coin",
  },
  Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB: {
    symbol: "USDT",
    cgId: "tether",
  },
  JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN: {
    symbol: "JUP",
    cgId: "jupiter-exchange-solana",
  },
  DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263: {
    symbol: "BONK",
    cgId: "bonk",
  },
  EKpQGSJtjMFqKZ9KQanSqYXRcF8fBopzLHYxdM65zcjm: {
    symbol: "WIF",
    cgId: "dogwifcoin",
  },
  jtojtomepa8beP8AuQc6eXt5FriJwfFMwQx2v2f9mCL: {
    symbol: "JTO",
    cgId: "jito-governance-token",
  },
  mSoLzYCxHdYgdzU16g5QSh3i5K3z3KZK7ytfqcJm7So: {
    symbol: "mSOL",
    cgId: "msol",
  },
  J1toso1uCk3RLmjorhTtrVwY9HJ7X8V9yYac6Y7kGCPn: {
    symbol: "JitoSOL",
    cgId: "jito-staked-sol",
  },
};

export function getCoinGeckoConfig() {
  const key = process.env.COINGECKO_API_KEY?.trim() || "";
  const tierEnv = (process.env.COINGECKO_API_TIER || "demo").toLowerCase();
  const isPro = tierEnv === "pro" || tierEnv === "analyst";
  return {
    key,
    tier: (isPro ? "pro" : "demo") as "demo" | "pro",
    baseUrl: isPro
      ? "https://pro-api.coingecko.com/api/v3"
      : "https://api.coingecko.com/api/v3",
    headerName: isPro ? "x-cg-pro-api-key" : "x-cg-demo-api-key",
  };
}

async function cgFetch<T>(path: string, ttlMs: number): Promise<T> {
  const cfg = getCoinGeckoConfig();
  const key = `${cfg.tier}:${path}`;
  const hit = cache.get(key);
  if (hit && hit.expiresAt > Date.now()) {
    return hit.value as T;
  }

  const headers: Record<string, string> = {
    accept: "application/json",
    "user-agent": "LiqPulse/1.0 (Solana Seeker Watcher)",
  };
  if (cfg.key) headers[cfg.headerName] = cfg.key;

  const res = await fetch(`${cfg.baseUrl}${path}`, { headers });
  if (!res.ok) {
    const body = await res.text().catch(() => "");
    throw new Error(`CoinGecko ${res.status} on ${path}: ${body.slice(0, 140)}`);
  }
  const json = (await res.json()) as T;
  cache.set(key, { value: json, expiresAt: Date.now() + ttlMs });
  return json;
}

function toNum(v: unknown, fallback = 0): number {
  const n = Number(v);
  return Number.isFinite(n) ? n : fallback;
}

/**
 * Fetches live CoinGecko price, 24h realized volatility (from hourly OHLCV),
 * and whale/anomalous swap telemetry for a Solana token mint.
 */
export async function fetchTokenRiskFromCoinGecko(
  mint: string,
  fallbackSymbol?: string
): Promise<{ risk: CoinGeckoTokenRisk; endpoints: string[] }> {
  const known = WELL_KNOWN_MINTS[mint];
  const symbol = fallbackSymbol || known?.symbol || mint.slice(0, 6);
  const endpoints: string[] = [];

  const cacheKey = `tokenRisk:${mint}`;
  const hit = cache.get(cacheKey);
  if (hit && hit.expiresAt > Date.now()) {
    return hit.value as { risk: CoinGeckoTokenRisk; endpoints: string[] };
  }

  let priceUsd = 0;
  let priceChange24hPct = 0;
  let poolAddress: string | null = null;
  let poolTokenSide: "base" | "quote" = "base";
  let poolReserveUsd = 0;
  let realizedVol24hPct = 6.5; // fallback crypto daily vol %
  let anomalousTradesCount = 0;
  let largestSellTvlPct = 0;
  let sparkline: number[] = [];

  try {
    const poolsPath = `/onchain/networks/solana/tokens/${encodeURIComponent(mint)}/pools?page=1`;
    endpoints.push(poolsPath);
    const poolsData = await cgFetch<{
      data?: Array<{
        attributes?: Record<string, unknown>;
        relationships?: {
          base_token?: { data?: { id?: string } };
          quote_token?: { data?: { id?: string } };
        };
      }>;
    }>(poolsPath, 45_000);

    const targetId = `solana_${mint}`;
    // Pick the deepest Solana pool where our mint is base or quote token
    const pools = (poolsData.data || [])
      .map((p) => {
        const baseId = p.relationships?.base_token?.data?.id || "";
        const quoteId = p.relationships?.quote_token?.data?.id || "";
        const side: "base" | "quote" | null =
          baseId === targetId ? "base" : quoteId === targetId ? "quote" : null;
        return { attrs: p.attributes || {}, side };
      })
      .filter((x): x is { attrs: Record<string, unknown>; side: "base" | "quote" } => x.side !== null)
      .sort((a, b) => toNum(b.attrs.reserve_in_usd) - toNum(a.attrs.reserve_in_usd));

    const best = pools[0];
    if (best) {
      poolAddress = typeof best.attrs.address === "string" ? best.attrs.address : null;
      poolTokenSide = best.side;
      poolReserveUsd = toNum(best.attrs.reserve_in_usd, 0);
      priceUsd = toNum(
        best.side === "base"
          ? best.attrs.base_token_price_usd
          : best.attrs.quote_token_price_usd,
        0
      );
      const pc = (best.attrs.price_change_percentage as Record<string, unknown>) || {};
      if (best.side === "base") {
        priceChange24hPct = toNum(pc.h24, 0);
      }
    }
  } catch {
    // Fall back to simple/price below
  }

  // Fallback or cross-check with CoinGecko global spot price if known coin ID
  if (known?.cgId && (priceUsd <= 0 || poolTokenSide === "quote")) {
    try {
      const spPath = `/simple/price?ids=${known.cgId}&vs_currencies=usd&include_24hr_change=true`;
      endpoints.push(spPath);
      const sp = await cgFetch<Record<string, { usd?: number; usd_24h_change?: number }>>(
        spPath,
        30_000
      );
      priceUsd = toNum(sp[known.cgId]?.usd, priceUsd);
      priceChange24hPct = toNum(sp[known.cgId]?.usd_24h_change, priceChange24hPct);
    } catch {
      // ignore
    }
  }

  // Fetch hourly OHLCV + latest 300 pool trades for volatility & whale dump early warning
  if (poolAddress) {
    const ohlcvPath = `/onchain/networks/solana/pools/${poolAddress}/ohlcv/hour?aggregate=1&limit=48&currency=usd&token=${poolTokenSide}`;
    const tradesPath = `/onchain/networks/solana/pools/${poolAddress}/trades`;
    endpoints.push(ohlcvPath, tradesPath);

    const [ohlcvRes, tradesRes] = await Promise.allSettled([
      cgFetch<{ data?: { attributes?: { ohlcv_list?: number[][] } } }>(
        ohlcvPath,
        60_000
      ),
      cgFetch<{ data?: Array<{ attributes?: Record<string, unknown> }> }>(
        tradesPath,
        30_000
      ),
    ]);

    if (ohlcvRes.status === "fulfilled") {
      const rows = (ohlcvRes.value.data?.attributes?.ohlcv_list || [])
        .map((r) => ({ t: toNum(r[0]), c: toNum(r[4]) }))
        .filter((x) => x.t > 0 && x.c > 0)
        .sort((a, b) => a.t - b.t);

      if (rows.length >= 4) {
        sparkline = rows.slice(-24).map((x) => x.c);
        const rets: number[] = [];
        for (let i = 1; i < rows.length; i++) {
          rets.push(Math.log(rows[i].c / rows[i - 1].c));
        }
        const mean = rets.reduce((a, b) => a + b, 0) / rets.length;
        const variance =
          rets.reduce((a, r) => a + (r - mean) ** 2, 0) / Math.max(1, rets.length - 1);
        // 1-hour std -> 24-hour realized vol (%)
        realizedVol24hPct = Math.max(1.2, Math.sqrt(variance) * Math.sqrt(24) * 100);
        if (priceUsd <= 0) priceUsd = rows[rows.length - 1].c;
      }
    }

    if (tradesRes.status === "fulfilled") {
      let maxSellUsd = 0;
      for (const item of tradesRes.value.data || []) {
        const a = item.attributes || {};
        if (a.is_anomalous) anomalousTradesCount += 1;
        if (a.kind === "sell") {
          const vol = toNum(a.volume_in_usd, 0);
          if (vol > maxSellUsd) maxSellUsd = vol;
        }
      }
      if (poolReserveUsd > 0) {
        largestSellTvlPct = (maxSellUsd / poolReserveUsd) * 100;
      }
    }
  }

  let whaleWarning: string | null = null;
  if (anomalousTradesCount >= 8) {
    whaleWarning = `${anomalousTradesCount} anomalous swaps detected on ${symbol} pool`;
  } else if (largestSellTvlPct >= 2.0) {
    whaleWarning = `Whale sell print (${largestSellTvlPct.toFixed(1)}% of pool TVL) on ${symbol}`;
  } else if (Math.abs(priceChange24hPct) >= 12) {
    whaleWarning = `High 24h swing (${priceChange24hPct > 0 ? "+" : ""}${priceChange24hPct.toFixed(1)}%) on ${symbol}`;
  }

  const result = {
    risk: {
      mint,
      symbol,
      priceUsd,
      priceChange24hPct,
      realizedVol24hPct,
      anomalousTradesCount,
      largestSellTvlPct,
      poolAddress,
      poolReserveUsd,
      whaleWarning,
      sparkline,
    },
    endpoints,
  };

  cache.set(cacheKey, { value: result, expiresAt: Date.now() + 25_000 });
  return result;
}

export interface NftFloorTelemetry {
  id: string;
  name: string;
  symbol: string;
  floorNative: number;
  nativeSymbol: string;
  floorUsd: number;
  change24hPct: number;
  listedCount: number | null;
  marketplaceUrl: string;
}

/**
 * Fetches live Solana NFT floor price via CoinGecko /nfts/{id} + Magic Eden stats.
 */
export async function fetchNftFloor(
  coingeckoNftId = "mad-lads",
  magicEdenSymbol = "mad_lads",
  fallbackMarketplaceUrl?: string
): Promise<{ nft: NftFloorTelemetry | null; endpoints: string[] }> {
  const endpoints: string[] = [];
  const cacheKey = `nft:${coingeckoNftId}:${magicEdenSymbol}`;
  const hit = cache.get(cacheKey);
  if (hit && hit.expiresAt > Date.now()) {
    return hit.value as { nft: NftFloorTelemetry | null; endpoints: string[] };
  }

  let name = coingeckoNftId === "pudgy-penguins" ? "Pudgy Penguins" : "Mad Lads";
  let symbol = coingeckoNftId === "pudgy-penguins" ? "PPG" : "MLADS";
  let floorNative = 0;
  let nativeSymbol = coingeckoNftId === "pudgy-penguins" ? "ETH" : "SOL";
  let floorUsd = 0;
  let change24hPct = 0;
  let listedCount: number | null = null;

  try {
    const cgPath = `/nfts/${encodeURIComponent(coingeckoNftId)}`;
    endpoints.push(cgPath);
    const cg = await cgFetch<Record<string, unknown>>(cgPath, 60_000);
    if (typeof cg.name === "string") name = cg.name;
    if (typeof cg.symbol === "string") symbol = cg.symbol;
    const fp = (cg.floor_price as Record<string, unknown>) || {};
    floorNative = toNum(fp.native_currency, 0);
    floorUsd = toNum(fp.usd, 0);
    const ch = (cg.floor_price_24h_percentage_change as Record<string, unknown>) || {};
    change24hPct = toNum(ch.native_currency, toNum(ch.usd, 0));
    if (typeof cg.native_currency_symbol === "string") {
      nativeSymbol = cg.native_currency_symbol;
    }
  } catch {
    // fallback to Magic Eden below
  }

  if (magicEdenSymbol) {
    try {
      const meRes = await fetch(
        `https://api-mainnet.magiceden.dev/v2/collections/${encodeURIComponent(magicEdenSymbol)}/stats`,
        { headers: { accept: "application/json", "user-agent": "PushPal/1.0" } }
      );
      if (meRes.ok) {
        const me = (await meRes.json()) as Record<string, unknown>;
        const lamports = toNum(me.floorPrice, 0);
        if (lamports > 0) floorNative = lamports / 1e9;
        const listed = toNum(me.listedCount, -1);
        if (listed >= 0) listedCount = listed;
      }
    } catch {
      // ignore
    }
  }

  const nft: NftFloorTelemetry | null =
    floorNative > 0 || floorUsd > 0
      ? {
          id: coingeckoNftId,
          name,
          symbol,
          floorNative: Number(floorNative.toFixed(2)),
          nativeSymbol,
          floorUsd: Number(floorUsd.toFixed(2)),
          change24hPct: Number(change24hPct.toFixed(2)),
          listedCount,
          marketplaceUrl:
            fallbackMarketplaceUrl ||
            `https://magiceden.io/marketplace/${magicEdenSymbol}`,
        }
      : null;

  const out = { nft, endpoints };
  cache.set(cacheKey, { value: out, expiresAt: Date.now() + 60_000 });
  return out;
}

export interface RealDexPool {
  address: string;
  name: string;
  dex: "raydium-lp" | "orca-lp";
  dexLabel: string;
  baseSymbol: string;
  baseMint: string;
  priceUsd: number;
  priceChange24hPct: number;
  reserveUsd: number;
  volume24hUsd: number;
  turnover24h: number;
  url: string;
}

/**
 * Fetches 100% real top concentrated liquidity pools on Raydium CLMM & Orca from CoinGecko Onchain API.
 */
export async function fetchRealClmmPools(): Promise<{
  pools: RealDexPool[];
  endpoints: string[];
}> {
  const endpoints: string[] = [];
  const cacheKey = "realClmmPools";
  const hit = cache.get(cacheKey);
  if (hit && hit.expiresAt > Date.now()) {
    return hit.value as { pools: RealDexPool[]; endpoints: string[] };
  }

  const out: RealDexPool[] = [];
  const targets: Array<{
    dexSlug: string;
    dex: "raydium-lp" | "orca-lp";
    dexLabel: string;
    urlBase: string;
  }> = [
    {
      dexSlug: "raydium-clmm",
      dex: "raydium-lp",
      dexLabel: "Raydium",
      urlBase: "https://raydium.io/clmm/create-position/?pool_id=",
    },
    {
      dexSlug: "orca",
      dex: "orca-lp",
      dexLabel: "Orca",
      urlBase: "https://www.orca.so/pools?pool=",
    },
  ];

  await Promise.all(
    targets.map(async (t) => {
      try {
        const path = `/onchain/networks/solana/dexes/${t.dexSlug}/pools?page=1`;
        endpoints.push(path);
        const data = await cgFetch<{
          data?: Array<{
            attributes?: Record<string, unknown>;
            relationships?: { base_token?: { data?: { id?: string } } };
          }>;
        }>(path, 60_000);

        const top = (data.data || [])
          .filter((p) => toNum(p.attributes?.reserve_in_usd, 0) >= 50_000)
          .sort(
            (a, b) =>
              toNum((b.attributes?.volume_usd as Record<string, unknown>)?.h24, 0) -
              toNum((a.attributes?.volume_usd as Record<string, unknown>)?.h24, 0)
          )[0];

        if (top && top.attributes) {
          const a = top.attributes;
          const addr = String(a.address || "");
          const name = String(a.name || "SOL / USDC");
          const baseSym = name.split("/")[0].trim() || "SOL";
          const baseMint = String(
            top.relationships?.base_token?.data?.id || ""
          ).replace(/^solana_/, "");
          const reserveUsd = toNum(a.reserve_in_usd, 0);
          const vol24h = toNum((a.volume_usd as Record<string, unknown>)?.h24, 0);
          const ch24 = toNum(
            (a.price_change_percentage as Record<string, unknown>)?.h24,
            0
          );
          out.push({
            address: addr,
            name,
            dex: t.dex,
            dexLabel: t.dexLabel,
            baseSymbol: baseSym,
            baseMint: baseMint || "So11111111111111111111111111111111111111112",
            priceUsd: toNum(a.base_token_price_usd, 0),
            priceChange24hPct: Number(ch24.toFixed(2)),
            reserveUsd,
            volume24hUsd: vol24h,
            turnover24h: reserveUsd > 0 ? Number((vol24h / reserveUsd).toFixed(2)) : 0,
            url: `${t.urlBase}${addr}`,
          });
        }
      } catch {
        // skip if unavailable
      }
    })
  );

  const res = { pools: out, endpoints };
  cache.set(cacheKey, { value: res, expiresAt: Date.now() + 60_000 });
  return res;
}

/**
 * Fetches live Hyperliquid clearinghouseState for real 0x EVM wallets (zero fake fallback).
 */
export async function fetchHyperliquidData(wallet: string): Promise<{
  ethMid: number;
  solMid: number;
  userPositions: Array<Record<string, unknown>>;
}> {
  let ethMid = 0;
  let solMid = 0;
  const userPositions: Array<Record<string, unknown>> = [];

  if (!wallet.startsWith("0x") || wallet.length !== 42) {
    return { ethMid, solMid, userPositions };
  }

  try {
    const [midsRes, stRes] = await Promise.all([
      fetch("https://api.hyperliquid.xyz/info", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ type: "allMids" }),
      }),
      fetch("https://api.hyperliquid.xyz/info", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ type: "clearinghouseState", user: wallet }),
      }),
    ]);

    if (midsRes.ok) {
      const mids = (await midsRes.json()) as Record<string, string>;
      ethMid = toNum(mids.ETH, 0);
      solMid = toNum(mids.SOL, 0);
    }
    if (stRes.ok) {
      const st = (await stRes.json()) as {
        assetPositions?: Array<{ position?: Record<string, unknown> }>;
      };
      for (const item of st.assetPositions || []) {
        if (item.position) userPositions.push(item.position);
      }
    }
  } catch {
    // ignore
  }

  return { ethMid, solMid, userPositions };
}

export interface BatchTokenInfo {
  mint: string;
  symbol: string;
  name: string;
  priceUsd: number;
  change24hPct: number;
  volume24hUsd: number;
}

/**
 * Batch-fetches real live Solana token metadata, spot USD prices, and 24h changes
 * via CoinGecko Onchain API for up to 30 mints held by a user's wallet.
 */
export async function fetchSolanaTokensBatch(
  mints: string[]
): Promise<{ tokens: Map<string, BatchTokenInfo>; endpoints: string[] }> {
  const unique = Array.from(new Set(mints.filter((m) => m.length >= 32))).slice(0, 30);
  const tokens = new Map<string, BatchTokenInfo>();
  const endpoints: string[] = [];
  if (unique.length === 0) return { tokens, endpoints };

  const joined = unique.join(",");
  const multiPath = `/onchain/networks/solana/tokens/multi/${encodeURIComponent(joined)}`;
  const pricePath = `/onchain/simple/networks/solana/token_price/${encodeURIComponent(joined)}?include_24hr_price_change=true`;
  endpoints.push(multiPath, pricePath);

  const [multiRes, priceRes] = await Promise.allSettled([
    cgFetch<{
      data?: Array<{
        attributes?: {
          address?: string;
          symbol?: string;
          name?: string;
          price_usd?: string | number;
          volume_usd?: { h24?: string | number };
        };
      }>;
    }>(multiPath, 60_000),
    cgFetch<{
      data?: {
        attributes?: {
          token_prices?: Record<string, string | number>;
          h24_price_change_percentage?: Record<string, string | number>;
        };
      };
    }>(pricePath, 30_000),
  ]);

  const priceMap: Record<string, number> = {};
  const ch24Map: Record<string, number> = {};
  if (priceRes.status === "fulfilled") {
    const attrs = priceRes.value.data?.attributes;
    for (const [k, v] of Object.entries(attrs?.token_prices || {})) {
      priceMap[k] = toNum(v, 0);
    }
    for (const [k, v] of Object.entries(attrs?.h24_price_change_percentage || {})) {
      ch24Map[k] = toNum(v, 0);
    }
  }

  if (multiRes.status === "fulfilled") {
    for (const item of multiRes.value.data || []) {
      const a = item.attributes;
      if (!a?.address) continue;
      const mint = a.address;
      const known = WELL_KNOWN_MINTS[mint];
      const priceUsd = priceMap[mint] || toNum(a.price_usd, 0);
      tokens.set(mint, {
        mint,
        symbol: (a.symbol || known?.symbol || mint.slice(0, 5)).trim(),
        name: (a.name || known?.symbol || mint.slice(0, 6)).trim(),
        priceUsd,
        change24hPct: ch24Map[mint] || 0,
        volume24hUsd: toNum(a.volume_usd?.h24, 0),
      });
    }
  }

  for (const mint of unique) {
    if (!tokens.has(mint) && (priceMap[mint] || WELL_KNOWN_MINTS[mint])) {
      const known = WELL_KNOWN_MINTS[mint];
      tokens.set(mint, {
        mint,
        symbol: known?.symbol || mint.slice(0, 5),
        name: known?.symbol || mint.slice(0, 6),
        priceUsd: priceMap[mint] || 0,
        change24hPct: ch24Map[mint] || 0,
        volume24hUsd: 0,
      });
    }
  }

  return { tokens, endpoints };
}
