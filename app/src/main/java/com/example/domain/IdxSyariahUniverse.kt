package com.example.domain

data class IdxStockMeta(
    val ticker: String,
    val name: String,
    val sector: String,
    val board: String = "Utama",
    val isSyariah: Boolean = true
)

/**
 * Bundled liquid IDX universe (240+ actively traded BEI stocks spanning all 11 IDX-IC sectors):
 * - Liquid Syariah (DES OJK / ISSI / JII / JII70) leaders
 * - Liquid Non-Syariah blue chips (Big 4 & regional banks, multi-finance, insurance, tobacco, etc.)
 * - Runtime dynamic registry via [registerDynamicStock] for manually searched IDX tickers.
 */
object IdxSyariahUniverse {

    val liquidSyariahStocks: List<IdxStockMeta> = listOf(
        // === Original 62 Core Liquid Syariah Stocks (100% preserved) ===
        IdxStockMeta("BRIS", "Bank Syariah Indonesia Tbk.", "Financial Services"),
        IdxStockMeta("KLBF", "Kalbe Farma Tbk.", "Healthcare"),
        IdxStockMeta("TLKM", "Telkom Indonesia (Persero) Tbk.", "Communication Services"),
        IdxStockMeta("ASII", "Astra International Tbk.", "Industrials"),
        IdxStockMeta("ADRO", "Alamtri Resources Indonesia Tbk.", "Energy"),
        IdxStockMeta("PTBA", "Bukit Asam Tbk.", "Energy"),
        IdxStockMeta("ITMG", "Indo Tambangraya Megah Tbk.", "Energy"),
        IdxStockMeta("UNTR", "United Tractors Tbk.", "Energy"),
        IdxStockMeta("INDF", "Indofood Sukses Makmur Tbk.", "Consumer Defensive"),
        IdxStockMeta("ICBP", "Indofood CBP Sukses Makmur Tbk.", "Consumer Defensive"),
        IdxStockMeta("UNVR", "Unilever Indonesia Tbk.", "Consumer Defensive"),
        IdxStockMeta("CPIN", "Charoen Pokphand Indonesia Tbk.", "Consumer Defensive"),
        IdxStockMeta("JPFA", "Japfa Comfeed Indonesia Tbk.", "Consumer Defensive"),
        IdxStockMeta("AMMN", "Amman Mineral Internasional Tbk.", "Basic Materials"),
        IdxStockMeta("ANTM", "Aneka Tambang Tbk.", "Basic Materials"),
        IdxStockMeta("INCO", "Vale Indonesia Tbk.", "Basic Materials"),
        IdxStockMeta("MDKA", "Merdeka Copper Gold Tbk.", "Basic Materials"),
        IdxStockMeta("TINS", "Timah Tbk.", "Basic Materials"),
        IdxStockMeta("PGAS", "Perusahaan Gas Negara Tbk.", "Energy"),
        IdxStockMeta("AKRA", "AKR Corporindo Tbk.", "Energy"),
        IdxStockMeta("ELSA", "Elnusa Tbk.", "Energy"),
        IdxStockMeta("MEDC", "Medco Energi Internasional Tbk.", "Energy"),
        IdxStockMeta("EXCL", "XL Axiata Tbk.", "Communication Services"),
        IdxStockMeta("ISAT", "Indosat Tbk.", "Communication Services"),
        IdxStockMeta("MAPI", "Mitra Adiperkasa Tbk.", "Consumer Cyclical"),
        IdxStockMeta("ACES", "Aspirasi Hidup Indonesia Tbk.", "Consumer Cyclical"),
        IdxStockMeta("AMRT", "Sumber Alfaria Trijaya Tbk.", "Consumer Defensive"),
        IdxStockMeta("MYOR", "Mayora Indah Tbk.", "Consumer Defensive"),
        IdxStockMeta("SIDO", "Industri Jamu dan Farmasi Sido Muncul Tbk.", "Healthcare"),
        IdxStockMeta("MIKA", "Mitra Keluarga Karyasehat Tbk.", "Healthcare"),
        IdxStockMeta("HEAL", "Medikaloka Hermina Tbk.", "Healthcare"),
        IdxStockMeta("SILO", "Siloam International Hospitals Tbk.", "Healthcare"),
        IdxStockMeta("CTRA", "Ciputra Development Tbk.", "Real Estate"),
        IdxStockMeta("BSDE", "Bumi Serpong Damai Tbk.", "Real Estate"),
        IdxStockMeta("PWON", "Pakuwon Jati Tbk.", "Real Estate"),
        IdxStockMeta("SMRA", "Summarecon Agung Tbk.", "Real Estate"),
        IdxStockMeta("JSMR", "Jasa Marga (Persero) Tbk.", "Industrials"),
        IdxStockMeta("SMGR", "Semen Indonesia (Persero) Tbk.", "Basic Materials"),
        IdxStockMeta("INTP", "Indocement Tunggal Prakarsa Tbk.", "Basic Materials"),
        IdxStockMeta("INKP", "Indah Kiat Pulp & Paper Tbk.", "Basic Materials"),
        IdxStockMeta("TKIM", "Pabrik Kertas Tjiwi Kimia Tbk.", "Basic Materials"),
        IdxStockMeta("TPIA", "Chandra Asri Pacific Tbk.", "Basic Materials"),
        IdxStockMeta("BRPT", "Barito Pacific Tbk.", "Basic Materials"),
        IdxStockMeta("PGEO", "Pertamina Geothermal Energy Tbk.", "Utilities"),
        IdxStockMeta("BUMI", "Bumi Resources Tbk.", "Energy"),
        IdxStockMeta("HRUM", "Harum Energy Tbk.", "Energy"),
        IdxStockMeta("EMTK", "Elang Mahkota Teknologi Tbk.", "Technology"),
        IdxStockMeta("SCMA", "Surya Citra Media Tbk.", "Communication Services"),
        IdxStockMeta("GOTO", "GoTo Gojek Tokopedia Tbk.", "Technology"),
        IdxStockMeta("BUKA", "Bukalapak.com Tbk.", "Technology"),
        IdxStockMeta("ERAA", "Erajaya Swasembada Tbk.", "Consumer Cyclical"),
        IdxStockMeta("MIDI", "Midi Utama Indonesia Tbk.", "Consumer Defensive"),
        IdxStockMeta("TAPG", "Triputra Agro Persada Tbk.", "Consumer Defensive"),
        IdxStockMeta("LSIP", "PP London Sumatra Indonesia Tbk.", "Consumer Defensive"),
        IdxStockMeta("AALI", "Astra Agro Lestari Tbk.", "Consumer Defensive"),
        IdxStockMeta("MBMA", "Merdeka Battery Materials Tbk.", "Basic Materials"),
        IdxStockMeta("NCKL", "Trimegah Bangun Persada Tbk.", "Basic Materials"),
        IdxStockMeta("BTPS", "Bank BTPN Syariah Tbk.", "Financial Services"),
        IdxStockMeta("MTEL", "Dayamitra Telekomunikasi Tbk.", "Communication Services"),
        IdxStockMeta("TOWR", "Sarana Menara Nusantara Tbk.", "Communication Services"),
        IdxStockMeta("ESSA", "ESSA Industries Indonesia Tbk.", "Basic Materials"),
        IdxStockMeta("RAJA", "Rukun Raharja Tbk.", "Energy"),

        // === Energy (IDXENERGY) ===
        IdxStockMeta("DSSA", "Dian Swastatika Sentosa Tbk.", "Energy"),
        IdxStockMeta("BYAN", "Bayan Resources Tbk.", "Energy"),
        IdxStockMeta("CUAN", "Petrindo Jaya Kreasi Tbk.", "Energy"),
        IdxStockMeta("ADMR", "Adaro Minerals Indonesia Tbk.", "Energy"),
        IdxStockMeta("AADI", "Adaro Andalan Indonesia Tbk.", "Energy"),
        IdxStockMeta("INDY", "Indika Energy Tbk.", "Energy"),
        IdxStockMeta("ENRG", "Energi Mega Persada Tbk.", "Energy"),
        IdxStockMeta("DEWA", "Darma Henwa Tbk.", "Energy"),
        IdxStockMeta("RATU", "Raharja Energi Cepu Tbk.", "Energy"),
        IdxStockMeta("DOID", "Delta Dunia Makmur Tbk.", "Energy"),
        IdxStockMeta("ABMM", "ABM Investama Tbk.", "Energy"),
        IdxStockMeta("PTRO", "Petrosea Tbk.", "Energy"),
        IdxStockMeta("TOBA", "TBS Energi Utama Tbk.", "Energy"),
        IdxStockMeta("GEMS", "Golden Energy Mines Tbk.", "Energy"),
        IdxStockMeta("BSSR", "Baramulti Suksessarana Tbk.", "Energy"),
        IdxStockMeta("MCOL", "Prima Andalan Mandiri Tbk.", "Energy"),
        IdxStockMeta("KKGI", "Resource Alam Indonesia Tbk.", "Energy"),
        IdxStockMeta("MYOH", "Samindo Resources Tbk.", "Energy"),
        IdxStockMeta("SGER", "Sumber Global Energy Tbk.", "Energy"),
        IdxStockMeta("MAHA", "Mandiri Herindo Adiperkasa Tbk.", "Energy"),
        IdxStockMeta("MBSS", "Mitrabahtera Segara Sejati Tbk.", "Energy"),
        IdxStockMeta("WINS", "Wintermar Offshore Marine Tbk.", "Energy"),

        // === Basic Materials (IDXBASIC) ===
        IdxStockMeta("BRMS", "Bumi Resources Minerals Tbk.", "Basic Materials"),
        IdxStockMeta("AVIA", "Avia Avian Tbk.", "Basic Materials"),
        IdxStockMeta("ARNA", "Arwana Citramulia Tbk.", "Basic Materials"),
        IdxStockMeta("PSAB", "J Resources Asia Pasifik Tbk.", "Basic Materials"),
        IdxStockMeta("ARCI", "Archi Indonesia Tbk.", "Basic Materials"),
        IdxStockMeta("DKFT", "Central Omega Resources Tbk.", "Basic Materials"),
        IdxStockMeta("NICL", "PAM Mineral Tbk.", "Basic Materials"),
        IdxStockMeta("SMBR", "Semen Baturaja Tbk.", "Basic Materials"),
        IdxStockMeta("WTON", "Wijaya Karya Beton Tbk.", "Basic Materials"),
        IdxStockMeta("CMNT", "Cemindo Gemilang Tbk.", "Basic Materials"),
        IdxStockMeta("AGII", "Samator Indo Gas Tbk.", "Basic Materials"),
        IdxStockMeta("LTLS", "Lautan Luas Tbk.", "Basic Materials"),
        IdxStockMeta("EKAD", "Ekadharma International Tbk.", "Basic Materials"),
        IdxStockMeta("ISSP", "Steel Pipe Industry of Indonesia Tbk.", "Basic Materials"),
        IdxStockMeta("PBID", "Panca Budi Idaman Tbk.", "Basic Materials"),
        IdxStockMeta("MARK", "Mark Dynamics Indonesia Tbk.", "Basic Materials"),
        IdxStockMeta("SPMA", "Suparma Tbk.", "Basic Materials"),
        IdxStockMeta("ALDO", "Alkindo Naratama Tbk.", "Basic Materials"),
        IdxStockMeta("MLIA", "Mulia Industrindo Tbk.", "Basic Materials"),
        IdxStockMeta("TOTO", "Surya Toto Indonesia Tbk.", "Basic Materials"),

        // === Industrials (IDXINDUST) ===
        IdxStockMeta("AUTO", "Astra Otoparts Tbk.", "Industrials"),
        IdxStockMeta("DRMA", "Dharma Polimetal Tbk.", "Industrials"),
        IdxStockMeta("PTPP", "PP (Persero) Tbk.", "Industrials"),
        IdxStockMeta("WIKA", "Wijaya Karya (Persero) Tbk.", "Industrials"),
        IdxStockMeta("ADHI", "Adhi Karya (Persero) Tbk.", "Industrials"),
        IdxStockMeta("TOTL", "Total Bangun Persada Tbk.", "Industrials"),
        IdxStockMeta("ACST", "Acset Indonusa Tbk.", "Industrials"),
        IdxStockMeta("NRCA", "Nusa Raya Cipta Tbk.", "Industrials"),
        IdxStockMeta("WEGE", "Wijaya Karya Bangunan Gedung Tbk.", "Industrials"),
        IdxStockMeta("SSIA", "Surya Semesta Internusa Tbk.", "Industrials"),
        IdxStockMeta("HEXA", "Hexindo Adiperkasa Tbk.", "Industrials"),
        IdxStockMeta("ASGR", "Astra Graphia Tbk.", "Industrials"),
        IdxStockMeta("IMPC", "Impack Pratama Industri Tbk.", "Industrials"),
        IdxStockMeta("SCCO", "Supreme Cable Manufacturing & Commerce Tbk.", "Industrials"),
        IdxStockMeta("KBLI", "KMI Wire and Cable Tbk.", "Industrials"),
        IdxStockMeta("VOKS", "Voksel Electric Tbk.", "Industrials"),
        IdxStockMeta("SPTO", "Surya Pertiwi Tbk.", "Industrials"),
        IdxStockMeta("MLPL", "Multipolar Tbk.", "Industrials"),
        IdxStockMeta("JTPE", "Jasuindo Tiga Perkasa Tbk.", "Industrials"),

        // === Consumer Defensive (IDXNONCYC) ===
        IdxStockMeta("CMRY", "Cisarua Mountain Dairy Tbk.", "Consumer Defensive"),
        IdxStockMeta("ULTJ", "Ultra Jaya Milk Industry & Trading Company Tbk.", "Consumer Defensive"),
        IdxStockMeta("MAIN", "Malindo Feedmill Tbk.", "Consumer Defensive"),
        IdxStockMeta("DSNG", "Dharma Satya Nusantara Tbk.", "Consumer Defensive"),
        IdxStockMeta("SSMS", "Sawit Sumbermas Sarana Tbk.", "Consumer Defensive"),
        IdxStockMeta("STAA", "Sumber Tani Agung Resources Tbk.", "Consumer Defensive"),
        IdxStockMeta("SIMP", "Salim Ivomas Pratama Tbk.", "Consumer Defensive"),
        IdxStockMeta("NSSS", "Nusantara Sawit Sejahtera Tbk.", "Consumer Defensive"),
        IdxStockMeta("SGRO", "Sampoerna Agro Tbk.", "Consumer Defensive"),
        IdxStockMeta("TBLA", "Tunas Baru Lampung Tbk.", "Consumer Defensive"),
        IdxStockMeta("BWPT", "Eagle High Plantations Tbk.", "Consumer Defensive"),
        IdxStockMeta("CSRA", "Cisadane Sawit Raya Tbk.", "Consumer Defensive"),
        IdxStockMeta("ROTI", "Nippon Indosari Corpindo Tbk.", "Consumer Defensive"),
        IdxStockMeta("GOOD", "Garudafood Putra Putri Jaya Tbk.", "Consumer Defensive"),
        IdxStockMeta("CLEO", "Sariguna Primatirta Tbk.", "Consumer Defensive"),
        IdxStockMeta("STTP", "Siantar Top Tbk.", "Consumer Defensive"),
        IdxStockMeta("CAMP", "Campina Ice Cream Industry Tbk.", "Consumer Defensive"),
        IdxStockMeta("KEJU", "Mulia Boga Raya Tbk.", "Consumer Defensive"),
        IdxStockMeta("CEKA", "Wilmar Cahaya Indonesia Tbk.", "Consumer Defensive"),
        IdxStockMeta("BUDI", "Budi Starch & Sweetener Tbk.", "Consumer Defensive"),
        IdxStockMeta("HOKI", "Buyung Poetra Sembada Tbk.", "Consumer Defensive"),
        IdxStockMeta("ADES", "Akasha Wira International Tbk.", "Consumer Defensive"),
        IdxStockMeta("KINO", "Kino Indonesia Tbk.", "Consumer Defensive"),
        IdxStockMeta("UCID", "Uni-Charm Indonesia Tbk.", "Consumer Defensive"),
        IdxStockMeta("EPMT", "Enseval Putera Megatrading Tbk.", "Consumer Defensive"),
        IdxStockMeta("MPPA", "Matahari Putra Prima Tbk.", "Consumer Defensive"),

        // === Consumer Cyclical (IDXCYCLIC) ===
        IdxStockMeta("MAPA", "Map Aktif Adiperkasa Tbk.", "Consumer Cyclical"),
        IdxStockMeta("RALS", "Ramayana Lestari Sentosa Tbk.", "Consumer Cyclical"),
        IdxStockMeta("LPPF", "Matahari Department Store Tbk.", "Consumer Cyclical"),
        IdxStockMeta("MNCN", "Media Nusantara Citra Tbk.", "Consumer Cyclical"),
        IdxStockMeta("FILM", "MD Entertainment Tbk.", "Consumer Cyclical"),
        IdxStockMeta("MSIN", "MNC Digital Entertainment Tbk.", "Consumer Cyclical"),
        IdxStockMeta("MPMX", "Mitra Pinasthika Mustika Tbk.", "Consumer Cyclical"),
        IdxStockMeta("SMSM", "Selamat Sempurna Tbk.", "Consumer Cyclical"),
        IdxStockMeta("GJTL", "Gajah Tunggal Tbk.", "Consumer Cyclical"),
        IdxStockMeta("INDS", "Indospring Tbk.", "Consumer Cyclical"),
        IdxStockMeta("HRTA", "Hartadinata Abadi Tbk.", "Consumer Cyclical"),
        IdxStockMeta("FAST", "Fast Food Indonesia Tbk.", "Consumer Cyclical"),
        IdxStockMeta("PZZA", "Sarimelati Kencana Tbk.", "Consumer Cyclical"),
        IdxStockMeta("MAPB", "MAP Boga Adiperkasa Tbk.", "Consumer Cyclical"),
        IdxStockMeta("CSAP", "Catur Sentosa Adiprana Tbk.", "Consumer Cyclical"),
        IdxStockMeta("WOOD", "Integra Indocabinet Tbk.", "Consumer Cyclical"),
        IdxStockMeta("PJAA", "Pembangunan Jaya Ancol Tbk.", "Consumer Cyclical"),
        IdxStockMeta("BOLA", "Bali Bintang Sejahtera Tbk.", "Consumer Cyclical"),
        IdxStockMeta("PANR", "Panorama Sentrawisata Tbk.", "Consumer Cyclical"),
        IdxStockMeta("KPIG", "MNC Land Tbk.", "Consumer Cyclical"),
        IdxStockMeta("EAST", "Eastparc Hotel Tbk.", "Consumer Cyclical"),

        // === Healthcare (IDXHEALTH) ===
        IdxStockMeta("PRDA", "Prodia Widyahusada Tbk.", "Healthcare"),
        IdxStockMeta("TSPC", "Tempo Scan Pacific Tbk.", "Healthcare"),
        IdxStockMeta("KAEF", "Kimia Farma Tbk.", "Healthcare"),
        IdxStockMeta("DVLA", "Darya-Varia Laboratoria Tbk.", "Healthcare"),
        IdxStockMeta("MERK", "Merck Tbk.", "Healthcare"),
        IdxStockMeta("SOHO", "Soho Global Health Tbk.", "Healthcare"),
        IdxStockMeta("PYFA", "Pyridam Farma Tbk.", "Healthcare"),
        IdxStockMeta("PEHA", "Phapros Tbk.", "Healthcare"),
        IdxStockMeta("IRRA", "Itama Ranoraya Tbk.", "Healthcare"),
        IdxStockMeta("SAME", "Sarana Meditama Metropolitan Tbk.", "Healthcare"),
        IdxStockMeta("SRAJ", "Sejahteraraya Anugrahjaya Tbk.", "Healthcare"),
        IdxStockMeta("BMHS", "Bundamedik Tbk.", "Healthcare"),
        IdxStockMeta("OMED", "Jayamas Medica Industri Tbk.", "Healthcare"),

        // === Financial Services - Syariah (IDXFINANCE) ===
        IdxStockMeta("BANK", "Bank Aladin Syariah Tbk.", "Financial Services"),
        IdxStockMeta("PNBS", "Bank Panin Dubai Syariah Tbk.", "Financial Services"),

        // === Real Estate / Properties (IDXPROPERT) ===
        IdxStockMeta("PANI", "Pantai Indah Kapuk Dua Tbk.", "Real Estate"),
        IdxStockMeta("DMAS", "Puradelta Lestari Tbk.", "Real Estate"),
        IdxStockMeta("KIJA", "Kawasan Industri Jababeka Tbk.", "Real Estate"),
        IdxStockMeta("ASRI", "Alam Sutera Realty Tbk.", "Real Estate"),
        IdxStockMeta("LPKR", "Lippo Karawaci Tbk.", "Real Estate"),
        IdxStockMeta("APLN", "Agung Podomoro Land Tbk.", "Real Estate"),
        IdxStockMeta("BEST", "Bekasi Fajar Industrial Estate Tbk.", "Real Estate"),
        IdxStockMeta("JRPT", "Jaya Real Property Tbk.", "Real Estate"),
        IdxStockMeta("MTLA", "Metropolitan Land Tbk.", "Real Estate"),
        IdxStockMeta("DILD", "Intiland Development Tbk.", "Real Estate"),
        IdxStockMeta("LPCK", "Lippo Cikarang Tbk.", "Real Estate"),
        IdxStockMeta("MKPI", "Metropolitan Kentjana Tbk.", "Real Estate"),
        IdxStockMeta("DUTI", "Duta Pertiwi Tbk.", "Real Estate"),
        IdxStockMeta("GPRA", "Perdana Gapuraprima Tbk.", "Real Estate"),

        // === Technology (IDXTECHNO) ===
        IdxStockMeta("BELI", "Global Digital Niaga Tbk.", "Technology"),
        IdxStockMeta("DCII", "DCI Indonesia Tbk.", "Technology"),
        IdxStockMeta("EDGE", "Indointernet Tbk.", "Technology"),
        IdxStockMeta("MTDL", "Metrodata Electronics Tbk.", "Technology"),
        IdxStockMeta("WIFI", "Solusi Sinergi Digital Tbk.", "Technology"),
        IdxStockMeta("MLPT", "Multipolar Technology Tbk.", "Technology"),
        IdxStockMeta("DMMX", "Digital Mediatama Maxima Tbk.", "Technology"),
        IdxStockMeta("MCAS", "M Cash Integrasi Tbk.", "Technology"),
        IdxStockMeta("NFCX", "NFC Indonesia Tbk.", "Technology"),
        IdxStockMeta("WIRG", "WIR Asia Tbk.", "Technology"),
        IdxStockMeta("CYBR", "ITSEC Asia Tbk.", "Technology"),
        IdxStockMeta("INET", "Sinergi Inti Andalan Prima Tbk.", "Technology"),
        IdxStockMeta("AXIO", "Tera Data Indonusa Tbk.", "Technology"),
        IdxStockMeta("GLVA", "Galva Technologies Tbk.", "Technology"),

        // === Utilities / Infrastructure / Communication Services (IDXINFRA) ===
        IdxStockMeta("BREN", "Barito Renewables Energy Tbk.", "Utilities"),
        IdxStockMeta("POWR", "Cikarang Listrindo Tbk.", "Utilities"),
        IdxStockMeta("KEEN", "Kencana Energi Lestari Tbk.", "Utilities"),
        IdxStockMeta("ARKO", "Arkora Hydro Tbk.", "Utilities"),
        IdxStockMeta("CMNP", "Citra Marga Nusaphala Persada Tbk.", "Infrastructure"),
        IdxStockMeta("CENT", "Centratama Telekomunikasi Indonesia Tbk.", "Communication Services"),
        IdxStockMeta("LINK", "Link Net Tbk.", "Communication Services"),
        IdxStockMeta("BALI", "Bali Towerindo Sentra Tbk.", "Communication Services"),
        IdxStockMeta("GHON", "Gihon Telekomunikasi Indonesia Tbk.", "Communication Services"),
        IdxStockMeta("MORA", "Mora Telematika Indonesia Tbk.", "Communication Services"),
        IdxStockMeta("DATA", "Remala Abadi Tbk.", "Communication Services"),
        IdxStockMeta("IPCC", "Indonesia Kendaraan Terminal Tbk.", "Infrastructure"),
        IdxStockMeta("IPCM", "Jasa Armada Indonesia Tbk.", "Infrastructure"),
        IdxStockMeta("PORT", "Nusantara Pelabuhan Handal Tbk.", "Infrastructure"),

        // === Transportation & Logistics (IDXTRANS) ===
        IdxStockMeta("BIRD", "Blue Bird Tbk.", "Transportation & Logistics"),
        IdxStockMeta("ASSA", "Adi Sarana Armada Tbk.", "Transportation & Logistics"),
        IdxStockMeta("SMDR", "Samudera Indonesia Tbk.", "Transportation & Logistics"),
        IdxStockMeta("TMAS", "Temas Tbk.", "Transportation & Logistics"),
        IdxStockMeta("NELY", "Pelayaran Nelly Dwi Putri Tbk.", "Transportation & Logistics"),
        IdxStockMeta("BULL", "Buana Lintas Lautan Tbk.", "Transportation & Logistics"),
        IdxStockMeta("SOCI", "Soechi Lines Tbk.", "Transportation & Logistics"),
        IdxStockMeta("SHIP", "Sillo Maritime Perdana Tbk.", "Transportation & Logistics"),
        IdxStockMeta("HAIS", "Hasnur Internasional Shipping Tbk.", "Transportation & Logistics"),
        IdxStockMeta("PSSI", "IMC Pelita Logistik Tbk.", "Transportation & Logistics"),
        IdxStockMeta("TPMA", "Trans Power Marine Tbk.", "Transportation & Logistics"),
        IdxStockMeta("HUMI", "Humpuss Maritim Internasional Tbk.", "Transportation & Logistics"),
        IdxStockMeta("TRJA", "Transkon Jaya Tbk.", "Transportation & Logistics"),
        IdxStockMeta("SAPX", "Satria Antaran Prima Tbk.", "Transportation & Logistics"),
        IdxStockMeta("WEHA", "WEHA Transportasi Indonesia Tbk.", "Transportation & Logistics")
    )

    val liquidNonSyariahStocks: List<IdxStockMeta> = listOf(
        // === Original 20 Core Liquid Non-Syariah Stocks (100% preserved) ===
        IdxStockMeta("BBCA", "Bank Central Asia Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("BBRI", "Bank Rakyat Indonesia (Persero) Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("BMRI", "Bank Mandiri (Persero) Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("BBNI", "Bank Negara Indonesia (Persero) Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("BBTN", "Bank Tabungan Negara (Persero) Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("BNGA", "Bank CIMB Niaga Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("NISP", "Bank OCBC NISP Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("BDMN", "Bank Danamon Indonesia Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("PNBN", "Bank Pan Indonesia Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("MEGA", "Bank Mega Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("ARTO", "Bank Jago Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("BBYB", "Bank Neo Commerce Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("BFIN", "BFI Finance Indonesia Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("ADMF", "Adira Dinamika Multi Finance Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("BTPN", "Bank SMBC Indonesia Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("AGRO", "Bank Raya Indonesia Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("GGRM", "Gudang Garam Tbk.", "Consumer Defensive", isSyariah = false),
        IdxStockMeta("HMSP", "H.M. Sampoerna Tbk.", "Consumer Defensive", isSyariah = false),
        IdxStockMeta("MLBI", "Multi Bintang Indonesia Tbk.", "Consumer Defensive", isSyariah = false),
        IdxStockMeta("SRTG", "Saratoga Investama Sedaya Tbk.", "Financial Services", isSyariah = false),

        // === Additional Liquid Conventional Banks & Financials ===
        IdxStockMeta("BJBR", "Bank Pembangunan Daerah Jawa Barat dan Banten Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("BJTM", "Bank Pembangunan Daerah Jawa Timur Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("BNII", "Bank Maybank Indonesia Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("BNLI", "Bank Permata Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("BBHI", "Allo Bank Indonesia Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("BINA", "Bank Ina Perdana Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("BSIM", "Bank Sinarmas Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("NOBU", "Bank Nationalnobu Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("AMAR", "Bank Amar Indonesia Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("BGTG", "Bank Ganesha Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("SDRA", "Bank Woori Saudara Indonesia 1906 Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("CFIN", "Clipan Finance Indonesia Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("WOMF", "Wahana Ottomitra Multiartha Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("BBLD", "Buana Finance Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("TUGU", "Asuransi Tugu Pratama Indonesia Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("PNLF", "Panin Financial Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("PNIN", "Paninvest Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("SMMA", "Sinarmas Multiartha Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("TRIM", "Trimegah Sekuritas Indonesia Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("PANS", "Panin Sekuritas Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("BCAP", "MNC Kapital Indonesia Tbk.", "Financial Services", isSyariah = false),
        IdxStockMeta("BHIT", "MNC Asia Holding Tbk.", "Financial Services", isSyariah = false),

        // === Additional Non-Syariah Tobacco, Beverages & Non-DES Major Tickers ===
        IdxStockMeta("WIIM", "Wismilak Inti Makmur Tbk.", "Consumer Defensive", isSyariah = false),
        IdxStockMeta("ITIC", "Indonesian Tobacco Tbk.", "Consumer Defensive", isSyariah = false),
        IdxStockMeta("DLTA", "Delta Djakarta Tbk.", "Consumer Defensive", isSyariah = false),
        IdxStockMeta("TBIG", "Tower Bersama Infrastructure Tbk.", "Communication Services", isSyariah = false),
        IdxStockMeta("WSKT", "Waskita Karya (Persero) Tbk.", "Industrials", isSyariah = false),
        IdxStockMeta("GIAA", "Garuda Indonesia (Persero) Tbk.", "Transportation & Logistics", isSyariah = false)
    )

    private val metaByTicker: Map<String, IdxStockMeta> =
        (liquidNonSyariahStocks + liquidSyariahStocks).associateBy { it.ticker.uppercase() }

    private val dynamicStocks = java.util.concurrent.ConcurrentHashMap<String, IdxStockMeta>()

    private val runtimeOverridesRef = java.util.concurrent.atomic.AtomicReference<Map<String, Boolean>>(emptyMap())

    /**
     * Registers a manually searched or externally discovered IDX stock at runtime so it becomes
     * part of [findMeta], [effectiveFullIdxUniverse], and (if Syariah) [effectiveSyariahUniverse].
     */
    fun registerDynamicStock(meta: IdxStockMeta) {
        val clean = meta.ticker.uppercase().trim().removeSuffix(".JK")
        if (clean.length !in 2..10) return
        if (metaByTicker.containsKey(clean)) return
        val normalized = meta.copy(
            ticker = clean,
            name = meta.name.trim().ifBlank { clean },
            sector = meta.sector.trim().ifBlank { "IDX" },
            board = meta.board.trim().ifBlank { "Utama" }
        )
        dynamicStocks[clean] = normalized
    }

    fun applyOverrides(overrides: Map<String, Boolean>) {
        val next = LinkedHashMap<String, Boolean>(overrides.size)
        overrides.forEach { (ticker, syariah) ->
            val clean = ticker.uppercase().trim().removeSuffix(".JK")
            if (clean.length in 2..10) {
                next[clean] = syariah
            }
        }
        runtimeOverridesRef.set(next.toMap())
    }

    fun getOverridesSnapshot(): Map<String, Boolean> = runtimeOverridesRef.get()

    fun findMeta(rawTicker: String): IdxStockMeta? {
        val clean = rawTicker.uppercase().trim().removeSuffix(".JK")
        val base = metaByTicker[clean] ?: dynamicStocks[clean]
        val override = runtimeOverridesRef.get()[clean]
        return when {
            base != null && override != null -> base.copy(isSyariah = override)
            base != null -> base
            override != null -> IdxStockMeta(
                ticker = clean,
                name = clean,
                sector = "IDX",
                isSyariah = override
            )
            else -> null
        }
    }

    fun isKnownSyariah(rawTicker: String): Boolean {
        val clean = rawTicker.uppercase().trim().removeSuffix(".JK")
        runtimeOverridesRef.get()[clean]?.let { return it }
        return (metaByTicker[clean] ?: dynamicStocks[clean])?.isSyariah == true
    }

    fun effectiveSyariahUniverse(): List<IdxStockMeta> {
        val overrides = runtimeOverridesRef.get()
        val merged = linkedMapOf<String, IdxStockMeta>()
        liquidSyariahStocks.forEach { stock ->
            val key = stock.ticker.uppercase()
            val override = overrides[key]
            if (override != false) {
                merged[key] = stock.copy(ticker = key, isSyariah = true)
            }
        }
        dynamicStocks.values.forEach { stock ->
            val key = stock.ticker.uppercase()
            val effectiveFlag = overrides[key] ?: stock.isSyariah
            if (effectiveFlag && !merged.containsKey(key)) {
                merged[key] = stock.copy(ticker = key, isSyariah = true)
            }
        }
        overrides.forEach { (ticker, isSyariah) ->
            val key = ticker.uppercase()
            if (isSyariah && !merged.containsKey(key)) {
                val base = metaByTicker[key] ?: dynamicStocks[key]
                merged[key] = base?.copy(ticker = key, isSyariah = true)
                    ?: IdxStockMeta(ticker = key, name = key, sector = "IDX", isSyariah = true)
            }
        }
        return merged.values.toList()
    }

    /**
     * Full liquid IDX standalone universe combining major Non-Syariah blue chips (Big 4 banks,
     * multi-finance, consumer) and liquid Syariah (DES OJK / ISSI / JII) stocks, plus any
     * dynamically registered tickers, respecting user-defined Syariah overrides.
     */
    fun effectiveFullIdxUniverse(): List<IdxStockMeta> {
        val overrides = runtimeOverridesRef.get()
        val merged = linkedMapOf<String, IdxStockMeta>()
        // Interleave top liquid Non-Syariah and Syariah blue chips so progressive scans show both immediately
        val nonSyariah = liquidNonSyariahStocks
        val syariah = liquidSyariahStocks
        val maxLen = maxOf(nonSyariah.size, syariah.size)
        for (i in 0 until maxLen) {
            if (i < nonSyariah.size) {
                val s = nonSyariah[i]
                val key = s.ticker.uppercase()
                val effectiveFlag = overrides[key] ?: s.isSyariah
                merged[key] = s.copy(ticker = key, isSyariah = effectiveFlag)
            }
            if (i < syariah.size) {
                val s = syariah[i]
                val key = s.ticker.uppercase()
                val effectiveFlag = overrides[key] ?: s.isSyariah
                merged[key] = s.copy(ticker = key, isSyariah = effectiveFlag)
            }
        }
        dynamicStocks.values.forEach { s ->
            val key = s.ticker.uppercase()
            if (!merged.containsKey(key)) {
                val effectiveFlag = overrides[key] ?: s.isSyariah
                merged[key] = s.copy(ticker = key, isSyariah = effectiveFlag)
            }
        }
        overrides.forEach { (ticker, isSyariah) ->
            val key = ticker.uppercase()
            if (!merged.containsKey(key)) {
                val base = metaByTicker[key] ?: dynamicStocks[key]
                merged[key] = base?.copy(ticker = key, isSyariah = isSyariah)
                    ?: IdxStockMeta(ticker = key, name = key, sector = "IDX", isSyariah = isSyariah)
            }
        }
        return merged.values.toList()
    }
}
