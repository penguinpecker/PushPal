import "dotenv/config";
import crypto from "node:crypto";
import cors from "cors";
import express from "express";
import {
  buildWalletSnapshot,
  checkRecentNftSale,
  filterEnabledPositions,
} from "./protocols.js";
import { isFcmConfigured, sendFcmAlert } from "./fcm.js";
import type { LiquidationAlertEvent, WalletSnapshot } from "./types.js";

const app = express();
app.use(cors());
app.use(express.json());

const PORT = Number(process.env.PORT || 3001);
const POLL_INTERVAL_MS = Math.max(
  6000,
  Number(process.env.POLL_INTERVAL_MS || 12000)
);

// Default real live Solana mainnet Jupiter Perps trader discovered during verification
const DEFAULT_LIVE_WALLET = "AYWAcsgdAfxgEq9T3UYdk3hssyFC8KfHwWm1PS9geFg6";

interface TrackedNftListing {
  id: string;
  mint: string;
  name: string;
  askSol: number;
  rescueUrl: string;
}

interface AlertedPositionState {
  severity: "WARNING" | "CRITICAL";
  distanceToLiqPct: number;
  sentAt: number;
}

interface SseClient {
  id: string;
  wallet: string;
  alertThresholdPct: number;
  enabledApps?: Set<string>;
  enabledPositionIds?: Set<string>;
  /** Per-position enabled notification types: positionId -> Set<"live_bar"|"liquidation"|"nft_sold"|"floor_move"|"price_move"> */
  positionModes: Map<string, Set<string>>;
  res: express.Response;
  alertedPositions: Map<string, AlertedPositionState>;
  knownListings: Map<string, TrackedNftListing>;
}

function defaultModesForSide(side: string): Set<string> {
  switch (side) {
    case "long":
    case "short":
    case "lending":
      return new Set(["live_bar", "liquidation"]);
    case "nft":
      return new Set(["nft_sold", "floor_move"]);
    default:
      return new Set(["price_move"]);
  }
}

/**
 * Parses compact per-position modes query string:
 *   posModes=posId1:live_bar+liquidation,posId2:nft_sold
 */
function parsePositionModes(raw: unknown): Map<string, Set<string>> {
  const map = new Map<string, Set<string>>();
  if (typeof raw !== "string" || !raw.trim()) return map;
  for (const entry of raw.split(",")) {
    const idx = entry.indexOf(":");
    if (idx <= 0) continue;
    const posId = entry.slice(0, idx).trim();
    const modes = entry
      .slice(idx + 1)
      .split("+")
      .map((s) => s.trim())
      .filter(Boolean);
    if (posId) {
      map.set(posId, new Set(modes));
    }
  }
  return map;
}

function hasPositionMode(
  client: SseClient,
  positionId: string,
  side: string,
  mode: string
): boolean {
  const custom = client.positionModes.get(positionId);
  if (custom) return custom.has(mode);
  return defaultModesForSide(side).has(mode);
}

function parseCsvSet(raw: unknown): Set<string> | undefined {
  if (typeof raw !== "string") return undefined;
  const items = raw
    .split(",")
    .map((s) => s.trim())
    .filter(Boolean);
  return items.length > 0 ? new Set(items) : undefined;
}

function parseArraySet(raw: unknown): Set<string> | undefined {
  if (!Array.isArray(raw)) return undefined;
  const items = raw
    .map((s) => String(s || "").trim())
    .filter(Boolean);
  return items.length > 0 ? new Set(items) : undefined;
}

interface RegisteredDevice {
  token: string;
  wallet: string;
  alertThresholdPct: number;
  registeredAt: string;
}

const sseClients = new Map<string, SseClient>();
const registeredDevices = new Map<string, RegisteredDevice>();
const recentAlerts: LiquidationAlertEvent[] = [];

function pushAlertToSubscribers(alert: LiquidationAlertEvent) {
  recentAlerts.unshift(alert);
  if (recentAlerts.length > 50) recentAlerts.pop();

  for (const client of sseClients.values()) {
    if (client.wallet === alert.wallet || alert.wallet === "*") {
      client.res.write(`event: alert\ndata: ${JSON.stringify(alert)}\n\n`);
    }
  }

  for (const dev of registeredDevices.values()) {
    if (dev.wallet === alert.wallet || alert.wallet === "*") {
      sendFcmAlert(dev.token, alert).catch(() => {});
    }
  }
}

function maybeBuildAlert(
  snapshot: WalletSnapshot,
  thresholdPct: number
): LiquidationAlertEvent | null {
  const top = snapshot.mostAtRisk;
  if (!top) return null;

  const isLeveraged =
    top.side === "long" || top.side === "short" || top.side === "lending";

  if (isLeveraged) {
    const isBreach =
      top.distanceToLiqPct <= thresholdPct ||
      top.sigmaToLiq <= 1.0 ||
      Boolean(
        top.coingeckoRisk?.whaleWarning &&
          top.distanceToLiqPct <= thresholdPct * 1.5
      );
    if (!isBreach) return null;

    const severity: "WARNING" | "CRITICAL" =
      top.distanceToLiqPct <= Math.min(5, thresholdPct * 0.5) ||
      top.sigmaToLiq <= 0.75
        ? "CRITICAL"
        : "WARNING";

    return {
      alertId: crypto.randomUUID(),
      wallet: snapshot.wallet,
      positionId: top.id,
      protocolLabel: top.protocolLabel,
      marketLabel: top.marketLabel,
      severity,
      title:
        severity === "CRITICAL"
          ? `Close to Liq · ${top.marketLabel}`
          : `Margin Warning · ${top.marketLabel}`,
      body: `${top.distanceToLiqPct.toFixed(1)}% to liquidation (${top.sigmaToLiq.toFixed(1)}σ vol)`,
      progressScore: top.progressScore,
      distanceToLiqPct: top.distanceToLiqPct,
      sigmaToLiq: top.sigmaToLiq,
      rescueUrl: top.rescueUrl,
      createdAt: new Date().toISOString(),
    };
  }

  if (top.side === "spot" && Math.abs(top.pnlPct) >= thresholdPct) {
    const severity: "WARNING" | "CRITICAL" =
      Math.abs(top.pnlPct) >= thresholdPct * 1.5 ? "CRITICAL" : "WARNING";
    return {
      alertId: crypto.randomUUID(),
      wallet: snapshot.wallet,
      positionId: top.id,
      protocolLabel: top.protocolLabel,
      marketLabel: top.marketLabel,
      severity,
      title: `Price Move · ${top.marketSymbol}`,
      body: `${top.pnlPct >= 0 ? "+" : ""}${top.pnlPct.toFixed(1)}% 24h · $${top.markPriceUsd >= 1 ? top.markPriceUsd.toFixed(2) : top.markPriceUsd.toFixed(4)}`,
      progressScore: top.progressScore,
      distanceToLiqPct: Math.abs(top.pnlPct),
      sigmaToLiq: top.sigmaToLiq,
      rescueUrl: top.rescueUrl,
      createdAt: new Date().toISOString(),
    };
  }

  return null;
}

// Health check for Railway
app.get("/health", (_req, res) => {
  res.json({
    ok: true,
    service: "liqpulse-server",
    activeSseClients: sseClients.size,
    registeredFcmDevices: registeredDevices.size,
    fcmEnabled: isFcmConfigured(),
    pollIntervalMs: POLL_INTERVAL_MS,
    timestamp: new Date().toISOString(),
  });
});

// Pull live snapshot (100% real wallet-owned on-chain + CoinGecko data, zero fake positions)
app.get("/api/positions", async (req, res) => {
  try {
    const wallet = String(req.query.wallet || "").trim();
    if (!wallet) {
      res.status(400).json({ error: "wallet query parameter is required" });
      return;
    }
    const enabledApps = parseCsvSet(req.query.apps);
    const enabledPositionIds = parseCsvSet(req.query.positions);
    const snapshot = await buildWalletSnapshot({
      wallet,
      enabledApps,
      enabledPositionIds,
    });
    res.json(snapshot);
  } catch (err) {
    res.status(502).json({
      error: err instanceof Error ? err.message : "Failed to fetch positions",
    });
  }
});

// Native Server-Sent Events (SSE) push channel for Seeker Android Foreground Service
app.get("/api/stream", async (req, res) => {
  const wallet = String(req.query.wallet || DEFAULT_LIVE_WALLET).trim();
  const alertThresholdPct = Math.max(
    1,
    Math.min(50, Number(req.query.threshold || 10))
  );
  const enabledApps = parseCsvSet(req.query.apps);
  const enabledPositionIds = parseCsvSet(req.query.positions);
  const positionModes = parsePositionModes(req.query.posModes);

  res.setHeader("Content-Type", "text/event-stream");
  res.setHeader("Cache-Control", "no-cache, no-transform");
  res.setHeader("Connection", "keep-alive");
  res.setHeader("X-Accel-Buffering", "no");
  res.flushHeaders?.();

  const clientId = crypto.randomUUID();
  const client: SseClient = {
    id: clientId,
    wallet,
    alertThresholdPct,
    enabledApps,
    enabledPositionIds,
    positionModes,
    res,
    alertedPositions: new Map(),
    knownListings: new Map(),
  };
  sseClients.set(clientId, client);

  const sendTick = async () => {
    try {
      const snapshot = await buildWalletSnapshot({
        wallet: client.wallet,
        enabledApps: client.enabledApps,
        enabledPositionIds: client.enabledPositionIds,
      });
      res.write(`event: snapshot\ndata: ${JSON.stringify(snapshot)}\n\n`);

      // Detect real NFT listing sales strictly for individual listings that have "nft_sold" enabled
      const enabledNow = filterEnabledPositions(
        snapshot.positions,
        client.enabledApps,
        client.enabledPositionIds
      );
      const currentListings = new Map<string, TrackedNftListing>();
      for (const p of enabledNow) {
        if (p.side === "nft" && p.nftMint && hasPositionMode(client, p.id, p.side, "nft_sold")) {
          currentListings.set(p.nftMint, {
            id: p.id,
            mint: p.nftMint,
            name: p.marketSymbol,
            askSol: p.listedPriceSol ?? p.markPriceUsd,
            rescueUrl: p.rescueUrl,
          });
        }
      }

      if (client.knownListings.size > 0) {
        for (const [mint, prev] of client.knownListings.entries()) {
          if (!currentListings.has(mint)) {
            const sale = await checkRecentNftSale(client.wallet, mint);
            if (sale.sold) {
              const soldPrice = sale.priceSol > 0 ? sale.priceSol : prev.askSol;
              const saleAlert: LiquidationAlertEvent = {
                alertId: crypto.randomUUID(),
                wallet: client.wallet,
                positionId: prev.id,
                protocolLabel: "Magic Eden",
                marketLabel: prev.name,
                severity: "CRITICAL",
                title: `NFT Sold! · ${prev.name}`,
                body: `Sold for ${soldPrice.toFixed(2)} SOL on Magic Eden`,
                progressScore: 100,
                distanceToLiqPct: 0,
                sigmaToLiq: 1,
                rescueUrl: prev.rescueUrl,
                createdAt: new Date().toISOString(),
              };
              res.write(`event: alert\ndata: ${JSON.stringify(saleAlert)}\n\n`);
            }
          }
        }
      }
      client.knownListings = currentListings;

      // State-change deduplicated alerts — strictly evaluated per individual position's selected alert types!
      for (const pos of enabledNow) {
        const isLeveraged =
          pos.side === "long" || pos.side === "short" || pos.side === "lending";
        const modeAllowed =
          (isLeveraged && hasPositionMode(client, pos.id, pos.side, "liquidation")) ||
          (pos.side === "spot" && hasPositionMode(client, pos.id, pos.side, "price_move"));
        if (!modeAllowed) continue;

        const singleSnap: WalletSnapshot = { ...snapshot, mostAtRisk: pos };
        const alert = maybeBuildAlert(singleSnap, client.alertThresholdPct);
        if (!alert) {
          if (pos.distanceToLiqPct > client.alertThresholdPct + 1.5) {
            client.alertedPositions.delete(pos.id);
          }
        } else {
          const prev = client.alertedPositions.get(alert.positionId);
          const escalated =
            prev !== undefined &&
            prev.severity === "WARNING" &&
            alert.severity === "CRITICAL";
          const worsenedSignificantly =
            prev !== undefined &&
            prev.distanceToLiqPct - alert.distanceToLiqPct >= 1.5;

          if (!prev || escalated || worsenedSignificantly) {
            client.alertedPositions.set(alert.positionId, {
              severity: alert.severity,
              distanceToLiqPct: alert.distanceToLiqPct,
              sentAt: Date.now(),
            });
            res.write(`event: alert\ndata: ${JSON.stringify(alert)}\n\n`);
          }
        }
      }
    } catch (err) {
      res.write(
        `event: error\ndata: ${JSON.stringify({ message: err instanceof Error ? err.message : "poll error" })}\n\n`
      );
    }
  };

  // Initial push immediately on connect
  await sendTick();

  const interval = setInterval(sendTick, POLL_INTERVAL_MS);
  const heartbeat = setInterval(() => {
    res.write(": ping\n\n");
  }, 20_000);

  req.on("close", () => {
    clearInterval(interval);
    clearInterval(heartbeat);
    sseClients.delete(clientId);
  });
});

// Register device for optional Google Cloud FCM background push
app.post("/api/devices/register", (req, res) => {
  const { token, wallet, alertThresholdPct } = req.body || {};
  if (typeof token !== "string" || token.length < 8) {
    res.status(400).json({ error: "Valid device token required" });
    return;
  }
  const cleanWallet =
    typeof wallet === "string" && wallet.trim()
      ? wallet.trim()
      : DEFAULT_LIVE_WALLET;
  const threshold = Number(alertThresholdPct || 10);

  registeredDevices.set(token, {
    token,
    wallet: cleanWallet,
    alertThresholdPct: Number.isFinite(threshold) ? threshold : 10,
    registeredAt: new Date().toISOString(),
  });

  res.json({
    ok: true,
    fcmEnabled: isFcmConfigured(),
    registeredCount: registeredDevices.size,
  });
});

// Trigger an immediate push alert for the user's highest-priority enabled position
app.post("/api/alerts/test", async (req, res) => {
  try {
    const wallet = String(req.body?.wallet || DEFAULT_LIVE_WALLET).trim();
    const enabledApps = parseArraySet(req.body?.enabledApps);
    const enabledPositionIds = parseArraySet(req.body?.enabledPositionIds);
    const snapshot = await buildWalletSnapshot({
      wallet,
      enabledApps,
      enabledPositionIds,
    });
    const top = snapshot.mostAtRisk;

    const title = top
      ? top.side === "nft"
        ? `NFT Sold! · ${top.marketSymbol}`
        : top.side === "lending"
          ? `Kamino LTV Alert · ${top.marketLabel}`
          : top.side === "spot"
            ? `Price Move · ${top.marketSymbol}`
            : `Close to Liq · ${top.marketLabel}`
      : "PushPal · Alert Test";

    const body = top
      ? top.side === "nft"
        ? `Listed at ${(top.listedPriceSol ?? top.markPriceUsd).toFixed(2)} SOL · Floor ${(top.floorPriceSol ?? 0).toFixed(2)} SOL on Magic Eden`
        : top.side === "lending"
          ? `HF ${top.healthFactor.toFixed(2)} · Dep $${Math.round(top.collateralUsd).toLocaleString()} · Debt $${Math.round(top.debtUsd).toLocaleString()}`
          : top.side === "spot"
            ? `$${top.markPriceUsd >= 1 ? top.markPriceUsd.toFixed(2) : top.markPriceUsd.toFixed(4)} (${top.pnlPct >= 0 ? "+" : ""}${top.pnlPct.toFixed(1)}% 24h)`
            : `PnL ${top.pnlUsd >= 0 ? "+" : "-"}$${Math.abs(top.pnlUsd).toFixed(0)} · ${top.distanceToLiqPct.toFixed(1)}% to liq · Mark $${top.markPriceUsd >= 1 ? top.markPriceUsd.toFixed(2) : top.markPriceUsd.toFixed(4)} → Liq $${top.liquidationPriceUsd >= 1 ? top.liquidationPriceUsd.toFixed(2) : top.liquidationPriceUsd.toFixed(4)}`
      : "PushPal alert channel is connected and ready.";

    const alert: LiquidationAlertEvent = {
      alertId: crypto.randomUUID(),
      wallet,
      positionId: top?.id || "test-alert",
      protocolLabel: top?.protocolLabel || "PushPal",
      marketLabel: top?.marketLabel || "Wallet Watch",
      severity: top?.riskLevel === "CRITICAL" ? "CRITICAL" : "WARNING",
      title,
      body,
      progressScore: top?.progressScore ?? 50,
      distanceToLiqPct: top?.distanceToLiqPct ?? 0,
      sigmaToLiq: top?.sigmaToLiq ?? 1,
      rescueUrl: top?.rescueUrl || "https://jup.ag",
      createdAt: new Date().toISOString(),
    };

    pushAlertToSubscribers(alert);

    res.json({
      ok: true,
      deliveredToSseClients: Array.from(sseClients.values()).filter(
        (c) => c.wallet === wallet
      ).length,
      fcmEnabled: isFcmConfigured(),
      alert,
    });
  } catch (err) {
    res.status(500).json({
      error: err instanceof Error ? err.message : "Failed to dispatch test alert",
    });
  }
});

app.get("/api/alerts/recent", (_req, res) => {
  res.json({ alerts: recentAlerts });
});

// Clean Playful Light PushPal Web Console (Family Wallet × Rainbow aesthetic)
app.get("/", (_req, res) => {
  res.setHeader("Content-Type", "text/html; charset=utf-8");
  res.send(`<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>PushPal</title>
  <style>
    * { box-sizing: border-box; }
    body { margin: 0; font-family: "Plus Jakarta Sans", -apple-system, BlinkMacSystemFont, system-ui, sans-serif; background: #F4F6FA; color: #181A20; }
    .wrap { max-width: 560px; margin: 0 auto; padding: 28px 20px 80px; }
    .top { display: flex; justify-content: space-between; align-items: center; margin-bottom: 22px; }
    .brand { display: flex; align-items: center; gap: 12px; font-weight: 800; font-size: 24px; letter-spacing: -0.03em; }
    .bell-badge { width: 42px; height: 42px; border-radius: 13px; background: linear-gradient(135deg,#3E8BFF,#2474FF); display:flex; align-items:center; justify-content:center; box-shadow: 0 8px 20px rgba(36,116,255,.28); }
    .live-pill { font-size: 13px; font-weight: 600; padding: 7px 14px; border-radius: 999px; background: #DCFCE7; color: #16A34A; display: inline-flex; align-items: center; gap: 6px; }
    .dot { width: 7px; height: 7px; border-radius: 99px; background: #16A34A; }
    .controls { display: flex; gap: 8px; margin-bottom: 18px; }
    input[type=text] { flex: 1; background: #FFFFFF; border: 0; color: #181A20; border-radius: 999px; padding: 13px 18px; font-family: ui-monospace, monospace; font-size: 13px; outline: none; box-shadow: 0 4px 16px rgba(24,26,32,.05); }
    button { background: #2474FF; color: #fff; border: 0; border-radius: 999px; padding: 12px 20px; font-weight: 700; font-size: 14px; cursor: pointer; box-shadow: 0 8px 20px rgba(36,116,255,.26); }
    button.sec { background: #FFFFFF; color: #181A20; box-shadow: 0 4px 14px rgba(24,26,32,.07); }
    .list { display: flex; flex-direction: column; gap: 14px; }
    .card { background: #FFFFFF; border-radius: 24px; padding: 18px 20px; display: flex; align-items: center; gap: 16px; box-shadow: 0 8px 24px rgba(24,26,32,.05); }
    .ico { width: 48px; height: 48px; border-radius: 99px; color: #fff; font-weight: 800; font-size: 19px; display:flex; align-items:center; justify-content:center; flex-shrink: 0; }
    .mid { flex: 1; min-width: 0; }
    .name { font-weight: 700; font-size: 17px; letter-spacing: -0.02em; margin-bottom: 9px; }
    .bar-row { display: flex; align-items: center; gap: 14px; }
    .bar-bg { flex: 1; height: 10px; background: #F0F2F7; border-radius: 999px; overflow: hidden; }
    .bar-fill { height: 100%; border-radius: 999px; transition: width .25s ease; }
    .val { font-weight: 700; font-size: 16px; font-variant-numeric: tabular-nums; white-space: nowrap; }
    .toast { font-size: 13px; font-weight: 600; color: #2474FF; min-height: 18px; margin-bottom: 10px; }
  </style>
</head>
<body>
  <div class="wrap">
    <div class="top">
      <div class="brand">
        <div class="bell-badge">
          <svg width="24" height="24" viewBox="0 0 24 24" fill="none"><path d="M12 4C8.8 4 6.5 6.4 6.5 10V14L5 16.2C4.7 16.7 5 17.4 5.6 17.4H18.4C19 17.4 19.3 16.7 19 16.2L17.5 14V10C17.5 6.4 15.2 4 12 4Z" fill="#fff"/><circle cx="10.2" cy="11.2" r="1.1" fill="#181A20"/><circle cx="13.8" cy="11.2" r="1.1" fill="#181A20"/><circle cx="17.5" cy="6.5" r="2.6" fill="#FF5A5F"/></svg>
        </div>
        PushPal
      </div>
      <span class="live-pill"><span class="dot"></span><span id="status">Live</span></span>
    </div>

    <div class="controls">
      <input type="text" id="wallet" value="${DEFAULT_LIVE_WALLET}" placeholder="Solana wallet (read-only)" />
      <button onclick="connect()">Watch</button>
      <button class="sec" onclick="sendTestAlert()">Ping</button>
    </div>

    <div class="toast" id="toast"></div>
    <div class="list" id="positions"></div>
    <div style="text-align:center;margin-top:24px;font-size:12px;color:#6B7280;">
      <a href="https://www.coingecko.com?utm_source=pushpal&utm_medium=referral" target="_blank" style="color:#6B7280;text-decoration:none;font-weight:600;">Market data powered by CoinGecko API</a>
    </div>
  </div>
  <script>
    let es = null;
    function styleFor(p) {
      if (p.protocol === "kamino") return { name: "Kamino", sym: "K", grad: "linear-gradient(90deg,#4F46E5,#6366F1)" };
      if (p.protocol === "save") return { name: "Save", sym: "S", grad: "linear-gradient(90deg,#16A34A,#4ADE80)" };
      if (p.protocol === "hyperliquid") return { name: "Hyperliquid", sym: "H", grad: "linear-gradient(90deg,#0F766E,#2DD4BF)" };
      if (p.protocol === "raydium-lp") return { name: "Raydium", sym: "R", grad: "linear-gradient(90deg,#0EA5E9,#6366F1)" };
      if (p.protocol === "orca-lp") return { name: "Orca", sym: "O", grad: "linear-gradient(90deg,#0284C7,#38BDF8)" };
      if (p.protocol === "nft-sol") return { name: p.marketLabel.split("·")[0].trim(), sym: "M", grad: "linear-gradient(90deg,#FF5349,#FF7A59)" };
      if (p.protocol === "nft-opensea") return { name: p.marketLabel.split("·")[0].trim(), sym: "OS", grad: "linear-gradient(90deg,#2081E2,#60A5FA)" };
      if (p.marketSymbol === "BTC") return { name: "Bitcoin", sym: "₿", grad: "linear-gradient(90deg,#F7931A,#FFB347)" };
      if (p.marketSymbol === "JUP") return { name: "Jupiter", sym: "J", grad: "linear-gradient(90deg,#2CC896,#5AE8B5)" };
      if (p.protocol === "solana-wallet") return { name: p.marketSymbol, sym: p.marketSymbol.slice(0,2), grad: "linear-gradient(90deg,#2474FF,#3E8BFF)" };
      return { name: p.marketSymbol, sym: p.marketSymbol.slice(0,2), grad: "linear-gradient(90deg,#2474FF,#3E8BFF)" };
    }
    function connect() {
      if (es) es.close();
      const w = document.getElementById("wallet").value.trim();
      es = new EventSource("/api/stream?wallet=" + encodeURIComponent(w) + "&threshold=10");
      es.addEventListener("snapshot", (ev) => {
        const s = JSON.parse(ev.data);
        document.getElementById("status").textContent = "Live";
        document.getElementById("positions").innerHTML = s.positions.map((p) => {
          const st = styleFor(p);
          const isNft = p.protocol === "nft-sol" || p.protocol === "nft-opensea";
          const isSpot = p.protocol === "solana-wallet";
          const right = isNft ? p.markPriceUsd.toFixed(1) + " " + p.collateralSymbol : isSpot ? "$" + Math.round(p.sizeUsd).toLocaleString() : p.distanceToLiqPct.toFixed(1) + "%";
          const fill = isNft || isSpot ? Math.max(20, Math.min(95, p.progressScore)) : Math.max(20, Math.min(95, Math.round((1 - p.distanceToLiqPct / 22) * 100)));
          return '<a href="' + p.rescueUrl + '" target="_blank" style="text-decoration:none;color:inherit;">' +
            '<div class="card">' +
              '<div class="ico" style="background:' + st.grad + '">' + st.sym + '</div>' +
              '<div class="mid">' +
                '<div class="name">' + st.name + '</div>' +
                '<div class="bar-row"><div class="bar-bg"><div class="bar-fill" style="width:' + fill + '%;background:' + st.grad + '"></div></div><div class="val">' + right + '</div></div>' +
              '</div>' +
            '</div></a>';
        }).join("");
      });
      es.addEventListener("alert", (ev) => {
        const a = JSON.parse(ev.data);
        document.getElementById("toast").textContent = "Alert sent · " + a.marketLabel;
      });
    }
    async function sendTestAlert() {
      const w = document.getElementById("wallet").value.trim();
      const r = await fetch("/api/alerts/test", {
        method: "POST",
        headers: {"Content-Type": "application/json"},
        body: JSON.stringify({ wallet: w, demo: true })
      }).then(x => x.json());
      document.getElementById("toast").textContent = "Ping sent to " + r.deliveredToSseClients + " device(s)";
    }
    connect();
  </script>
</body>
</html>`);
});

app.listen(PORT, "0.0.0.0", () => {
  console.log(`LiqPulse Railway Watcher running on http://0.0.0.0:${PORT}`);
});
