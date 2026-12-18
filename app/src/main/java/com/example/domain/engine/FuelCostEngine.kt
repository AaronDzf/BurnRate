package com.example.domain.engine

import com.example.domain.model.DistanceUnit
import com.example.domain.model.EfficiencyUnit
import com.example.domain.model.FuelVolumeUnit
import com.example.domain.model.LatLngPoint
import com.example.domain.model.RawRoute
import com.example.domain.model.RoadPreferences
import com.example.domain.model.RouteOption
import com.example.domain.model.TripScheduleConfig
import com.example.domain.model.TripScheduleMode
import com.example.domain.model.UnitConfig
import com.example.domain.model.VehicleProfile
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object FuelCostEngine {
    private const val MPG_TO_L100_FACTOR = 235.214583
    const val LITRES_PER_US_GALLON = 3.785411784
    const val KM_PER_MILE = 1.609344
    const val IDLE_SPEED_THRESHOLD_KMH = 5.0

    fun mpgToLPer100Km(mpg: Double): Double {
        if (mpg <= 0.1) return 8.5
        return (MPG_TO_L100_FACTOR / mpg).coerceIn(1.5, 45.0)
    }

    fun lPer100KmToMpg(lPer100Km: Double): Double {
        if (lPer100Km <= 0.1) return 30.0
        return MPG_TO_L100_FACTOR / lPer100Km
    }

    fun lPer100KmToKmPerL(lPer100Km: Double): Double {
        if (lPer100Km <= 0.1) return 12.0
        return 100.0 / lPer100Km
    }

    fun pricePerLitreToDisplayUnit(pricePerLitre: Double, volumeUnit: FuelVolumeUnit): Double {
        return when (volumeUnit) {
            FuelVolumeUnit.LITRE -> pricePerLitre
            FuelVolumeUnit.US_GALLON -> pricePerLitre * LITRES_PER_US_GALLON
        }
    }

    fun displayUnitPriceToPerLitre(displayPrice: Double, volumeUnit: FuelVolumeUnit): Double {
        return when (volumeUnit) {
            FuelVolumeUnit.LITRE -> displayPrice
            FuelVolumeUnit.US_GALLON -> displayPrice / LITRES_PER_US_GALLON
        }
    }

    fun formatCurrency(amount: Double, config: UnitConfig): String {
        val decimals = if (config.currencyCode == "JPY") 0 else 2
        return "${config.currencySymbol}${String.format(Locale.US, "%.${decimals}f", amount)}"
    }

    fun formatFuelUnitPrice(pricePerLitre: Double, config: UnitConfig): String {
        val unitPrice = pricePerLitreToDisplayUnit(pricePerLitre, config.fuelVolumeUnit)
        val decimals = when {
            config.currencyCode == "JPY" -> 0
            config.fuelVolumeUnit == FuelVolumeUnit.LITRE -> 3
            else -> 2
        }
        return "${config.currencySymbol}${String.format(Locale.US, "%.${decimals}f", unitPrice)}/${config.fuelVolumeUnit.shortLabel} ${config.currencyCode}"
    }

    fun formatDistance(distanceKm: Double, unit: DistanceUnit): String {
        val value = when (unit) {
            DistanceUnit.KM -> distanceKm
            DistanceUnit.MILES -> distanceKm / KM_PER_MILE
        }
        return String.format(Locale.US, "%.1f %s", value, unit.shortLabel)
    }

    fun formatEfficiency(lPer100Km: Double, unit: EfficiencyUnit): String {
        return when (unit) {
            EfficiencyUnit.L_PER_100KM -> String.format(Locale.US, "%.1f L/100km", lPer100Km)
            EfficiencyUnit.MPG_US -> String.format(Locale.US, "%.1f MPG", lPer100KmToMpg(lPer100Km))
            EfficiencyUnit.KM_PER_L -> String.format(Locale.US, "%.1f km/L", lPer100KmToKmPerL(lPer100Km))
        }
    }

    fun formatVolume(litres: Double, unit: FuelVolumeUnit): String {
        val value = when (unit) {
            FuelVolumeUnit.LITRE -> litres
            FuelVolumeUnit.US_GALLON -> litres / LITRES_PER_US_GALLON
        }
        return String.format(Locale.US, "%.2f %s", value, unit.shortLabel)
    }

    fun formatSpeed(speedKmh: Double, unit: DistanceUnit): String {
        val value = when (unit) {
            DistanceUnit.KM -> speedKmh
            DistanceUnit.MILES -> speedKmh / KM_PER_MILE
        }
        return "${value.roundToInt()} ${if (unit == DistanceUnit.KM) "km/h" else "mph"}"
    }

    fun computeScheduleTimes(
        schedule: TripScheduleConfig,
        durationMinutes: Int,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Pair<Long, Long> {
        val durMs = max(1, durationMinutes) * 60_000L
        return when (schedule.mode) {
            TripScheduleMode.LEAVE_NOW -> nowEpochMs to (nowEpochMs + durMs)
            TripScheduleMode.DEPART_AT -> {
                val depart = schedule.targetEpochMs ?: nowEpochMs
                depart to (depart + durMs)
            }
            TripScheduleMode.ARRIVE_BY -> {
                val arrive = schedule.targetEpochMs ?: (nowEpochMs + durMs)
                (arrive - durMs) to arrive
            }
        }
    }

    /**
     * Dynamic Route Fuel & Cost Equation:
     * Fuel(L) = HighwayFuel + CityFuel + IdleFuel
     * - Scales factory city & highway L/100km by the vehicle's learned calibration multiplier.
     * - Adds idle fuel burn for both live traffic delays and urban stop-light crawl intervals.
     */
    fun evaluateRoutes(
        rawRoutes: List<RawRoute>,
        vehicle: VehicleProfile,
        fuelPricePerLitreLocal: Double,
        config: UnitConfig,
        roadPreferences: RoadPreferences = RoadPreferences(),
        scheduleConfig: TripScheduleConfig = TripScheduleConfig(),
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<RouteOption> {
        if (rawRoutes.isEmpty()) return emptyList()

        val calibrationFactor = if (vehicle.factoryCombinedLPer100Km > 0.1) {
            (vehicle.calibratedLPer100Km / vehicle.factoryCombinedLPer100Km).coerceIn(0.65, 1.50)
        } else {
            1.0
        }
        val effectiveCityL100 = vehicle.factoryCityLPer100Km * calibrationFactor
        val effectiveHwyL100 = vehicle.factoryHwyLPer100Km * calibrationFactor
        val avoidsText = roadPreferences.summaryText()

        val evaluated = rawRoutes.map { raw ->
            val distanceKm = raw.distanceMeters / 1000.0
            val durationMin = max(1, (raw.durationSeconds / 60.0).roundToInt())
            val hwyFrac = raw.highwayFraction.coerceIn(0.0, 1.0)
            val cityFrac = 1.0 - hwyFrac

            val hwyKm = distanceKm * hwyFrac
            val cityKm = distanceKm * cityFrac

            val drivingFuelLitres = (hwyKm * effectiveHwyL100 / 100.0) + (cityKm * effectiveCityL100 / 100.0)

            // Estimate stop-light / congestion idle time:
            // Explicit traffic delay + estimated urban intersection wait (~0.45 min/km on city streets)
            val estimatedSignalStopMin = cityKm * 0.45
            val liveTrafficWaitMin = raw.trafficDelaySeconds / 60.0
            // When OSRM doesn't supply explicit traffic delay, infer congestion crawl if avg speed < 35 km/h
            val avgSpeedKmh = if (raw.durationSeconds > 0) (distanceKm / (raw.durationSeconds / 3600.0)) else 40.0
            val inferredCrawlMin = if (raw.trafficDelaySeconds == 0 && avgSpeedKmh < 32.0) {
                (durationMin * 0.18).coerceAtMost(25.0)
            } else {
                0.0
            }

            val totalIdleMin = (liveTrafficWaitMin + estimatedSignalStopMin + inferredCrawlMin)
                .coerceAtMost(durationMin * 0.65)
            val idleFuelLitres = (totalIdleMin / 60.0) * vehicle.idleBurnLPerHour
            val totalFuelLitres = drivingFuelLitres + idleFuelLitres

            val totalCost = totalFuelLitres * fuelPricePerLitreLocal
            val idleCost = idleFuelLitres * fuelPricePerLitreLocal
            val (departEpochMs, arriveEpochMs) = computeScheduleTimes(
                schedule = scheduleConfig,
                durationMinutes = durationMin,
                nowEpochMs = nowEpochMs
            )

            RouteOption(
                routeId = raw.routeId,
                label = raw.label,
                points = raw.points,
                distanceKm = distanceKm,
                durationMinutes = durationMin,
                trafficDelayMinutes = (liveTrafficWaitMin + inferredCrawlMin).roundToInt(),
                estimatedFuelLitres = totalFuelLitres,
                estimatedIdleLitres = idleFuelLitres,
                estimatedCostLocal = totalCost,
                estimatedIdleCostLocal = idleCost,
                fuelPricePerLitreLocal = fuelPricePerLitreLocal,
                currencyCode = config.currencyCode,
                currencySymbol = config.currencySymbol,
                providerTag = raw.providerTag,
                estimatedDepartureEpochMs = departEpochMs,
                estimatedArrivalEpochMs = arriveEpochMs,
                avoidsSummary = avoidsText
            )
        }

        val fastest = evaluated.minByOrNull { it.durationMinutes }
        val cheapest = evaluated.minByOrNull { it.estimatedCostLocal }

        return evaluated.map { opt ->
            opt.copy(
                isFastest = opt.routeId == fastest?.routeId,
                isCheapest = opt.routeId == cheapest?.routeId,
                deltaCostVsFastestLocal = opt.estimatedCostLocal - (fastest?.estimatedCostLocal ?: opt.estimatedCostLocal),
                deltaMinutesVsFastest = opt.durationMinutes - (fastest?.durationMinutes ?: opt.durationMinutes)
            )
        }
    }

    /**
     * Computes incremental distance & fuel burn for a live GPS tick.
     * When moving (> 5 km/h), fuel blends city/hwy L/100km dynamically by instantaneous speed.
     * When stopped/creeping (<= 5 km/h), engine burns fuel at vehicle.idleBurnLPerHour.
     */
    fun calculateIncrementalFuelBurnLitres(
        deltaKm: Double,
        deltaSeconds: Double,
        speedKmh: Double,
        vehicle: VehicleProfile
    ): Pair<Double, Double> {
        val calibrationFactor = if (vehicle.factoryCombinedLPer100Km > 0.1) {
            (vehicle.calibratedLPer100Km / vehicle.factoryCombinedLPer100Km).coerceIn(0.65, 1.50)
        } else {
            1.0
        }

        return if (speedKmh <= IDLE_SPEED_THRESHOLD_KMH || deltaKm < 0.002) {
            val idleLitres = (deltaSeconds / 3600.0) * vehicle.idleBurnLPerHour
            idleLitres to idleLitres
        } else {
            val blendedLPer100Km = if (speedKmh >= 70.0) {
                vehicle.factoryHwyLPer100Km * calibrationFactor
            } else {
                vehicle.factoryCityLPer100Km * calibrationFactor
            }
            val moveLitres = (deltaKm * blendedLPer100Km) / 100.0
            moveLitres to 0.0
        }
    }

    fun haversineKm(a: LatLngPoint, b: LatLngPoint): Double {
        val r = 6371.0
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(h), sqrt(1 - h))
        return r * c
    }
}
