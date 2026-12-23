# SahamBot Pro — Project Handoff & Engineering Rules

## 1. Overview
- **Android App**: Native Kotlin + Jetpack Compose (Material 3, Obsidian Dark & Clean Light themes), `applicationId = "com.aistudio.sahambot.kxmpzq"`, currently **v23.21 (`versionCode = 61`)**. Visual-first compact UI (`minim teks, padat, visual menjawab data`). Zero root `.env` secrets required (cloud AI uses Firebase AI Logic + App Check).
- **Backend**: FastAPI IDX/BEI proxy & Alpha Research Engine (`backend/`, Docker image `sahambot-backend:2.0.0`, env template in `backend/.env.example`) deployed solely on **Fly.io** (`https://sahambot-apps.fly.dev`) with persistent SQLite volume (`/app/data/alpha.db`, `242` verified Syariah DES OJK tickers). Legacy Prized server `rambutan` is retired/suspended — do NOT wake or deploy to it.
- **Stockbit MCP & Server Auto-Refresh**: The backend automatically exchanges & refreshes the Stockbit JWT via `STOCKBIT_REFRESH_TOKEN` stored in Fly.io Secrets, with H-2 renewal alert (`< 36h` remaining) surfaced in the Android Research Hub. Users connecting to the Fly.io server do NOT need to enter a separate Stockbit token in the app.

## 2. Hard Rule — Frozen `v1` Scoring Engine
- **FROZEN FILES (DO NOT MODIFY)**:
  - `backend/providers.py` (`LIVE_EVAL_V1.1`)
  - `backend/alpha/eval_live_v1.py`
  - `backend/requirements.txt`
- Formal freeze runs until ~22 January 2027 (Target 1: 300 effective mature signals; Target 2: 150 effective mature BUY/ACCUM signals).
- Safe to improve anytime: Android UI/UX, execution discipline features (unlock alerts, `exit_partial` 2-segment guidance, Behavior Coach), Shadow v2 (`rule_v1_2`, `hybrid_70ml_30v1_2`), ML v3 60-day warehouse collectors, Post-Freeze promotion gate, local CI tooling, and tests.

## 3. Verified Quantitative Baselines (`alpha.db`)
- **Exit standard (`exit_partial`)**: Sell 50% at `min(TP1, entry * 1.04)` (rounded to BEI tick fraction), trail remaining 50% with Chandelier stop; evaluate positions held ≥ 5 BEI trading days.
- **Shadow v2 & Post-Freeze Gate (`GET /api/shadow-v2/promotion-readiness`)**: Tracks 4 live promotion gates (`v1_freeze_mature`, `shadow_v2_sample_gate`, `hybrid_beats_v1_rank_ic`, `rule_v1_2_non_negative_ic`) plus ML v3 60-day warehouse coverage (`Broker & Asing`, `Ekstrem ARA/ARB`, `Fundamental`, `Sampel Matang`).
- **Monte Carlo Position Sizing (`v1 + exit_partial`)**:
  - `0.5%` risk/trade → median max DD `12.4%`, `0%` ruin
  - `1.0%` risk/trade → median max DD `23.0%`, `16.0%` DD ≥ 30%, `0%` DD ≥ 50%
  - `2.0%` risk/trade → median max DD `41.2%`, `17.9%` DD ≥ 50%

## 4. Key Directories & Modular Architecture
- `app/src/main/java/com/example/ui/` — Compose screens (`ScreenerScreen`, `StockDetailScreen`, `StockDetailCompactAndCalendar`, `StockDetailDirectiveCards`, `PortfolioTrackerScreen`, `ResearchHubScreen`, `MarketOverviewScreen`, `SettingsScreen`), visual components (`PostFreezeReadinessCard`, `ShadowV2HeadToHeadCard`, `MlShadowCard`, `StockbitBandarCard`, `BeiLotCalculatorSheet`).
- `app/src/main/java/com/example/data/` — Room DB (`Entities.kt`, `Daos.kt`), `SettingsDataStore`, modularized `StockRepository` (`StockRepository.kt`, `StockRepositoryBackup.kt`, `StockRepositoryTrackerAndMuse.kt`, `StockRepositoryBacktestAndAlerts.kt`), `DynamicServerClient` (dual-backend failover), `SahamBotApi`, `SahamBotDtos` (Moshi KSP codegen).
- `app/src/main/java/com/example/ai/` — Modularized Gemini analyzer (`GeminiStockAnalyzer.kt`, `GeminiPromptsAndModels.kt`, `GeminiParsersAndFallback.kt`).
- `app/src/main/java/com/example/workers/` — `PriceAlertBackgroundWorker` (15-min BEI market-hours check + `exit_partial` & Day-5 notifications).
- `backend/main.py` — FastAPI app, endpoints (`/api/*`, `/api/shadow-v2/promotion-readiness`, `/api/stockbit/status`, `/report/*`, `/admin/*`), background schedulers (09:10 WIB paper fills, 17:30 WIB live scan).
- `backend/alpha/` — `db.py` (SQLite WAL), `market_data.py`, `engine_adapter.py`, `daily_live_scan.py`, `paper_fill_job.py`, `warehouse.py`, `reports.py`, `eval_live_v1.py`, `post_freeze_gate.py`, `ml_v3_pipeline.py`.
- `scripts/` — `verify_all.sh` (local CI replacement), `sync_syariah_universe.py` (OJK DES Syariah sync tool).

## 5. Local Verification, Build & Deploy Commands
> **Note**: GitHub Actions is not used on this repo. Run all CI checks and APK builds locally via `scripts/verify_all.sh`.

### Full Local CI (Backend + Android Unit/UI Tests + Debug APK)
```bash
./scripts/verify_all.sh --all
```
Individual modes:
- `./scripts/verify_all.sh` — Frozen-file guard + Python compile + Backend unit tests
- `./scripts/verify_all.sh --android` — Backend + Android unit & Robolectric Compose UI tests
- `./scripts/verify_all.sh --apk` — Backend + Android tests + `./gradlew assembleDebug`

### Sync OJK DES Syariah Universe
```bash
# Dry-run diff against an official OJK DES CSV/JSON file
python3 scripts/sync_syariah_universe.py --source-file /path/to/des_ojk.csv
# Apply verified changes to backend/idx_universe.py
python3 scripts/sync_syariah_universe.py --source-file /path/to/des_ojk.csv --apply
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

### Production Backend Deploy (Fly.io)
```bash
fly deploy --app sahambot-apps
# Update Stockbit refresh token secret when H-2 renewal alert fires:
fly secrets set STOCKBIT_REFRESH_TOKEN="<new_refresh_token>" --app sahambot-apps
```

### Local Verification Gate (GitHub Actions Disabled)
Run local verification scripts before every commit/deploy:
```bash
./scripts/verify_lite.sh         # Svelte 5 check, Vitest, Vite PWA build & static_lite sync
./scripts/verify_all.sh --android # Frozen engine guard, 198+ backend tests, 356+ Android unit/UI tests
```
