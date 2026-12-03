package com.myobalance.duo

import java.time.ZoneId

internal data class SportMedalProgress(val firstCompleted: Boolean, val longestStreak: Int) {
    val threeDays: Boolean get() = longestStreak >= 3
    val sevenDays: Boolean get() = longestStreak >= 7
}

internal object SportMedalRules {
    fun calculate(
        ownerId: String?,
        reports: List<SportReport>,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): SportMedalProgress {
        if (ownerId.isNullOrBlank()) return SportMedalProgress(false, 0)
        val days = reports.asSequence()
            .filter { report ->
                report.ownerId == ownerId && report.source == "ordinary" &&
                    report.at > 0 && report.at <= now && report.completed &&
                    report.logs.all { it.mode == SportMode.ORDINARY } &&
                    report.movementModes.values.all { it == SportMode.ORDINARY }
            }
            .distinctBy { it.id }
            .map { java.time.Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate().toEpochDay() }
            .distinct()
            .sorted()
            .toList()
        var previous = Long.MIN_VALUE
        var current = 0
        var longest = 0
        for (day in days) {
            current = if (day == previous + 1) current + 1 else 1
            longest = maxOf(longest, current)
            previous = day
        }
        return SportMedalProgress(days.isNotEmpty(), longest)
    }
}
