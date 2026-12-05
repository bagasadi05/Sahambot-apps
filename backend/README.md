# SahamBot IDX Backend Proxy (FastAPI)

Proxy backend FastAPI untuk aplikasi Android **SahamBot** dengan kontrak JSON `camelCase` yang cocok 1:1 dengan `SahamBotApi.kt` dan `SahamBotDtos.kt`. Berjalan langsung tanpa API key berbayar berkat fallback **Yahoo Finance** dengan TTL cache di sisi server, serta mendukung peningkatan ke **GoAPI.io**, **Sectors.app**, **EODHD**, dan **Firebase Cloud Messaging (FCM) HTTP v1**.

## Fitur & Prioritas Provider

- **OHLCV & Harga IDX**: `GOAPI_API_KEY` (GoAPI.io) → `EODHD_API_KEY` (EODHD) → Yahoo Finance (bawaan, gratis)
- **Fundamental, Multi-Tahun & Aksi Korporasi**: `SECTORS_API_KEY` (Sectors.app) → `EODHD_API_KEY` (EODHD) → Yahoo Finance (bawaan, gratis)
- **Cache**: Thread-safe in-memory TTL cache (`CACHE_BACKEND=memory`) atau SQLite persisten (`CACHE_BACKEND=sqlite`)
- **Push Notification (FCM HTTP v1)**: Registrasi token perangkat Android + endpoint cron morning/closing brief menggunakan `FIREBASE_SERVICE_ACCOUNT_JSON` (raw JSON atau base64).
- **Keamanan**: Header opsional `X-API-Key` aktif otomatis jika `SAHAMBOT_API_KEY` diisi.

## Endpoint Utama

| Method | Path | Keterangan |
|---|---|---|
| `GET` | `/` | Status server, versi, jumlah emiten, status FCM & jumlah perangkat terdaftar |
| `GET` | `/health` | Health probe tanpa auth (Docker / Cloud Run / Railway / Render anti-sleep) |
| `GET` | `/api/health` | Status server + waktu WIB (`HealthResponse`) |
| `GET` | `/api/regime` | Regime pasar IHSG `^JKSE` (`RegimeResponse`) |
| `GET` | `/api/screener` | Screener saham IDX (`syariah_only`, `signal`, `q`) |
| `GET` | `/api/stocks/{ticker}/detail` | Analisis teknikal, bandarmologi, fundamental & candle |
| `GET` | `/api/tracker/report` | Ringkasan statistik performa sinyal (`TrackerReportResponse`) |
| `GET` | `/api/tracker/records` | Daftar sinyal mentah untuk polling Muse (`records`, query `?limit=50&since=<ISO-WIB>&status=PENDING`, maks `limit=500`) |
| `POST` | `/api/tracker/record` | Catat sinyal baru (`TrackerRecordRequest`, termasuk `signalTime` WIB, `priceTime`, `currentPrice`, dedup idempoten) |
| `POST` | `/api/tracker/evaluate` | Evaluasi sinyal `PENDING`/`OPEN` terhadap harga terkini |
| `GET` | `/api/v1/corporate-actions/{ticker}` | Riwayat dividen, stock split & aksi korporasi IDX |
| `GET` | `/api/v1/fundamentals/multi-year/{ticker}` | Fundamental multi-tahun (3–5 tahun) & ringkasan rasio |
| `POST` | `/api/devices/register` | Registrasi token FCM perangkat Android (`DeviceRegisterRequest`) |
| `POST` | `/api/cron/morning-brief` | Kirim ringkasan pagi IHSG + kandidat screener ke semua perangkat via FCM |
| `POST` | `/api/cron/closing-brief` | Kirim ringkasan penutupan IHSG + top movers ke semua perangkat via FCM |
| `POST` | `/api/cron/test-push` | Kirim push percobaan (`SahamBot Push Aktif`) ke semua perangkat terdaftar |

## Panduan Anti-Sleep & Push Terjadwal (`cron-job.org`)

Jika backend di-deploy di **Render Free** (tidur otomatis setelah 15 menit tanpa trafik), gunakan [cron-job.org](https://cron-job.org) (gratis) untuk menjaga server tetap bangun sekaligus memicu notifikasi pagi & sore:

1. **Siapkan kredensial Firebase di server**:
   - Buka Firebase Console → *Project Settings* → *Service accounts* → *Generate new private key* (unduh JSON).
   - Tempel isi JSON tersebut (langsung 1 baris atau hasil encode base64) ke environment variable `FIREBASE_SERVICE_ACCOUNT_JSON`.
2. **Job 1 — Anti-Sleep Keep-Alive**:
   - **URL**: `https://<domain-server-anda>/health`
   - **Method**: `GET` (tidak butuh `X-API-Key`)
   - **Jadwal**: Setiap **10 menit** (atau setiap 14 menit, 08:00–17:00 WIB Senin–Jumat).
3. **Job 2 — Morning Brief Push (08:45 WIB)**:
   - **URL**: `https://<domain-server-anda>/api/cron/morning-brief`
   - **Method**: `POST`
   - **Header** (jika `SAHAMBOT_API_KEY` diisi): `X-API-Key: <kunci-rahasia-anda>`
   - **Jadwal**: Senin–Jumat pukul **08:45 WIB** (`Asia/Jakarta`).
4. **Job 3 — Closing Brief Push (16:15 WIB)**:
   - **URL**: `https://<domain-server-anda>/api/cron/closing-brief`
   - **Method**: `POST`
   - **Header** (jika `SAHAMBOT_API_KEY` diisi): `X-API-Key: <kunci-rahasia-anda>`
   - **Jadwal**: Senin–Jumat pukul **16:15 WIB** (`Asia/Jakarta`).
5. **Uji coba cepat**: Panggil `POST /api/cron/test-push` (dengan header `X-API-Key` bila aktif) setelah menyinkronkan token FCM dari aplikasi Android SahamBot.

## Jalankan Lokal

```bash
cd backend
cp .env.example .env
pip install -r requirements.txt
uvicorn main:app --host 0.0.0.0 --port 8000
```

## Deploy 1 Perintah

### 1. Docker
```bash
docker build -t sahambot-backend ./backend && docker run -d --name sahambot-backend -p 8000:8000 --env-file ./backend/.env sahambot-backend
```

### 2. Google Cloud Run
```bash
gcloud run deploy sahambot-backend --source ./backend --region asia-southeast2 --allow-unauthenticated --set-env-vars CACHE_BACKEND=memory,SAHAMBOT_API_KEY=ganti-kunci-rahasia
```

### 3. Railway
```bash
cd backend && railway up
```
*(Set `SAHAMBOT_API_KEY`, `FIREBASE_SERVICE_ACCOUNT_JSON`, `GOAPI_API_KEY`, `SECTORS_API_KEY`, atau `EODHD_API_KEY` di Railway Variables sesuai kebutuhan.)*

## Pengujian

```bash
cd backend
python3 -m unittest -v test_backend.py
```
