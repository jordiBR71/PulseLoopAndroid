package com.pulseloop.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForkFeaturesTest {

    @Test
    fun `personal zones use age and resting heart rate`() {
        val zones = HeartRateZones.Personal.from(age = 55, restingHr = 60.0)
        assertEquals(169, zones.maxHr)
        // Reserve 109: 60 + 0.65 × 109 ≈ 131 is fat burn, 60 + 0.85 × 109 ≈ 152 is peak.
        assertEquals(HeartRateZones.Zone.FAT_BURN, zones.zoneFor(131))
        assertEquals(HeartRateZones.Zone.PEAK, zones.zoneFor(152))
        assertEquals(HeartRateZones.Zone.REST, zones.zoneFor(80))
    }

    @Test
    fun `personal zones without a resting rate fall back to percent of max`() {
        val zones = HeartRateZones.Personal.from(age = null, restingHr = null)
        assertEquals(187, zones.maxHr)
        assertEquals(HeartRateZones.Zone.CARDIO, zones.zoneFor(140))
    }

    @Test
    fun `zone minutes cap gaps and hold each sample until the next`() {
        val zones = HeartRateZones.Personal(maxHr = 200, restingHr = null)
        val samples = listOf(0L to 150, 30_000L to 150, 60_000L to 185, 600_000L to 185)
        val minutes = WeeklyTrainingSummary.zoneMinutes(samples, zones, endMs = 630_000L)
        assertEquals(1.0, minutes[HeartRateZones.Zone.CARDIO]!!, 0.001)
        // 60 s capped gap + 30 s tail.
        assertEquals(1.5, minutes[HeartRateZones.Zone.MAX]!!, 0.001)
    }

    @Test
    fun `missed readings are low only when under half of enough expected`() {
        val day = 0L
        val now = 8 * 3_600_000L // 08:00, interval 30 min, last half hour not counted → 15 expected
        val few = listOf(1L, 2L, 3L).map { it * 3_600_000L }
        val tally = ReadingsTally.compute(now, day, 30, few)
        assertEquals(15, tally.expected)
        assertEquals(3, tally.received)
        assertTrue(tally.isLow)
        val many = (1..10).map { it * 1_800_000L }
        assertFalse(ReadingsTally.compute(now, day, 30, many).isLow)
    }
}
