package com.example.domain

data class BeginnerCapitalPreset(
    val label: String,
    val amountIdr: Double
)

data class FiveStepGuideItem(
    val stepNumber: Int,
    val title: String,
    val shortSummary: String,
    val actionTip: String,
    val targetTabIndex: Int
)

enum class GlossaryCategory(val labelId: String) {
    ALL("Semua"),
    TEKNIKAL("Teknikal"),
    FUNDAMENTAL("Fundamental"),
    FORENSIK("Forensik"),
    ATURAN_BEI("Aturan BEI"),
    SYARIAH("Syariah")
}

data class GlossaryEntry(
    val term: String,
    val category: GlossaryCategory,
    val plainMeaning: String,
    val practicalTip: String
)

/**
 * Katalog edukasi untuk Mode Pemula & sub-tab Kamus (/belajar).
 */
object BeginnerEducationCatalog {

    val capitalPresets: List<BeginnerCapitalPreset> = listOf(
        BeginnerCapitalPreset("Rp500rb", 500_000.0),
        BeginnerCapitalPreset("Rp1jt", 1_000_000.0),
        BeginnerCapitalPreset("Rp2,5jt", 2_500_000.0),
        BeginnerCapitalPreset("Rp5jt", 5_000_000.0),
        BeginnerCapitalPreset("Rp10jt", 10_000_000.0),
        BeginnerCapitalPreset("Rp25jt", 25_000_000.0)
    )

    val fiveStepBeginnerGuide: List<FiveStepGuideItem> = listOf(
        FiveStepGuideItem(
            stepNumber = 1,
            title = "Cek Pasar (IHSG & Sektor)",
            shortSummary = "Pastikan kondisi IHSG sedang sehat (Risk-On) atau defensif sebelum belanja saham.",
            actionTip = "Buka tab Pasar: jika IHSG Defensif, otomatis batasi risiko 0,5% dan alokasi maksimal 45%.",
            targetTabIndex = 0
        ),
        FiveStepGuideItem(
            stepNumber = 2,
            title = "Pilih Kandidat Sehat",
            shortSummary = "Saring saham dengan filter Kualitas Sehat, Syariah ISSI, dan kuintil Q5/Q4.",
            actionTip = "Buka tab Screener: pilih saham dengan status LAYAK atau TUNGGU tanpa tanda Veto.",
            targetTabIndex = 1
        ),
        FiveStepGuideItem(
            stepNumber = 3,
            title = "Cek 5 Detik Anti-FOMO",
            shortSummary = "Pastikan saham lolos minimal 4 dari 5 syarat pengaman sebelum membeli.",
            actionTip = "Buka tab Analisis: hindari saham berlabel JANGAN FOMO atau jebakan Falling Knife.",
            targetTabIndex = 2
        ),
        FiveStepGuideItem(
            stepNumber = 4,
            title = "Hitung Lot Aman & Salin Tiket",
            shortSummary = "Tentukan jumlah lot sesuai modal dan batas kerugian maksimal (Stop Loss).",
            actionTip = "Gunakan Rencana & Exit di tab Analisis lalu tekan Salin Tiket Order untuk ditempel di Stockbit.",
            targetTabIndex = 2
        ),
        FiveStepGuideItem(
            stepNumber = 5,
            title = "Catat & Pantau Tesis",
            shortSummary = "Simpan posisi ke Portofolio agar SahamBot memantau SL, TP1, dan kesehatan tesis otomatis.",
            actionTip = "Buka tab Portofolio untuk cek Pelacak Tesis, Risiko VaR95, dan Jurnal Eksekusi.",
            targetTabIndex = 3
        )
    )

    val glossaryEntries: List<GlossaryEntry> = listOf(
        // TEKNIKAL
        GlossaryEntry(
            term = "SMA50 & SMA200 (Rezim IHSG)",
            category = GlossaryCategory.TEKNIKAL,
            plainMeaning = "Rata-rata harga penutupan 50 hari dan 200 hari terakhir untuk membaca tren jangka menengah-panjang.",
            practicalTip = "Jika IHSG SMA50 di bawah SMA200, pasar masuk mode Defensif—kecilkan ukuran lot."
        ),
        GlossaryEntry(
            term = "VCP (Volatility Contraction Pattern)",
            category = GlossaryCategory.TEKNIKAL,
            plainMeaning = "Pola penyempitan rentang harga disertai volume yang mengering sebelum potensi breakout kuat.",
            practicalTip = "Cari VCP di saham kuintil Q5/Q4 lalu masuk saat harga menembus resistensi dengan volume besar."
        ),
        GlossaryEntry(
            term = "Bollinger Squeeze",
            category = GlossaryCategory.TEKNIKAL,
            plainMeaning = "Pita Bollinger menyempit ekstrem, menandakan energi pergerakan harga sedang terkumpul.",
            practicalTip = "Tunggu arah tembusan pita atas (bullish) daripada menebak terlalu dini."
        ),
        GlossaryEntry(
            term = "RSI & Divergence",
            category = GlossaryCategory.TEKNIKAL,
            plainMeaning = "Indikator kekuatan momentum (0–100). Bullish divergence terjadi saat harga turun tapi RSI naik.",
            practicalTip = "RSI > 75 rawan FOMO; RSI 45–65 dalam tren naik adalah area sehat."
        ),
        GlossaryEntry(
            term = "CMF20 & VWAP (Aliran Dana Proxy)",
            category = GlossaryCategory.TEKNIKAL,
            plainMeaning = "Chaikin Money Flow dan Volume-Weighted Average Price mengukur apakah pembeli besar mendominasi.",
            practicalTip = "CMF20 > 0 dan harga di atas VWAP20 menandakan akumulasi sehat."
        ),
        GlossaryEntry(
            term = "Chandelier Trailing Stop",
            category = GlossaryCategory.TEKNIKAL,
            plainMeaning = "Batas pengaman profit dinamis yang naik mengikuti harga tertinggi dikurangi 3× ATR.",
            practicalTip = "Gunakan setelah TP1 tercapai agar profit tidak berbalik menjadi rugi."
        ),
        GlossaryEntry(
            term = "Z-Score 12 Faktor & Kuintil Q1–Q5",
            category = GlossaryCategory.TEKNIKAL,
            plainMeaning = "Peringkat relatif satu saham dibanding seluruh pasar/sektor pada 12 indikator teknikal sekaligus.",
            practicalTip = "Fokus pada Q5 (20% terkuat) dan Q4; hindari Q1 untuk strategi swing momentum."
        ),
        // FUNDAMENTAL
        GlossaryEntry(
            term = "PER (Price to Earnings Ratio)",
            category = GlossaryCategory.FUNDAMENTAL,
            plainMeaning = "Perbandingan harga saham terhadap laba per lembar saham. Menunjukkan berapa tahun balik modal dari laba.",
            practicalTip = "Bandingkan PER emiten dengan median sektornya, bukan antar sektor berbeda."
        ),
        GlossaryEntry(
            term = "PBV (Price to Book Value)",
            category = GlossaryCategory.FUNDAMENTAL,
            plainMeaning = "Harga saham dibanding nilai buku (ekuitas bersih) per saham.",
            practicalTip = "PBV rendah bagus jika ROE juga sehat; PBV murah tapi ROE negatif bisa jadi value trap."
        ),
        GlossaryEntry(
            term = "ROE (Return on Equity)",
            category = GlossaryCategory.FUNDAMENTAL,
            plainMeaning = "Seberapa efisien perusahaan menghasilkan laba dari modal pemegang saham.",
            practicalTip = "Filter Kualitas Sehat mensyaratkan ROE ≥ 8%; ROE < 0% otomatis kena Veto Keras."
        ),
        GlossaryEntry(
            term = "Fair Value & Margin of Safety (MoS)",
            category = GlossaryCategory.FUNDAMENTAL,
            plainMeaning = "Estimasi nilai wajar saham (PBV–ROE & PER Sektoral) dan diskon harga pasar terhadap nilai wajarnya.",
            practicalTip = "MoS ≥ +15% berarti saham diperdagangkan dengan diskon menarik (Undervalued)."
        ),
        GlossaryEntry(
            term = "Dividend Yield & Ex-Date",
            category = GlossaryCategory.FUNDAMENTAL,
            plainMeaning = "Persentase dividen tunai terhadap harga saham. Ex-Date adalah hari pertama pembeli tidak lagi berhak atas dividen.",
            practicalTip = "Waspada dividend trap: harga sering turun sebesar dividen saat Ex-Date."
        ),
        // FORENSIK
        GlossaryEntry(
            term = "Audit Forensik OCF & FCF",
            category = GlossaryCategory.FORENSIK,
            plainMeaning = "Memeriksa apakah laba akuntansi benar-benar didukung arus kas operasi (OCF) dan kas bebas (FCF).",
            practicalTip = "Penalti forensik tinggi mengurangi skor fundamental agar Anda terhindar dari laba semu."
        ),
        GlossaryEntry(
            term = "Payout Ratio Berkelanjutan",
            category = GlossaryCategory.FORENSIK,
            plainMeaning = "Persentase laba bersih yang dibagikan sebagai dividen. Di atas 95% rawan menggerus kas perusahaan.",
            practicalTip = "Payout 20%–75% umumnya seimbang antara imbal hasil dividen dan ekspansi bisnis."
        ),
        GlossaryEntry(
            term = "VaR95 & ES95 (CVaR)",
            category = GlossaryCategory.FORENSIK,
            plainMeaning = "Estimasi kerugian harian maksimum pada tingkat keyakinan 95% (VaR95) dan rata-rata kerugian di skenario terburuk 5% (ES95).",
            practicalTip = "Pantau di tab Portofolio → Risiko untuk memastikan gejolak portofolio masih sesuai profil Anda."
        ),
        GlossaryEntry(
            term = "Live IC & t_hac (Newey-West)",
            category = GlossaryCategory.FORENSIK,
            plainMeaning = "Information Coefficient mengukur korelasi peringkat sinyal terhadap return aktual 20 hari bursa; t_hac menguji signifikansi statistiknya.",
            practicalTip = "IC positif (>0,05) dengan t_hac ≥ 1,96 menandakan keunggulan sinyal bukan kebetulan."
        ),
        // ATURAN BEI
        GlossaryEntry(
            term = "Fraksi Harga (Tick Size) BEI",
            category = GlossaryCategory.ATURAN_BEI,
            plainMeaning = "Kelipatan kenaikan/penurunan harga resmi di BEI: Rp1 (<200), Rp2 (200–500), Rp5 (500–2000), Rp10 (2000–5000), Rp25 (>5000).",
            practicalTip = "SahamBot otomatis membulatkan harga Entry, SL, dan TP ke fraksi tick BEI yang sah."
        ),
        GlossaryEntry(
            term = "Fee Transaksi BEI (0,15% / 0,25%)",
            category = GlossaryCategory.ATURAN_BEI,
            plainMeaning = "Biaya standar broker & pajak transaksi BEI: ~0,15% saat beli dan ~0,25% saat jual (total 0,40% pulang-pergi).",
            practicalTip = "BEP setelah TP1 selalu dihitung pada harga beli + 0,40% agar tidak rugi biaya broker."
        ),
        GlossaryEntry(
            term = "ARB (Auto Rejection Bawah) & Risiko Gap",
            category = GlossaryCategory.ATURAN_BEI,
            plainMeaning = "Batas penurunan harga harian di BEI. Jika Stop Loss terlalu dekat atau di bawah batas ARB, order jual berisiko antre tidak terjual.",
            practicalTip = "Perhatikan peringatan ARB Gap di Rencana & Exit sebelum masuk saham volatil."
        ),
        GlossaryEntry(
            term = "PPK / FCA (Papan Pemantauan Khusus)",
            category = GlossaryCategory.ATURAN_BEI,
            plainMeaning = "Papan khusus BEI dengan mekanisme Full Call Auction (FCA) untuk emiten berisiko likuiditas/kepatuhan.",
            practicalTip = "Emiten PPK otomatis ditandai Veto Keras untuk melindungi pemula dari risiko likuiditas."
        ),
        GlossaryEntry(
            term = "MAE, MFE & R-Multiple",
            category = GlossaryCategory.ATURAN_BEI,
            plainMeaning = "MAE = penurunan terdalam saat posisi terbuka; MFE = profit tertinggi yang sempat dicapai; R-Multiple = hasil dibagi risiko awal.",
            practicalTip = "Evaluasi Jurnal Eksekusi untuk melihat apakah SL terlalu sempit atau TP terlalu cepat."
        ),
        // SYARIAH
        GlossaryEntry(
            term = "DES OJK & ISSI (Saham Syariah)",
            category = GlossaryCategory.SYARIAH,
            plainMeaning = "Daftar Efek Syariah yang ditetapkan OJK (utang berbasis bunga ≤ 45% aset, pendapatan non-halal ≤ 10%).",
            practicalTip = "Aktifkan filter Syariah ISSI di Screener atau atur override DES terbaru di Pengaturan."
        ),
        GlossaryEntry(
            term = "JII & JII70",
            category = GlossaryCategory.SYARIAH,
            plainMeaning = "Indeks 30 dan 70 saham syariah paling likuid dengan kapitalisasi besar di BEI.",
            practicalTip = "Cocok sebagai daftar pantauan utama bagi investor syariah pemula."
        )
    )
}
