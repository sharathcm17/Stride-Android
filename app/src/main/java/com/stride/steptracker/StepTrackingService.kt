package com.stride.steptracker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.room.withTransaction
import com.stride.steptracker.data.DailyStepsEntity
import com.stride.steptracker.data.HourlyStepsEntity
import com.stride.steptracker.data.StrideDatabase
import com.stride.steptracker.data.TrackerStateEntity
import com.stride.steptracker.data.importLegacyPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

class StepTrackingService : Service(), SensorEventListener {
    private lateinit var sensorManager: SensorManager
    private lateinit var database: StrideDatabase
    private val prefs by lazy { getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sensorMutex = Mutex()

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        database = StrideDatabase.get(this)
        serviceScope.launch {
            database.importLegacyPreferences(this@StepTrackingService)
            sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)?.let {
                sensorManager.registerListener(this@StepTrackingService, it, SensorManager.SENSOR_DELAY_NORMAL)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onSensorChanged(event: SensorEvent?) {
        val sensorEvent = event ?: return
        val cumulative = sensorEvent.values.firstOrNull()?.toLong() ?: return
        val nowElapsedNanos = SystemClock.elapsedRealtimeNanos()
        val nowWall = System.currentTimeMillis() - ((nowElapsedNanos - sensorEvent.timestamp).coerceAtLeast(0L) / 1_000_000L)
        serviceScope.launch {
            sensorMutex.withLock {
                val dao = database.dao()
                val previous = dao.trackerState()
                if (previous == null || cumulative < previous.lastSensorTotal) {
                    // First sample or device reboot: reset the cumulative-sensor baseline, never add a negative delta.
                    dao.saveTrackerState(TrackerStateEntity(lastSensorTotal = cumulative, lastSensorWallTime = nowWall))
                    prefs.edit().putLong(KEY_LAST_SENSOR, cumulative).putLong(KEY_LAST_SENSOR_WALL_TIME, nowWall).apply()
                    return@withLock
                }

                val delta = cumulative - previous.lastSensorTotal
                if (delta > 0L) {
                    val allocations = splitAcrossLocalHours(delta, previous.lastSensorWallTime, nowWall)
                    database.withTransaction {
                        allocations.forEach { allocation ->
                            val dailyBefore = dao.dailySteps(allocation.dateKey) ?: 0L
                            val hourlyBefore = dao.hourlySteps(allocation.dateKey, allocation.hour) ?: 0L
                            dao.saveDaily(DailyStepsEntity(allocation.dateKey, dailyBefore + allocation.steps))
                            dao.saveHourly(HourlyStepsEntity(allocation.dateKey, allocation.hour, hourlyBefore + allocation.steps))
                        }
                        dao.saveTrackerState(TrackerStateEntity(lastSensorTotal = cumulative, lastSensorWallTime = nowWall))
                    }

                    // Compatibility mirror for the existing dashboard; Room is the durable source of truth.
                    val editor = prefs.edit().putLong(KEY_LAST_SENSOR, cumulative).putLong(KEY_LAST_SENSOR_WALL_TIME, nowWall)
                    allocations.forEach { allocation ->
                        val dailyKey = "steps_${allocation.dateKey}"
                        val hourlyKey = "hourly_${allocation.dateKey}_${allocation.hour.toString().padStart(2, '0')}"
                        editor.putLong(dailyKey, prefs.getLong(dailyKey, 0L) + allocation.steps)
                        editor.putLong(hourlyKey, prefs.getLong(hourlyKey, 0L) + allocation.steps)
                    }
                    editor.apply()

                    val milestoneEnabled = (dao.setting(KEY_MILESTONES_ENABLED) ?: if (prefs.getBoolean(KEY_MILESTONES_ENABLED, true)) 1L else 0L) == 1L
                    val interval = (dao.setting(KEY_MILESTONE_INTERVAL)?.toInt() ?: prefs.getInt(KEY_MILESTONE_INTERVAL, 5000)).coerceAtLeast(1000)
                    val milestoneTotal = allocations.groupBy { it.dateKey }.mapNotNull { (date, dayAllocations) ->
                        val addedThatDay = dayAllocations.sumOf { it.steps }
                        val after = dao.dailySteps(date) ?: 0L
                        if (after / interval > (after - addedThatDay) / interval) after else null
                    }.maxOrNull()
                    if (milestoneEnabled && milestoneTotal != null) {
                        getSystemService(NotificationManager::class.java).notify(
                            MILESTONE_NOTIFICATION_ID,
                            milestoneNotification(milestoneTotal, interval)
                        )
                    }
                } else {
                    dao.saveTrackerState(TrackerStateEntity(lastSensorTotal = cumulative, lastSensorWallTime = nowWall))
                    prefs.edit().putLong(KEY_LAST_SENSOR, cumulative).putLong(KEY_LAST_SENSOR_WALL_TIME, nowWall).apply()
                }
            }
        }
    }

    /**
     * TYPE_STEP_COUNTER gives a cumulative value at callback time, not a timestamp per step.
     * For a callback interval spanning midnight/hour boundaries, distribute the delta by elapsed
     * time in each local-hour bucket. This is a best-effort estimate, but avoids dumping every step
     * into the date/hour of the final callback. The sum of allocations always equals delta.
     */
    private fun splitAcrossLocalHours(delta: Long, fromMillis: Long, toMillis: Long): List<StepAllocation> {
        if (delta <= 0L) return emptyList()
        if (fromMillis <= 0L || toMillis <= fromMillis) {
            val instant = Instant.ofEpochMilli(toMillis.coerceAtLeast(System.currentTimeMillis()))
            val zdt = instant.atZone(ZoneId.systemDefault())
            return listOf(StepAllocation(zdt.toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE), zdt.hour, delta))
        }
        val totalDuration = toMillis - fromMillis
        var cursor = Instant.ofEpochMilli(fromMillis).atZone(ZoneId.systemDefault())
        val end = Instant.ofEpochMilli(toMillis).atZone(ZoneId.systemDefault())
        var elapsed = 0L
        var allocatedSoFar = 0L
        val result = mutableListOf<StepAllocation>()
        while (cursor.toInstant().isBefore(end.toInstant())) {
            val nextBoundary = cursor.truncatedTo(ChronoUnit.HOURS).plusHours(1)
            val segmentEnd = if (nextBoundary.toInstant().isBefore(end.toInstant())) nextBoundary else end
            val segmentMillis = ChronoUnit.MILLIS.between(cursor.toInstant(), segmentEnd.toInstant()).coerceAtLeast(0L)
            elapsed += segmentMillis
            val targetCumulative = if (elapsed >= totalDuration) delta else (delta.toDouble() * elapsed.toDouble() / totalDuration.toDouble()).toLong()
            val segmentSteps = targetCumulative - allocatedSoFar
            if (segmentSteps > 0L) {
                result += StepAllocation(
                    cursor.toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE),
                    cursor.hour,
                    segmentSteps
                )
            }
            allocatedSoFar = targetCumulative
            cursor = segmentEnd
        }
        if (allocatedSoFar < delta) {
            val last = end.minusNanos(1).let { StepAllocation(it.toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE), it.hour, delta - allocatedSoFar) }
            val index = result.indexOfLast { it.dateKey == last.dateKey && it.hour == last.hour }
            if (index >= 0) result[index] = result[index].copy(steps = result[index].steps + last.steps) else result += last
        }
        return result
    }

    private data class StepAllocation(val dateKey: String, val hour: Int, val steps: Long)

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        sensorManager.unregisterListener(this)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Step tracking", NotificationManager.IMPORTANCE_LOW))
            manager.createNotificationChannel(NotificationChannel(MILESTONE_CHANNEL, "Step milestones", NotificationManager.IMPORTANCE_DEFAULT))
        }
    }

    private fun buildNotification(): Notification = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_menu_compass)
        .setContentTitle("Stride is tracking your steps")
        .setContentText("Your activity is saved privately on this phone")
        .setOngoing(true)
        .setSilent(true)
        .build()

    private fun milestoneNotification(total: Long, interval: Int): Notification = NotificationCompat.Builder(this, MILESTONE_CHANNEL)
        .setSmallIcon(android.R.drawable.ic_menu_mylocation)
        .setContentTitle("Milestone reached!")
        .setContentText("${(total / interval) * interval} steps completed. Keep moving!")
        .setAutoCancel(true)
        .build()

    private fun dateKey(time: Long): String = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE)

    companion object {
        const val PREFS = "stride_data"
        const val KEY_LAST_SENSOR = "last_sensor_total"
        const val KEY_LAST_SENSOR_WALL_TIME = "last_sensor_wall_time"
        const val KEY_MILESTONES_ENABLED = "milestones_enabled"
        const val KEY_MILESTONE_INTERVAL = "milestone_interval"
        const val KEY_GOAL = "daily_goal"
        const val DEFAULT_GOAL = 10000
        const val CHANNEL_ID = "stride_tracking"
        const val MILESTONE_CHANNEL = "stride_milestones"
        const val NOTIFICATION_ID = 4101
        const val MILESTONE_NOTIFICATION_ID = 4102
    }
}
