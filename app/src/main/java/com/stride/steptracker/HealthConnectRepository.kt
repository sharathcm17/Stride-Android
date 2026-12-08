package com.stride.steptracker

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.AggregateGroupByDurationRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class HealthConnectRepository(context: Context) {
    private val appContext = context.applicationContext
    private val client: HealthConnectClient? by lazy {
        if (HealthConnectClient.getSdkStatus(appContext) == HealthConnectClient.SDK_AVAILABLE) {
            HealthConnectClient.getOrCreate(appContext)
        } else null
    }

    val readStepsPermission: String = HealthPermission.getReadPermission(StepsRecord::class)

    suspend fun hasPermission(): Boolean = client?.permissionController?.getGrantedPermissions()?.contains(readStepsPermission) == true

    suspend fun readDay(dateMillis: Long): HealthConnectDay? {
        val hc = client ?: return null
        if (!hasPermission()) return null
        val zone = ZoneId.systemDefault()
        val start: ZonedDateTime = Instant.ofEpochMilli(dateMillis).atZone(zone).toLocalDate().atStartOfDay(zone)
        val end = start.plusDays(1)
        val range = TimeRangeFilter.between(start.toInstant(), end.toInstant())
        val total = hc.aggregate(AggregateRequest(setOf(StepsRecord.COUNT_TOTAL), range))[StepsRecord.COUNT_TOTAL] ?: 0L
        val groups = hc.aggregateGroupByDuration(
            AggregateGroupByDurationRequest(
                metrics = setOf(StepsRecord.COUNT_TOTAL),
                timeRangeFilter = range,
                timeRangeSlicer = Duration.ofHours(1)
            )
        )
        val hourly = MutableList(24) { 0L }
        groups.forEach { bucket ->
            val hour = bucket.startTime.atZone(zone).hour
            hourly[hour] = bucket.result[StepsRecord.COUNT_TOTAL] ?: 0L
        }
        return HealthConnectDay(total, hourly)
    }
}

data class HealthConnectDay(val total: Long, val hourly: List<Long>)
