package com.example.domain.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

data class LatLngPoint(
    val lat: Double,
    val lon: Double
) {
    companion object {
        // Initial PoC baseline fallback: Downtown Toronto (Union Station / CN Tower)
        val TORONTO_BASELINE = LatLngPoint(43.6532, -79.3832)
    }
}

enum class RegionProfileId(val label: String) {
    CA_METRIC("Canada (Metric • CAD)"),
    US_IMPERIAL("USA (Imperial • USD)"),
    GLOBAL_CUSTOM("Global Traveler (Custom)")
}

enum class DistanceUnit(val shortLabel: String) {
    KM("km"),
    MILES("mi")
}

enum class EfficiencyUnit(val shortLabel: String) {
    L_PER_100KM("L/100km"),
    MPG_US("MPG"),
    KM_PER_L("km/L")
}

enum class FuelVolumeUnit(val shortLabel: String) {
    LITRE("L"),
    US_GALLON("gal")
}

enum class FuelGrade(val displayName: String, val shortLabel: String) {
    REGULAR("Regular 87", "87 Reg"),
    MID_GRADE("Mid-Grade 89", "89 Mid"),
    PREMIUM("Premium 91+", "91+ Prem"),
    DIESEL("Diesel", "Diesel"),
    HYBRID("Hybrid / Regular", "87 Reg");

    companion object {
        val PUMP_GRADES: List<FuelGrade> = listOf(REGULAR, MID_GRADE, PREMIUM, DIESEL)
    }
}

enum class StationSearchScope(val label: String) {
    CURRENT_LOCATION("Current Location"),
    DESTINATION("Destination"),
    CUSTOM_LOCATION("Select Location")
}

enum class RoutePriority(val displayName: String) {
    CHEAPEST("Lowest Fuel Cost"),
    BALANCED("Balanced Cost & Time"),
    FASTEST("Fastest ETA")
}

enum class VehicleRole(val displayName: String) {
    PERSONAL("My Vehicle"),
    TAXI_REFERENCE("Taxi / Rideshare Estimate")
}

enum class CalibrationSource {
    AI_PHOTO_SCAN,
    MANUAL
}

enum class AccountType(val displayName: String, val promptLabel: String) {
    INDIVIDUAL("Individual", "an Individual"),
    BUSINESS_GROUP("Business / Group", "a business/group")
}

data class RoadPreferences(
    val avoidTolls: Boolean = false,
    val avoidHighways: Boolean = false,
    val avoidFerries: Boolean = false
) {
    fun hasAnyAvoidance(): Boolean = avoidTolls || avoidHighways || avoidFerries

    fun activeLabels(): List<String> = buildList {
        if (avoidTolls) add("No Tolls")
        if (avoidHighways) add("No Highways")
        if (avoidFerries) add("No Ferries")
    }

    fun summaryText(): String = activeLabels().joinToString(" • ")

    fun osrmExcludes(): List<String> = buildList {
        if (avoidTolls) add("toll")
        if (avoidHighways) add("motorway")
        if (avoidFerries) add("ferry")
    }
}

enum class TripScheduleMode(val displayName: String) {
    LEAVE_NOW("Leave Now"),
    DEPART_AT("Depart At"),
    ARRIVE_BY("Arrive By")
}

data class TripScheduleConfig(
    val mode: TripScheduleMode = TripScheduleMode.LEAVE_NOW,
    val targetEpochMs: Long? = null
)

enum class LiveNavigationViewMode(val label: String, val targetZoom: Double) {
    OVERVIEW("Overview", 14.2),
    ZOOMED_FOLLOW("Zoomed", 17.6),
    GYRO_ROTATE("Gyro Nav", 17.6)
}

enum class CompassRotationMode(val label: String) {
    NORTH_UP("North Up"),
    GYRO_AUTO("Gyro Auto-Rotate"),
    COURSE_UP("Course Up (GPS)")
}

data class UnitConfig(
    val regionProfileId: RegionProfileId = RegionProfileId.CA_METRIC,
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
    val efficiencyUnit: EfficiencyUnit = EfficiencyUnit.L_PER_100KM,
    val fuelVolumeUnit: FuelVolumeUnit = FuelVolumeUnit.LITRE,
    val currencyCode: String = "CAD",
    val currencySymbol: String = "$",
    val defaultFuelPricePerLitreLocal: Double = 1.559
) {
    companion object {
        val CANADA_METRIC = UnitConfig(
            regionProfileId = RegionProfileId.CA_METRIC,
            distanceUnit = DistanceUnit.KM,
            efficiencyUnit = EfficiencyUnit.L_PER_100KM,
            fuelVolumeUnit = FuelVolumeUnit.LITRE,
            currencyCode = "CAD",
            currencySymbol = "$",
            defaultFuelPricePerLitreLocal = 1.559
        )

        val USA_IMPERIAL = UnitConfig(
            regionProfileId = RegionProfileId.US_IMPERIAL,
            distanceUnit = DistanceUnit.MILES,
            efficiencyUnit = EfficiencyUnit.MPG_US,
            fuelVolumeUnit = FuelVolumeUnit.US_GALLON,
            currencyCode = "USD",
            currencySymbol = "$",
            // ~$3.45/gal -> ~$0.911/L
            defaultFuelPricePerLitreLocal = 0.911
        )

        val GLOBAL_PRESETS: List<Pair<String, UnitConfig>> = listOf(
            "Toronto / Canada (CAD)" to CANADA_METRIC,
            "United States (USD)" to USA_IMPERIAL,
            "Eurozone (EUR)" to UnitConfig(
                RegionProfileId.GLOBAL_CUSTOM,
                DistanceUnit.KM,
                EfficiencyUnit.L_PER_100KM,
                FuelVolumeUnit.LITRE,
                "EUR",
                "€",
                1.78
            ),
            "United Kingdom (GBP)" to UnitConfig(
                RegionProfileId.GLOBAL_CUSTOM,
                DistanceUnit.MILES,
                EfficiencyUnit.L_PER_100KM,
                FuelVolumeUnit.LITRE,
                "GBP",
                "£",
                1.42
            ),
            "Mexico (MXN)" to UnitConfig(
                RegionProfileId.GLOBAL_CUSTOM,
                DistanceUnit.KM,
                EfficiencyUnit.KM_PER_L,
                FuelVolumeUnit.LITRE,
                "MXN",
                "MX$",
                24.20
            ),
            "Japan (JPY)" to UnitConfig(
                RegionProfileId.GLOBAL_CUSTOM,
                DistanceUnit.KM,
                EfficiencyUnit.KM_PER_L,
                FuelVolumeUnit.LITRE,
                "JPY",
                "¥",
                175.0
            )
        )
    }
}

@Keep
@IgnoreExtraProperties
data class VehicleProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val year: Long = 2022L,
    val make: String = "Honda",
    val model: String = "Civic",
    val trim: String = "2.0L CVT",
    val nickname: String = "",
    val vehicleRole: String = VehicleRole.PERSONAL.name,
    val fuelType: String = FuelGrade.REGULAR.name,
    val factoryCityLPer100Km: Double = 7.8,
    val factoryHwyLPer100Km: Double = 6.0,
    val factoryCombinedLPer100Km: Double = 7.0,
    val calibratedLPer100Km: Double = 7.0,
    val idleBurnLPerHour: Double = 0.75,
    val lastOdometerKm: Double = 0.0,
    val primary: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val displayTitle: String
        get() = nickname.trim().ifBlank { "$year $make $model".trim() }

    val modelTitle: String
        get() = "$year $make $model".trim()

    val shortBadgeLabel: String
        get() = nickname.trim().ifBlank { model.ifBlank { make } }

    val roleEnum: VehicleRole
        get() = enumValues<VehicleRole>().firstOrNull { it.name == vehicleRole } ?: VehicleRole.PERSONAL

    val fuelGradeEnum: FuelGrade
        get() = enumValues<FuelGrade>().firstOrNull { it.name == fuelType } ?: FuelGrade.REGULAR
}

@Keep
@IgnoreExtraProperties
data class TripRecord(
    @DocumentId val id: String = "",
    val tripNumber: Long = 0L,
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val userId: String = "",
    val vehicleId: String = "",
    val vehicleLabel: String = "",
    val originLabel: String = "",
    val destinationLabel: String = "",
    val distanceKm: Double = 0.0,
    val durationSeconds: Long = 0L,
    val idleSeconds: Long = 0L,
    val fuelUsedLitres: Double = 0.0,
    val idleFuelLitres: Double = 0.0,
    val fuelPricePerLitreLocal: Double = 0.0,
    val currencyCode: String = "CAD",
    val totalCostLocal: Double = 0.0,
    val effectiveLPer100Km: Double = 0.0,
    val plannedRouteLabel: String = "",
    val estimatedDistanceKm: Double? = null,
    val estimatedDurationSeconds: Long? = null,
    val estimatedCostLocal: Double? = null,
    val routePointsEncoded: String = "",
    val createdAtEpochMs: Long = 0L,
    val startedAtEpochMs: Long = 0L,
    val endedAtEpochMs: Long = 0L,
    val plannedDepartureEpochMs: Long? = null,
    val plannedArrivalEpochMs: Long? = null,
    val failSafeNote: String = "",
    val wasFailSafeAdjusted: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val effectiveTimestampMs: Long
        get() = when {
            createdAtEpochMs > 0L -> createdAtEpochMs
            endedAtEpochMs > 0L -> endedAtEpochMs
            createdAt != null -> createdAt.toDate().time
            else -> 0L
        }

    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 3
    }
}

@Keep
@IgnoreExtraProperties
data class FillUpCalibration(
    @DocumentId val id: String = "",
    val userId: String = "",
    val vehicleId: String = "",
    val odometerKm: Double = 0.0,
    val litres: Double = 0.0,
    val pricePerLitreLocal: Double = 0.0,
    val currencyCode: String = "CAD",
    val totalPaidLocal: Double = 0.0,
    val stationName: String = "",
    val normalizedStationBrand: String = "",
    val computedLPer100Km: Double = 0.0,
    val source: String = CalibrationSource.MANUAL.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FuelReceipt(
    @DocumentId val id: String = "",
    val userId: String = "",
    val stationName: String = "",
    val normalizedStationBrand: String = "",
    val pricePerLitreLocal: Double = 0.0,
    val displayUnitPrice: Double = 0.0,
    val volumeUnit: String = FuelVolumeUnit.LITRE.name,
    val fuelVolumeLitres: Double? = null,
    val totalPaidLocal: Double? = null,
    val currencyCode: String = "CAD",
    val receiptDateEpochMs: Long = 0L,
    val appliedFromEpochMs: Long? = null,
    val appliedToEpochMs: Long? = null,
    val appliedTripCount: Int = 0,
    val source: String = CalibrationSource.AI_PHOTO_SCAN.name,
    val notes: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val volumeUnitEnum: FuelVolumeUnit
        get() = enumValues<FuelVolumeUnit>().firstOrNull { it.name == volumeUnit } ?: FuelVolumeUnit.LITRE

    val effectiveReceiptDateMs: Long
        get() = when {
            receiptDateEpochMs > 0L -> receiptDateEpochMs
            createdAt != null -> createdAt.toDate().time
            else -> 0L
        }
}

@Keep
@IgnoreExtraProperties
data class SavedRoute(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val originLabel: String = "",
    val originLat: Double = 0.0,
    val originLon: Double = 0.0,
    val destinationLabel: String = "",
    val destinationLat: Double = 0.0,
    val destinationLon: Double = 0.0,
    val avoidTolls: Boolean = false,
    val avoidHighways: Boolean = false,
    val avoidFerries: Boolean = false,
    val createdAtEpochMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val originPoint: LatLngPoint
        get() = LatLngPoint(originLat, originLon)

    val destinationPoint: LatLngPoint
        get() = LatLngPoint(destinationLat, destinationLon)

    val roadPreferences: RoadPreferences
        get() = RoadPreferences(
            avoidTolls = avoidTolls,
            avoidHighways = avoidHighways,
            avoidFerries = avoidFerries
        )

    val displayTitle: String
        get() = name.trim().ifBlank { "$originLabel -> $destinationLabel" }
}

@Keep
@IgnoreExtraProperties
data class UserPreferences(
    @DocumentId val id: String = "profile",
    val userId: String = "",
    val accountType: String = AccountType.INDIVIDUAL.name,
    val regionProfileId: String = RegionProfileId.CA_METRIC.name,
    val distanceUnit: String = DistanceUnit.KM.name,
    val efficiencyUnit: String = EfficiencyUnit.L_PER_100KM.name,
    val fuelVolumeUnit: String = FuelVolumeUnit.LITRE.name,
    val currencyCode: String = "CAD",
    val currencySymbol: String = "$",
    val defaultFuelPricePerLitreLocal: Double = 1.559,
    val preferredFuelGrade: String = FuelGrade.REGULAR.name,
    val routePriority: String = RoutePriority.CHEAPEST.name,
    val avoidTolls: Boolean = false,
    val avoidHighways: Boolean = false,
    val avoidFerries: Boolean = false,
    val pinnedStationBrands: List<String> = emptyList(),
    val brandFillCounts: Map<String, Long> = emptyMap(),
    val restrictToPreferredBrands: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toUnitConfig(): UnitConfig = UnitConfig(
        regionProfileId = enumValues<RegionProfileId>().firstOrNull { it.name == regionProfileId } ?: RegionProfileId.CA_METRIC,
        distanceUnit = enumValues<DistanceUnit>().firstOrNull { it.name == distanceUnit } ?: DistanceUnit.KM,
        efficiencyUnit = enumValues<EfficiencyUnit>().firstOrNull { it.name == efficiencyUnit } ?: EfficiencyUnit.L_PER_100KM,
        fuelVolumeUnit = enumValues<FuelVolumeUnit>().firstOrNull { it.name == fuelVolumeUnit } ?: FuelVolumeUnit.LITRE,
        currencyCode = currencyCode.ifBlank { "CAD" },
        currencySymbol = currencySymbol.ifBlank { "$" },
        defaultFuelPricePerLitreLocal = if (defaultFuelPricePerLitreLocal > 0.0) defaultFuelPricePerLitreLocal else 1.559
    )

    val accountTypeEnum: AccountType
        get() = enumValues<AccountType>().firstOrNull { it.name == accountType } ?: AccountType.INDIVIDUAL

    val roadPreferences: RoadPreferences
        get() = RoadPreferences(
            avoidTolls = avoidTolls,
            avoidHighways = avoidHighways,
            avoidFerries = avoidFerries
        )

    val fuelGradeEnum: FuelGrade
        get() = enumValues<FuelGrade>().firstOrNull { it.name == preferredFuelGrade } ?: FuelGrade.REGULAR

    val routePriorityEnum: RoutePriority
        get() = enumValues<RoutePriority>().firstOrNull { it.name == routePriority } ?: RoutePriority.CHEAPEST
}

data class RawRoute(
    val routeId: String,
    val label: String,
    val points: List<LatLngPoint>,
    val distanceMeters: Int,
    val durationSeconds: Int,
    val trafficDelaySeconds: Int,
    val highwayFraction: Double,
    val providerTag: String
)

data class RouteOption(
    val routeId: String,
    val label: String,
    val points: List<LatLngPoint>,
    val distanceKm: Double,
    val durationMinutes: Int,
    val trafficDelayMinutes: Int,
    val estimatedFuelLitres: Double,
    val estimatedIdleLitres: Double,
    val estimatedCostLocal: Double,
    val estimatedIdleCostLocal: Double,
    val fuelPricePerLitreLocal: Double,
    val currencyCode: String,
    val currencySymbol: String,
    val isCheapest: Boolean = false,
    val isFastest: Boolean = false,
    val deltaCostVsFastestLocal: Double = 0.0,
    val deltaMinutesVsFastest: Int = 0,
    val providerTag: String = "OSRM",
    val estimatedDepartureEpochMs: Long? = null,
    val estimatedArrivalEpochMs: Long? = null,
    val avoidsSummary: String = ""
)

data class PlaceSuggestion(
    val id: String,
    val title: String,
    val subtitle: String,
    val point: LatLngPoint
)

data class FuelStationQuote(
    val stationId: String,
    val stationName: String,
    val normalizedBrand: String,
    val pricePerLitreLocal: Double,
    val currencyCode: String,
    val point: LatLngPoint,
    val updatedHint: String,
    val isPreferredBrand: Boolean = false,
    val isLiveApiPrice: Boolean = false,
    val distanceFromSearchKm: Double? = null,
    val addressSubtitle: String = ""
)

data class VehicleOptionSummary(
    val vehicleId: String,
    val label: String
)

data class VehicleSpecResult(
    val year: Long,
    val make: String,
    val model: String,
    val trim: String,
    val fuelType: FuelGrade,
    val cityLPer100Km: Double,
    val highwayLPer100Km: Double,
    val combinedLPer100Km: Double,
    val idleBurnLPerHour: Double
)

data class ExtractedReceiptData(
    val odometerValue: Double? = null,
    val odometerUnit: String = "KM",
    val fuelVolume: Double? = null,
    val fuelVolumeUnit: String = "LITRE",
    val pricePerUnit: Double? = null,
    val totalPaid: Double? = null,
    val stationName: String = "",
    val currencyCode: String = "CAD",
    val receiptDateIso: String = "",
    val notes: String = ""
)

data class LiveTripState(
    val isActive: Boolean = false,
    val isPaused: Boolean = false,
    val originLabel: String = "Current Location",
    val destinationLabel: String = "",
    val plannedRoute: RouteOption? = null,
    val startedAtEpochMs: Long = 0L,
    val totalPausedMs: Long = 0L,
    val pausedAtEpochMs: Long? = null,
    val lastGpsFixEpochMs: Long = 0L,
    val isGpsSignalLost: Boolean = false,
    val isHealingGap: Boolean = false,
    val isFinalizingTrip: Boolean = false,
    val repairedGapCount: Int = 0,
    val estimatedGapDistanceKm: Double = 0.0,
    val tickerElapsedSeconds: Long = 0L,
    val elapsedSeconds: Long = 0L,
    val idleSeconds: Long = 0L,
    val distanceKm: Double = 0.0,
    val currentSpeedKmh: Double = 0.0,
    val isCurrentlyIdling: Boolean = false,
    val fuelUsedLitres: Double = 0.0,
    val idleFuelLitres: Double = 0.0,
    val costLocal: Double = 0.0,
    val idleCostLocal: Double = 0.0,
    val scheduledDepartureEpochMs: Long? = null,
    val scheduledArrivalEpochMs: Long? = null,
    val breadcrumbs: List<LatLngPoint> = emptyList()
)

data class LocationFix(
    val point: LatLngPoint,
    val speedMetersPerSecond: Float,
    val accuracyMeters: Float,
    val timestampMs: Long,
    val bearingDegrees: Float? = null
)

data class LearnedBrandSuggestion(
    val brand: String,
    val fillCount: Long
)
