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
  let poolReserveUsd = 0;
  let realizedVol24hPct = 6.5; // fallback crypto daily vol %
  let anomalousTradesCount = 0;
  let largestSellTvlPct = 0;
  let sparkline: number[] = [];

  try {
    const poolsPath = `/onchain/networks/solana/tokens/${encodeURIComponent(mint)}/pools?page=1`;
    endpoints.push(poolsPath);
    const poolsData = await cgFetch<{
      data?: Array<{ attributes?: Record<string, unknown> }>;
    }>(poolsPath, 45_000);

    // Pick the deepest Solana pool for clean OHLCV & whale signal
    const pools = (poolsData.data || [])
      .map((p) => p.attributes || {})
      .sort((a, b) => toNum(b.reserve_in_usd) - toNum(a.reserve_in_usd));

    const best = pools[0];
    if (best) {
      poolAddress = typeof best.address === "string" ? best.address : null;
      poolReserveUsd = toNum(best.reserve_in_usd, 0);
      priceUsd = toNum(best.base_token_price_usd, 0);
      const pc = (best.price_change_percentage as Record<string, unknown>) || {};
      priceChange24hPct = toNum(pc.h24, 0);
    }
  } catch {
    // Fall back to simple/price below
  }

  // Fallback or cross-check with CoinGecko global spot price if known coin ID
  if (known?.cgId && priceUsd <= 0) {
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
    const ohlcvPath = `/onchain/networks/solana/pools/${poolAddress}/ohlcv/hour?aggregate=1&limit=48&currency=usd&token=base`;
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
