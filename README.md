<p align="left">
  <img src="docs/pushpal-icon.png" alt="PushPal Icon" width="72" />
</p>

# PushPal

**Sleep without getting liquidated on Solana.**

PushPal is a **read-only, zero-signing Solana Seeker** companion and cloud watcher that monitors your **Perps, Lending, Concentrated LP, and NFT Floor** positions across **8 live integrations**—enriched with **CoinGecko Onchain volatility (σ), 24h sparklines, and whale/anomalous swap telemetry**—and streams a **live Position Progress Bar + High-Priority Alerts** directly into your Android notification bar with **1-Tap Rescue** actions.

### Supported Watch-Only Integrations (2 Per Category)

| Category | Integrations | What PushPal Tracks |
|---|---|---|
| **Perps** | **Jupiter Perps**, **Hyperliquid** | Live leverage, mark → liquidation price, distance %, CoinGecko σ-volatility |
| **Lend** | **Kamino**, **Save (Solend)** | Health Factor, LTV, collateral liquidation cliff |
| **LP** | **Raydium CLMM**, **Orca Whirlpools** | Concentrated liquidity tick-edge proximity (Out-of-Range warnings) |
| **NFTs** | **Magic Eden (Solana)**, **OpenSea (via CoinGecko)** | Live collection floor (`Mad Lads` in SOL, `Pudgy Penguins` in ETH) & floor drop alerts |

Built for **Long Tail: A CoinGecko API Hackathon on Solana**.

[![Download Seeker APK](https://img.shields.io/badge/Download-Seeker%20APK%20v1.0.0-10B981?style=for-the-badge)](https://github.com/penguinpecker/PushPal/releases/tag/v1.0.0)
[![Live Railway Server](https://img.shields.io/badge/Live%20Console-Railway-0E1118?style=for-the-badge)](https://liqpulse-api-production.up.railway.app)
[![License: MIT](https://img.shields.io/badge/License-MIT-334155?style=for-the-badge)](LICENSE)

---

## Live Deployment & Install

| Resource | Link |
|---|---|
| **Installable Solana Seeker APK** | [PushPal-Seeker-v1.0.0.apk](https://github.com/penguinpecker/PushPal/releases/tag/v1.0.0) (pre-wired to live Railway backend) |
| **Live Railway Watcher & Web Console** | https://liqpulse-api-production.up.railway.app |
| **Live Health Endpoint** | https://liqpulse-api-production.up.railway.app/health |
| **Live Positions API Sample** | https://liqpulse-api-production.up.railway.app/api/positions?demo=true |

---

## Screenshots (Live End-to-End on Seeker Emulator)

<table>
  <tr>
    <td align="center" width="33%">
      <strong>Home</strong><br /><br />
      <img src="docs/app-home.png" alt="PushPal Solana Seeker Home" width="240" />
    </td>
    <td align="center" width="33%">
      <strong>1-Tap Rescue Sheet</strong><br /><br />
      <img src="docs/position-sheet.png" alt="PushPal Position Rescue Sheet" width="240" />
    </td>
    <td align="center" width="33%">
      <strong>Notification Bar</strong><br /><br />
      <img src="docs/notification-bar.png" alt="PushPal Live Android Notification Bar" width="240" />
    </td>
  </tr>
</table>

---

## Why PushPal?

Standard Solana lending and perp protocols only liquidate you *after* the oracle breaches your health factor—giving you seconds, not minutes, to react. PushPal closes that gap natively on your phone:

1. **Live On-Chain Position Tracking:** Reads real Solana mainnet positions from **Kamino Lending** (`api.kamino.finance`) and **Jupiter Perps** (`perps-api.jup.ag`) for any wallet address—plus an optional live CoinGecko-priced simulation toggle so judges without open leveraged debt can test instantly.
2. **CoinGecko Predictive Risk Layer:**
   - **σ-Distance to Liquidation:** Computes 24h realized volatility from CoinGecko hourly DEX OHLCV bars to translate raw `% to liquidation` into real statistical risk (e.g., `1.6% to Liq = 0.6σ move in today's volatility`).
   - **Whale & Anomalous Dump Early Warning:** Scans the latest 300 Solana pool trades via CoinGecko for `is_anomalous` bursts and single whale sells exceeding `2%` of pool TVL—warning you *before* cascading wicks trigger liquidation.
3. **Live Position Progress Bar in the Notification Shade:** Uses an Android Foreground Service (`NotificationCompat.Builder.setProgress`) connected over a persistent **Server-Sent Events (SSE)** push stream to our Railway server, rendering a continuously updating health progress bar directly in your Android status shade—with **zero Firebase configuration required**.
4. **High-Priority Critical Alerts + 1-Tap Rescue:** When distance-to-liquidation breaches your custom threshold (or a critical whale shock hits), PushPal fires a heads-up vibration alert with a **`Rescue Now`** button opening directly into Kamino Lending or Jupiter Perps.
5. **Optional Google Cloud FCM Support:** Also includes a zero-bloat **Google Cloud FCM HTTP v1** dispatcher (`server/src/fcm.ts`) for waking killed apps when `FCM_SERVICE_ACCOUNT_JSON` is configured on Railway.

---

## Architecture

```mermaid
flowchart LR
    K["Kamino Lending API\n(Mainnet Obligations)"] --> S
    J["Jupiter Perps API\n(Mainnet Positions)"] --> S
    CG["CoinGecko Onchain API\n(Pools, OHLCV Vol, 300 Trades)\nServer-Side Key Only"] --> S

    S["PushPal Railway Watcher Server\n(Node.js + Express + TypeScript)"]
    S -->|"SSE /api/stream\n(Live Snapshots + Alerts)"| A["Solana Seeker Android App\n(Kotlin + Jetpack Compose)"]
    S -.->|"Optional Google Cloud\nFCM HTTP v1 Push"| A
    S -->|"Live Preview Console"| W["Web Dashboard\n(GET /)"]

    A --> N1["Persistent Notification Bar\n(Live 0-100 Health Progress)"]
    A --> N2["High-Priority Heads-Up Alert\n(Vibration + 1-Tap Rescue)"]
```

---

## CoinGecko API Integration

`COINGECKO_API_KEY` is stored **exclusively on the Railway backend** (never bundled into the Android APK) with in-memory TTL caching and automatic support for both **Demo** (`api.coingecko.com`) and **Pro / Analyst** (`pro-api.coingecko.com`) tiers via `COINGECKO_API_TIER`.

| CoinGecko Endpoint | Purpose in PushPal |
|---|---|
| `GET /api/v3/onchain/networks/solana/tokens/{mint}/pools` | Locates the deepest Solana DEX pool, live USD price, TVL, and 24h change for every collateral and perp asset |
| `GET /api/v3/onchain/networks/solana/pools/{pool}/ohlcv/hour?aggregate=1&limit=48` | Computes 24h realized log-return volatility to derive **σ-Distance to Liquidation** |
| `GET /api/v3/onchain/networks/solana/pools/{pool}/trades` | Inspects the latest 300 on-chain swaps for `is_anomalous` outlier clusters and whale sell shocks (`% of pool TVL`) |
| `GET /api/v3/simple/price` | Global spot price fallback for major assets |

---

## Server API Reference

Base URL: `https://liqpulse-api-production.up.railway.app`

| Method & Endpoint | Description |
|---|---|
| `GET /` | Live web monitoring console with Android notification bar preview & test-alert trigger |
| `GET /health` | Service status, active SSE Seeker connections (`activeSseClients`), and FCM readiness |
| `GET /api/positions?wallet=<pubkey>&demo=true` | Returns normalized Kamino + Jupiter Perps positions enriched with CoinGecko σ-volatility & whale telemetry |
| `GET /api/stream?wallet=<pubkey>&demo=true&threshold=10` | Persistent Server-Sent Events (SSE) push stream emitting `snapshot` updates (every 12s) and `alert` events |
| `POST /api/alerts/test` | Dispatches an immediate `CRITICAL` liquidation alert to all connected Seeker SSE devices & FCM tokens |
| `POST /api/devices/register` | Registers an Android FCM token + wallet + alert threshold for optional Google Cloud background push |
| `GET /api/alerts/recent` | Returns the latest 50 dispatched liquidation alerts |

---

## Quickstart

### 1. Install on Solana Seeker (Fastest)
1. Download [`PushPal-Seeker-v1.0.0.apk`](https://github.com/penguinpecker/PushPal/releases/tag/v1.0.0) directly on your Seeker phone, or install via ADB:
   ```bash
   adb install -r PushPal-Seeker-v1.0.0.apk
   ```
2. Open **PushPal** → tap **Start Live Bar** and allow Android notification permission.
3. Pull down your Android notification shade to see the live **Position Health Progress Bar**.
4. Tap **Test Alert** (or trigger an alert from `https://liqpulse-api-production.up.railway.app`) to see the high-priority liquidation alert and **`Rescue Now`** action.
5. Tap **Edit** inside the app to monitor any Solana wallet address or switch Railway server URLs.

### 2. Run Watcher Server Locally
```bash
cd server
cp .env.example .env
# Add your COINGECKO_API_KEY (demo or pro) to server/.env
npm install
npm run build
npm start
# Open http://localhost:3001
```

### 3. Deploy Your Own Server to Railway
```bash
cd server
railway login
railway init --name pushpal-watcher
railway add --service pushpal-api \
  --variables COINGECKO_API_KEY=YOUR_KEY \
  --variables COINGECKO_API_TIER=demo \
  --variables PORT=3001
railway domain --service pushpal-api --port 3001
railway up --service pushpal-api
```
*(Optional)* Add `FCM_SERVICE_ACCOUNT_JSON` in Railway service variables to enable Google Cloud FCM HTTP v1 background pushes alongside the built-in SSE stream.

### 4. Build Android APK from Source
Requires JDK 17 and Android SDK (API 35):
```bash
cd android
./gradlew assembleDebug -PRAILWAY_URL=https://liqpulse-api-production.up.railway.app
# Output: android/app/build/outputs/apk/debug/app-debug.apk
```

---

## Project Structure

```text
PushPal/
├── server/                       # Railway Node.js + TypeScript watcher & push server
│   ├── src/
│   │   ├── index.ts              # Express API, SSE push stream, test alerts & web console
│   │   ├── protocols.ts          # Kamino Lending & Jupiter Perps live mainnet readers
│   │   ├── coingecko.ts          # CoinGecko Onchain pools, OHLCV volatility & whale risk
│   │   ├── fcm.ts                # Optional Google Cloud FCM HTTP v1 JWT push sender
│   │   └── types.ts              # Shared position, snapshot & alert schemas
│   ├── Dockerfile                # Multi-stage Alpine production image for Railway
│   ├── railway.json              # Railway build & /health check config
│   └── .env.example              # Environment variable template
├── android/                      # Native Kotlin + Jetpack Compose Solana Seeker app
│   └── app/src/main/java/com/liqpulse/seeker/
│       ├── MainActivity.kt       # Compose UI, live bar controls, threshold slider & cards
│       ├── LiqPulseMonitorService.kt  # Foreground Service + OkHttp SSE push listener
│       ├── NotificationHelper.kt # Live progress bar channel & critical heads-up alerts
│       └── Models.kt             # JSON parsers for Railway snapshots & alerts
├── docs/                         # End-to-end verified emulator screenshots
├── LICENSE                       # MIT License
└── README.md
```

---

## License

Released under the [MIT License](LICENSE).
