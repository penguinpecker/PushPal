<p align="center">
  <img src="docs/hero-banner.png" alt="PushPal — Stay ahead of liquidation on Solana Seeker" width="100%" />
</p>

<p align="center">
  <strong>Native Solana Seeker alerts for Perps, Kamino Lending, Active NFT Listings &amp; Tokens.</strong><br />
  Connect via <strong>Solana Mobile Wallet Adapter (MWA 2.0)</strong> or paste any public key read-only — powered by live on-chain readers, <strong>CoinGecko Onchain API</strong>, and a <strong>Cloudflare Workers &amp; Containers</strong> SSE push server.
</p>

<p align="center">
  <a href="https://github.com/penguinpecker/PushPal/raw/main/apk/PushPal-Seeker.apk">
    <img src="https://img.shields.io/badge/Download-Seeker%20APK%20v1.0.0-2474FF?style=for-the-badge&logo=android&logoColor=white" alt="Download Seeker APK" />
  </a>
  <a href="https://liqpulse-api.penguinpecker1.workers.dev">
    <img src="https://img.shields.io/badge/Live%20Server-Cloudflare-F38020?style=for-the-badge&logo=cloudflare&logoColor=white" alt="Live Cloudflare Server" />
  </a>
  <img src="https://img.shields.io/badge/Solana%20Mobile-MWA%202.0%20%2B%20Seeker-16A34A?style=for-the-badge" alt="Solana Mobile MWA 2.0" />
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-MIT-6B7280?style=for-the-badge" alt="MIT License" />
  </a>
</p>

---

## Why PushPal?

Solana DeFi protocols don't call your phone before a wick liquidates your position—and Magic Eden won't ping your Seeker the second your listed NFT fills. PushPal turns your phone's notification shade into a live Solana command center:

- **Connect Wallet (MWA 2.0) OR Paste Read-Only:** Tap **Connect Wallet** to authorize via Seed Vault / Phantom / Fake Wallet and sign a safe off-chain alert verification message—or paste any public Solana address read-only with zero signing.
- **100% Real Mainnet Data Only:** Zero fake or stock positions. Every card reflects live Solana mainnet state + real-time **CoinGecko Onchain API** pricing, 24h realized volatility (σ), and hourly OHLCV sparklines.
- **Per-Position Notification Types:** Choose exactly what alerts you want on *each individual position*—pin a **Live Position Bar** in your Android status shade, arm **Liquidation** warnings, get an instant **`NFT Sold!`** push on active listings, or watch sharp **Price Moves**.
- **Anti-Spam Smart Deduplication:** State-change tracking on both the Cloudflare watcher and Android guarantees you never get spammed with duplicate alerts—PushPal only re-pings if risk escalates (`WARNING → CRITICAL`), liquidation distance tightens further (`≥ 1.5%`), or an NFT sells.

---

## Product Tour (Real Solana Seeker & Android Captures)

<table>
  <tr>
    <td align="center" width="33%">
      <strong>1. Connect Wallet or Paste</strong><br />
      <sub>Animated Solana funnel · MWA 2.0 + Read-only paste</sub><br /><br />
      <img src="docs/wallet-onboarding.png" alt="PushPal Solana Funnel Landing with Connect Wallet and Paste" width="245" />
    </td>
    <td align="center" width="33%">
      <strong>2. Flip Your Alerts</strong><br />
      <sub>Per-app switches &amp; per-position alert types</sub><br /><br />
      <img src="docs/choose-alerts.png" alt="PushPal Per-Position Alert Toggles" width="245" />
    </td>
    <td align="center" width="33%">
      <strong>3. Live Dashboard</strong><br />
      <sub>Official logos, live PnL, Mark → Liq, Listed NFTs &amp; Tokens</sub><br /><br />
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

## How Solana Mobile is used

PushPal is a **100% native Android app (Kotlin + Jetpack Compose)** engineered specifically for **Solana Seeker**—not a wrapped web app or PWA:

1. **Solana Mobile Wallet Adapter (`mobile-wallet-adapter-clientlib-ktx:2.0.8`):**
   - Implemented in [`SolanaMwaManager.kt`](android/app/src/main/java/com/liqpulse/seeker/SolanaMwaManager.kt) using `ActivityResultSender`, `ConnectionIdentity`, and `MobileWalletAdapter.transact(sender)`.
   - Connects natively to **Seed Vault Wallet on Seeker** (as well as Phantom, Solflare, and Solana Mobile Fake Wallet), retrieves the user's Solana public key, and executes `signMessagesDetached(...)` in the same session for a zero-risk off-chain alert verification signature (`MWA ✓` badge on Home).
   - Also supports pasting any public Solana wallet read-only alongside MWA connect so users can monitor multiple wallets effortlessly.
2. **Phone-Native Foreground Notification Bar (`LiqPulseMonitorService.kt` + `NotificationHelper.kt`):**
   - Uses an Android `dataSync` Foreground Service over a persistent OkHttp Server-Sent Events (SSE) stream to render a continuously updating **0–100 Position Health Progress Bar** (`NotificationCompat.Builder.setProgress`) directly inside the Android notification shade—something a browser tab cannot do.
   - Dispatches high-priority heads-up vibration alerts (`pushpal_alerts` channel) with the PushPal app logo and 1-tap deep links (`Rescue`, `Repay`, `Listing`) directly into Jupiter Perps, Kamino Lend, and Magic Eden.
3. **Native Android 12+ SplashScreen & Haptics:**
   - Zero-flash `androidx.core:core-splashscreen` launch transition and tactile haptic feedback on every switch, chip, and action.

---

## How CoinGecko API is used

Built for **Long Tail: A CoinGecko API Hackathon on Solana**. `COINGECKO_API_KEY` stays **exclusively in Cloudflare Worker secrets** (never bundled in the Android APK or committed to git) with TTL caching, Demo/Pro tier auto-routing (`COINGECKO_API_TIER`), and clickable **`Market data by CoinGecko API`** attribution wherever market data is displayed.

| CoinGecko Endpoint | Role in PushPal |
|---|---|
| `GET /api/v3/onchain/networks/solana/tokens/multi/{mints}` | Batch-resolves token symbols, names, and 24h volume for every SPL token discovered in a user's wallet |
| `GET /api/v3/onchain/simple/networks/solana/token_price/{mints}?include_24hr_price_change=true` | Batch-prices up to 30 Solana wallet tokens & SOL/USD conversion for Magic Eden listings in one call |
| `GET /api/v3/onchain/networks/solana/tokens/{mint}/pools` | Locates the deepest Solana DEX pool (matching exact base/quote side) for collateral and perp assets |
| `GET /api/v3/onchain/networks/solana/pools/{pool}/ohlcv/hour?aggregate=1&limit=48` | Powers live 24h sparklines and calculates 24h realized log-return volatility for **σ-Distance to Liquidation** |
| `GET /api/v3/onchain/networks/solana/pools/{pool}/trades` | Scans the latest 300 pool swaps for `is_anomalous` bursts and whale sells (`≥ 2%` of pool TVL) |
| `GET /api/v3/simple/price` | Spot price cross-check for major Solana assets |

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
| **Live Cloudflare Watcher & Console** | https://liqpulse-api.penguinpecker1.workers.dev |
| **Live Health Check** | https://liqpulse-api.penguinpecker1.workers.dev/health |

### Try Immediately with Real Active Mainnet Wallets
Connect your Seeker wallet via **MWA** or paste any public address below read-only:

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

    S["PushPal Cloudflare Watcher\n(Cloudflare Workers · Containers · Express)"]
    S -->|"SSE /api/stream\nPer-position posModes\n+ Anti-Spam State Dedupe"| A["Solana Seeker Android App\n(Kotlin · Jetpack Compose · MWA 2.0)"]
    S -.->|"Optional Google Cloud\nFCM HTTP v1 Push"| A

    W["Seed Vault / Phantom / Fake Wallet"] <-->|"MWA 2.0 Connect + Sign"| A
    A --> N1["Live Position Bar\n(0–100 Status Shade Meter)"]
    A --> N2["Instant Push Alerts\n(Liquidation · NFT Sold · Price Move)"]
```

---

## Server API Reference

Base URL: `https://liqpulse-api.penguinpecker1.workers.dev`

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
2. Open **PushPal** → tap **`Connect Wallet`** to connect & sign via Solana Mobile Wallet Adapter (Seed Vault / Phantom / Fake Wallet), **or** paste any public Solana address read-only and tap **`Scan →`**.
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

### 3. Deploy Server to Cloudflare Workers & Containers
```bash
cd cloudflare
npm install
npx wrangler login
npx wrangler secret put COINGECKO_API_KEY
npx wrangler deploy
```
*(Optional)* Set `FCM_SERVICE_ACCOUNT_JSON` via `npx wrangler secret put FCM_SERVICE_ACCOUNT_JSON` to also dispatch Google Cloud FCM HTTP v1 pushes via `server/src/fcm.ts`.

### 4. Build Android APK from Source
Requires JDK 17 and Android SDK (API 35):
```bash
cd android
./gradlew assembleDebug -PSERVER_URL=https://liqpulse-api.penguinpecker1.workers.dev
# Output: android/app/build/outputs/apk/debug/app-debug.apk
```

---

## Project Structure

```text
PushPal/
├── apk/
│   └── PushPal-Seeker.apk             # Pre-built installable Seeker APK (wired to live Cloudflare backend)
├── cloudflare/                        # Cloudflare Workers + Containers deployment wrapper
│   ├── src/index.ts                   # Durable Object Container proxy (LiqPulseContainer)
│   └── wrangler.jsonc                 # Cloudflare Worker, Container & Durable Object config
├── server/                            # Node.js + TypeScript watcher & push server (runs inside Cloudflare Container)
│   ├── src/
│   │   ├── index.ts                   # Express API, SSE push stream, per-position posModes, NFT sale watcher & anti-spam dedupe
│   │   ├── protocols.ts               # Live Jupiter Perps, Kamino Lending, Magic Eden active listings & Solana RPC readers
│   │   ├── coingecko.ts               # CoinGecko Onchain batch token pricing, pools, OHLCV volatility & whale risk
│   │   ├── fcm.ts                     # Optional Google Cloud FCM HTTP v1 push dispatcher
│   │   └── types.ts                   # Shared telemetry & alert schemas
│   ├── Dockerfile                     # Production Alpine container image for Cloudflare Containers
│   └── .env.example                   # Environment variable template (no real keys)
├── android/                           # Native Kotlin + Jetpack Compose Solana Seeker app
│   └── app/src/main/
│       ├── java/com/liqpulse/seeker/
│       │   ├── MainActivity.kt        # Splash, animated Solana funnel, MWA + paste flow, per-position chips, home & rescue sheets
│       │   ├── SolanaMwaManager.kt    # Solana Mobile Wallet Adapter 2.0 (connect + signMessagesDetached) & Base58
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
