# SahamBot Pro — Project Handoff & Engineering Rules (Antigravity Cloud)

## 1. Overview
- **Android App**: Native Kotlin + Jetpack Compose (Material 3, Obsidian Dark & Clean Light themes), `applicationId = "com.aistudio.sahambot.kxmpzq"`, currently **v23.14 (`versionCode = 54`)**. Zero root `.env` secrets required (cloud AI uses Firebase AI Logic + App Check).
- **Backend**: FastAPI IDX/BEI proxy & Alpha Research Engine (`backend/`, Docker image `sahambot-backend:2.0.0`, env template in `backend/.env.example`) deployed live on `rambutan:~/code/sahambot/backend` with persistent SQLite volume (`/app/data/alpha.db`).

## 2. Hard Rule — Frozen `v1` Scoring Engine
- **`backend/providers.py` is formally FROZEN (`LIVE_EVAL_V1.1`)** until ~22 January 2027 (Target 1: 300 effective mature signals; Target 2: 150 effective mature BUY/ACCUM signals).
- **Do NOT modify** scoring weights, pillar formulas, or veto thresholds in `backend/providers.py`.
- Safe to improve anytime: Android UI/UX, execution discipline features (unlock alerts, `exit_partial` 2-segment guidance, Behavior Coach), backend operational tooling, warehouse collectors, and tests.

## 3. Verified Quantitative Baselines (`alpha.db`)
- **Exit standard (`exit_partial`)**: Sell 50% at `min(TP1, entry * 1.04)` (rounded to BEI tick fraction), trail remaining 50% with Chandelier stop; evaluate positions held ≥ 5 BEI trading days.
- **Monte Carlo Position Sizing (`v1 + exit_partial`)**:
  - `0.5%` risk/trade → median max DD `12.4%`, `0%` ruin
  - `1.0%` risk/trade → median max DD `23.0%`, `16.0%` DD ≥ 30%, `0%` DD ≥ 50%
  - `2.0%` risk/trade → median max DD `41.2%`, `17.9%` DD ≥ 50%

## 4. Key Directories
- `app/src/main/java/com/example/ui/` — Compose screens (`ScreenerScreen`, `StockDetailScreen`, `PortfolioTrackerScreen`, `ResearchHubScreen`, `MarketOverviewScreen`, `SettingsScreen`), `BeiLotCalculatorSheet`, `SahamBotApp`.
- `app/src/main/java/com/example/data/` — Room DB (`Entities.kt`, `Daos.kt`), `SettingsDataStore`, `StockRepository`, `DynamicServerClient` (dual-backend failover), `SahamBotApi`, `SahamBotDtos` (Moshi KSP codegen).
- `app/src/main/java/com/example/workers/` — `PriceAlertBackgroundWorker` (15-min BEI market-hours check + `exit_partial` & Day-5 notifications).
- `backend/main.py` — FastAPI app, endpoints (`/api/*`, `/report/*`, `/admin/*`), background schedulers (09:10 WIB paper fills, 17:30 WIB live scan).
- `backend/alpha/` — `db.py` (SQLite WAL), `market_data.py`, `engine_adapter.py`, `daily_live_scan.py`, `paper_fill_job.py`, `warehouse.py`, `reports.py`, `eval_live_v1.py`.

## 5. Build, Test & Deploy Commands
### Backend Tests
```bash
cd backend
python3 -m unittest test_alpha.py test_stockbit.py test_backend.py
```

### Android Release Build (Requires External Secrets)
`app/google-services.json` and the release keystore (`sahambot-release.jks`) are intentionally excluded from Git. Provide them locally before running:
```bash
KEYSTORE_PATH="/path/to/sahambot-release.jks" \
STORE_PASSWORD="..." \
KEY_PASSWORD="..." \
./gradlew assembleRelease --no-daemon
```
*(Important: Always sign with the same persistent release keystore so APKs install over existing installations without wiping Room/DataStore data.)*

### Production Backend Deploy (`rambutan`)
```bash
docker build -t sahambot-backend:2.0.0 ~/code/sahambot/backend
~/reload-sahambot.sh
```
