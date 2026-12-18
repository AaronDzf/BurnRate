package com.example

import com.example.domain.engine.GpsStepClassification
import com.example.domain.engine.TripRecoveryEngine
import com.example.domain.model.LatLngPoint
import com.example.domain.model.RawRoute
import com.example.domain.model.RoadPreferences
import com.example.domain.model.UnitConfig
import com.example.domain.model.VehicleProfile
import com.example.domain.provider.RouteProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TripRecoveryEngineTest {

    private val testVehicle = VehicleProfile(
        id = "veh_test",
        year = 2023L,
        make = "Subaru",
        model = "Outback",
        factoryCityLPer100Km = 9.2,
        factoryHwyLPer100Km = 7.3,
        factoryCombinedLPer100Km = 8.4,
        calibratedLPer100Km = 8.4,
        idleBurnLPerHour = 0.85
    )

    private class FakeRoadRouteProvider(
        private val routes: List<RawRoute>
    ) : RouteProvider {
        override val providerName: String = "TestRoadAPI"
        override val supportsLiveTraffic: Boolean = false
        override suspend fun fetchRoutes(
            origin: LatLngPoint,
            destination: LatLngPoint,
            roadPreferences: RoadPreferences,
            departureEpochMs: Long?
        ): Result<List<RawRoute>> {
            return if (routes.isEmpty()) Result.failure(IllegalStateException("Offline")) else Result.success(routes)
        }
    }

    @Test
    fun wallClockElapsedSeconds_handlesBackgroundSleepAndPausesAccurately() {
        val startMs = 1_700_000_000_000L
        val fortyMinLaterMs = startMs + (40L * 60L * 1000L)

        // No pause -> exact 40 minutes (2400s)
        val fullActive = TripRecoveryEngine.computeWallClockElapsedSeconds(
            startedAtEpochMs = startMs,
            nowEpochMs = fortyMinLaterMs,
            totalPausedMs = 0L,
            pausedAtEpochMs = null
        )
        assertEquals(2400L, fullActive)

        // 5 minutes paused -> exact 35 minutes (2100s)
        val withPause = TripRecoveryEngine.computeWallClockElapsedSeconds(
            startedAtEpochMs = startMs,
            nowEpochMs = fortyMinLaterMs,
            totalPausedMs = 5L * 60L * 1000L,
            pausedAtEpochMs = null
        )
        assertEquals(2100L, withPause)
    }

    @Test
    fun classifyGpsStep_distinguishesRealGpsDropoutFromSupersonicJitter() {
        val unionStation = LatLngPoint(43.6453, -79.3806)
        val pearsonAirport = LatLngPoint(43.6777, -79.6248) // ~20 km straight line

        // Reconnected after 15 minutes offline -> MUST be GPS_GAP (not dropped as jitter!)
        val dropoutClass = TripRecoveryEngine.classifyGpsStep(
            prevPoint = unionStation,
            nextPoint = pearsonAirport,
            actualGapSeconds = 900.0,
            accuracyMeters = 15f
        )
        assertEquals(GpsStepClassification.GPS_GAP, dropoutClass)

        // 20 km jump in 2 seconds -> supersonic GPS glitch -> IGNORE_JITTER
        val glitchClass = TripRecoveryEngine.classifyGpsStep(
            prevPoint = unionStation,
            nextPoint = pearsonAirport,
            actualGapSeconds = 2.0,
            accuracyMeters = 15f
        )
        assertEquals(GpsStepClassification.IGNORE_JITTER, glitchClass)
    }

    @Test
    fun estimateGapLeg_replacesStraightLineWithRoadRouteGeometryAndFuel() = runBlocking {
        val lastGps = LatLngPoint(43.6453, -79.3806)
        val destGps = LatLngPoint(43.6777, -79.6248)
        val roadPolyline = listOf(
            lastGps,
            LatLngPoint(43.6400, -79.4200),
            LatLngPoint(43.6350, -79.4900),
            LatLngPoint(43.6550, -79.5600),
            destGps
        )
        val fakeProvider = FakeRoadRouteProvider(
            listOf(
                RawRoute(
                    routeId = "r0",
                    label = "via Gardiner Expy",
                    points = roadPolyline,
                    distanceMeters = 26_800,
                    durationSeconds = 1_500, // 25 min free-flow
                    trafficDelaySeconds = 0,
                    highwayFraction = 0.72,
                    providerTag = "OSRM"
                )
            )
        )

        // Actual gap took 40 minutes (2400s) -> includes traffic congestion wait
        val estimate = TripRecoveryEngine.estimateGapLeg(
            from = lastGps,
            to = destGps,
            gapSeconds = 2400L,
            vehicle = testVehicle,
            fuelPricePerLitreLocal = 1.559,
            unitConfig = UnitConfig.CANADA_METRIC,
            plannedRoute = null,
            routeProvider = fakeProvider
        )

        assertTrue(estimate.usedRoadRoutingApi)
        assertEquals(5, estimate.roadPoints.size)
        assertEquals(26.8, estimate.distanceKm, 0.05)
        assertTrue("Expected realistic fuel > 2.0L, got ${estimate.fuelUsedLitres}", estimate.fuelUsedLitres > 2.0)
        assertTrue("Expected extra traffic idle seconds > 400s, got ${estimate.idleSeconds}", estimate.idleSeconds > 400L)
    }

    @Test
    fun runEndOfTripBackTest_correctsUnderestimatedDistanceCostAndSleepingTickerDuration() = runBlocking {
        val pointA = LatLngPoint(43.6453, -79.3806)
        val midPoint = LatLngPoint(43.6420, -79.4100)
        val pointB = LatLngPoint(43.6777, -79.6248)
        val roadPolyline = listOf(
            pointA,
            midPoint,
            LatLngPoint(43.6350, -79.4900),
            LatLngPoint(43.6550, -79.5600),
            pointB
        )
        val fakeProvider = FakeRoadRouteProvider(
            listOf(
                RawRoute(
                    routeId = "r0",
                    label = "via Gardiner Expy",
                    points = roadPolyline,
                    distanceMeters = 26_500,
                    durationSeconds = 1_560, // 26 min free-flow
                    trafficDelaySeconds = 0,
                    highwayFraction = 0.70,
                    providerTag = "OSRM"
                )
            )
        )

        // Simulate user's exact bug report:
        // - Ticker only counted 23 min (1380s), but phone wall-clock was 40 min (2400s)
        // - GPS cut out mid-trip and reconnected at destination -> straight line & only 4.2 km counted!
        val result = TripRecoveryEngine.runEndOfTripBackTest(
            originPoint = pointA,
            endPoint = pointB,
            trackedDistanceKm = 4.2,
            trackedFuelLitres = 0.38,
            trackedIdleLitres = 0.04,
            trackedIdleSeconds = 180L,
            tickerElapsedSeconds = 1380L, // 23m
            wallClockDurationSeconds = 2400L, // 40m real phone clock
            breadcrumbs = listOf(pointA, midPoint, pointB), // straight line jump across midPoint -> pointB!
            priorRepairedGapCount = 0,
            plannedRoute = null,
            vehicle = testVehicle,
            fuelPricePerLitreLocal = 1.559,
            unitConfig = UnitConfig.CANADA_METRIC,
            routeProvider = fakeProvider
        )

        assertTrue("Back-test should mark trip as adjusted", result.wasAdjusted)
        assertEquals("Phone wall-clock 40m must override 23m ticker", 2400L, result.finalDurationSeconds)
        assertTrue("Distance must be corrected up to >= 26 km road route, was ${result.finalDistanceKm}", result.finalDistanceKm >= 26.0)
        assertTrue("Cost must be corrected up from underestimated $0.59, was ${result.finalCostLocal}", result.finalCostLocal >= 3.0)
        assertTrue("Route polyline must have road vertices instead of 3-point straight cut", result.finalRoutePoints.size >= 5)
        assertTrue("Audit note should explain the adjustment", result.auditNote.isNotBlank())
    }
}
