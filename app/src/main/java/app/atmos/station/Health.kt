package app.atmos.station

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Immutable
data class HealthToday(val steps: Long?, val sleepMinutes: Long?)

/** Opt-in steps and last night's sleep from Health Connect (built into Android 14). Read only. */
object HealthSource {
    val permissions = setOf(HealthPermission.getReadPermission(StepsRecord::class), HealthPermission.getReadPermission(SleepSessionRecord::class))

    fun available(c: Context) = HealthConnectClient.getSdkStatus(c) == HealthConnectClient.SDK_AVAILABLE

    suspend fun granted(c: Context): Boolean = available(c) &&
        HealthConnectClient.getOrCreate(c).permissionController.getGrantedPermissions().containsAll(permissions)

    suspend fun today(c: Context): HealthToday? {
        if (!available(c)) return null
        val client = HealthConnectClient.getOrCreate(c)
        val granted = client.permissionController.getGrantedPermissions()
        val zone = ZoneId.systemDefault()
        val start = LocalDate.now().atStartOfDay(zone).toInstant()
        val now = Instant.now()
        val steps = if (HealthPermission.getReadPermission(StepsRecord::class) in granted) runCatching {
            client.aggregate(AggregateRequest(setOf(StepsRecord.COUNT_TOTAL), TimeRangeFilter.between(start, now)))[StepsRecord.COUNT_TOTAL]
        }.getOrNull() else null
        val sleep = if (HealthPermission.getReadPermission(SleepSessionRecord::class) in granted) runCatching {
            client.readRecords(ReadRecordsRequest(SleepSessionRecord::class, TimeRangeFilter.between(start.minus(Duration.ofHours(8)), now)))
                .records.takeIf { it.isNotEmpty() }?.sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }
        }.getOrNull() else null
        return HealthToday(steps, sleep)
    }
}
