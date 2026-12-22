package com.example.data.repository

import com.example.data.local.DataSourceMode
import com.example.data.remote.DynamicServerClient
import com.example.data.remote.ScreenerResponse
import com.example.data.remote.StockDetailResponse
import com.example.data.remote.TrackerActionResponse
import com.example.data.remote.TrackerRecordRequest
import com.example.data.remote.TrackerReportResponse
import com.example.domain.MuseSignalDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Tracker report/evaluation and Muse deduplicated signal dispatch helpers
 * extracted from [StockRepository].
 */
internal suspend fun StockRepository.fetchTrackerReportImpl(): RepoResult<TrackerReportResponse> {
    val settings = settingsDataStore.settingsFlow.first()
    if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO) {
        return RepoResult.StandaloneModeNotice(
            "Mode Standalone aktif. Pelacak Akurasi H+5/H+20 berjalan di server REST API saham-bot (opsional di tab Pengaturan)."
        )
    }
    if (settings.baseUrl.isBlank()) {
        return RepoResult.NeedsConfiguration("Hubungkan Base URL server saham-bot di Pengaturan untuk melihat Rapor Akurasi.")
    }
    if (!isNetworkAvailable()) {
        return RepoResult.Error("Perangkat sedang offline.")
    }
    return try {
        val api = DynamicServerClient.getApi(settings.baseUrl, settings.apiKey)
        RepoResult.Success(api.getTrackerReport())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        RepoResult.Error(DynamicServerClient.toDiagnosticMessage(e).message ?: "Gagal memuat rapor akurasi")
    }
}

internal suspend fun StockRepository.recordToTrackerImpl(
    detail: StockDetailResponse,
    regime: String?,
    overlaySnapshot: String?
): Result<TrackerActionResponse> {
    val settings = settingsDataStore.settingsFlow.first()
    if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO) {
        return Result.failure(
            IllegalStateException("Mode Standalone aktif. Pencatatan Pelacak Akurasi membutuhkan Server saham-bot di Pengaturan.")
        )
    }
    if (settings.baseUrl.isBlank()) {
        return Result.failure(IllegalStateException("Base URL belum diatur di Pengaturan."))
    }
    if (!isNetworkAvailable()) {
        return Result.failure(IllegalStateException("Perangkat sedang offline."))
    }
    return try {
        val api = DynamicServerClient.getApi(settings.baseUrl, settings.apiKey)
        val nowMillis = System.currentTimeMillis()
        val req = MuseSignalDispatcher.buildRecordRequest(
            detail = detail,
            regime = regime,
            nowMillis = nowMillis
        ).copy(overlaySnapshot = overlaySnapshot?.takeIf { it.isNotBlank() }?.take(2048))
        val response = api.recordToTracker(req)
        val serverScope = StockRepository.museServerScope(settings.baseUrl)
        museDispatchMutex.withLock {
            val prev = MuseSignalDispatcher.parseLedgerJson(settingsDataStore.getMuseSentLedgerJson())
            val updated = MuseSignalDispatcher.updateLedger(
                previous = prev,
                sentItems = listOf(req),
                nowMillis = nowMillis,
                serverScope = serverScope
            )
            settingsDataStore.saveMuseSentLedgerJson(MuseSignalDispatcher.serializeLedgerJson(updated))
        }
        Result.success(response)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(DynamicServerClient.toDiagnosticMessage(e))
    }
}

internal suspend fun StockRepository.dispatchDetailSignalToMuseImpl(
    detail: StockDetailResponse,
    regime: String?,
    overlaySnapshot: String?
): MuseDispatchResult = withContext(Dispatchers.IO) {
    val cleanTicker = MuseSignalDispatcher.normalizeTicker(detail.ticker)
    if (cleanTicker.isEmpty()) {
        return@withContext MuseDispatchResult.Error("Kode ticker tidak valid.")
    }
    val settings = settingsDataStore.settingsFlow.first()
    if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO) {
        return@withContext MuseDispatchResult.StandaloneMode(
            "Mode Standalone aktif. Kirim ke Muse membutuhkan Server saham-bot di Pengaturan."
        )
    }
    if (settings.baseUrl.isBlank()) {
        return@withContext MuseDispatchResult.NeedsConfiguration(
            "Base URL server belum diatur di Pengaturan."
        )
    }

    val serverScope = StockRepository.museServerScope(settings.baseUrl)
    museDispatchMutex.withLock {
        val prevLedger = MuseSignalDispatcher.parseLedgerJson(settingsDataStore.getMuseSentLedgerJson())
        when (val decision = MuseSignalDispatcher.evaluateDetailDispatch(detail, prevLedger, serverScope = serverScope)) {
            is MuseSignalDispatcher.DetailDedupDecision.AlreadySent -> {
                val sentLabel = MuseSignalDispatcher.formatWibDisplay(decision.entry.sentAtMillis)
                return@withLock MuseDispatchResult.AlreadySent(
                    entry = decision.entry,
                    message = "$cleanTicker sudah dikirim ke Muse ($sentLabel)."
                )
            }
            is MuseSignalDispatcher.DetailDedupDecision.Dispatch -> Unit
        }

        if (!isNetworkAvailable()) {
            return@withLock MuseDispatchResult.Offline(
                "Perangkat sedang offline. Periksa koneksi internet Anda lalu coba lagi."
            )
        }

        try {
            val nowMillis = System.currentTimeMillis()
            val req = MuseSignalDispatcher.buildRecordRequest(
                detail = detail,
                regime = regime,
                nowMillis = nowMillis
            ).copy(overlaySnapshot = overlaySnapshot?.takeIf { it.isNotBlank() }?.take(2048))
            val api = DynamicServerClient.getApi(settings.baseUrl, settings.apiKey)
            val response = api.recordToTracker(req)
            val nextLedger = MuseSignalDispatcher.updateLedger(
                previous = prevLedger,
                sentItems = listOf(req),
                nowMillis = nowMillis,
                serverScope = serverScope
            )
            settingsDataStore.saveMuseSentLedgerJson(MuseSignalDispatcher.serializeLedgerJson(nextLedger))
            val savedKey = MuseSignalDispatcher.ledgerKey(cleanTicker, serverScope)
            val savedEntry = nextLedger[savedKey] ?: MuseSignalDispatcher.SentEntry(
                verdict = MuseSignalDispatcher.normalizeVerdict(req.verdict),
                priceDate = MuseSignalDispatcher.normalizePriceDate(req.priceTime),
                sentAtMillis = nowMillis
            )
            val msg = response.message?.takeIf { it.isNotBlank() }
                ?: "$cleanTicker berhasil dikirim ke Muse."
            MuseDispatchResult.Sent(entry = savedEntry, message = msg)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            MuseDispatchResult.Error(
                DynamicServerClient.toDiagnosticMessage(e).message
                    ?: "Gagal mengirim sinyal $cleanTicker ke Muse."
            )
        }
    }
}

internal suspend fun StockRepository.syncScreenerSignalsToMuseImpl(
    response: ScreenerResponse,
    fallbackRegime: String?
): Int = withContext(Dispatchers.IO) {
    if (response.items.isEmpty()) return@withContext 0
    val settings = settingsDataStore.settingsFlow.first()
    if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO || settings.baseUrl.isBlank()) {
        return@withContext 0
    }
    if (!isNetworkAvailable()) return@withContext 0

    val serverScope = StockRepository.museServerScope(settings.baseUrl)
    museDispatchMutex.withLock {
        val candidates = MuseSignalDispatcher.selectCandidates(
            items = response.items,
            topN = MuseSignalDispatcher.DEFAULT_TOP_N
        )
        if (candidates.isEmpty()) return@withLock 0

        val prevLedger = MuseSignalDispatcher.parseLedgerJson(settingsDataStore.getMuseSentLedgerJson())
        val fallbackPriceTime = response.updatedAt?.trim()?.takeIf { it.isNotEmpty() }
        val toSend = MuseSignalDispatcher.filterNewOrChanged(
            candidates = candidates,
            ledger = prevLedger,
            fallbackPriceTime = fallbackPriceTime,
            serverScope = serverScope
        )
        if (toSend.isEmpty()) return@withLock 0

        val api = DynamicServerClient.getApi(settings.baseUrl, settings.apiKey)
        val effectiveRegime = response.regime?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackRegime
        val nowMillis = System.currentTimeMillis()
        val succeeded = mutableListOf<TrackerRecordRequest>()

        for (item in toSend) {
            val req = MuseSignalDispatcher.buildRecordRequest(
                item = item,
                regime = effectiveRegime,
                fallbackPriceTime = fallbackPriceTime,
                nowMillis = nowMillis
            )
            try {
                api.recordToTracker(req)
                succeeded.add(req)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort per item: leave unsent items out of ledger so next scan retries cleanly
            }
        }

        if (succeeded.isNotEmpty()) {
            val nextLedger = MuseSignalDispatcher.updateLedger(
                previous = prevLedger,
                sentItems = succeeded,
                nowMillis = nowMillis,
                serverScope = serverScope
            )
            settingsDataStore.saveMuseSentLedgerJson(MuseSignalDispatcher.serializeLedgerJson(nextLedger))
        }
        succeeded.size
    }
}

internal suspend fun StockRepository.evaluateTrackerImpl(): Result<TrackerActionResponse> {
    val settings = settingsDataStore.settingsFlow.first()
    if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO) {
        return Result.failure(
            IllegalStateException("Mode Standalone aktif. Evaluasi Pelacak Akurasi membutuhkan Server saham-bot di Pengaturan.")
        )
    }
    if (settings.baseUrl.isBlank()) {
        return Result.failure(IllegalStateException("Base URL belum diatur di Pengaturan."))
    }
    if (!isNetworkAvailable()) {
        return Result.failure(IllegalStateException("Perangkat sedang offline."))
    }
    return try {
        val api = DynamicServerClient.getApi(settings.baseUrl, settings.apiKey)
        Result.success(api.evaluateTracker())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(DynamicServerClient.toDiagnosticMessage(e))
    }
}
