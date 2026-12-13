# PushPal — Solana Seeker On-Chain Position Progress Bar & Liquidation Alerts

> Built for **Long Tail: A CoinGecko API Hackathon on Solana** (*Seeker Mobile Apps* / *Consumer Apps*).

**PushPal** (package `com.liqpulse.seeker`) monitors your live **Kamino Lending** and **Jupiter Perps** positions from a Railway watcher server, enriches every collateral & market token with **CoinGecko Onchain volatility (σ) and whale/anomalous swap telemetry**, and streams a **live Position Health Progress Bar + High-Priority Liquidation Warnings** directly into your **Solana Seeker** Android notification bar—with **1-Tap Rescue** actions.

## Architecture

```
Kamino Lending API + Jupiter Perps API + CoinGecko Onchain API (server-side key)
                       │
                       ▼
        LiqPulse Railway Watcher Server (server/)
        ├─ GET  /api/positions         → Live Kamino + Perps + CoinGecko σ-risk
        ├─ GET  /api/stream            → Built-in SSE Push (zero Firebase needed)
        ├─ POST /api/devices/register  → Optional Google Cloud FCM v1 Push
        ├─ POST /api/alerts/test       → Instant Critical Alert test trigger
        └─ GET  /                      → Live Web Control & Preview Console
                       │
        ┌──────────────┴──────────────┐
        ▼                             ▼
  Android Foreground Service    Google Cloud FCM (Optional)
  (Persistent Notification Bar  (Wakes app even if killed)
   Progress + Heads-Up Alerts)
        │
        ▼
  Solana Seeker App (android/) → 1-Tap Rescue on Kamino / Jupiter Perps
```

## CoinGecko API Endpoints Used (Server-Side Only)

`COINGECKO_API_KEY` lives exclusively on the Railway backend (never bundled inside the APK) and supports both `demo` (`api.coingecko.com`) and `pro` (`pro-api.coingecko.com`) keys:

- `GET /api/v3/onchain/networks/solana/tokens/{mint}/pools` — discovers deepest Solana DEX pool & live price for each collateral/perp token
- `GET /api/v3/onchain/networks/solana/pools/{pool}/ohlcv/hour?aggregate=1&limit=48` — calculates 24h realized volatility to compute **σ-Distance to Liquidation**
- `GET /api/v3/onchain/networks/solana/pools/{pool}/trades` — scans latest 300 swaps for `is_anomalous` bursts & whale sells (`>2%` of pool TVL) to warn *before* liquidation hits
- `GET /api/v3/simple/price` — global spot fallback

## 1. Live Railway Watcher Deployment

**Live Server & Console:** `https://liqpulse-api-production.up.railway.app`
- Healthcheck: `https://liqpulse-api-production.up.railway.app/health`
- Live Positions JSON: `https://liqpulse-api-production.up.railway.app/api/positions?demo=true`
- Live SSE Push Stream: `https://liqpulse-api-production.up.railway.app/api/stream?demo=true`

### Deploy Your Own Instance to Railway

1. Create a new Railway project from this repo and set **Root Directory** to `server`.
2. Railway automatically detects `server/Dockerfile` and `server/railway.json`.
3. Add Environment Variables in Railway:
   - `COINGECKO_API_KEY` = your CoinGecko key
   - `COINGECKO_API_TIER` = `demo` (or `pro` for Analyst plan)
   - *(Optional)* `FCM_SERVICE_ACCOUNT_JSON` = Google Cloud Firebase service account JSON for killed-app background push (not required — built-in SSE push works out of the box!).
4. Copy your live Railway URL (e.g. `https://liqpulse-production.up.railway.app`).

### Run Server Locally
```bash
cd server
cp .env.example .env
npm install && npm run build && npm start
# Open http://localhost:3001
```

## 2. Install & Run on Solana Seeker (Android APK)

Pre-built debug APK path after build:
`android/app/build/outputs/apk/debug/app-debug.apk`

Build with your deployed Railway URL baked in as default:
```bash
cd android
JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home \
  gradle assembleDebug -PRAILWAY_URL=https://YOUR-APP.up.railway.app
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Inside the Seeker app:
1. Tap **Start Live Bar** → grants notification permission and pins the live **Position Health Progress Bar** in your Android notification shade.
2. Tap **Test Alert** → sends a real server-side critical liquidation alert through Railway → triggers a heads-up vibration warning with a **Rescue Now** button.
3. Tap **Edit** to paste your own Solana wallet or Railway URL anytime.
