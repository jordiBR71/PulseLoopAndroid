package com.pulseloop.service

import com.pulseloop.data.PulseLoopDatabase
import com.pulseloop.ring.MeasurementKind
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** One calendar week of finished workouts (Monday to Sunday, local time). */
data class WeekTraining(
    val workouts: Int,
    val activeMinutes: Int,
    val zoneMinutes: Map<HeartRateZones.Zone, Double>,
    val avgHeartRate: Int?,
)

object WeeklyTrainingSummary {
    /** A gap longer than this between two heart-rate samples counts only this long (lost link). */
    private const val MAX_SAMPLE_GAP_MS = 60_000L

    /** Minutes in each zone from time-ordered (timestamp, bpm) samples; each sample holds until the next. */
    fun zoneMinutes(
        samples: List<Pair<Long, Int>>,
        zones: HeartRateZones.Personal,
        endMs: Long,
    ): Map<HeartRateZones.Zone, Double> {
        val out = HeartRateZones.Zone.values().associateWith { 0.0 }.toMutableMap()
        val sorted = samples.filter { it.second > 0 }.sortedBy { it.first }
        for ((i, s) in sorted.withIndex()) {
            val next = if (i + 1 < sorted.size) sorted[i + 1].first else endMs
            val dt = (next - s.first).coerceIn(0L, MAX_SAMPLE_GAP_MS)
            val zone = zones.zoneFor(s.second)
            out[zone] = (out[zone] ?: 0.0) + dt / 60_000.0
        }
        return out
    }

    fun weekStart(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            .atStartOfDay(zone).toInstant().toEpochMilli()

    /** This week so far and the whole previous week. */
    suspend fun load(db: PulseLoopDatabase, nowMs: Long = System.currentTimeMillis()): Pair<WeekTraining, WeekTraining> {
        val profile = db.userProfileDao().get()
        val zones = HeartRateZones.Personal.from(profile?.age, profile?.hrRestingBaseline)
        val thisStart = weekStart(nowMs)
        val lastStart = weekStart(thisStart - 1)
        return week(db, zones, thisStart, nowMs) to week(db, zones, lastStart, thisStart)
    }

    private suspend fun week(db: PulseLoopDatabase, zones: HeartRateZones.Personal, from: Long, to: Long): WeekTraining {
        val sessions = db.activitySessionDao().finishedStartedBetween(from, to)
        var minutes = 0.0
        val totals = HeartRateZones.Zone.values().associateWith { 0.0 }.toMutableMap()
        val allHr = mutableListOf<Int>()
        for (s in sessions) {
            val end = s.endedAt ?: continue
            minutes += maxOf(0.0, (end - s.startedAt) / 60_000.0 - s.totalPauseSeconds / 60.0)
            val samples = db.measurementDao().range(MeasurementKind.HEART_RATE.name, s.startedAt, end)
                .map { it.timestamp to it.value.toInt() }
            allHr += samples.map { it.second }.filter { it > 0 }
            zoneMinutes(samples, zones, end).forEach { (z, m) -> totals[z] = (totals[z] ?: 0.0) + m }
        }
        return WeekTraining(
            workouts = sessions.size,
            activeMinutes = minutes.toInt(),
            zoneMinutes = totals,
            avgHeartRate = if (allHr.isEmpty()) null else allHr.average().toInt(),
        )
    }
}
