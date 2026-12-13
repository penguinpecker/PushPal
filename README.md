<p align="center">
  <img src="docs/hero-banner.png" alt="PushPal — Stay ahead of liquidation on Solana Seeker" width="100%" />
</p>

<p align="center">
  <strong>Read-only, zero-signing Solana Seeker alerts for Perps, Kamino Lending, Active NFT Listings &amp; Tokens.</strong><br />
  Powered by live on-chain readers, <strong>CoinGecko Onchain API</strong> volatility &amp; sparklines, and a Railway SSE push server.
</p>

<p align="center">
  <a href="https://github.com/penguinpecker/PushPal/releases/tag/v1.0.0">
    <img src="https://img.shields.io/badge/Download-Seeker%20APK%20v1.0.0-2474FF?style=for-the-badge&logo=android&logoColor=white" alt="Download Seeker APK" />
  </a>
  <a href="https://liqpulse-api-production.up.railway.app">
    <img src="https://img.shields.io/badge/Live%20Server-Railway-181A20?style=for-the-badge&logo=railway&logoColor=white" alt="Live Railway Server" />
  </a>
  <img src="https://img.shields.io/badge/Solana-Read--Only%20%C2%B7%20No%20Signing-16A34A?style=for-the-badge" alt="Solana Read-Only" />
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-MIT-6B7280?style=for-the-badge" alt="MIT License" />
  </a>
</p>

---

## Why PushPal?

Solana DeFi protocols don't call your phone before a wick liquidates your position—and Magic Eden won't ping your Seeker the second your listed NFT fills.

**PushPal fixes that with zero wallet connection risk:**
- **100% Read-Only (No Wallet Signing):** Just paste any public Solana wallet address. Never sign a transaction, never expose a seed phrase, zero drainer surface.
- **100% Real Mainnet Data Only:** Zero fake or stock positions. Every card reflects live Solana mainnet state + real-time **CoinGecko Onchain API** pricing, 24h realized volatility (σ), and hourly OHLCV sparklines.
- **Per-Position Notification Types:** Choose exactly what alerts you want on *each individual position*—pin a **Live Position Bar** in your Android status shade, arm **Liquidation** danger warnings, get an instant **`NFT Sold!`** push on active listings, or watch sharp **Price Moves**.
- **Anti-Spam Smart Deduplication:** State-change tracking on both the Railway server and Android guarantees you never get spammed with duplicate alerts—PushPal only re-pings if risk escalates (`WARNING → CRITICAL`), liquidation distance tightens further (`≥ 1.5%`), or an NFT sells.

---

## Product Tour (Real Solana Seeker & Android Captures)

<table>
  <tr>
    <td align="center" width="33%">
      <strong>1. Drop a Solana Wallet</strong><br />
      <sub>Animated signal funnel · 1-tap Paste &amp; Scan</sub><br /><br />
      <img src="docs/wallet-onboarding.png" alt="PushPal Solana Funnel Landing" width="245" />
    </td>
    <td align="center" width="33%">
      <strong>2. Flip Your Alerts</strong><br />
      <sub>Per-app switches &amp; per-position alert types</sub><br /><br />
      <img src="docs/choose-alerts.png" alt="PushPal Per-Position Alert Toggles" width="245" />
    </td>
    <td align="center" width="33%">
      <strong>3. Live Dashboard</strong><br />
      <sub>Real PnL, Mark → Liq, Active Listings &amp; Tokens</sub><br /><br />
      <img src="docs/app-home.png" alt="PushPal Home Dashboard" width="245" />
    </td>
  </tr>
</table>

<table>
  <tr>
    <td align="center" width="50%">
      <strong>4. Live CoinGecko Sparkline &amp; 1-Tap Rescue</strong><br />
      <sub>24h DEX OHLCV + dashed liquidation line + per-position alert pills</sub><br /><br />
      <img src="docs/position-sheet.png" alt="PushPal Detail Sheet and CoinGecko Sparkline" width="265" />
    </td>
    <td align="center" width="50%">
      <strong>5. Live Seeker Notification Bar &amp; Push Alerts</strong><br />
      <sub>Ongoing status-bar progress meter + high-priority alerts with PushPal logo</sub><br /><br />
      <img src="docs/notification-bar.png" alt="PushPal Live Android Notification Bar" width="265" />
    </td>
  </tr>
</table>

---

## Live Solana Integrations & Per-Position Alert Types

| Platform | Category | Live On-Chain Telemetry | Per-Position Alert Options |
|---|---|---|---|
| <img src="docs/logos/jupiter.png" width="20" valign="middle" /> **Jupiter Perps** | Perps | Side (`LONG`/`SHORT`), Leverage, Unrealized PnL ($ & %), Entry, Mark → Liquidation price, Size, Collateral, CoinGecko 24h σ-vol | `Live Position` · `Liquidation` |
| <img src="docs/logos/kamino.png" width="20" valign="middle" /> **Kamino Lend** | Lending | All mainnet markets, Borrow/Collateral pair, Health Factor (`HF`), Current LTV vs Liquidation LTV, Deposited, Borrowed, Borrow Limit, Est. Liq price | `Live Position` · `Liquidation` |
| <img src="docs/logos/magiceden.png" width="20" valign="middle" /> **Magic Eden** | Active NFT Listings | **Listed NFTs only** (`listStatus=listed`), Ask Price (SOL & USD), Live Collection Floor, Spread (`AT FLOOR` / `+X%`), `buyNow` sale detection | `NFT Sold` · `Live Listing` · `Floor Move` |
| <img src="docs/logos/solana.png" width="20" valign="middle" /> **Solana Wallet** | Spot Tokens | Native SOL + SPL balances via Solana Mainnet RPC, batch-priced with 24h change & OHLCV sparklines via CoinGecko Onchain API | `Price Move` · `Live Price` |

---

## Live Deployment & Demo Wallets

| Resource | Link |
|---|---|
| **Installable Solana Seeker APK (Direct)** | [**apk/PushPal-Seeker.apk**](https://github.com/penguinpecker/PushPal/raw/main/apk/PushPal-Seeker.apk) (or [GitHub Release v1.0.0](https://github.com/penguinpecker/PushPal/releases/tag/v1.0.0)) |
| **Live Railway Watcher & Console** | https://liqpulse-api-production.up.railway.app |
| **Live Health Check** | https://liqpulse-api-production.up.railway.app/health |

### Try Immediately with Real Active Mainnet Wallets
Copy any public address below and tap **`⚡ Paste & Scan`** inside PushPal on your Seeker:

| Showcase | Mainnet Public Address | Live Positions |
|---|---|---|
| **Multi-App (Perp + Listed NFT + SOL)** | `BLRRmsaUFPHKcWZaN6THkAUZQNT8Gwb6k1mWUzcek56f` | Jupiter `BTC-PERP LONG`, active Magic Eden listing, SOL |
| **Blue-Chip Active NFT Listings** | `Rj7pom1kMkC2vXkTsCxh4iVfzYh3x9Jmv7nFDdSDaZ5` | `Mad Lads` & `Retardio` actively listed at floor (Sale Alert ready) |
| **Kamino Lending + Tokens** | `G3bV6tczxxWsiMbcbBgwUHDGcwGnUgHmTMJrnNtzBgWA` | Kamino `SOL / USDC` borrow obligation (`LTV`, `HF`, Dep/Debt) + USDC/KMNO/SOL |

---

## Architecture

```mermaid
flowchart LR
    J["Jupiter Perps API\n(Mainnet Perp Positions)"] --> S
    K["Kamino Finance API\n(All Mainnet Lending Markets)"] --> S
    M["Magic Eden API\n(Active Listings + buyNow Sales)"] --> S
    R["Solana Mainnet RPC\n(SOL & SPL Balances)"] --> S
    CG["CoinGecko Onchain API\n(Batch Pricing, Pools, OHLCV Vol, 300 Trades)\nServer-Side Key Only"] --> S

    S["PushPal Railway Watcher\n(Node.js · Express · TypeScript)"]
    S -->|"SSE /api/stream\nFiltered by per-position posModes\n+ Anti-Spam State Dedupe"| A["Solana Seeker Android App\n(Kotlin · Jetpack Compose · Foreground Service)"]
    S -.->|"Optional Google Cloud\nFCM HTTP v1 Push"| A

    A --> N1["Live Position Bar\n(0–100 Status Shade Meter)"]
    A --> N2["Instant Push Alerts\n(Liquidation · NFT Sold · Price Move)"]
```

---

## CoinGecko Onchain API Integration

Built for **Long Tail: A CoinGecko API Hackathon on Solana**. `COINGECKO_API_KEY` stays **strictly on the Railway backend** (never bundled in the APK) with TTL caching and automatic Demo / Pro tier routing (`COINGECKO_API_TIER`).

| CoinGecko Endpoint | How PushPal Uses It |
|---|---|
| `GET /api/v3/onchain/networks/solana/tokens/multi/{mints}` | Batch-resolves token symbols, names, and 24h volume for every SPL token discovered in a user's wallet |
| `GET /api/v3/onchain/simple/networks/solana/token_price/{mints}?include_24hr_price_change=true` | Batch-prices up to 30 Solana wallet tokens & SOL/USD conversion for Magic Eden listings in one call |
| `GET /api/v3/onchain/networks/solana/tokens/{mint}/pools` | Locates the deepest Solana DEX pool (accurately matching base/quote side) for collateral and perp assets |
| `GET /api/v3/onchain/networks/solana/pools/{pool}/ohlcv/hour?aggregate=1&limit=48` | Powers live 24h sparklines and calculates 24h realized log-return volatility for **σ-Distance to Liquidation** |
| `GET /api/v3/onchain/networks/solana/pools/{pool}/trades` | Scans the latest 300 pool swaps for `is_anomalous` bursts and whale sells (`≥ 2%` of pool TVL) |
| `GET /api/v3/simple/price` | Spot price cross-check for major Solana assets |

---

## Server API Reference

Base URL: `https://liqpulse-api-production.up.railway.app`

| Method & Endpoint | Description |
|---|---|
| `GET /health` | Server health, active SSE device count (`activeSseClients`), and FCM readiness |
| `GET /api/positions?wallet=<pubkey>` | Returns all live mainnet Jupiter Perps, Kamino Lending, Magic Eden active listings, and Solana wallet positions |
| `GET /api/stream?wallet=<pubkey>&threshold=10&apps=...&positions=...&posModes=...` | Persistent SSE stream delivering live snapshots, state-deduplicated liquidation/price alerts, and instant Magic Eden `NFT Sold!` events strictly per position's chosen alert types |
| `POST /api/alerts/test` | Dispatches an immediate test push notification for the highest-priority enabled position |
| `POST /api/devices/register` | Registers an Android FCM token for optional Google Cloud FCM HTTP v1 background push |
| `GET /api/alerts/recent` | Returns the latest 50 dispatched alert events |

---

## Quickstart

### 1. Install on Solana Seeker (Fastest)
1. Download [`apk/PushPal-Seeker.apk`](https://github.com/penguinpecker/PushPal/raw/main/apk/PushPal-Seeker.apk) (or via [Release v1.0.0](https://github.com/penguinpecker/PushPal/releases/tag/v1.0.0)) directly on your Seeker, or install via ADB:
   ```bash
   adb install -r apk/PushPal-Seeker.apk
   ```
2. Open **PushPal** → tap **`⚡ Paste & Scan`** (or paste any Solana address and tap **`Scan Positions →`**).
3. In **Flip Your Alerts**, switch on the apps/positions you care about and toggle individual alert types (`Live Position`, `Liquidation`, `NFT Sold`, `Floor Move`, `Price Move`).
4. Tap **`Turn On Alerts`** and pull down your notification shade to see your live status bar + PushPal logo alerts.

### 2. Run Watcher Server Locally
```bash
cd server
cp .env.example .env
# Add your COINGECKO_API_KEY (demo or pro) to server/.env
npm install
npm run build
npm start
# Runs on http://localhost:3001
```

### 3. Deploy Server to Railway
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
*(Optional)* Set `FCM_SERVICE_ACCOUNT_JSON` in Railway to also dispatch Google Cloud FCM HTTP v1 pushes via `server/src/fcm.ts`.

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
├── server/                            # Railway Node.js + TypeScript watcher & push server
│   ├── src/
│   │   ├── index.ts                   # Express API, SSE push stream, per-position posModes, NFT sale watcher & anti-spam dedupe
│   │   ├── protocols.ts               # Live Jupiter Perps, Kamino Lending, Magic Eden active listings & Solana RPC readers
│   │   ├── coingecko.ts               # CoinGecko Onchain batch token pricing, pools, OHLCV volatility & whale risk
│   │   ├── fcm.ts                     # Optional Google Cloud FCM HTTP v1 push dispatcher
│   │   └── types.ts                   # Shared telemetry & alert schemas
│   ├── Dockerfile                     # Production container for Railway
│   └── railway.json                   # Railway build & /health check config
├── android/                           # Native Kotlin + Jetpack Compose Solana Seeker app
│   └── app/src/main/
│       ├── java/com/liqpulse/seeker/
│       │   ├── MainActivity.kt        # Splash, animated Solana funnel, per-position alert chips, home & rescue sheets
│       │   ├── LiqPulseMonitorService.kt  # Foreground Service + OkHttp SSE push listener
│       │   ├── NotificationHelper.kt  # Rounded PushPal logo notifications, live progress bar & anti-spam dedupe
│       │   └── Models.kt              # JSON parsers for snapshots, structured telemetry & alerts
│       └── res/
│           ├── drawable/              # PushPal mascot + official Kamino, Jupiter, Magic Eden & Solana logos
│           ├── font/                  # Bricolage Grotesque, Plus Jakarta Sans & JetBrains Mono
│           └── values/themes.xml      # Android 12+ zero-flash SplashScreen theme
├── docs/                              # Hero banner creative, official logos & live Seeker screenshots
├── LICENSE                            # MIT License
└── README.md
```

---

## License

Released under the [MIT License](LICENSE).
