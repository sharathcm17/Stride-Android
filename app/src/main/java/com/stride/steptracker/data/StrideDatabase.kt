package com.stride.steptracker.data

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
import androidx.room.withTransaction

@Entity(tableName = "daily_steps")
data class DailyStepsEntity(@PrimaryKey val dateKey: String, val steps: Long)

@Entity(tableName = "hourly_steps", primaryKeys = ["dateKey", "hour"])
data class HourlyStepsEntity(val dateKey: String, val hour: Int, val steps: Long)

@Entity(tableName = "tracker_state")
data class TrackerStateEntity(
    @PrimaryKey val id: Int = 1,
    val lastSensorTotal: Long,
    val lastSensorWallTime: Long
)

@Entity(tableName = "app_settings")
data class AppSettingEntity(@PrimaryKey val key: String, val value: Long)

@Dao
interface StrideDao {
    @Query("SELECT * FROM tracker_state WHERE id = 1") suspend fun trackerState(): TrackerStateEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveTrackerState(state: TrackerStateEntity)

    @Query("SELECT steps FROM daily_steps WHERE dateKey = :dateKey") suspend fun dailySteps(dateKey: String): Long?
    @Query("SELECT steps FROM hourly_steps WHERE dateKey = :dateKey AND hour = :hour") suspend fun hourlySteps(dateKey: String, hour: Int): Long?
    @Query("SELECT * FROM daily_steps WHERE dateKey = :dateKey") suspend fun dailyRow(dateKey: String): DailyStepsEntity?
    @Query("SELECT * FROM hourly_steps WHERE dateKey = :dateKey AND hour = :hour") suspend fun hourlyRow(dateKey: String, hour: Int): HourlyStepsEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveDaily(row: DailyStepsEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveHourly(row: HourlyStepsEntity)

    @Query("SELECT value FROM app_settings WHERE `key` = :key") suspend fun setting(key: String): Long?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveSetting(setting: AppSettingEntity)
}

@Database(
    entities = [DailyStepsEntity::class, HourlyStepsEntity::class, TrackerStateEntity::class, AppSettingEntity::class],
    version = 1,
    exportSchema = false
)
abstract class StrideDatabase : RoomDatabase() {
    abstract fun dao(): StrideDao

    companion object {
        @Volatile private var INSTANCE: StrideDatabase? = null
        fun get(context: Context): StrideDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(context.applicationContext, StrideDatabase::class.java, "stride.db")
                .build().also { INSTANCE = it }
        }
    }
}

/** One-time import of the previous SharedPreferences format. The Room tables become the source of truth. */
suspend fun StrideDatabase.importLegacyPreferences(context: Context) {
    val dao = dao()
    if (dao.setting("legacy_import_complete") == 1L) return
    val prefs = context.getSharedPreferences("stride_data", Context.MODE_PRIVATE)
    withTransaction {
        prefs.all.forEach { (key, raw) ->
            when {
                key.startsWith("steps_") && raw is Long -> dao.saveDaily(DailyStepsEntity(key.removePrefix("steps_"), raw))
                key.startsWith("hourly_") && raw is Long -> {
                    val parts = key.removePrefix("hourly_").split("_")
                    if (parts.size == 2) parts[1].toIntOrNull()?.let { hour -> dao.saveHourly(HourlyStepsEntity(parts[0], hour, raw)) }
                }
                raw is Boolean -> dao.saveSetting(AppSettingEntity(key, if (raw) 1L else 0L))
                raw is Int -> dao.saveSetting(AppSettingEntity(key, raw.toLong()))
                raw is Long -> dao.saveSetting(AppSettingEntity(key, raw))
            }
        }
        val last = prefs.getLong("last_sensor_total", -1L)
        val wall = prefs.getLong("last_sensor_wall_time", 0L)
        if (last >= 0L) dao.saveTrackerState(TrackerStateEntity(lastSensorTotal = last, lastSensorWallTime = wall))
        dao.saveSetting(AppSettingEntity("legacy_import_complete", 1L))
    }
}
