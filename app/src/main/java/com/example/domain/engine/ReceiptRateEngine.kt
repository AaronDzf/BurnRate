package com.example.domain.engine

import com.example.domain.model.FuelReceipt
import com.example.domain.model.FuelVolumeUnit
import com.example.domain.model.TripRecord
import com.example.domain.model.UnitConfig
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class ReceiptDateRangePreview(
    val matchingTrips: List<TripRecord>,
    val updatedTrips: List<TripRecord>,
    val previousTotalCost: Double,
    val updatedTotalCost: Double,
    val costDelta: Double
)

/**
 * Pure domain logic for normalizing OCR gas receipt unit prices across regions,
 * converting UTC Material DatePicker/DateRangePicker values into local calendar bounds,
 * and recalculating trip history costs using actual fill-up receipt fuel rates.
 */
object ReceiptRateEngine {

    private val DECIMAL_CENTS_CURRENCIES = setOf("CAD", "USD", "EUR", "GBP", "AUD", "NZD", "CHF")

    /**
     * Normalizes an OCR or user-entered fuel unit price into (pricePerLitreLocal, displayUnitPrice).
     * Automatically converts cents-per-litre readings (e.g. 155.9 c/L in Canada -> $1.559/L)
     * and converts US gallons to per-litre internally.
     */
    fun normalizeOcrUnitPriceToPerLitre(
        rawPrice: Double,
        volumeUnit: FuelVolumeUnit,
        currencyCode: String
    ): Pair<Double, Double> {
        if (!rawPrice.isFinite() || rawPrice <= 0.0) return 0.0 to 0.0
        val upperCurrency = currencyCode.uppercase(Locale.US)
        val normalizedDisplay = when {
            volumeUnit == FuelVolumeUnit.LITRE &&
                upperCurrency in DECIMAL_CENTS_CURRENCIES &&
                rawPrice in 50.0..499.9 -> rawPrice / 100.0
            volumeUnit == FuelVolumeUnit.US_GALLON &&
                upperCurrency in DECIMAL_CENTS_CURRENCIES &&
                rawPrice in 150.0..999.9 -> rawPrice / 100.0
            else -> rawPrice
        }
        val perLitre = FuelCostEngine.displayUnitPriceToPerLitre(normalizedDisplay, volumeUnit)
        return perLitre to normalizedDisplay
    }

    /**
     * Parses an OCR ISO date string ("YYYY-MM-DD") to local noon (12:00:00) so timezone
     * offsets never shift the calendar day backward or forward.
     */
    fun parseReceiptDateIsoToEpochMs(
        isoDate: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long? {
        val clean = isoDate.trim()
        val match = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$").matchEntire(clean) ?: return null
        val year = match.groupValues[1].toIntOrNull() ?: return null
        val month = match.groupValues[2].toIntOrNull() ?: return null
        val day = match.groupValues[3].toIntOrNull() ?: return null
        if (year !in 2000..2100 || month !in 1..12 || day !in 1..31) return null
        val cal = Calendar.getInstance(timeZone).apply {
            clear()
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    /**
     * Returns inclusive local day boundaries [00:00:00.000, 23:59:59.999] for a local timestamp.
     */
    fun localDayBounds(
        localEpochMs: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Pair<Long, Long> {
        val startCal = Calendar.getInstance(timeZone).apply {
            timeInMillis = localEpochMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val endCal = Calendar.getInstance(timeZone).apply {
            timeInMillis = localEpochMs
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }
        return startCal.timeInMillis to endCal.timeInMillis
    }

    /**
     * Returns inclusive local bounds spanning [anchorDay - (daysBack - 1), anchorDay].
     */
    fun rollingLocalBounds(
        anchorLocalMs: Long,
        daysSpan: Int,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Pair<Long, Long> {
        val span = daysSpan.coerceAtLeast(1)
        val (_, endOfAnchor) = localDayBounds(anchorLocalMs, timeZone)
        val startCal = Calendar.getInstance(timeZone).apply {
            timeInMillis = anchorLocalMs
            add(Calendar.DAY_OF_MONTH, -(span - 1))
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return startCal.timeInMillis to endOfAnchor
    }

    /**
     * Converts Material 3 DateRangePicker UTC-midnight timestamps into local calendar inclusive
     * boundaries [startLocal 00:00:00.000, endLocal 23:59:59.999].
     */
    fun utcDayMillisToLocalBounds(
        startUtcMs: Long,
        endUtcMs: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Pair<Long, Long> {
        val minUtc = minOf(startUtcMs, endUtcMs)
        val maxUtc = maxOf(startUtcMs, endUtcMs)
        val utc = TimeZone.getTimeZone("UTC")

        val utcStart = Calendar.getInstance(utc).apply { timeInMillis = minUtc }
        val localStart = Calendar.getInstance(timeZone).apply {
            clear()
            set(Calendar.YEAR, utcStart.get(Calendar.YEAR))
            set(Calendar.MONTH, utcStart.get(Calendar.MONTH))
            set(Calendar.DAY_OF_MONTH, utcStart.get(Calendar.DAY_OF_MONTH))
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        val utcEnd = Calendar.getInstance(utc).apply { timeInMillis = maxUtc }
        val localEnd = Calendar.getInstance(timeZone).apply {
            clear()
            set(Calendar.YEAR, utcEnd.get(Calendar.YEAR))
            set(Calendar.MONTH, utcEnd.get(Calendar.MONTH))
            set(Calendar.DAY_OF_MONTH, utcEnd.get(Calendar.DAY_OF_MONTH))
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }

        return localStart.timeInMillis to localEnd.timeInMillis
    }

    /**
     * Converts a Material 3 single DatePicker UTC-midnight selection into local noon.
     */
    fun utcDayMillisToLocalNoon(
        utcMidnightMs: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = utcMidnightMs
        }
        val localCal = Calendar.getInstance(timeZone).apply {
            clear()
            set(Calendar.YEAR, utcCal.get(Calendar.YEAR))
            set(Calendar.MONTH, utcCal.get(Calendar.MONTH))
            set(Calendar.DAY_OF_MONTH, utcCal.get(Calendar.DAY_OF_MONTH))
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return localCal.timeInMillis
    }

    /**
     * Converts a local epoch timestamp to the matching UTC midnight for initializing M3 DatePickers.
     */
    fun localEpochToUtcMidnight(
        localEpochMs: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        val localCal = Calendar.getInstance(timeZone).apply { timeInMillis = localEpochMs }
        val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(Calendar.YEAR, localCal.get(Calendar.YEAR))
            set(Calendar.MONTH, localCal.get(Calendar.MONTH))
            set(Calendar.DAY_OF_MONTH, localCal.get(Calendar.DAY_OF_MONTH))
        }
        return utcCal.timeInMillis
    }

    fun filterTripsInDateRange(
        trips: List<TripRecord>,
        startLocalMs: Long,
        endLocalMs: Long
    ): List<TripRecord> {
        val low = minOf(startLocalMs, endLocalMs)
        val high = maxOf(startLocalMs, endLocalMs)
        return trips.filter { trip ->
            val ts = trip.effectiveTimestampMs
            ts in low..high
        }
    }

    fun recalculateTripWithReceipt(
        trip: TripRecord,
        receipt: FuelReceipt,
        unitConfig: UnitConfig
    ): TripRecord {
        val newRatePerLitre = receipt.pricePerLitreLocal.coerceIn(0.01, 1000.0)
        val newTotalCost = (trip.fuelUsedLitres * newRatePerLitre).coerceIn(0.0, 1000000.0)
        val rateDisplay = FuelCostEngine.formatFuelUnitPrice(newRatePerLitre, unitConfig)
        val stationTag = receipt.stationName.ifBlank { receipt.normalizedStationBrand }.ifBlank { "Saved receipt" }
        val receiptNote = "Receipt rate applied ($stationTag @ $rateDisplay)"
        val mergedNote = when {
            trip.failSafeNote.isBlank() || trip.failSafeNote.startsWith("Receipt rate applied") -> receiptNote
            else -> "${trip.failSafeNote.take(180)} • $receiptNote".take(300)
        }
        return trip.copy(
            fuelPricePerLitreLocal = newRatePerLitre,
            totalCostLocal = newTotalCost,
            currencyCode = receipt.currencyCode.ifBlank { trip.currencyCode },
            wasFailSafeAdjusted = true,
            failSafeNote = mergedNote
        )
    }

    fun previewReceiptApplication(
        trips: List<TripRecord>,
        receipt: FuelReceipt,
        startLocalMs: Long,
        endLocalMs: Long,
        unitConfig: UnitConfig
    ): ReceiptDateRangePreview {
        val matching = filterTripsInDateRange(trips, startLocalMs, endLocalMs)
        val updated = matching.map { recalculateTripWithReceipt(it, receipt, unitConfig) }
        val prevTotal = matching.sumOf { it.totalCostLocal }
        val nextTotal = updated.sumOf { it.totalCostLocal }
        return ReceiptDateRangePreview(
            matchingTrips = matching,
            updatedTrips = updated,
            previousTotalCost = prevTotal,
            updatedTotalCost = nextTotal,
            costDelta = nextTotal - prevTotal
        )
    }

    fun formatShortDate(epochMs: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
        val fmt = SimpleDateFormat("MMM d, yyyy", Locale.US).apply {
            this.timeZone = timeZone
        }
        return fmt.format(Date(epochMs))
    }

    fun formatDateRange(startLocalMs: Long, endLocalMs: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
        val startText = formatShortDate(startLocalMs, timeZone)
        val endText = formatShortDate(endLocalMs, timeZone)
        return if (startText == endText) startText else "$startText – $endText"
    }
}
