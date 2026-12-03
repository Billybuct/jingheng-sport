package com.myobalance.duo

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class SportMedalRulesTest {
    private val owner = "athlete-one"
    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = Instant.parse("2026-11-18T12:00:00Z").toEpochMilli()
    private val movement = SportMovement("move", "测试动作", "肩部", "中束", "目标肌", "观察肌",
        "自重", listOf("居家"), "入门", "稳定", 1, 10, 30, "test")

    private fun report(day: String, id: String = day, account: String = owner): SportReport =
        SportReport(id, listOf(SportDose(movement)), SportOrigin(),
            LocalDate.parse(day).atTime(12, 0).atZone(zone).toInstant().toEpochMilli(), 60,
            listOf(SportSetLog(movement.id, movement.name, 1, 10, 0.0, mode=SportMode.ORDINARY)),
            emptyList(), "", source="ordinary", ownerId=account,
            movementModes=mapOf(movement.id to SportMode.ORDINARY))

    private fun progress(reports: List<SportReport>) = SportMedalRules.calculate(owner, reports, now, zone)

    @Test fun newAccountHasNoTrainingMedals() {
        val result = progress(emptyList())
        assertFalse(result.firstCompleted)
        assertFalse(result.threeDays)
        assertFalse(result.sevenDays)
        assertEquals(0, result.longestStreak)
    }

    @Test fun missingOwnerCannotClaimReports() {
        val result = SportMedalRules.calculate(null, listOf(report("2026-11-18")), now, zone)
        assertFalse(result.firstCompleted)
        assertEquals(0, result.longestStreak)
    }

    @Test fun firstCompletedOrdinaryReportUnlocksOnlyFirstMedal() {
        val result = progress(listOf(report("2026-11-18")))
        assertTrue(result.firstCompleted)
        assertEquals(1, result.longestStreak)
        assertFalse(result.threeDays)
        assertFalse(result.sevenDays)
    }

    @Test fun threeConsecutiveDatesUnlockThreeDayMedal() {
        val result = progress((16..18).map { report("2026-11-$it") })
        assertTrue(result.threeDays)
        assertFalse(result.sevenDays)
        assertEquals(3, result.longestStreak)
    }

    @Test fun sevenConsecutiveDatesUnlockBothStreakMedals() {
        val result = progress((12..18).map { report("2026-11-$it") })
        assertTrue(result.threeDays)
        assertTrue(result.sevenDays)
        assertEquals(7, result.longestStreak)
    }

    @Test fun multipleReportsOnSameDayCountOnce() {
        val result = progress((1..8).map { report("2026-11-18", id="report-$it") })
        assertEquals(1, result.longestStreak)
        assertFalse(result.threeDays)
    }

    @Test fun aMissingDayBreaksTheStreak() {
        val result = progress(listOf("2026-11-12", "2026-11-13", "2026-11-15", "2026-11-16").map { report(it) })
        assertEquals(2, result.longestStreak)
        assertFalse(result.threeDays)
    }

    @Test fun reportsAreSortedAndSameDayDuplicatesDoNotBreakStreak() {
        val result = progress(listOf(report("2026-11-18"), report("2026-11-16"),
            report("2026-11-17"), report("2026-11-17", id="second-session")))
        assertEquals(3, result.longestStreak)
    }

    @Test fun aLaterBreakDoesNotTakeAwayAnEarnedMedal() {
        val result = progress((1..7).map { report("2026-10-0$it") } + report("2026-11-18"))
        assertTrue(result.sevenDays)
        assertEquals(7, result.longestStreak)
    }

    @Test fun anotherAccountCannotUnlockMedals() {
        val result = progress((12..18).map { report("2026-11-$it", account="other-athlete") })
        assertFalse(result.firstCompleted)
        assertEquals(0, result.longestStreak)
    }

    @Test fun demoAndMixedReportsDoNotCount() {
        val result = progress(listOf(report("2026-11-16").copy(source="demo"),
            report("2026-11-17").copy(source="mixed")))
        assertFalse(result.firstCompleted)
    }

    @Test fun incompleteAndSkippedOnlyReportsDoNotCount() {
        val base = report("2026-11-18")
        val incomplete = base.copy(id="partial", logs=base.logs.map { it.copy(reps=5) })
        val skipped = base.copy(id="skipped", logs=emptyList(), skipped=listOf(SportSkipped(movement.id, 1, "跳过")))
        assertFalse(progress(listOf(incomplete, skipped)).firstCompleted)
    }

    @Test fun futureAndInvalidTimestampsDoNotCount() {
        val result = progress(listOf(report("2026-11-19"), report("2026-11-18").copy(id="zero", at=0),
            report("2026-11-18").copy(id="negative", at=-1)))
        assertFalse(result.firstCompleted)
    }

    @Test fun conflictingDemoLogOrMovementModeCannotClaimOrdinaryMedals() {
        val base = report("2026-11-18")
        assertFalse(progress(listOf(base.copy(logs=base.logs.map { it.copy(mode=SportMode.DEMO) }))).firstCompleted)
        assertFalse(progress(listOf(base.copy(movementModes=mapOf(movement.id to SportMode.DEMO)))).firstCompleted)
    }

    @Test fun duplicateReportIdCannotCreateSeveralTrainingDays() {
        val result = progress((16..18).map { report("2026-11-$it", id="same-session") })
        assertEquals(1, result.longestStreak)
    }

    @Test fun consecutiveCalendarDaysWorkAcrossDaylightSavingTime() {
        val dstZone = ZoneId.of("America/New_York")
        val reports = (7..9).map { day -> report("2026-03-0$day").copy(
            at=LocalDate.of(2026, 3, day).atTime(12, 0).atZone(dstZone).toInstant().toEpochMilli()) }
        val result = SportMedalRules.calculate(owner, reports, now, dstZone)
        assertTrue(result.threeDays)
    }

    @Test fun timestampsOnTwoUtcDatesCanBelongToOneLocalDay() {
        val first = report("2026-11-02").copy(id="one", at=Instant.parse("2026-11-01T23:30:00Z").toEpochMilli())
        val second = first.copy(id="two", at=Instant.parse("2026-11-02T00:30:00Z").toEpochMilli())
        assertEquals(1, progress(listOf(first, second)).longestStreak)
    }
}
