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
import androidx.core.app.NotificationCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class StepTrackingService : Service(), SensorEventListener {
    private lateinit var sensorManager: SensorManager
    private val prefs by lazy { getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onSensorChanged(event: SensorEvent?) {
        val cumulative = event?.values?.firstOrNull()?.toLong() ?: return
        val previous = prefs.getLong(KEY_LAST_SENSOR, -1L)
        if (previous < 0L || cumulative < previous) {
            prefs.edit().putLong(KEY_LAST_SENSOR, cumulative).apply()
            return
        }
        val delta = cumulative - previous
        if (delta > 0L) {
            val todayKey = dayKey()
            val dailyKey = "steps_$todayKey"
            val total = prefs.getLong(dailyKey, 0L) + delta
            prefs.edit().putLong(KEY_LAST_SENSOR, cumulative).putLong(dailyKey, total).apply()
            val goal = prefs.getInt(KEY_GOAL, DEFAULT_GOAL)
            if (total / 5000L > (total - delta) / 5000L) {
                val manager = getSystemService(NotificationManager::class.java)
                manager.notify(MILESTONE_NOTIFICATION_ID, milestoneNotification(total, goal))
            }
        } else {
            prefs.edit().putLong(KEY_LAST_SENSOR, cumulative).apply()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        sensorManager.unregisterListener(this)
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

    private fun milestoneNotification(total: Long, goal: Int): Notification = NotificationCompat.Builder(this, MILESTONE_CHANNEL)
        .setSmallIcon(android.R.drawable.ic_menu_mylocation)
        .setContentTitle("Milestone reached!")
        .setContentText("${(total / 5000L) * 5000L} steps completed. Keep moving!")
        .setAutoCancel(true)
        .build()

    private fun dayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    companion object {
        const val PREFS = "stride_data"
        const val KEY_LAST_SENSOR = "last_sensor_total"
        const val KEY_GOAL = "daily_goal"
        const val DEFAULT_GOAL = 10000
        const val CHANNEL_ID = "stride_tracking"
        const val MILESTONE_CHANNEL = "stride_milestones"
        const val NOTIFICATION_ID = 4101
        const val MILESTONE_NOTIFICATION_ID = 4102
    }
}
