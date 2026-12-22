# SahamBot Pro (`v23.16` · `versionCode 56`)

Native Android (Kotlin + Jetpack Compose Material 3) IDX/BEI stock screener, quantitative research hub, and AI trading assistant paired with a FastAPI Alpha Research backend deployed live on Fly.io (`https://sahambot-apps.fly.dev`).

## Highlights
- **Visual-First Compact UI**: High-density signal cards, Triple Barrier EV bars, proportional Bandarmology buyer/seller bars, Forensic Health progress gauges, and collapsible Research Hub telemetry.
- **Live Quantitative Engine & Shadow v2**: Frozen `LIVE_EVAL_V1.1` benchmark paired with Shadow v2 4-engine comparison, ML Shadow v2.1 probabilistic rankings, and **Post-Freeze Promotion Gate + ML v3 60-Day Warehouse Readiness** (`GET /api/shadow-v2/promotion-readiness`).
- **IDX / BEI Discipline**: Automatic BEI price tick fractions, ARA/ARB symmetry awareness, `exit_partial` 2-segment guidance, Syariah DES OJK universe (`242` tickers), and server-managed Stockbit Bandarmology auto-refresh.
- **Dual-Mode Architecture**: Works standalone on-device or connected to the Fly.io backend with automatic failover.

## Local Verification & Build (No GitHub Actions Required)
Run the full local verification suite (frozen-file guard, Python backend unit tests, Android Robolectric/Compose UI unit tests, and debug APK assembly):

```bash
./scripts/verify_all.sh --all
```

Other handy modes:
- `./scripts/verify_all.sh` — Backend guard & unit tests only
- `./scripts/verify_all.sh --android` — Backend + Android unit & Compose UI tests
- `./scripts/verify_all.sh --apk` — Build debug APK (`app/build/outputs/apk/debug/app-debug.apk`) after running tests

## Syncing Syariah Universe (DES OJK)
```bash
python3 scripts/sync_syariah_universe.py --source-file /path/to/des_ojk.csv --apply
```

## SahamBot Lite (`web-lite/` — Svelte 5 PWA + 4 MB Capacitor APK)
Ultra-lightweight, full-visual, minimal-text frontend connected directly to Fly.io (`https://sahambot-apps.fly.dev`) with IndexedDB offline cache and v23.16-compatible JSON backup:

```bash
# Run Svelte/TS check + Vitest + PWA production build (~107 KB gzipped)
./scripts/verify_lite.sh
# Also sync Capacitor & assemble 4.0 MB Android Debug APK locally
./scripts/verify_lite.sh --apk
```

## Android Studio Setup
1. Open the repository in Android Studio (JDK 17+, Android SDK 36).
2. For Release builds, supply your own `app/google-services.json` and release keystore (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`).
3. See [`HANDOFF.md`](HANDOFF.md) for engineering rules, frozen engine guardrails, and Fly.io deployment commands.
