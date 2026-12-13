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

// Clean OLED PushPal Web Console
app.get("/", (_req, res) => {
  res.setHeader("Content-Type", "text/html; charset=utf-8");
  res.send(`<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>PushPal</title>
  <style>
    :root { color-scheme: dark; }
    * { box-sizing: border-box; }
    body { margin: 0; font-family: -apple-system, BlinkMacSystemFont, "Inter", system-ui, sans-serif; background: #000; color: #FAFAFA; }
    .wrap { max-width: 680px; margin: 0 auto; padding: 32px 20px 80px; }
    .top { display: flex; justify-content: space-between; align-items: center; margin-bottom: 36px; }
    .brand { display: flex; align-items: center; gap: 10px; font-weight: 600; font-size: 19px; letter-spacing: -0.02em; }
    .dot { width: 7px; height: 7px; border-radius: 99px; background: #34D399; display: inline-block; }
    .pill { font-family: ui-monospace, monospace; font-size: 12px; padding: 6px 12px; border-radius: 999px; background: #111114; color: #A1A1AA; display: inline-flex; align-items: center; gap: 7px; }
    .hero { margin-bottom: 28px; }
    .hero-num { font-size: 56px; font-weight: 700; letter-spacing: -0.04em; line-height: 1; font-variant-numeric: tabular-nums; }
    .hero-sub { color: #71717A; font-size: 14px; font-family: ui-monospace, monospace; margin-top: 8px; }
    .bar-bg { height: 6px; background: #232329; border-radius: 999px; overflow: hidden; margin-top: 14px; }
    .bar-fill { height: 100%; border-radius: 999px; transition: width .25s ease; }
    .controls { display: flex; gap: 10px; margin: 24px 0; }
    input[type=text] { flex: 1; background: #111114; border: 0; color: #FAFAFA; border-radius: 999px; padding: 12px 18px; font-family: ui-monospace, monospace; font-size: 13px; outline: none; }
    button { background: #FAFAFA; color: #09090B; border: 0; border-radius: 999px; padding: 12px 20px; font-weight: 600; font-size: 13.5px; cursor: pointer; }
    button.sec { background: #1A1A1F; color: #FAFAFA; }
    .list { display: flex; flex-direction: column; gap: 12px; }
    .card { background: #111114; border-radius: 20px; padding: 18px 20px; }
    .card-top { display: flex; justify-content: space-between; align-items: center; }
    .card-title { font-weight: 600; font-size: 16px; letter-spacing: -0.02em; }
    .card-meta { color: #71717A; font-size: 13px; margin-left: 8px; font-weight: 400; }
    .card-pct { font-family: ui-monospace, monospace; font-weight: 600; font-size: 16px; font-variant-numeric: tabular-nums; }
    .card-foot { display: flex; justify-content: space-between; margin-top: 12px; font-family: ui-monospace, monospace; font-size: 12px; color: #71717A; }
    .card-foot a { color: #FAFAFA; text-decoration: none; font-weight: 500; }
    .toast { font-family: ui-monospace, monospace; font-size: 12px; color: #34D399; margin-top: 10px; min-height: 16px; }
  </style>
</head>
<body>
  <div class="wrap">
    <div class="top">
      <div class="brand">
        <svg width="24" height="24" viewBox="0 0 48 48" fill="none"><path d="M14 24A10 10 0 0 1 24 14" stroke="#FAFAFA" stroke-opacity=".35" stroke-width="3.2" stroke-linecap="round"/><path d="M19 24A5 5 0 0 1 24 19" stroke="#FAFAFA" stroke-opacity=".75" stroke-width="3.2" stroke-linecap="round"/><circle cx="24" cy="24" r="4.5" fill="#FAFAFA"/><circle cx="33" cy="15" r="3" fill="#34D399"/></svg>
        PushPal
      </div>
      <span class="pill"><span class="dot"></span><span id="status">Live</span></span>
    </div>

    <div class="hero">
      <div style="display:flex;align-items:baseline;gap:10px;">
        <span class="hero-num" id="heroPct">--%</span>
        <span style="color:#71717A;font-size:15px;">to liq</span>
      </div>
      <div class="hero-sub" id="heroSub">Connecting…</div>
      <div class="bar-bg"><div class="bar-fill" id="heroBar" style="width:0%"></div></div>
      <div class="toast" id="toast"></div>
    </div>

    <div class="controls">
      <input type="text" id="wallet" value="${DEFAULT_LIVE_WALLET}" placeholder="Solana wallet" />
      <button onclick="connect()">Watch</button>
      <button class="sec" onclick="sendTestAlert()">Test Push</button>
    </div>

    <div class="list" id="positions"></div>
  </div>
  <script>
    let es = null;
    const rc = (r) => r === "CRITICAL" ? "#FB7185" : r === "WARNING" ? "#FBBF24" : "#34D399";
    const fmt = (v) => v >= 1000 ? "$" + Math.round(v).toLocaleString() : v >= 1 ? "$" + v.toFixed(2) : "$" + v.toFixed(4);
    function connect() {
      if (es) es.close();
      const w = document.getElementById("wallet").value.trim();
      es = new EventSource("/api/stream?wallet=" + encodeURIComponent(w) + "&demo=true&threshold=10");
      es.addEventListener("snapshot", (ev) => {
        const s = JSON.parse(ev.data);
        const top = s.positions[0];
        document.getElementById("status").textContent = "Live";
        if (top) {
          const c = rc(top.riskLevel);
          const hp = document.getElementById("heroPct");
          hp.textContent = top.distanceToLiqPct.toFixed(1) + "%";
          hp.style.color = c;
          document.getElementById("heroSub").textContent = top.marketSymbol + (top.protocol === "kamino" ? " / USDC" : "-PERP") + " · " + top.sigmaToLiq.toFixed(1) + "σ";
          const hb = document.getElementById("heroBar");
          hb.style.width = Math.max(3, top.progressScore) + "%";
          hb.style.background = c;
        }
        document.getElementById("positions").innerHTML = s.positions.map((p) => {
          const c = rc(p.riskLevel);
          const title = p.protocol === "kamino" ? p.collateralSymbol + " / USDC" : p.marketSymbol + "-PERP";
          const meta = p.protocol === "kamino" ? "HF " + p.healthFactor.toFixed(2) : p.leverage.toFixed(1) + "× " + (p.side === "short" ? "Short" : "Long");
          const proto = p.protocol === "kamino" ? "Kamino" : "Jupiter";
          return '<div class="card">' +
            '<div class="card-top">' +
              '<div><span class="card-title">' + title + '</span><span class="card-meta">' + meta + '</span></div>' +
              '<div class="card-pct" style="color:' + c + '">' + p.distanceToLiqPct.toFixed(1) + '%</div>' +
            '</div>' +
            '<div class="bar-bg" style="height:4px;margin-top:12px;"><div class="bar-fill" style="width:' + Math.max(3, p.progressScore) + '%;background:' + c + '"></div></div>' +
            '<div class="card-foot"><span>' + fmt(p.markPriceUsd) + ' → ' + fmt(p.liquidationPriceUsd) + '</span><a href="' + p.rescueUrl + '" target="_blank">' + proto + ' · Rescue →</a></div>' +
          '</div>';
        }).join("");
      });
      es.addEventListener("alert", (ev) => {
        const a = JSON.parse(ev.data);
        document.getElementById("toast").textContent = "Push sent · " + a.marketLabel;
      });
    }
    async function sendTestAlert() {
      const w = document.getElementById("wallet").value.trim();
      const r = await fetch("/api/alerts/test", {
        method: "POST",
        headers: {"Content-Type": "application/json"},
        body: JSON.stringify({ wallet: w, demo: true })
      }).then(x => x.json());
      document.getElementById("toast").textContent = "Dispatched to " + r.deliveredToSseClients + " device(s)";
    }
    connect();
  </script>
</body>
</html>`);
});

app.listen(PORT, "0.0.0.0", () => {
  console.log(`LiqPulse Railway Watcher running on http://0.0.0.0:${PORT}`);
});
