package br.com.rideassist.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Configurações únicas (id = 1). Todos os valores são PONTOS DE PARTIDA editáveis,
 * não consumo real garantido nem limites recomendados.
 */
@Entity(tableName = "settings")
data class VehicleSettings(
    @PrimaryKey val id: Int = 1,
    val vehicleName: String = "Chevrolet Agile LTZ 1.4 2011 (gasolina)",
    val fuelPricePerLiter: Double = 6.40,
    val consumptionKmPerLiter: Double = 8.0,
    // Critérios (0 = critério desligado)
    val minBalanceAfterFuel: Double = 8.0,
    val minValuePerKm: Double = 1.50,
    val minBalancePerHour: Double = 25.0,
    val maxPickupKm: Double = 3.0,
    // Desempenho
    val captureIntervalMs: Long = 400,
    val captureScalePercent: Int = 60,
    val changeThresholdPercent: Double = 2.0,
    // Privacidade / diagnóstico
    val diagnosticsEnabled: Boolean = false,
    val saveHistory: Boolean = true,
)
