import "dotenv/config";
import crypto from "node:crypto";
import cors from "cors";
import express from "express";
import { buildWalletSnapshot } from "./protocols.js";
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

interface SseClient {
  id: string;
  wallet: string;
  includeDemo: boolean;
  alertThresholdPct: number;
  res: express.Response;
  lastAlertSentAt: number;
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

  const isBreach =
    top.distanceToLiqPct <= thresholdPct ||
    top.sigmaToLiq <= 1.0 ||
    Boolean(top.coingeckoRisk?.whaleWarning && top.distanceToLiqPct <= thresholdPct * 1.5);

  if (!isBreach) return null;

  const severity: "WARNING" | "CRITICAL" =
    top.distanceToLiqPct <= Math.min(5, thresholdPct * 0.5) || top.sigmaToLiq <= 0.75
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
        ? `LIQUIDATION IMMINENT · ${top.marketLabel}`
        : `Margin Warning · ${top.marketLabel}`,
    body: `${top.distanceToLiqPct.toFixed(1)}% to liquidation (${top.sigmaToLiq.toFixed(1)}σ CoinGecko vol) · Health ${top.progressScore}/100${top.coingeckoRisk?.whaleWarning ? ` · ${top.coingeckoRisk.whaleWarning}` : ""}`,
    progressScore: top.progressScore,
    distanceToLiqPct: top.distanceToLiqPct,
    sigmaToLiq: top.sigmaToLiq,
    rescueUrl: top.rescueUrl,
    createdAt: new Date().toISOString(),
  };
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

// Pull live snapshot of Kamino + Jupiter Perps + CoinGecko risk
app.get("/api/positions", async (req, res) => {
  try {
    const wallet = String(req.query.wallet || DEFAULT_LIVE_WALLET).trim();
    const includeDemo = req.query.demo === "true";
    const snapshot = await buildWalletSnapshot({ wallet, includeDemo });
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
  const includeDemo = req.query.demo === "true";
  const alertThresholdPct = Math.max(
    1,
    Math.min(50, Number(req.query.threshold || 10))
  );

  res.setHeader("Content-Type", "text/event-stream");
  res.setHeader("Cache-Control", "no-cache, no-transform");
  res.setHeader("Connection", "keep-alive");
  res.setHeader("X-Accel-Buffering", "no");
  res.flushHeaders?.();

  const clientId = crypto.randomUUID();
  const client: SseClient = {
    id: clientId,
    wallet,
    includeDemo,
    alertThresholdPct,
    res,
    lastAlertSentAt: 0,
  };
  sseClients.set(clientId, client);

  const sendTick = async () => {
    try {
      const snapshot = await buildWalletSnapshot({
        wallet: client.wallet,
        includeDemo: client.includeDemo,
      });
      res.write(`event: snapshot\ndata: ${JSON.stringify(snapshot)}\n\n`);

      const now = Date.now();
      if (now - client.lastAlertSentAt > 60_000) {
        const alert = maybeBuildAlert(snapshot, client.alertThresholdPct);
        if (alert) {
          client.lastAlertSentAt = now;
          res.write(`event: alert\ndata: ${JSON.stringify(alert)}\n\n`);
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

// Trigger an immediate CRITICAL liquidation push alert to connected Seeker app(s)
app.post("/api/alerts/test", async (req, res) => {
  try {
    const wallet = String(req.body?.wallet || DEFAULT_LIVE_WALLET).trim();
    const includeDemo = Boolean(req.body?.demo ?? true);
    const snapshot = await buildWalletSnapshot({ wallet, includeDemo });
    const top = snapshot.mostAtRisk;

    const alert: LiquidationAlertEvent = {
      alertId: crypto.randomUUID(),
      wallet,
      positionId: top?.id || "test-alert",
      protocolLabel: top?.protocolLabel || "Kamino Lend",
      marketLabel: top?.marketLabel || "SOL / USDC Vault",
      severity: "CRITICAL",
      title: `LIQUIDATION ALERT · ${top?.marketLabel || "SOL / USDC"}`,
      body: top
        ? `Only ${top.distanceToLiqPct.toFixed(1)}% from liquidation (${top.sigmaToLiq.toFixed(1)}σ CoinGecko vol) · Mark $${top.markPriceUsd >= 1 ? top.markPriceUsd.toFixed(2) : top.markPriceUsd.toFixed(4)} → Liq $${top.liquidationPriceUsd >= 1 ? top.liquidationPriceUsd.toFixed(2) : top.liquidationPriceUsd.toFixed(4)}`
        : "Test liquidation alert dispatched from LiqPulse Railway server.",
      progressScore: top?.progressScore ?? 14,
      distanceToLiqPct: top?.distanceToLiqPct ?? 2.4,
      sigmaToLiq: top?.sigmaToLiq ?? 0.4,
      rescueUrl: top?.rescueUrl || "https://app.kamino.finance/lending",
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

// Clean built-in Railway Web Control Console for testing & judge demos
app.get("/", (_req, res) => {
  res.setHeader("Content-Type", "text/html; charset=utf-8");
  res.send(`<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>LiqPulse — Solana Seeker Push Watcher Console</title>
  <style>
    :root { color-scheme: dark; }
    * { box-sizing: border-box; }
    body { margin: 0; font-family: ui-sans-serif, system-ui, -apple-system, sans-serif; background: #080A0F; color: #F1F5F9; }
    .wrap { max-width: 980px; margin: 0 auto; padding: 28px 18px 60px; }
    .top { display: flex; flex-wrap: wrap; justify-content: space-between; align-items: center; gap: 12px; border-bottom: 1px solid #1D2432; padding-bottom: 16px; }
    h1 { margin: 0; font-size: 20px; letter-spacing: -0.02em; }
    .badge { font-family: ui-monospace, monospace; font-size: 12px; padding: 4px 10px; border-radius: 999px; background: rgba(16,185,129,0.12); color: #34D399; border: 1px solid rgba(16,185,129,0.3); }
    .controls { display: flex; flex-wrap: wrap; gap: 10px; margin: 18px 0; }
    input[type=text] { flex: 1; min-width: 260px; background: #0E1118; border: 1px solid #2B3548; color: #F1F5F9; border-radius: 8px; padding: 10px 12px; font-family: ui-monospace, monospace; font-size: 13px; }
    button { background: #10B981; color: #04120B; border: 0; border-radius: 8px; padding: 10px 16px; font-weight: 600; font-size: 13px; cursor: pointer; }
    button.sec { background: #141923; color: #F1F5F9; border: 1px solid #2B3548; }
    button.danger { background: #F43F5E; color: #fff; }
    .notif-preview { background: #0E1118; border: 1px solid #2B3548; border-radius: 14px; padding: 16px; margin-bottom: 18px; }
    .notif-head { display: flex; justify-content: space-between; font-size: 12px; color: #8D9BB0; font-family: ui-monospace, monospace; margin-bottom: 8px; }
    .bar-bg { height: 8px; background: #1D2432; border-radius: 999px; overflow: hidden; margin-top: 10px; }
    .bar-fill { height: 100%; background: #10B981; transition: width .25s ease; }
    .grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(300px, 1fr)); gap: 14px; }
    .card { background: #0E1118; border: 1px solid #1D2432; border-radius: 12px; padding: 16px; }
    .mono { font-family: ui-monospace, monospace; font-variant-numeric: tabular-nums; }
    .row { display: flex; justify-content: space-between; font-size: 12.5px; margin-top: 7px; color: #94A3B8; }
    .row b { color: #F1F5F9; }
    .pill { display: inline-block; font-size: 11px; padding: 2px 8px; border-radius: 999px; font-family: ui-monospace, monospace; }
    .CRITICAL { background: rgba(244,63,94,.16); color: #FDA4AF; }
    .WARNING { background: rgba(245,158,11,.16); color: #FCD34D; }
    .WATCH { background: rgba(148,163,184,.16); color: #CBD5E1; }
    .SAFE { background: rgba(16,185,129,.16); color: #6EE7B7; }
    .toast { margin-top: 10px; font-size: 12px; color: #34D399; font-family: ui-monospace, monospace; }
  </style>
</head>
<body>
  <div class="wrap">
    <div class="top">
      <div>
        <h1>LiqPulse · Solana Seeker Push Server</h1>
        <div style="font-size:12.5px;color:#8D9BB0;margin-top:4px;">Live Kamino Lend &amp; Jupiter Perps watcher enriched with CoinGecko volatility &amp; whale dump telemetry</div>
      </div>
      <span class="badge" id="status">SSE Connecting…</span>
    </div>

    <div class="controls">
      <input type="text" id="wallet" value="${DEFAULT_LIVE_WALLET}" placeholder="Paste any Solana wallet address" />
      <label style="display:flex;align-items:center;gap:6px;font-size:12.5px;color:#94A3B8;">
        <input type="checkbox" id="demo" checked /> Include CoinGecko-Live Kamino Sim
      </label>
      <button onclick="connect()">Watch Wallet</button>
      <button class="danger" onclick="sendTestAlert()">Push Critical Alert to Phone</button>
    </div>

    <div class="notif-preview">
      <div class="notif-head">
        <span>ANDROID NOTIFICATION BAR PREVIEW (LIVE SSE)</span>
        <span id="updated">--</span>
      </div>
      <div style="font-weight:600;font-size:14.5px;" id="ntitle">Loading Solana positions…</div>
      <div style="font-size:12.5px;color:#94A3B8;margin-top:4px;" id="nbody">Connecting to Kamino, Jupiter Perps &amp; CoinGecko API…</div>
      <div class="bar-bg"><div class="bar-fill" id="nbar" style="width:50%"></div></div>
      <div class="toast" id="toast"></div>
    </div>

    <div class="grid" id="positions"></div>
  </div>
  <script>
    let es = null;
    function connect() {
      if (es) es.close();
      const w = document.getElementById("wallet").value.trim();
      const d = document.getElementById("demo").checked;
      document.getElementById("status").textContent = "Connecting…";
      es = new EventSource("/api/stream?wallet=" + encodeURIComponent(w) + "&demo=" + d + "&threshold=10");
      es.addEventListener("snapshot", (ev) => {
        const s = JSON.parse(ev.data);
        document.getElementById("status").textContent = "LIVE · " + s.apiTier.toUpperCase() + " CoinGecko";
        document.getElementById("updated").textContent = new Date(s.fetchedAt).toLocaleTimeString();
        document.getElementById("ntitle").textContent = s.notificationTitle;
        document.getElementById("nbody").textContent = s.notificationBody;
        const bar = document.getElementById("nbar");
        bar.style.width = s.overallProgress + "%";
        bar.style.background = s.overallRisk === "CRITICAL" ? "#F43F5E" : s.overallRisk === "WARNING" ? "#F59E0B" : "#10B981";
        document.getElementById("positions").innerHTML = s.positions.map((p) => {
          const col = p.riskLevel === "CRITICAL" ? "#F43F5E" : p.riskLevel === "WARNING" ? "#F59E0B" : "#10B981";
          return '<div class="card">' +
            '<div style="display:flex;justify-content:space-between;align-items:center;gap:8px;">' +
              '<div style="font-weight:600;font-size:14px;">' + p.marketLabel + '</div>' +
              '<span class="pill ' + p.riskLevel + '">' + p.riskLevel + '</span>' +
            '</div>' +
            '<div style="font-size:11.5px;color:#64748B;margin-top:2px;">' + p.protocolLabel + (p.isLiveOnchain ? ' · Mainnet On-Chain' : '') + '</div>' +
            '<div class="bar-bg"><div class="bar-fill" style="width:' + p.progressScore + '%;background:' + col + '"></div></div>' +
            '<div class="row mono"><span>Distance to Liq</span><b>' + p.distanceToLiqPct + '% (' + p.sigmaToLiq + 'σ)</b></div>' +
            '<div class="row mono"><span>Mark → Liq Price</span><b>$' + p.markPriceUsd.toFixed(p.markPriceUsd >= 1 ? 2 : 4) + ' → $' + p.liquidationPriceUsd.toFixed(p.liquidationPriceUsd >= 1 ? 2 : 4) + '</b></div>' +
            '<div class="row mono"><span>Size / Collateral</span><b>$' + Math.round(p.sizeUsd).toLocaleString() + ' / $' + Math.round(p.collateralUsd).toLocaleString() + '</b></div>' +
            '<div class="row mono"><span>CoinGecko 24h Vol</span><b>' + (p.coingeckoRisk ? p.coingeckoRisk.realizedVol24hPct.toFixed(1) + '%' : '--') + '</b></div>' +
            (p.coingeckoRisk && p.coingeckoRisk.whaleWarning ? '<div style="margin-top:8px;font-size:11.5px;color:#FCD34D;">⚠ ' + p.coingeckoRisk.whaleWarning + '</div>' : '') +
            '<div style="margin-top:12px;"><a href="' + p.rescueUrl + '" target="_blank" style="color:#34D399;font-size:12px;text-decoration:none;font-weight:600;">' + p.rescueLabel + ' →</a></div>' +
          '</div>';
        }).join("");
      });
      es.addEventListener("alert", (ev) => {
        const a = JSON.parse(ev.data);
        document.getElementById("toast").textContent = "PUSH SENT: " + a.title + " — " + a.body;
      });
    }
    async function sendTestAlert() {
      const w = document.getElementById("wallet").value.trim();
      const d = document.getElementById("demo").checked;
      const r = await fetch("/api/alerts/test", {
        method: "POST",
        headers: {"Content-Type": "application/json"},
        body: JSON.stringify({ wallet: w, demo: d })
      }).then(x => x.json());
      document.getElementById("toast").textContent = "Dispatched to " + r.deliveredToSseClients + " connected Seeker device(s) · " + r.alert.title;
    }
    connect();
  </script>
</body>
</html>`);
});

app.listen(PORT, "0.0.0.0", () => {
  console.log(`LiqPulse Railway Watcher running on http://0.0.0.0:${PORT}`);
});
