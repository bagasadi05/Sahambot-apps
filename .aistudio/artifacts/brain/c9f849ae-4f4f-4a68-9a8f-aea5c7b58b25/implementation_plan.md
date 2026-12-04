# SahamBot (SahamBuddy) — Upgrade Penuh 7 Lapisan Analisis Standalone Android

Mengintegrasikan seluruh mesin analisis 7 lapisan SahamBot (Teknikal Pro & VCP, Peringkat Relatif 12 Faktor, Fundamental Forensik & Nilai Wajar, Sentimen Berita NLP + Deteksi Aksi Korporasi, PowerScore 3 Pin & Pro Analyzer 6 Pilar, Rezim IHSG & Rotasi Sektor, serta Manajemen Risiko BEI, VaR95/ES95, Jurnal MAE/MFE, dan Scorecard Live) secara **100% standalone di Android** dengan mode adaptif **Pemula & Pro** dan navigasi **5 tab bawah** yang ergonomis satu tangan.

---

## User Review & Critical Decisions

> [!IMPORTANT]
> Keputusan berikut telah dikonfirmasi pada tahap klarifikasi dan menjadi landasan utama arsitektur. Tinjau kembali apakah sudah sesuai sebelum kita mulai mengeksekusi implementasi.

- **Mode Antarmuka Adaptif (Dikonfirmasi):** Mendukung **Mode Pemula** (bahasa awam, panduan 5-tahap, preset modal Rp500rb–Rp25jt, Ceklist Pra-Beli 5 Detik Anti-FOMO, dan Kamus Edukasi) serta **Mode Pro** (tampilan kuantitatif penuh: 12-Faktor Z-Score Q1–Q5, Matriks Konfluensi 6 Pilar, VaR95/ES95, Matriks Korelasi, Jurnal MAE/MFE, dan Scorecard Live IC) yang dapat diganti kapan saja.
- **Arsitektur 100% Standalone di HP (Dikonfirmasi):** Seluruh data harga, fundamental, rotasi sektor, berita, dan sentimen diproses langsung di perangkat Android tanpa memerlukan server PC atau bridge lokal Stockbit. Sumber utama menggunakan Yahoo Finance (chart OHLCV, spark batch, quoteSummary, event dividen/split), Google News RSS langsung di perangkat, dan mesin sentimen NLP Lexicon Bahasa Indonesia on-device (+ opsional pengayaan analisis AI melalui Firebase AI Logic yang sudah terpasang).
- **Navigasi 5 Tab Bawah Terstruktur (Dikonfirmasi):** Mengatur ulang navigasi utama menjadi **5 tab**: **Pasar**, **Screener**, **Analisis**, **Portofolio**, dan **Riset**, masing-masing memiliki sub-tab rapi dan otomatis beralih ke `NavigationRail` pada layar tablet/foldable.
- **Otomatisasi Aktif Default (Dikonfirmasi):** Mengaktifkan penjadwalan **Laporan Otomatis Pagi 08:30 WIB & Penutupan 16:15 WIB** serta **Pengingat Ex-Date Dividen H-3 & H-1** secara default melalui `WorkManager` yang patuh kebijakan Google Play (hemat baterai dan tidak memerlukan foreground service).
- **Utilitas Opsional Tambahan (Default Direkomendasikan):** Fitur salin tiket order siap Stockbit tetap tersedia sebagai tombol aksi cepat di Rencana/Paket Beli, sedangkan Kunci Biometrik/PIN tetap tersedia sebagai opsi sukarela di Pengaturan dan sinkronisasi cloud tetap terhubung lewat Google Sign-In + Firestore yang sudah dikonfigurasi.

---

## 1. Overview & Core Concept

- **What It Does:** SahamBot Android menjadi terminal *decision-support* saham BEI (IDX) serba lengkap yang berjalan mandiri di ponsel — mulai dari membaca kesehatan pasar & rotasi 11 sektor IDX-IC, memeringkat emiten secara objektif memakai Z-Score 12 faktor, membedah fundamental forensik & sentimen berita bahasa Indonesia, memvalidasi transaksi lewat Ceklist Pra-Beli 6 Bagian & 3 Skenario Pro Analyzer, mengelola risiko portofolio asli (VaR95/ES95, korelasi, pelacak tesis), hingga mengaudit akurasi sinyal secara empiris melalui Jurnal MAE/MFE dan Scorecard Live 20 hari bursa.
- **Target Audience / Persona:**
  - *Investor Pemula BEI:* Membutuhkan panduan langkah demi langkah bebas jargon, preset modal terjangkau (Rp500rb–Rp25jt), pagar pengaman Anti-FOMO 5 detik, peringatan jebakan (*falling-knife* / *dead-cat bounce*), dan kamus istilah instan.
  - *Swing Trader & Investor Kuantitatif Pro:* Membutuhkan metrik lintas-sektor 12 faktor (kuintil Q1–Q5), deteksi VCP/Bollinger Squeeze, audit forensik OCF/FCF, Chandelier trailing stop, kalkulasi risiko portofolio VaR95/ES95, matriks korelasi, dan validasi *Information Coefficient (IC)* live.
- **Key Value:** Menyatukan seluruh kapabilitas analitik kelas desktop/riset SahamBuddy ke dalam aplikasi mobile native yang cepat, berjalan tanpa ketergantungan server PC, dan tetap mudah dipahami dengan satu tangan.

---

## 2. User Experience & Visual Design

### Key User Flows

1. **Alur Pembuka & Pengaturan Mode (Pemula ↔ Pro):**
   - Pengguna dapat berpindah cepat antara **Mode Pemula** dan **Mode Pro** dari bilah atas atau Pengaturan.
   - Dalam **Mode Pemula**, layar menampilkan *Panduan 5-Tahap* ringkas (Cek Pasar → Pilih Kandidat → Cek 5 Detik Anti-FOMO → Hitung Lot Aman → Catat & Pantau), tombol preset modal cepat (`Rp500rb`, `Rp1jt`, `Rp2,5jt`, `Rp5jt`, `Rp10jt`, `Rp25jt`), label tren deskriptif bahasa awam, serta akses langsung ke **Kamus Edukasi**.
   - Dalam **Mode Pro**, seluruh metrik kuantitatif terbuka penuh (Z-Score 12 faktor, persentil sektor, Q1–Q5, CMF/VWAP/POC, forensik kas, 6 pilar konfluensi, VaR95/ES95, matriks korelasi, MAE/MFE, dan Live IC `t_hac`).
2. **Alur 5 Tab Utama (Zero-State hingga Eksekusi):**
   - **Tab 1 — Pasar (Makro & Rotasi Sektor):** Menampilkan kartu Rezim IHSG Kausal (`SMA50 vs SMA200`) beserta dampak aturan risiko otomatis (`1% → 0,5%`, alokasi `90% → 45%`), indikator *Market Breadth* (naik/turun/stagnan), papan **Rotasi 11 Sektor IDX-IC** (kekuatan relatif & heatmap sektor), sentimen berita makro pasar dari Google News RSS, dan kalender agenda/ex-date dividen 14 hari ke depan.
   - **Tab 2 — Screener (Sinyal 12 Faktor & Paket Beli):** Memuat pemindaian semesta emiten BEI dengan filter cepat (**Syariah ISSI/DES**, **Kualitas Sehat** ROE≥8%/PER≤25×/PBV≤4×, **Kuintil Q5/Q4**, **VCP Squeeze**, **Layak/Tunggu**). Tersedia sub-tab **Kandidat Sinyal**, **Paket Beli** (rekomendasi alokasi multi-saham berbobot *Inverse-Volatility* + salin tiket siap Stockbit), dan **Bandingkan** (komparasi side-by-side 2–3 emiten pada seluruh 7 lapisan).
   - **Tab 3 — Analisis (Cek Emiten Mendalam):** Menyajikan 4 sub-tab rapi:
     - *Ringkasan & Cek:* **Checklist Pra-Beli 5 Detik (Anti-FOMO)** + **Ceklist 6 Bagian** dengan veto keras (likuiditas < Rp2M, harga < Rp50, PPK, ROE < 0), **PowerScore 3 Pin** (50% Teknikal / 30% Fundamental − Penalti Forensik / 20% Berita), Pro (Bull) vs Risiko (Bear), **Pro Analyzer Matriks Konfluensi 6 Pilar**, **3 Skenario Bear/Base/Bull**, **Kill Criteria**, serta analisis AI Gemini.
     - *Grafik 4-Panel:* Grafik interaktif native Compose menampilkan (1) Candlestick + SMA20/50/200 + Bollinger + Garis Entry/SL/TP/Chandelier, (2) Volume + CMF(20), (3) RSI(14) + StochRSI + penanda Divergence, dan (4) MACD(12,26,9).
     - *Fundamental & Forensik:* Rasio PER/PBV/ROE/DY/DER vs median sektor, grafik tren pendapatan & laba 4 kuartal, **Audit Forensik Arus Kas** (OCF, FCF, Current Ratio, Payout Ratio + bendera penalti), dan kartu **Nilai Wajar (Fair Value) & Margin of Safety** (PBV–ROE / PER Sektoral).
     - *Berita & Aksi Korporasi:* Berita emiten dari Google News RSS + Yahoo News dengan badge sentimen NLP (`POSITIF`/`NEGATIF`/`CAMPURAN`/`NETRAL`), bobot peluruhan 7 hari, serta deteksi otomatis aksi korporasi (Rights Issue/HMETD, UMA/Suspensi, Rebalancing MSCI/LQ45, Dividen, Buyback/Split).
     - *Rencana & Exit:* Kalkulator lot & fee BEI (0,15% beli / 0,25% jual), fraksi tick BEI, deteksi risiko gap ARB 7%, opsi *entry pullback*, **Chandelier Trailing Stop**, *scale-out* 50% TP1 + BEP+0,40%, *time-stop* 20 hari bursa, dan salin tiket Stockbit.
   - **Tab 4 — Portofolio (Posisi, Risiko Asli, Jurnal & Alert):** Menggunakan 4 sub-tab:
     - *Posisi & Tesis:* Posisi aktif + **Pelacak Tesis Otomatis** (`MENGUAT` / `TETAP` / `MELEMAH` / `GUGUR` terhadap kill criteria), *Watchlist*, dan catatan **Dividen**.
     - *Risiko Portofolio:* Volatilitas tahunan, drawdown berjalan, **VaR Historis 95% & ES95**, **Beta vs IHSG**, **Matriks Korelasi** antar posisi, rekomendasi target bobot **Inverse-Volatility dua lapis** (cap per posisi & per sektor), dan kurva benchmark portofolio vs IHSG.
     - *Jurnal Eksekusi:* Riwayat transaksi tertutup dengan audit **Slippage nyata** (vs harga sinyal), Win Rate & Profit Factor bersih, **MAE / MFE**, **R-multiple**, **Alpha vs IHSG**, serta impor/ekspor transaksi massal CSV/JSON.
     - *Alert 9 Jenis:* Pengelola alert berbasis perubahan status (target harga, tembus SL/TP, perubahan verdict, breakout VCP, RSI divergence, crossing MA50/200, perubahan rezim IHSG, berita negatif/aksi korporasi, dan pengingat ex-date dividen).
   - **Tab 5 — Riset (Backtest, Scorecard Live & Kamus):** Menggunakan 3 sub-tab:
     - *Backtest 5 Tahun:* Simulasi strategi historis berbasis biaya & tick BEI lengkap dengan kurva ekuitas, drawdown, dan tabel transaksi.
     - *Scorecard Live (`/jejak`):* Pelacak akurasi sinyal historis yang tersimpan lokal dan dievaluasi otomatis setelah 20 hari bursa, menampilkan **Win Rate Live**, rata-rata return 20H, **Live IC**, dan **`t_hac` (Newey-West)**.
     - *Kamus & Edukasi (`/belajar`):* Glosarium pencarian cepat (Teknikal, Fundamental, Forensik, Aturan BEI, Syariah) serta panduan 5-tahap interaktif untuk pemula.

### Visual Identity & Theme

- **Aesthetic Direction:** *Fresh Ocean & Institutional Clarity* — mempertahankan gaya terang yang segar, lapang, dan berwibawa untuk membaca angka finansial panjang tanpa kelelahan mata, didukung mode gelap *Deep Obsidian* yang nyaman (`#11141B`, bukan hitam pekat `#000000`).
- **Color Palette & Semantic Tokens (Material Design 3):**
  - *Mode Terang (Default):* Latar kanvas cool-mist (`#E6EEF6` / `surface`), permukaan kartu putih bersih (`#FFFFFF` / `surfaceContainer`), elevasi tonal biru kabut (`#DCEAF7` / `surfaceContainerHigh`), garis pemisah halus (`#C2D4E6` / `outlineVariant`), aksen primer Ocean Blue (`#0284C7` / `primary`), semantik Bullish/Layak Emerald (`#059669`), Bearish/Hindari Coral (`#E11D48`), Tunggu/Peringatan Amber (`#B45309`), dan Violet untuk POC/Kuantitatif (`#6D28D9`).
  - *Mode Gelap:* Latar obsidian (`#11141B`), permukaan slate (`#1B212E`), elevasi navy (`#232B3B`), aksen Electric Cyan (`#4CC3F7`), Emerald (`#22C58B`), Coral (`#F26666`), Amber (`#F5B041`).
- **Typography & Hierarchy:**
  - *Display & Judul:* **Space Grotesk** (`headlineMedium`, `titleLarge`, `titleMedium`) untuk judul seksi dan kode emiten yang tegas.
  - *Body & Label:* **Plus Jakarta Sans** (`bodyMedium`, `labelLarge`, `labelMedium`) agar teks bahasa Indonesia dan penjelasan edukatif mudah dipindai.
  - *Angka Finansial & Rasio:* **JetBrains Mono** dengan fitur *tabular numerals* (`tnum`) agar harga, Z-Score, VaR95, dan persentase sejajar sempurna di tabel maupun kartu.
- **Component Styling & Ergonomics:**
  - Grid spacing konsisten kelipatan `4dp`/`8dp` (`16dp` padding layar, `12dp` jarak kartu, `24dp` antar seksi).
  - Sudut membulat M3 (`12dp–16dp` kartu, `24dp` modal/sheet, *pill shape* untuk tombol primer dan chip filter), menggunakan *tonal elevation* + hairline border daripada bayangan berat.
  - Zona ibu jari (*Thumb Zone*): 5 tab utama di `NavigationBar` bawah dengan `WindowInsets.navigationBars` penuh, semua target sentuh minimal `48dp × 48dp`, dan maksimal 1 tombol `FilledButton` primer per layar.

### Interactive Feedback & Motion

- Transisi antar tab dan sub-tab halus menggunakan `AnimatedContent` & `spring()` singkat (<300ms) dengan umpan balik haptik lembut saat berpindah tab atau menyimpan aksi.
- *Skeleton shimmer* pada saat memindai pasar atau memuat berita RSS, *empty state* ilustratif yang ramah dengan tombol aksi cepat (mis. saat belum ada posisi portofolio atau sinyal 20H belum matang), *snackbar* konfirmasi salin tiket Stockbit, serta kartu status error diagnostik dengan tombol *Coba Lagi*.

---

## 3. Key Product Decisions & Trade-Offs

- **Keputusan 1 — 100% Standalone On-Device untuk Berita, Sentimen & Aliran Dana**
  - *Pendekatan Dipilih:* Mengambil berita langsung via **Google News RSS** (XML parser native Kotlin + Yahoo News fallback), memproses sentimen secara lokal memakai **Mesin NLP Lexicon Bahasa Indonesia** (frasa majemuk, klausa negasi, peluruhan waktu 7 hari, regex deteksi aksi korporasi), dan menghitung **Aliran Dana/Bandar Proxy** (CMF20, VWAP20/60, POC 60H, rasio volume naik/turun, estimasi akumulasi 1H & 7H) langsung dari seri OHLCV Yahoo Finance.
  - *Alasan:* Sesuai pilihan pengguna agar aplikasi langsung bekerja penuh di HP tanpa menyalakan PC, tanpa blokir Cloudflare `idx.co.id`, dan tanpa membutuhkan kredensial broker.
  - *Alternatif yang Ditinggalkan:* Memaksa jembatan lokal Stockbit MCP/FastAPI PC atau mengunduh model Transformer RoBERTa ratusan MB ke APK (terlalu berat untuk mobile dan berisiko memori rendah). Pengguna tetap dapat mengaktifkan analisis naratif mendalam via Gemini AI Logic yang sudah terhubung.

- **Keputusan 2 — Peringkat Relatif 12 Faktor Cross-Sectional & Intra-Sektor di Perangkat**
  - *Pendekatan Dipilih:* Menghitung seluruh 12 faktor (`close_sma50`, `close_sma200`, `sma20_sma50`, `sma50_sma200`, `macd`, `rsi`, `breakout`, `volume`, `mom20`, `mom1`, `volat`, `atr`) secara serentak pada batch semesta emiten BEI yang dipindai, menstandarkan dengan *z-score* terpotong `±3` baik lintas pasar maupun di dalam sektor IDX-IC masing-masing, lalu menetapkan persentil dan kuintil **Q1–Q5**.
  - *Alasan:* Memberikan peringkat relatif yang objektif dan tahan anomali *outlier* persis seperti metodologi riset *walk-forward OOS*, langsung di Kotlin tanpa Python/scikit-learn.
  - *Alternatif yang Ditinggalkan:* Skor absolut statis per emiten yang rentan bias saat seluruh pasar sedang reli atau koreksi bersama.

- **Keputusan 3 — Navigasi 5 Tab dengan Sub-Tab Terstruktur + Adaptive Beginner/Pro Mode**
  - *Pendekatan Dipilih:* Mengelompokkan seluruh kapabilitas luas ke dalam 5 tab bawah (`Pasar`, `Screener`, `Analisis`, `Portofolio`, `Riset`) dan menggunakan preferensi `ExperienceMode (PEMULA / PRO)` untuk menyederhanakan atau memperluas kepadatan kartu secara adaptif.
  - *Alasan:* Memenuhi standar ergonomi Material 3 (maksimal 5 tujuan di `NavigationBar`), menghindari menu berlapis yang membingungkan, dan mencegah *wall of text* bagi pengguna pemula.
  - *Alternatif yang Ditinggalkan:* Menumpuk semua metrik pro secara permanen di satu layar panjang atau menyembunyikan fitur inti di balik menu samping yang sulit dijangkau satu tangan.

- **Keputusan 4 — Penjadwalan Laporan WIB & Pengingat Dividen via WorkManager**
  - *Pendekatan Dipilih:* Menjadwalkan `WorkManager` terpisah untuk laporan pasar **08:30 WIB** & **16:15 WIB** (melewati akhir pekan dan hari libur resmi kalender BEI/XIDX), pengecekan **Ex-Date Dividen H-3 & H-1**, serta evaluasi **9 jenis alert berbasis perubahan status** (hanya mengirim notifikasi saat status berubah agar tidak spam).
  - *Alasan:* Patuh Google Play Policy (tidak membutuhkan `USE_EXACT_ALARM` atau foreground service persisten), hemat baterai, dan tetap berjalan andal di latar belakang.

- **Keputusan 5 — Perbaikan Stabilitas Unit Test Lokal**
  - *Pendekatan Dipilih:* Memastikan seluruh mesin analitik 7 lapisan, parser RSS/NLP, kalkulator BEI, dan VaR95/ES95 diuji melalui JUnit JVM murni yang cepat dan andal secara offline, serta memperbaiki konfigurasi tes Robolectric yang gagal mengunduh artefak jaringan di lingkungan container.

---

## 4. Technical Architecture & Data Strategy *(Technical Reference)*

### Architecture & Component Diagram

```text
┌────────────────────────────────────────────────────────────────────────────┐
│                     JETPACK COMPOSE UI (M3 • ADAPTIVE)                     │
│  Mode Toggle: [PEMULA (Edukasi/5-Detik)] ◄──► [PRO (Kuantitatif Penuh)]    │
├──────────────┬──────────────┬──────────────┬──────────────┬────────────────┤
│  1. PASAR    │ 2. SCREENER  │ 3. ANALISIS  │ 4. PORTOFOLIO│   5. RISET     │
│ • Rezim IHSG │ • 12-Faktor  │ • Cek 5-Detik│ • Posisi &   │ • Backtest 5T  │
│ • Breadth    │   Z-Score Q5 │ • Ceklist 6B │   Pelacak    │ • Scorecard    │
│ • Rotasi 11  │ • Filter ISSI│ • PowerScore │   Tesis      │   Live (/jejak)│
│   Sektor     │   & Kualitas │ • Pro 6-Pilar│ • Risiko VaR │ • Live IC t_hac│
│ • Berita     │ • Paket Beli │ • Chart 4Pnl │   ES95/Korel.│ • Kamus        │
│   Makro      │ • Bandingkan │ • Forensik & │ • Jurnal     │   (/belajar)   │
│ • Agenda 14H │   Emiten     │   Fair Value │   MAE/MFE    │ • Panduan      │
│              │              │ • Berita NLP │ • Alert 9Jns │   5-Tahap      │
└──────┬───────┴──────┬───────┴──────┬───────┴──────┬───────┴───────┬────────┘
       └──────────────┴──────────────┼──────────────┴───────────────┘
                                     ▼
┌────────────────────────────────────────────────────────────────────────────┐
│                        VIEWMODEL & STATE LAYER                             │
│  ScreenerDetailVM • MarketSectorVM • PortfolioJournalVM • ResearchVM       │
└────────────────────────────────────┬───────────────────────────────────────┘
                                     ▼
┌────────────────────────────────────────────────────────────────────────────┐
│                   7-LAYER STANDALONE ANALYTICS ENGINE                      │
│ ┌──────────────────────┐ ┌──────────────────────┐ ┌──────────────────────┐ │
│ │ L1: Teknikal & VCP   │ │ L2: Relatif 12-Faktor│ │ L3: Fundamental &    │ │
│ │ SMA/RSI/MACD/BB/ATR/ │ │ Cross-Sectional &    │ │ Forensik + FairValue │ │
│ │ CMF/StochRSI/Pivot/  │ │ Sector Z-Score (±3)  │ │ OCF/FCF/CR/Payout    │ │
│ │ Divergence/Anti-Trap │ │ Persentil & Q1..Q5   │ │ PBV-ROE & PER Sektor │ │
│ └──────────────────────┘ └──────────────────────┘ └──────────────────────┘ │
│ ┌──────────────────────┐ ┌──────────────────────┐ ┌──────────────────────┐ │
│ │ L4: NLP Berita & CA  │ │ L5: Keputusan Pro    │ │ L6-7: Makro & Risiko │ │
│ │ Lexicon ID + Negasi  │ │ PowerScore 3 Pin     │ │ IHSG Regime + Sektor │ │
│ │ Decay 7H + Deteksi   │ │ Ceklist 6B + Veto    │ │ BEI Tick/ARB/XIDX    │ │
│ │ Aksi Korporasi       │ │ 6-Pilar & 3 Skenario │ │ VaR95/ES95/InvVol/IC │ │
│ └──────────────────────┘ └──────────────────────┘ └──────────────────────┘ │
└────────────────────────────────────┬───────────────────────────────────────┘
                                     ▼
┌────────────────────────────────────────────────────────────────────────────┐
│                 REPOSITORY, DATA SOURCES & AUTOMATION                      │
│ ┌────────────────────┐ ┌────────────────────┐ ┌──────────────────────────┐ │
│ │ Remote Standalone  │ │ Persistence & Sync │ │ Background Automation    │ │
│ │ • Yahoo Finance    │ │ • Room DB (v6)     │ │ • WorkManager 08:30 &    │ │
│ │   (v8/v10/spark)   │ │ • DataStore Prefs  │ │   16:15 WIB Reports      │ │
│ │ • Google News RSS  │ │ • Firestore Sync   │ │ • Ex-Date Dividen H-3/H-1│ │
│ │ • Firebase AI      │ │   (Google Sign-In) │ │ • Status-Change Alerts   │ │
│ │   Logic (Gemini)   │ │ • CSV/JSON Backup  │ │   (9 Jenis Kondisi)      │ │
│ └────────────────────┘ └────────────────────┘ └──────────────────────────┘ │
└────────────────────────────────────────────────────────────────────────────┘
```

### Data Model & State

- **Room Database (Upgrade skema lokal dengan migrasi aman tanpa kehilangan data pengguna):**
  - *Entitas Existing Dipertahankan:* Watchlist, Posisi Portofolio, Realized Trades, Dividen, Override Syariah DES, Backtest Runs & Trades, Price Alerts, dan Cache Offline.
  - *Perluasan & Entitas Baru:*
    - **Jurnal Eksekusi Lengkap:** Menambahkan kolom `signalPrice`, `slippagePct`, `maePct`, `mfePct`, `rMultiple`, `alphaVsIhsgPct`, `initialStopLoss`, dan `thesisSummary` pada catatan transaksi.
    - **Scorecard Sinyal Live (`signal_history`):** Menyimpan snapshot sinyal harian (`ticker`, `signalDateWib`, `verdict`, `powerScore`, `relativeQuintile`, `zScore12`, `entryPrice`, `evaluatedAfter20d`, `return20dPct`, `ihsgReturn20dPct`, `status`) untuk perhitungan Win Rate live, Accuracy Tracker, dan Live IC (`t_hac`).
    - **Alert 9 Jenis & Riwayat Status (`alert_status_log`):** Menyimpan tipe alert (`PRICE_TARGET`, `SL_TP_BREACH`, `VERDICT_CHANGE`, `VCP_BREAKOUT`, `RSI_DIVERGENCE`, `MA_CROSS`, `REGIME_SHIFT`, `CORPORATE_ACTION_NEWS`, `DIVIDEND_EX_DATE`) beserta *last_known_state* agar notifikasi hanya terpicu saat terjadi perubahan status nyata.
- **DataStore Preferences:**
  - Menyimpan `ExperienceMode (PEMULA / PRO)`, preset modal aktif, toggle laporan otomatis `08:30` & `16:15 WIB`, toggle pengingat dividen `H-3/H-1`, profil risiko trading, tema terang/gelap, dan konfigurasi widget.
- **Cloud Sync (Firestore):**
  - Sinkronisasi opsional bagi pengguna yang masuk dengan Google Sign-In tetap mencakup portofolio, watchlist, jurnal, dividen, dan alert sesuai aturan keamanan `/users/{userId}/...` yang sudah terverifikasi.

### Interactive Component & State Mapping

- **Pengalih Mode Pemula ↔ Pro:** Mengubah `ExperienceMode` di DataStore → langsung menyesuaikan kerapatan informasi di seluruh 5 tab (menampilkan/menyembunyikan Panduan 5-Tahap, preset modal cepat, dan panel metrik kuantitatif lanjutan) tanpa kehilangan posisi gulir.
- **Pemindai Pasar & Peringkat 12 Faktor:** Menarik seri OHLCV secara paralel (terbatas *semaphore* agar aman dari rate-limit Yahoo), menghitung indikator per emiten, menjalankan pass kedua *cross-sectional* untuk Z-Score 12 faktor (pasar & intra-sektor), lalu memancarkan state terurut ke tab **Pasar** (breadth + rotasi sektor) dan **Screener** (Q1–Q5 + filter Kualitas/Syariah/VCP).
- **Cek Emiten 7 Lapisan & Komparasi:** Saat pengguna memilih emiten atau membandingkan 2–3 emiten, repository secara paralel mengambil OHLCV (1D + 1W), fundamental `quoteSummary`, event korporasi, serta Google News RSS → menjalankan *pipeline* NLP Lexicon + Forensik + Nilai Wajar + PowerScore 3 Pin + Ceklist 6 Bagian + Matriks 6 Pilar → merender seluruh 4 sub-tab dan tombol salin tiket Stockbit.
- **Kalkulator Risiko, Paket Beli & Impor Jurnal:** Input modal/risiko/preset secara reaktif menghitung ulang lot sesuai fraksi tick BEI, fee 0,15%/0,25%, batas risiko rezim IHSG, dan peringatan gap ARB 7%; tombol *Catat ke Portofolio* langsung menyimpan tesis awal & harga sinyal untuk dihitung *slippage*, *Pelacak Tesis*, dan *MAE/MFE* saat ditutup.
- **Penjadwalan Otomatis & Notifikasi:** Saat aplikasi dibuka atau pengaturan jadwal diubah, `WorkManager` menghitung delay tepat menuju jam bursa `08:30 WIB` / `16:15 WIB` berikutnya (memeriksa kalender hari bursa XIDX), mengevaluasi pengingat ex-date dividen `H-3`/`H-1`, dan membandingkan perubahan status untuk 9 jenis alert.

### Key Sequences & Integrations

- **Pipeline Standalone Analisis Berita & Sentimen:** `Google News RSS (XML)` + `Yahoo News` → Deduplikasi judul → Analisis Lexicon Bahasa Indonesia (frasa majemuk + deteksi kata negasi dalam jendela 3 token) → Pembobotan *time decay* eksponensial 7 hari → Deteksi tag aksi korporasi → Gabung ke bobot 20% PowerScore & Ceklist 6 Bagian.
- **Pipeline Validasi Scorecard Live:** Setiap sinyal `LAYAK` / `Q5` yang dipindai dicatat otomatis (maksimal 1 entri per emiten/hari) → saat usia sinyal mencapai ≥20 hari bursa XIDX, sistem menarik harga penutupan aktual emiten & IHSG → menghitung return 20H, selisih Q5 vs Q1, dan korelasi peringkat Spearman/IC beserta *t-statistic* Newey-West HAC.
