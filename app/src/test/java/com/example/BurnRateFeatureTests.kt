package com.example

import com.example.domain.engine.FuelCostEngine
import com.example.domain.model.RoadPreferences
import com.example.domain.model.TripScheduleConfig
import com.example.domain.model.TripScheduleMode
import com.example.ui.cockpit.resolveScheduledTargetEpochMs
import com.example.ui.map.CompassMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class BurnRateFeatureTests {

    @Test
    fun roadPreferences_osrmExcludes_mapsAllTogglesCorrectly() {
        val none = RoadPreferences()
        assertTrue(none.osrmExcludes().isEmpty())
        assertEquals("", none.summaryText())

        val all = RoadPreferences(avoidTolls = true, avoidHighways = true, avoidFerries = true)
        assertEquals(listOf("toll", "motorway", "ferry"), all.osrmExcludes())
        assertEquals("No Tolls • No Highways • No Ferries", all.summaryText())

        val tollsAndFerries = RoadPreferences(avoidTolls = true, avoidHighways = false, avoidFerries = true)
        assertEquals(listOf("toll", "ferry"), tollsAndFerries.osrmExcludes())
    }

    @Test
    fun computeScheduleTimes_leaveNowDepartAtArriveBy() {
        val baseNow = 1_700_000_000_000L

        val (leaveDep, leaveArr) = FuelCostEngine.computeScheduleTimes(
            schedule = TripScheduleConfig(TripScheduleMode.LEAVE_NOW, null),
            durationMinutes = 30,
            nowEpochMs = baseNow
        )
        assertEquals(baseNow, leaveDep)
        assertEquals(baseNow + 30 * 60_000L, leaveArr)

        val customDepart = baseNow + 3_600_000L
        val (depAt, arrFromDep) = FuelCostEngine.computeScheduleTimes(
            schedule = TripScheduleConfig(TripScheduleMode.DEPART_AT, customDepart),
            durationMinutes = 45,
            nowEpochMs = baseNow
        )
        assertEquals(customDepart, depAt)
        assertEquals(customDepart + 45 * 60_000L, arrFromDep)

        val targetArrive = baseNow + 7_200_000L
        val (depForArrive, arrAt) = FuelCostEngine.computeScheduleTimes(
            schedule = TripScheduleConfig(TripScheduleMode.ARRIVE_BY, targetArrive),
            durationMinutes = 25,
            nowEpochMs = baseNow
        )
        assertEquals(targetArrive - 25 * 60_000L, depForArrive)
        assertEquals(targetArrive, arrAt)
    }

    @Test
    fun resolveScheduledTargetEpochMs_respectsTodayAndTomorrow() {
        val nowCal = Calendar.getInstance().apply {
            set(2026, Calendar.MAY, 10, 9, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val todayMs = resolveScheduledTargetEpochMs(
            hourOfDay = 14,
            minute = 30,
            forceTomorrow = false,
            nowEpochMs = nowCal.timeInMillis
        )
        val tomorrowMs = resolveScheduledTargetEpochMs(
            hourOfDay = 14,
            minute = 30,
            forceTomorrow = true,
            nowEpochMs = nowCal.timeInMillis
        )
        assertEquals(24L * 60L * 60L * 1000L, tomorrowMs - todayMs)
    }

    @Test
    fun compassMath_smoothHeading_handlesZeroWrapAroundWithoutSpinning() {
        // Wrapping 355 deg -> 5 deg moves +2 deg (to 357) rather than backwards through 180
        val smoothedUp = CompassMath.smoothHeadingDegrees(355f, 5f, alpha = 0.2f)
        assertEquals(357f, smoothedUp, 0.01f)

        // Wrapping 5 deg -> 355 deg moves -2 deg (to 3)
        val smoothedDown = CompassMath.smoothHeadingDegrees(5f, 355f, alpha = 0.2f)
        assertEquals(3f, smoothedDown, 0.01f)

        assertEquals(10f, CompassMath.shortestAngleDelta(355f, 5f), 0.01f)
        assertEquals(-10f, CompassMath.shortestAngleDelta(5f, 355f), 0.01f)
    }
}
