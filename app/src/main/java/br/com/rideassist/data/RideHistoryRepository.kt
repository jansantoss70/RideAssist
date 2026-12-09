package br.com.rideassist.data

import br.com.rideassist.engine.RideAnalysis
import br.com.rideassist.model.VehicleSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RideHistoryRepository(private val db: AppDatabase) {
    val settings: Flow<VehicleSettings> = db.settingsDao().observe().map { it ?: VehicleSettings() }
    suspend fun getSettings(): VehicleSettings = db.settingsDao().get() ?: VehicleSettings()
    suspend fun saveSettings(s: VehicleSettings) = db.settingsDao().upsert(s)

    fun recentHistory(n: Int = 20): Flow<List<RideHistoryEntry>> = db.historyDao().recent(n)
    suspend fun clearHistory() = db.historyDao().clear()

    suspend fun addHistory(a: RideAnalysis, latencyMs: Long) = db.historyDao().insert(
        RideHistoryEntry(
            timestamp = System.currentTimeMillis(),
            offerValue = a.offerValue, totalKm = a.totalKm, fuelCost = a.fuelCost,
            balanceAfterFuel = a.balanceAfterFuel,
            recommendation = a.recommendation.name, confidence = a.confidence.name,
            latencyMs = latencyMs,
        )
    )
}
