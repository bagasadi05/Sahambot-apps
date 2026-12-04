package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.ai.GeminiStockAnalyzer
import com.example.data.local.SettingsDataStore
import com.example.data.repository.SevenLayerCoordinator
import com.example.data.repository.StockRepository

class SahamBotViewModelFactory(
    private val repository: StockRepository,
    private val geminiAnalyzer: GeminiStockAnalyzer,
    private val sevenLayerCoordinator: SevenLayerCoordinator? = null,
    private val settingsDataStore: SettingsDataStore? = null,
    private val appContext: Context? = null
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return when {
            modelClass.isAssignableFrom(ScreenerDetailViewModel::class.java) -> {
                ScreenerDetailViewModel(repository, geminiAnalyzer) as T
            }
            modelClass.isAssignableFrom(PortfolioSettingsViewModel::class.java) -> {
                PortfolioSettingsViewModel(
                    repository = repository,
                    geminiAnalyzer = geminiAnalyzer,
                    settingsDataStore = settingsDataStore,
                    appContext = appContext
                ) as T
            }
            modelClass.isAssignableFrom(BacktestViewModel::class.java) -> {
                BacktestViewModel(repository) as T
            }
            modelClass.isAssignableFrom(SevenLayerViewModel::class.java) -> {
                val coord = requireNotNull(sevenLayerCoordinator) { "SevenLayerCoordinator required" }
                val prefs = requireNotNull(settingsDataStore) { "SettingsDataStore required" }
                SevenLayerViewModel(coord, prefs) as T
            }
            else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
