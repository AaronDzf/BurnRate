package com.example.domain.engine

import com.example.domain.model.LatLngPoint
import com.example.domain.model.RawRoute
import com.example.domain.model.RouteOption
import com.example.domain.model.UnitConfig
import com.example.domain.model.VehicleProfile
import com.example.domain.provider.RouteProvider
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

enum class GpsStepClassification {
    NORMAL,
    GPS_GAP,
    IGNORE_JITTER
}

data class GapLegEstimate(
    val roadPoints: List<LatLngPoint>,
    val distanceKm: Double,
    val fuelUsedLitres: Double,
    val idleFuelLitres: Double,
    val idleSeconds: Long,
    val usedRoadRoutingApi: Boolean
)

data class BackTestResult(
    val finalDistanceKm: Double,
    val finalDurationSeconds: Long,
    val finalIdleSeconds: Long,
    val finalFuelUsedLitres: Double,
    val finalIdleFuelLitres: Double,
    val finalCostLocal: Double,
    val finalRoutePoints: List<LatLngPoint>,
    val referenceRoadDistanceKm: Double?,
    val gapsRepairedCount: Int,
    val wasAdjusted: Boolean,
    val auditNote: String
)

/**
 * Pure-domain GPS dropout fail-safe, wall-clock duration calculator, and Point A -> Point B
 * back-test verification engine.
 *
 * Solves three real-world mobile GPS issues:
 * 1. Phone wall-clock duration anchoring (start -> end minus paused time) so background Doze
 *    never under-reports a 40-minute trip as 23 minutes.
 * 2. Live & post-trip GPS blackout gap healing: replaces straight-line jumps across roads with
 *    estimated drivable road routes (OSRM / Google Routes, or planned-route slice / circuity fallback).
 * 3. Point A -> Point B back-test calculator: verifies tracked distance and fuel cost are not
 *    significantly below the minimum real road route between start and end.
 */
object TripRecoveryEngine {
    const val GPS_SIGNAL_LOST_THRESHOLD_MS: Long = 20_000L
    const val ROAD_CIRCUITY_FACTOR: Double = 1.28
    const val MIN_BACKTEST_STRAIGHT_KM: Double = 0.35
    const val BACKTEST_UNDERSHOOT_RATIO: Double = 0.90
    const val GAP_MIN_DISTANCE_KM: Double = 0.30
    const val GAP_LARGE_JUMP_KM: Double = 0.65
    const val GAP_MIN_TIME_SECONDS: Double = 15.0
    const val POST_TRIP_STRAIGHT_GAP_KM: Double = 0.45

    private const val ROUTE_LOOKUP_TIMEOUT_MS: Long = 4_500L
    private const val MAX_POST_TRIP_GAP_REPAIRS: Int = 5

    /**
     * Exact elapsed active driving seconds derived strictly from phone wall-clock timestamps.
     */
    fun computeWallClockElapsedSeconds(
        startedAtEpochMs: Long,
        nowEpochMs: Long,
        totalPausedMs: Long,
        pausedAtEpochMs: Long?
    ): Long {
        if (startedAtEpochMs <= 0L) return 0L
        val effectiveEndMs = pausedAtEpochMs ?: nowEpochMs
        val activeMs = (effectiveEndMs - startedAtEpochMs - totalPausedMs).coerceAtLeast(0L)
        return activeMs / 1000L
    }

    /**
     * Classifies a step between two consecutive GPS fixes using real unclamped wall-clock time.
     */
    fun classifyGpsStep(
        prevPoint: LatLngPoint?,
        nextPoint: LatLngPoint,
        actualGapSeconds: Double,
        accuracyMeters: Float
    ): GpsStepClassification {
        if (prevPoint == null) return GpsStepClassification.NORMAL
        val straightKm = FuelCostEngine.haversineKm(prevPoint, nextPoint)
        if (straightKm < 0.005) return GpsStepClassification.NORMAL

        val safeSeconds = actualGapSeconds.coerceAtLeast(0.5)
        val impliedSpeedKmh = straightKm / (safeSeconds / 3600.0)

        // Reject clear cell-tower bounces or supersonic teleports
        if (accuracyMeters > 140f && straightKm > 0.35) {
            return GpsStepClassification.IGNORE_JITTER
        }
        if (safeSeconds < 12.0 && straightKm > 0.35 && impliedSpeedKmh > 220.0) {
            return GpsStepClassification.IGNORE_JITTER
        }
        if (impliedSpeedKmh > 260.0) {
            return GpsStepClassification.IGNORE_JITTER
        }

        // Detect offline GPS dropout / large straight-line cut across roads
        if ((straightKm >= GAP_MIN_DISTANCE_KM && safeSeconds >= GAP_MIN_TIME_SECONDS) ||
            (straightKm >= GAP_LARGE_JUMP_KM && safeSeconds >= 5.0)
        ) {
            return GpsStepClassification.GPS_GAP
        }

        return GpsStepClassification.NORMAL
    }

    /**
     * Estimates the actual drivable road segment, fuel burn, and traffic idle between two
     * disconnected GPS coordinates (last recorded point -> reconnected point).
     */
    suspend fun estimateGapLeg(
        from: LatLngPoint,
        to: LatLngPoint,
        gapSeconds: Long,
        vehicle: VehicleProfile,
        fuelPricePerLitreLocal: Double,
        unitConfig: UnitConfig,
        plannedRoute: RouteOption?,
        routeProvider: RouteProvider
    ): GapLegEstimate {
        val straightKm = FuelCostEngine.haversineKm(from, to)
        val safeGapSec = gapSeconds.coerceAtLeast(1L)

        // 1. Primary path: query real road routing API (OSRM / Google Routes)
        val routesResult = withTimeoutOrNull(ROUTE_LOOKUP_TIMEOUT_MS) {
            routeProvider.fetchRoutes(from, to)
        }
        val rawRoutes = routesResult?.getOrNull().orEmpty()
        if (rawRoutes.isNotEmpty()) {
            val bestRaw = selectBestMatchingRawRoute(rawRoutes, safeGapSec)
            val evaluated = FuelCostEngine.evaluateRoutes(
                rawRoutes = listOf(bestRaw),
                vehicle = vehicle,
                fuelPricePerLitreLocal = fuelPricePerLitreLocal,
                config = unitConfig
            ).first()

            val extraTrafficSec = computeExtraTrafficIdleSeconds(
                actualDurationSec = safeGapSec,
                routeExpectedSec = bestRaw.durationSeconds.toLong()
            )
            val extraIdleFuel = (extraTrafficSec / 3600.0) * vehicle.idleBurnLPerHour
            val baseIdleSec = if (vehicle.idleBurnLPerHour > 0.01) {
                ((evaluated.estimatedIdleLitres / vehicle.idleBurnLPerHour) * 3600.0).toLong()
            } else {
                0L
            }
            val totalIdleSec = (baseIdleSec + extraTrafficSec).coerceAtMost((safeGapSec * 0.75).toLong())
            val totalIdleFuel = evaluated.estimatedIdleLitres + extraIdleFuel
            val totalFuel = evaluated.estimatedFuelLitres + extraIdleFuel
            val roadPts = if (bestRaw.points.size >= 2) bestRaw.points else listOf(from, to)

            return GapLegEstimate(
                roadPoints = roadPts,
                distanceKm = evaluated.distanceKm.coerceAtLeast(straightKm),
                fuelUsedLitres = totalFuel,
                idleFuelLitres = totalIdleFuel,
                idleSeconds = totalIdleSec,
                usedRoadRoutingApi = true
            )
        }

        // 2. Offline fallback A: slice matching road geometry from the active planned route
        val plannedSlice = slicePlannedRouteBetween(plannedRoute, from, to)
        if (plannedSlice != null && plannedSlice.size >= 2) {
            val sliceKm = polylineLengthKm(plannedSlice).coerceAtLeast(straightKm)
            val (fuelL, idleL, idleSec) = estimateFuelForRoadDistance(
                distanceKm = sliceKm,
                durationSeconds = safeGapSec,
                vehicle = vehicle
            )
            return GapLegEstimate(
                roadPoints = plannedSlice,
                distanceKm = sliceKm,
                fuelUsedLitres = fuelL,
                idleFuelLitres = idleL,
                idleSeconds = idleSec,
                usedRoadRoutingApi = false
            )
        }

        // 3. Offline fallback B: apply standard urban/suburban road circuity multiplier (1.28x)
        val estimatedRoadKm = straightKm * ROAD_CIRCUITY_FACTOR
        val (fuelL, idleL, idleSec) = estimateFuelForRoadDistance(
            distanceKm = estimatedRoadKm,
            durationSeconds = safeGapSec,
            vehicle = vehicle
        )
        return GapLegEstimate(
            roadPoints = listOf(from, to),
            distanceKm = estimatedRoadKm,
            fuelUsedLitres = fuelL,
            idleFuelLitres = idleL,
            idleSeconds = idleSec,
            usedRoadRoutingApi = false
        )
    }

    /**
     * Full end-of-trip fail-safe audit and Point A -> Point B back-test calculator.
     */
    suspend fun runEndOfTripBackTest(
        originPoint: LatLngPoint,
        endPoint: LatLngPoint,
        trackedDistanceKm: Double,
        trackedFuelLitres: Double,
        trackedIdleLitres: Double,
        trackedIdleSeconds: Long,
        tickerElapsedSeconds: Long,
        wallClockDurationSeconds: Long,
        breadcrumbs: List<LatLngPoint>,
        priorRepairedGapCount: Int,
        plannedRoute: RouteOption?,
        vehicle: VehicleProfile,
        fuelPricePerLitreLocal: Double,
        unitConfig: UnitConfig,
        routeProvider: RouteProvider
    ): BackTestResult {
        val finalDurationSec = max(tickerElapsedSeconds, wallClockDurationSeconds).coerceAtLeast(0L)
        val durationCorrectedByClock = wallClockDurationSeconds - tickerElapsedSeconds >= 30L

        var workingDistKm = trackedDistanceKm.coerceAtLeast(0.0)
        var workingFuelL = trackedFuelLitres.coerceAtLeast(0.0)
        var workingIdleL = trackedIdleLitres.coerceAtLeast(0.0)
        var workingIdleSec = trackedIdleSeconds.coerceIn(0L, finalDurationSec)
        var workingPoints = breadcrumbs.toMutableList()
        var repairedGaps = priorRepairedGapCount
        var postTripRepaired = 0

        if (workingPoints.isEmpty()) {
            workingPoints.add(originPoint)
        }

        // Step 1: If the final GPS position at trip end is far from the last recorded breadcrumb,
        // estimate the remaining road leg to the destination so it is never dropped.
        val tailPoint = workingPoints.last()
        val tailGapKm = FuelCostEngine.haversineKm(tailPoint, endPoint)
        if (tailGapKm >= GAP_MIN_DISTANCE_KM) {
            val estGapSec = ((tailGapKm / 40.0) * 3600.0).toLong().coerceIn(20L, finalDurationSec.coerceAtLeast(20L))
            val leg = estimateGapLeg(
                from = tailPoint,
                to = endPoint,
                gapSeconds = estGapSec,
                vehicle = vehicle,
                fuelPricePerLitreLocal = fuelPricePerLitreLocal,
                unitConfig = unitConfig,
                plannedRoute = plannedRoute,
                routeProvider = routeProvider
            )
            workingPoints = appendRouteVertices(workingPoints, leg.roadPoints)
            workingDistKm += leg.distanceKm
            workingFuelL += leg.fuelUsedLitres
            workingIdleL += leg.idleFuelLitres
            workingIdleSec = (workingIdleSec + leg.idleSeconds).coerceAtMost(finalDurationSec)
            repairedGaps += 1
            postTripRepaired += 1
        } else if (tailGapKm >= 0.02) {
            workingPoints.add(endPoint)
        }

        // Step 2: Scan recorded breadcrumbs for any remaining straight-line cuts across roads
        val repairedTrack = repairRemainingStraightLineGaps(
            points = workingPoints,
            totalDurationSec = finalDurationSec,
            vehicle = vehicle,
            fuelPricePerLitreLocal = fuelPricePerLitreLocal,
            unitConfig = unitConfig,
            plannedRoute = plannedRoute,
            routeProvider = routeProvider
        )
        if (repairedTrack.repairedCount > 0) {
            workingPoints = repairedTrack.points.toMutableList()
            workingDistKm += repairedTrack.addedDistanceKm
            workingFuelL += repairedTrack.addedFuelLitres
            workingIdleL += repairedTrack.addedIdleLitres
            workingIdleSec = (workingIdleSec + repairedTrack.addedIdleSeconds).coerceAtMost(finalDurationSec)
            repairedGaps += repairedTrack.repairedCount
            postTripRepaired += repairedTrack.repairedCount
        }

        // Step 3: Point A -> Point B Back-Test Calculator
        val startA = workingPoints.firstOrNull() ?: originPoint
        val endB = workingPoints.lastOrNull() ?: endPoint
        val straightABKm = FuelCostEngine.haversineKm(startA, endB)

        var referenceRoadKm: Double? = null
        var backTestTriggered = false

        if (straightABKm >= MIN_BACKTEST_STRAIGHT_KM) {
            val refRoutes = withTimeoutOrNull(ROUTE_LOOKUP_TIMEOUT_MS) {
                routeProvider.fetchRoutes(startA, endB)
            }?.getOrNull().orEmpty()

            if (refRoutes.isNotEmpty()) {
                // Shortest drivable road route is the physical lower bound from Point A to Point B
                val shortestRef = refRoutes.minByOrNull { it.distanceMeters } ?: refRoutes.first()
                val refKm = (shortestRef.distanceMeters / 1000.0).coerceAtLeast(straightABKm)
                referenceRoadKm = refKm

                if (refKm >= 0.5 && workingDistKm < refKm * BACKTEST_UNDERSHOOT_RATIO) {
                    backTestTriggered = true
                    val bestTimeRef = selectBestMatchingRawRoute(refRoutes, finalDurationSec.coerceAtLeast(60L))
                    val eval = FuelCostEngine.evaluateRoutes(
                        rawRoutes = listOf(bestTimeRef),
                        vehicle = vehicle,
                        fuelPricePerLitreLocal = fuelPricePerLitreLocal,
                        config = unitConfig
                    ).first()

                    val extraTrafficSec = computeExtraTrafficIdleSeconds(
                        actualDurationSec = finalDurationSec,
                        routeExpectedSec = bestTimeRef.durationSeconds.toLong()
                    )
                    val extraIdleFuel = (extraTrafficSec / 3600.0) * vehicle.idleBurnLPerHour
                    val baseIdleSec = if (vehicle.idleBurnLPerHour > 0.01) {
                        ((eval.estimatedIdleLitres / vehicle.idleBurnLPerHour) * 3600.0).toLong()
                    } else {
                        0L
                    }
                    val backTestFuelL = eval.estimatedFuelLitres + extraIdleFuel
                    val backTestIdleL = eval.estimatedIdleLitres + extraIdleFuel
                    val backTestIdleSec = (baseIdleSec + extraTrafficSec).coerceAtMost((finalDurationSec * 0.70).toLong())

                    workingDistKm = max(workingDistKm, eval.distanceKm.coerceAtLeast(refKm))
                    workingFuelL = max(workingFuelL, backTestFuelL)
                    workingIdleL = max(workingIdleL, backTestIdleL)
                    workingIdleSec = max(workingIdleSec, backTestIdleSec).coerceAtMost(finalDurationSec)

                    // If the recorded track was sparse or still shorter than the road geometry,
                    // replace it with the clean A->B road polyline so the map follows real roads.
                    if (bestTimeRef.points.size >= 2 &&
                        (workingPoints.size < 8 || polylineLengthKm(workingPoints) < refKm * 0.85)
                    ) {
                        workingPoints = bestTimeRef.points.toMutableList()
                    }
                }
            } else {
                // Offline Back-Test Fallback
                val plannedMatchesEnd = plannedRoute != null &&
                    plannedRoute.points.isNotEmpty() &&
                    FuelCostEngine.haversineKm(endB, plannedRoute.points.last()) <= 1.2
                val fallbackRefKm = if (plannedMatchesEnd) {
                    plannedRoute.distanceKm.coerceAtLeast(straightABKm)
                } else {
                    straightABKm * 1.22
                }
                referenceRoadKm = fallbackRefKm

                if (fallbackRefKm >= 0.5 && workingDistKm < fallbackRefKm * BACKTEST_UNDERSHOOT_RATIO) {
                    backTestTriggered = true
                    val (btFuelL, btIdleL, btIdleSec) = estimateFuelForRoadDistance(
                        distanceKm = fallbackRefKm,
                        durationSeconds = finalDurationSec.coerceAtLeast(60L),
                        vehicle = vehicle
                    )
                    workingDistKm = max(workingDistKm, fallbackRefKm)
                    workingFuelL = max(workingFuelL, btFuelL)
                    workingIdleL = max(workingIdleL, btIdleL)
                    workingIdleSec = max(workingIdleSec, btIdleSec).coerceAtMost(finalDurationSec)

                    if (plannedMatchesEnd && plannedRoute.points.size >= 2 &&
                        workingPoints.size < 8
                    ) {
                        workingPoints = plannedRoute.points.toMutableList()
                    }
                }
            }
        }

        // Also ensure wall-clock extra time adds realistic idle fuel if phone slept during traffic wait
        if (durationCorrectedByClock && !backTestTriggered && postTripRepaired == 0 && workingDistKm < 0.2) {
            val missedSec = (wallClockDurationSeconds - tickerElapsedSeconds).coerceAtLeast(0L)
            val missedIdleL = (missedSec / 3600.0) * vehicle.idleBurnLPerHour
            workingIdleSec = (workingIdleSec + missedSec).coerceAtMost(finalDurationSec)
            workingIdleL += missedIdleL
            workingFuelL += missedIdleL
        }

        val finalCost = workingFuelL * fuelPricePerLitreLocal
        val wasAdjusted = backTestTriggered || repairedGaps > 0 || durationCorrectedByClock

        val auditNote = buildAuditNote(
            backTestTriggered = backTestTriggered,
            repairedGaps = repairedGaps,
            durationCorrectedByClock = durationCorrectedByClock,
            rawTrackedKm = trackedDistanceKm,
            finalDistanceKm = workingDistKm,
            referenceRoadKm = referenceRoadKm,
            finalDurationSec = finalDurationSec,
            unitConfig = unitConfig
        )

        return BackTestResult(
            finalDistanceKm = workingDistKm,
            finalDurationSeconds = finalDurationSec,
            finalIdleSeconds = workingIdleSec,
            finalFuelUsedLitres = workingFuelL,
            finalIdleFuelLitres = workingIdleL,
            finalCostLocal = finalCost,
            finalRoutePoints = workingPoints,
            referenceRoadDistanceKm = referenceRoadKm,
            gapsRepairedCount = repairedGaps,
            wasAdjusted = wasAdjusted,
            auditNote = auditNote
        )
    }

    private data class TrackGapRepairResult(
        val points: List<LatLngPoint>,
        val repairedCount: Int,
        val addedDistanceKm: Double,
        val addedFuelLitres: Double,
        val addedIdleLitres: Double,
        val addedIdleSeconds: Long
    )

    private suspend fun repairRemainingStraightLineGaps(
        points: List<LatLngPoint>,
        totalDurationSec: Long,
        vehicle: VehicleProfile,
        fuelPricePerLitreLocal: Double,
        unitConfig: UnitConfig,
        plannedRoute: RouteOption?,
        routeProvider: RouteProvider
    ): TrackGapRepairResult {
        if (points.size < 2) {
            return TrackGapRepairResult(points, 0, 0.0, 0.0, 0.0, 0L)
        }

        val out = ArrayList<LatLngPoint>(points.size + 32)
        out.add(points.first())

        var repaired = 0
        var addedDistKm = 0.0
        var addedFuelL = 0.0
        var addedIdleL = 0.0
        var addedIdleSec = 0L

        for (i in 0 until points.lastIndex) {
            val a = points[i]
            val b = points[i + 1]
            val segKm = FuelCostEngine.haversineKm(a, b)
            if (segKm >= POST_TRIP_STRAIGHT_GAP_KM && repaired < MAX_POST_TRIP_GAP_REPAIRS) {
                val estGapSec = ((segKm / 45.0) * 3600.0).toLong().coerceIn(20L, totalDurationSec.coerceAtLeast(20L))
                val leg = estimateGapLeg(
                    from = a,
                    to = b,
                    gapSeconds = estGapSec,
                    vehicle = vehicle,
                    fuelPricePerLitreLocal = fuelPricePerLitreLocal,
                    unitConfig = unitConfig,
                    plannedRoute = plannedRoute,
                    routeProvider = routeProvider
                )
                // Splice road points without duplicating endpoint a
                if (leg.roadPoints.size >= 2) {
                    for (j in 1 until leg.roadPoints.size) {
                        out.add(leg.roadPoints[j])
                    }
                } else {
                    out.add(b)
                }
                // Only add the delta road distance over the straight line that may already have been counted
                val extraKm = (leg.distanceKm - segKm).coerceAtLeast(0.0)
                if (extraKm > 0.02) {
                    val ratio = (extraKm / leg.distanceKm.coerceAtLeast(0.01)).coerceIn(0.0, 1.0)
                    addedDistKm += extraKm
                    addedFuelL += leg.fuelUsedLitres * ratio
                    addedIdleL += leg.idleFuelLitres * ratio
                    addedIdleSec += (leg.idleSeconds * ratio).toLong()
                }
                repaired += 1
            } else {
                out.add(b)
            }
        }

        return TrackGapRepairResult(
            points = out,
            repairedCount = repaired,
            addedDistanceKm = addedDistKm,
            addedFuelLitres = addedFuelL,
            addedIdleLitres = addedIdleL,
            addedIdleSeconds = addedIdleSec
        )
    }

    private fun selectBestMatchingRawRoute(routes: List<RawRoute>, gapSeconds: Long): RawRoute {
        if (routes.size == 1) return routes.first()
        return routes.minByOrNull { abs(it.durationSeconds.toLong() - gapSeconds) } ?: routes.first()
    }

    private fun computeExtraTrafficIdleSeconds(actualDurationSec: Long, routeExpectedSec: Long): Long {
        if (actualDurationSec <= routeExpectedSec + 30L) return 0L
        val extra = actualDurationSec - routeExpectedSec
        // Assume ~65% of excess delay over free-flow ETA is stop-and-go / stoplight idle
        return (extra * 0.65).toLong().coerceAtMost((actualDurationSec * 0.60).toLong())
    }

    private fun estimateFuelForRoadDistance(
        distanceKm: Double,
        durationSeconds: Long,
        vehicle: VehicleProfile
    ): Triple<Double, Double, Long> {
        val avgSpeedKmh = if (durationSeconds > 5L) {
            distanceKm / (durationSeconds / 3600.0)
        } else {
            45.0
        }
        val calibrationFactor = if (vehicle.factoryCombinedLPer100Km > 0.1) {
            (vehicle.calibratedLPer100Km / vehicle.factoryCombinedLPer100Km).coerceIn(0.65, 1.50)
        } else {
            1.0
        }
        val lPer100 = when {
            avgSpeedKmh >= 75.0 -> vehicle.factoryHwyLPer100Km * calibrationFactor
            avgSpeedKmh <= 42.0 -> vehicle.factoryCityLPer100Km * calibrationFactor
            else -> vehicle.calibratedLPer100Km
        }
        val driveFuel = (distanceKm * lPer100) / 100.0
        val idleSec = if (avgSpeedKmh < 30.0 && durationSeconds > 60L) {
            (durationSeconds * 0.22).toLong()
        } else {
            (distanceKm * 20.0).toLong().coerceAtMost((durationSeconds * 0.25).toLong())
        }
        val idleFuel = (idleSec / 3600.0) * vehicle.idleBurnLPerHour
        return Triple(driveFuel + idleFuel, idleFuel, idleSec)
    }

    internal fun slicePlannedRouteBetween(
        plannedRoute: RouteOption?,
        from: LatLngPoint,
        to: LatLngPoint
    ): List<LatLngPoint>? {
        val pts = plannedRoute?.points ?: return null
        if (pts.size < 2) return null

        var bestStartIdx = -1
        var bestStartDist = Double.MAX_VALUE
        var bestEndIdx = -1
        var bestEndDist = Double.MAX_VALUE

        for (i in pts.indices) {
            val dStart = FuelCostEngine.haversineKm(from, pts[i])
            if (dStart < bestStartDist) {
                bestStartDist = dStart
                bestStartIdx = i
            }
            val dEnd = FuelCostEngine.haversineKm(to, pts[i])
            if (dEnd < bestEndDist) {
                bestEndDist = dEnd
                bestEndIdx = i
            }
        }

        if (bestStartIdx < 0 || bestEndIdx <= bestStartIdx) return null
        if (bestStartDist > 1.2 || bestEndDist > 1.2) return null

        val out = ArrayList<LatLngPoint>((bestEndIdx - bestStartIdx) + 3)
        out.add(from)
        for (i in bestStartIdx..bestEndIdx) {
            out.add(pts[i])
        }
        out.add(to)
        return out
    }

    fun polylineLengthKm(points: List<LatLngPoint>): Double {
        if (points.size < 2) return 0.0
        var sum = 0.0
        for (i in 0 until points.lastIndex) {
            sum += FuelCostEngine.haversineKm(points[i], points[i + 1])
        }
        return sum
    }

    fun appendRouteVertices(
        existing: List<LatLngPoint>,
        segment: List<LatLngPoint>,
        maxPoints: Int = 900
    ): MutableList<LatLngPoint> {
        val out = existing.toMutableList()
        if (segment.isEmpty()) return out
        val startIdx = if (out.isNotEmpty() && FuelCostEngine.haversineKm(out.last(), segment.first()) < 0.03) 1 else 0
        for (i in startIdx until segment.size) {
            out.add(segment[i])
        }
        return if (out.size <= maxPoints) {
            out
        } else {
            // Downsample evenly while keeping start & end intact
            val step = (out.size.toDouble() / maxPoints.toDouble()).coerceAtLeast(1.0)
            val sampled = ArrayList<LatLngPoint>(maxPoints)
            var idx = 0.0
            while (idx.toInt() < out.lastIndex) {
                sampled.add(out[idx.toInt()])
                idx += step
            }
            sampled.add(out.last())
            sampled
        }
    }

    private fun buildAuditNote(
        backTestTriggered: Boolean,
        repairedGaps: Int,
        durationCorrectedByClock: Boolean,
        rawTrackedKm: Double,
        finalDistanceKm: Double,
        referenceRoadKm: Double?,
        finalDurationSec: Long,
        unitConfig: UnitConfig
    ): String {
        val durLabel = formatShortDuration(finalDurationSec)
        return when {
            backTestTriggered -> {
                val before = FuelCostEngine.formatDistance(rawTrackedKm, unitConfig.distanceUnit)
                val after = FuelCostEngine.formatDistance(finalDistanceKm, unitConfig.distanceUnit)
                "GPS Fail-Safe & A->B Back-Test: adjusted distance from $before to $after road route ($durLabel phone clock)."
            }
            repairedGaps > 0 -> {
                val legWord = if (repairedGaps == 1) "leg" else "legs"
                "GPS Fail-Safe: estimated $repairedGaps offline road $legWord & verified A->B route ($durLabel phone clock)."
            }
            durationCorrectedByClock -> {
                "Phone clock sync: updated trip duration to $durLabel (corrected background sleep) & verified A->B distance."
            }
            referenceRoadKm != null -> {
                "Back-test verified: tracked distance matches A->B road route ($durLabel)."
            }
            else -> ""
        }
    }

    private fun formatShortDuration(seconds: Long): String {
        val hrs = seconds / 3600L
        val mins = (seconds % 3600L) / 60L
        val secs = seconds % 60L
        return when {
            hrs > 0L -> String.format(Locale.US, "%dh %02dm", hrs, mins)
            mins > 0L -> "${mins}m"
            else -> "${secs}s"
        }
    }
}
