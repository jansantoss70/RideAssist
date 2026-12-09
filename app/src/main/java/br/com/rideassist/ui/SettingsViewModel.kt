package br.com.rideassist.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import br.com.rideassist.data.AppDatabase
import br.com.rideassist.data.RideHistoryRepository
import br.com.rideassist.model.VehicleSettings
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = RideHistoryRepository(AppDatabase.get(app))
    val settings: StateFlow<VehicleSettings?> =
        repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun save(s: VehicleSettings) {
        viewModelScope.launch { repo.saveSettings(s) }
    }
}
