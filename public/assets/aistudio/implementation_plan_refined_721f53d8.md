# SahamBot Analytics — Rencana Penyempurnaan Aplikasi Analisis Saham IDX (Android)

Aplikasi Android berbasis **Jetpack Compose (Material 3)** yang terhubung langsung ke **REST API backend `saham-bot`** (FastAPI/Python) sebagai *single source of truth* untuk menampilkan rezim pasar IHSG, screener saham Syariah (DES OJK), grafik candlestick + Volume Profile POC & level Entry/SL/TP sesuai fraksi BEI, audit kelayakan (*PowerScore* + veto), kalkulator lot/fee BEI, pelacak akurasi rekomendasi, serta pengelolaan watchlist dan portofolio lokal tanpa login.

---

### Keputusan Terkonfirmasi & Penyesuaian Spesifik `saham-bot`

- **Integrasi Backend (Terkonfirmasi):** Terhubung ke REST API backend `saham-bot` (Python FastAPI) agar seluruh perhitungan (`core/analysis.py`, `core/fundamental.py`, `core/cek.py`, `core/powerscore.py`, `core/regime.py`, `core/pricing.py`, `core/accuracy_tracker.py`) identik 100% dengan bot Telegram/Desktop.
- **Fokus Pasar & Filter Syariah (Wajib):** Khusus **Bursa Efek Indonesia (IDX)** dengan toggle **Filter Syariah (DES OJK / ISSI) AKTIF secara default**. Saham Non-Syariah tetap bisa dicari untuk pemantauan, tetapi wajib menampilkan lencana `Non-Syariah` yang jelas dan tidak direkomendasikan beli saat mode Syariah aktif.
- **Timeframe Realistis & Anti-Bias Intraday:** Karena mesin `saham-bot` memakai data harian/mingguan (Yahoo Finance + fallback EODHD/Alpha Vantage), hapus timeframe `15m`/`1h` yang rawan kosong/noise di IDX. Gunakan hanya **`1D` (`3mo`, `6mo`, `1y`)** dan **`1W` (`2y`)**, serta tampilkan lencana **`INTRADAY (Belum Penutupan)`** apabila `isIntradayBar == true` (sebelum 16:15 WIB).
- **Penyimpanan Lokal Tanpa Login:** Room Database (Watchlist, Portofolio `MATCHED`, Antrean Order `OPEN`/`DAY`/`GTC`, Cache Screener/Detail) + DataStore Preferences (Base URL, API Key opsional, Modal Belajar default, toggle Syariah-only).
- **Konfigurasi Server Fleksibel:** Base URL diatur di layar **Pengaturan API** (mendukung HTTPS produksi maupun HTTP lokal LAN/Tailscale dengan `network_security_config.xml` terbatas untuk IP lokal saat pengembangan).

---

### 1. Fitur Utama & Alur Pengguna (4 Tab Utama)

#### Tab 1: Screener & Rezim Pasar
1. **Banner Rezim IHSG Persisten (di paling atas):** Memanggil `GET /api/regime` — menampilkan status **`RISK_ON`** (hijau) atau **`DEFENSIVE`** (merah/amber), level IHSG, jarak `SMA50 vs SMA200`, volatilitas 20 hari (`vol20Pct`), dan pengali risiko (`exposureScale`, mis. `50%`).
2. **Filter Cepat:** Toggle **`Syariah Only (DES OJK)`** (default `ON`), filter vonis (`LAYAK`, `TUNGGU`, `HINDARI`), pencarian kode ticker (4 huruf, auto-uppercase), dan sortir berdasarkan `PowerScore` atau `RS vs IHSG 20h`.
3. **Kartu Emiten Informatif:** Menampilkan `ticker`, nama singkat, harga terakhir + **tanggal data (`asOf`)**, perubahan %, lencana **`Syariah`** / **`FCA`**, skor `PowerScore` beserta **lencana Veto** bila terpicu (mis. `VETO: Falling Knife` / `Fundamental KRITIS`), serta jarak ke zona entry.

#### Tab 2: Analisis Detail & Chart Candlestick
Mengetuk emiten membuka layar analitik lengkap yang memanggil `GET /api/stocks/{ticker}/detail?period=1y`:
1. **Header & Status Data:** Ticker, papan pencatatan (`Utama`/`Pengembangan`/`Pemantauan Khusus`), status Syariah, harga + tanggal `asOf`, serta peringatan kuning bila `isIntradayBar == true`.
2. **Grafik Candlestick Custom (Compose `Canvas`):**
   - Gesture pan & zoom, crosshair interaktif (OHLCV + tanggal).
   - **Overlay dapat di-toggle:** `SMA20`, `SMA50`, `SMA200`, **POC 60 hari (`poc60d`)** (garis putus-putus ungu/amber), `Swing Support/Resistance`, serta garis horizontal **Entry Pullback, Stop Loss (`1×ATR14`), TP1 (`1,5×ATR14`), TP2 (`2×ATR14`), dan BEP (`+0,40%`)**.
   - **Sub-chart Sinkron:** Volume, `RSI 14`, dan `MACD Histogram`.
3. **Kartu Kelayakan, Veto, & Peluang Entry:**
   - Vonis (`LAYAK` / `TUNGGU` / `HINDARI`), `PowerScore`, daftar `vetoReasons`, `bullPoints`, dan `bearPoints`.
   - **Estimasi Peluang Tersentuh (`entryFillOdds`):** Menampilkan target entry, jarak dalam satuan `ATR14`, probabilitas (`TINGGI` / `SEDANG` / `RENDAH`), dan masa berlaku `5 hari bursa` (mencegah order `GTC` basi).
   - **Peringatan Risiko BEI:** Peringatan merah bila jarak Entry–SL melebihi batas **ARB asimetris 7%** (`arbGapRisk == true`), serta peringatan **aksi korporasi / *override* lokal** (mis. *Rights Issue tanpa pembeli siaga*, eksklusi HSC/FTSE).
4. **Kartu Fundamental & Forensik:** `PER`, `PBV` (sudah terkonversi USD→IDR oleh backend), `ROE`, `FCF Yield`, tren kuartalan 4Q (`quarterly`), rasio bank (jika sektor keuangan), dan `filingNote` (menampilkan periode laporan keuangan aktual).
5. **Kalkulator Lot & Fee BEI (Inline Modal/Bottom Sheet):** Input modal (default dari DataStore, mis. `Rp943.000`), risiko maks %, Entry, SL, TP1 → otomatis membulatkan harga ke **fraksi harga BEI (Peraturan II-A)**, menghitung jumlah lot (1 lot = 100 lembar), memilih **Scaling-In 40/60** (`>=2 lot`) vs **Single-Bullet** (`1 lot`), dan menampilkan estimasi rugi/untung bersih setelah fee BEI (**0,15% beli / 0,25% jual**).
6. **Tombol "Catat ke Pelacak Akurasi":** Mengirim `POST /api/tracker/record` agar rekomendasi yang dipantau otomatis diaudit hasil nyatanya pada H+5 dan H+20.

#### Tab 3: Watchlist, Portofolio, & Pelacak Akurasi
Tiga sub-tab di dalam satu layar:
1. **Watchlist:** Daftar pantauan lokal (Room) dengan harga terakhir dan status sinyal terbaru dari backend.
2. **Portofolio & Antrean Order (Disiplin Status Order):**
   - Memisahkan secara tegas **Posisi Aktif (`MATCHED`)** dan **Antrean Order (`OPEN` — `DAY` vs `GTC`)**.
   - Hanya posisi `MATCHED` yang dihitung *floating P&L* bersihnya (dikurangi estimasi fee jual `0,25%`).
   - Antrean bertipe **`DAY`** otomatis ditandai **`EXPIRED / GUGUR`** setelah melewati tanggal hari bursa agar tidak ada asumsi posisi fiktif.
3. **Rapor Akurasi (`GET /api/tracker/report`):** Menampilkan statistik nyata dari `core/accuracy_tracker.py`: total rekomendasi, **Fill Rate %**, **Win Rate % (TP1)**, **SL Hit Rate %**, rata-rata return bersih, serta breakdown per rezim (`DEFENSIVE` vs `RISK_ON`) + tombol *Evaluasi Ulang* (`POST /api/tracker/evaluate`).

#### Tab 4: Pengaturan API & Preferensi
- Input **Base URL** server `saham-bot` + optional header `X-API-Key` (disimpan aman di EncryptedSharedPreferences / Secrets).
- Tombol **Uji Koneksi (`GET /api/health`)** menampilkan status HTTP, versi backend, latensi (ms), dan status cache data.
- Pengaturan **Modal Belajar Default (IDR)**, **Batas Risiko per Transaksi (%)**, dan saklar **Mode Syariah Default**.

---

### 2. Identitas Visual & Desain

- **Tema:** *Institutional Financial Terminal (Dark-First Precision)*, menonaktifkan *Dynamic Color* Android agar semantik warna pasar konsisten:
  - Latar Utama: `#0B0F17`, Permukaan Kartu: `#131A26`, Elevasi: `#1A2333`, Hairline Border: `#1F2937`.
  - Aksen Utama: `#38BDF8` (Electric Cyan).
  - Semantik: `#10B981` (Bullish / Layak / Syariah), `#EF4444` (Bearish / Hindari / Veto / ARB Risk), `#F59E0B` (Tunggu / Defensive / Intraday / POC).
- **Tipografi:** **Space Grotesk** (ticker & judul), **Plus Jakarta Sans** (label UI), **JetBrains Mono** (`tnum` tabular figures untuk semua angka harga, rasio, dan P&L).
- **Responsif:** `NavigationBar` 4 tab untuk ponsel (`Compact`), otomatis beralih ke `NavigationRail` + *List-Detail* untuk tablet/foldable (`Medium`/`Expanded`), penuh `enableEdgeToEdge()` dan `WindowInsets`.

---

### 3. Kontrak REST API Backend `saham-bot` (Disepakati untuk DTO Android)

Seluruh endpoint mengembalikan JSON standar (backend Python WAJIB mengganti `NaN`/`Infinity` menjadi `null` sebelum serialisasi).

#### 1. `GET /api/health`
```json
{
  "status": "ok",
  "service": "saham-bot-api",
  "version": "1.0.0",
  "syariahCount": 632,
  "serverTimeWib": "2026-11-27 09:50 WIB"
}
```

#### 2. `GET /api/regime`
```json
{
  "status": "DEFENSIVE",
  "label": "defensif (SMA50 < SMA200 + volatilitas > 22%)",
  "exposureScale": 0.5,
  "close": 5268.2,
  "sma50": 5544.01,
  "sma200": 6490.21,
  "gapPct": -14.58,
  "vol20Pct": 22.4,
  "asOf": "2026-11-27",
  "reason": "IHSG SMA50 < SMA200 — porsi & risiko dipangkas ke 50%"
}
```

#### 3. `GET /api/screener?syariah_only=true&signal=ALL&q=`
```json
{
  "updatedAt": "2026-11-27 09:50 WIB",
  "regime": "DEFENSIVE",
  "items": [
    {
      "ticker": "KLBF",
      "name": "Kalbe Farma Tbk.",
      "sector": "Healthcare",
      "board": "Utama",
      "isSyariah": true,
      "price": 795.0,
      "changePercent": 2.58,
      "asOf": "2026-11-26",
      "isIntradayBar": false,
      "verdict": "TUNGGU",
      "powerScore": 39,
      "vetoCapped": false,
      "vetoReasons": [],
      "entryPrice": 755.0,
      "stopLoss": 730.0,
      "takeProfit1": 815.0,
      "rsIhsg20d": 4.2
    }
  ]
}
```

#### 4. `GET /api/stocks/{ticker}/detail?period=1y&interval=1d`
```json
{
  "ticker": "BRIS",
  "name": "Bank Syariah Indonesia Tbk.",
  "sector": "Financial Services",
  "board": "Utama",
  "isSyariah": true,
  "asOf": "2026-11-26",
  "isIntradayBar": false,
  "price": 1165.0,
  "changePercent": -0.43,
  "powerScore": {
    "pct": -4,
    "rating": "NETRAL",
    "vetoCapped": false,
    "vetoReasons": ["Falling Knife (Close < MA50 < MA200)"]
  },
  "cek": {
    "verdict": "TUNGGU",
    "points": 2,
    "bullPoints": ["PER 7.0x diskon sektor", "ROE 15.8% kuat"],
    "bearPoints": ["Rights Issue tanpa pembeli siaga (dilusi maks 12,85%)"],
    "warnings": ["Jarak SL melebihi ARB 7%", "Falling Knife"]
  },
  "levels": {
    "swingSupport": 1125.0,
    "swingResistance": 1200.0,
    "poc60d": 1180.0,
    "entryPullbackMa20": 1135.0,
    "sl1xAtr": 1110.0,
    "tp1": 1255.0,
    "tp2": 1285.0,
    "bepAfterTp1": 1170.0,
    "arbGapRisk": false,
    "entryFillOdds": {
      "targetEntry": 1135.0,
      "distAtr": 0.51,
      "probability": "SEDANG",
      "expiryDays": 5
    }
  },
  "fundamental": {
    "currency": "IDR",
    "per": 7.0,
    "pbv": 1.04,
    "roePct": 15.8,
    "fcfYieldPct": null,
    "scorePct": 80,
    "forensicPenalty": 20,
    "filingNote": "Periode Q2 2026 (Yahoo) + Override Lokal 9M26",
    "bankRatios": {
      "nimPct": 5.29,
      "npfGrossPct": 1.80,
      "carPct": 20.38,
      "casaPct": 65.7
    }
  },
  "candles": [
    {
      "timestamp": "2026-11-26",
      "open": 1175.0,
      "high": 1190.0,
      "low": 1160.0,
      "close": 1165.0,
      "volume": 28091200,
      "sma20": 1133.75,
      "sma50": 1240.1,
      "sma200": 1755.4,
      "rsi14": 48.5,
      "macd": -12.1,
      "macdSignal": -25.4,
      "macdHist": 13.3
    }
  ]
}
```

#### 5. `GET /api/tracker/report`, `POST /api/tracker/record`, & `POST /api/tracker/evaluate`
```json
{
  "totalRecords": 12,
  "pending": 2,
  "open": 3,
  "expiredUnfilled": 2,
  "filledCount": 8,
  "closedCount": 5,
  "fillRatePct": 80.0,
  "tp1HitCount": 3,
  "slHitCount": 2,
  "winRatePct": 60.0,
  "slRatePct": 40.0,
  "avgClosedReturnPct": 2.15,
  "byRegime": {
    "DEFENSIVE": { "total": 12, "filled": 8, "tp1": 3, "sl": 2 }
  }
}
```

---

### 4. Checklist Anti-Bug Wajib (Android + IDX)

1. **Pembulatan Fraksi Harga BEI (Peraturan II-A):** Helper deterministik di Kotlin (`<200: 1`, `200–499: 2`, `500–1999: 5`, `2000–4999: 10`, `>=5000: 25`) dipakai di kalkulator lot dan input portofolio.
2. **Toleransi Field Kosong & `NaN`:** Semua field DTO nullable dengan fallback aman (`"n/a"` di UI, bukan `0` agar tidak menyesatkan), dan chart mengabaikan titik indikator `null` di bar awal tanpa memutus garis.
3. **Skala Grafik Aman (`high == low`):** Tambahkan padding vertikal minimal bila seluruh candle dalam viewport memiliki harga datar (mis. saham suspensi/ARB beruntun) agar tidak terjadi *division by zero*.
4. **Timeout & Cancellation:** OkHttp `connectTimeout = 15s`, `readTimeout = 35s` (scan/detail butuh waktu saat Yahoo lambat), disertai pembatalan coroutine otomatis saat ganti tab/ticker.
5. **Pengujian Otomatis:** Unit test untuk kalkulator fraksi harga BEI, fee beli/jual (`0,15%`/`0,25%`), status order `DAY` kadaluarsa, deserialisasi JSON dengan field `null`, dan Room DAO.
