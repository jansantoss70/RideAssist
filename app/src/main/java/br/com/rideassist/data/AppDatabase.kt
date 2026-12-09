package br.com.rideassist.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import br.com.rideassist.model.VehicleSettings
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "ride_history")
data class RideHistoryEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val offerValue: Double?,
    val totalKm: Double?,
    val fuelCost: Double?,
    val balanceAfterFuel: Double?,
    val recommendation: String,
    val confidence: String,
    val latencyMs: Long,
)

@Dao
interface SettingsDao {
    @Query("SELECT * FROM settings WHERE id = 1")
    fun observe(): Flow<VehicleSettings?>

    @Query("SELECT * FROM settings WHERE id = 1")
    suspend fun get(): VehicleSettings?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(s: VehicleSettings)
}

@Dao
interface HistoryDao {
    @Insert
    suspend fun insert(e: RideHistoryEntry)

    @Query("SELECT * FROM ride_history ORDER BY timestamp DESC LIMIT :n")
    fun recent(n: Int): Flow<List<RideHistoryEntry>>

    @Query("DELETE FROM ride_history")
    suspend fun clear()
}

@Database(entities = [VehicleSettings::class, RideHistoryEntry::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun settingsDao(): SettingsDao
    abstract fun historyDao(): HistoryDao

    companion object {
        @Volatile private var instance: AppDatabase? = null
        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "rideassist.db")
                .build().also { instance = it }
        }
    }
}
