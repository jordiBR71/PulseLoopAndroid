package com.pulseloop.service

/**
 * Ported from the HR zone calculation logic in the iOS app.
 * Max HR estimated via 220 - age formula; zones are percentage-based.
 */
object HeartRateZones {
    fun maxHR(age: Int = 30): Int = 220 - age

    enum class Zone(val label: String, val range: IntRange) {
        REST("Rest", 0..59),
        FAT_BURN("Fat Burn", 60..69),
        CARDIO("Cardio", 70..79),
        PEAK("Peak", 80..89),
        MAX("Max", 90..220),
    }

    fun zoneFor(bpm: Int, age: Int = 30): Zone {
        val max = maxHR(age)
        val pct = (bpm * 100) / max
        return zoneForPercent(pct)
    }

    private fun zoneForPercent(pct: Int): Zone = when {
        pct < 60 -> Zone.REST
        pct < 70 -> Zone.FAT_BURN
        pct < 80 -> Zone.CARDIO
        pct < 90 -> Zone.PEAK
        else -> Zone.MAX
    }

    /** Spanish name of a zone, for voice prompts and the weekly summary. */
    fun spanishLabel(zone: Zone): String = when (zone) {
        Zone.REST -> "reposo"
        Zone.FAT_BURN -> "quema de grasa"
        Zone.CARDIO -> "cardio"
        Zone.PEAK -> "intensa"
        Zone.MAX -> "máxima"
    }

    /**
     * Zones fitted to one person: max HR from age with Tanaka's formula (208 − 0.7 × age), which
     * fits people over 40 better than 220 − age, and, when a resting rate is known, percentages of
     * the heart-rate reserve (Karvonen) instead of plain percentages of max.
     */
    data class Personal(val maxHr: Int, val restingHr: Int?) {
        fun zoneFor(bpm: Int): Zone {
            val rest = restingHr?.takeIf { it in 35 until maxHr - 20 }
            val pct = if (rest != null) {
                ((bpm - rest) * 100) / (maxHr - rest)
            } else {
                (bpm * 100) / maxHr
            }
            return zoneForPercent(pct)
        }

        companion object {
            const val DEFAULT_AGE = 30

            fun from(age: Int?, restingHr: Double?): Personal {
                val a = (age ?: DEFAULT_AGE).coerceIn(10, 100)
                return Personal(
                    maxHr = (208 - 0.7 * a).toInt(),
                    restingHr = restingHr?.toInt(),
                )
            }
        }
    }

    /**
     * Resting heart rate estimate from a set of HR samples. Uses a low percentile of
     * the readings (default 10th) to approximate the lowest *sustained* at-rest rate —
     * more robust than a single minimum (which can be a momentary dip) and lower than a
     * daytime average. Returns null when there's no data.
     *
     * Shared by the Today panel, the Vitals HR card, and the HR detail screen so they
     * all report the same number.
     */
    fun restingHeartRate(values: List<Double>, percentile: Double = 0.10): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val idx = ((sorted.size - 1) * percentile).toInt().coerceIn(0, sorted.size - 1)
        return sorted[idx]
    }
}
