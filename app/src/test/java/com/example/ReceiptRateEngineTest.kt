package com.example

import com.example.domain.engine.FuelCostEngine
import com.example.domain.engine.ReceiptRateEngine
import com.example.domain.model.FuelReceipt
import com.example.domain.model.FuelVolumeUnit
import com.example.domain.model.TripRecord
import com.example.domain.model.UnitConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class ReceiptRateEngineTest {

    @Test
    fun `normalizes Canadian cents per litre OCR price to dollars per litre`() {
        val (perLitre, display) = ReceiptRateEngine.normalizeOcrUnitPriceToPerLitre(
            rawPrice = 155.9,
            volumeUnit = FuelVolumeUnit.LITRE,
            currencyCode = "CAD"
        )
        assertEquals(1.559, perLitre, 0.0001)
        assertEquals(1.559, display, 0.0001)
    }

    @Test
    fun `converts US gallon receipt price to per litre accurately`() {
        val (perLitre, display) = ReceiptRateEngine.normalizeOcrUnitPriceToPerLitre(
            rawPrice = 3.459,
            volumeUnit = FuelVolumeUnit.US_GALLON,
            currencyCode = "USD"
        )
        assertEquals(3.459, display, 0.0001)
        assertEquals(3.459 / FuelCostEngine.LITRES_PER_US_GALLON, perLitre, 0.0001)
    }

    @Test
    fun `keeps JPY per litre integer prices without dividing by 100`() {
        val (perLitre, display) = ReceiptRateEngine.normalizeOcrUnitPriceToPerLitre(
            rawPrice = 175.0,
            volumeUnit = FuelVolumeUnit.LITRE,
            currencyCode = "JPY"
        )
        assertEquals(175.0, perLitre, 0.0001)
        assertEquals(175.0, display, 0.0001)
    }

    @Test
    fun `parses ISO receipt date to local noon without timezone day shift`() {
        val torontoTz = TimeZone.getTimeZone("America/Toronto")
        val epoch = ReceiptRateEngine.parseReceiptDateIsoToEpochMs("2026-11-18", torontoTz)
        assertNotNull(epoch)
        val cal = Calendar.getInstance(torontoTz).apply { timeInMillis = epoch!! }
        assertEquals(2026, cal.get(Calendar.YEAR))
        assertEquals(Calendar.NOVEMBER, cal.get(Calendar.MONTH))
        assertEquals(18, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(12, cal.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun `converts UTC DateRangePicker millis to local day bounds inclusively`() {
        val torontoTz = TimeZone.getTimeZone("America/Toronto")
        val utc = TimeZone.getTimeZone("UTC")
        val startUtc = Calendar.getInstance(utc).apply {
            clear()
            set(2026, Calendar.NOVEMBER, 10, 0, 0, 0)
        }.timeInMillis
        val endUtc = Calendar.getInstance(utc).apply {
            clear()
            set(2026, Calendar.NOVEMBER, 12, 0, 0, 0)
        }.timeInMillis

        val (startLocal, endLocal) = ReceiptRateEngine.utcDayMillisToLocalBounds(startUtc, endUtc, torontoTz)

        // Trip at 11:30 PM local time on Nov 12 MUST still be included!
        val lateNightTripMs = Calendar.getInstance(torontoTz).apply {
            clear()
            set(2026, Calendar.NOVEMBER, 12, 23, 30, 0)
        }.timeInMillis
        // Trip at 00:05 AM local time on Nov 13 MUST be excluded!
        val nextDayTripMs = Calendar.getInstance(torontoTz).apply {
            clear()
            set(2026, Calendar.NOVEMBER, 13, 0, 5, 0)
        }.timeInMillis

        val trips = listOf(
            TripRecord(id = "t_in", createdAtEpochMs = lateNightTripMs, fuelUsedLitres = 5.0, totalCostLocal = 8.0),
            TripRecord(id = "t_out", createdAtEpochMs = nextDayTripMs, fuelUsedLitres = 5.0, totalCostLocal = 8.0)
        )

        val matched = ReceiptRateEngine.filterTripsInDateRange(trips, startLocal, endLocal)
        assertEquals(1, matched.size)
        assertEquals("t_in", matched.first().id)
    }

    @Test
    fun `recalculates matching trip costs and delta from saved receipt rate`() {
        val receipt = FuelReceipt(
            id = "rcpt_1",
            stationName = "Costco Gas",
            normalizedStationBrand = "Costco",
            pricePerLitreLocal = 1.40,
            displayUnitPrice = 1.40,
            volumeUnit = FuelVolumeUnit.LITRE.name,
            currencyCode = "CAD",
            receiptDateEpochMs = 1_700_000_000_000L
        )
        val trip1 = TripRecord(
            id = "trip_1",
            tripNumber = 1,
            fuelUsedLitres = 10.0,
            fuelPricePerLitreLocal = 1.60,
            totalCostLocal = 16.0,
            currencyCode = "CAD",
            createdAtEpochMs = 1_700_000_000_000L
        )
        val trip2 = TripRecord(
            id = "trip_2",
            tripNumber = 2,
            fuelUsedLitres = 5.0,
            fuelPricePerLitreLocal = 1.60,
            totalCostLocal = 8.0,
            currencyCode = "CAD",
            createdAtEpochMs = 1_700_000_000_000L + 3600_000L
        )

        val preview = ReceiptRateEngine.previewReceiptApplication(
            trips = listOf(trip1, trip2),
            receipt = receipt,
            startLocalMs = 1_700_000_000_000L - 1000L,
            endLocalMs = 1_700_000_000_000L + 7200_000L,
            unitConfig = UnitConfig.CANADA_METRIC
        )

        assertEquals(2, preview.updatedTrips.size)
        assertEquals(24.0, preview.previousTotalCost, 0.001)
        assertEquals(21.0, preview.updatedTotalCost, 0.001)
        assertEquals(-3.0, preview.costDelta, 0.001)
        assertEquals(14.0, preview.updatedTrips[0].totalCostLocal, 0.001)
        assertEquals(1.40, preview.updatedTrips[0].fuelPricePerLitreLocal, 0.0001)
        assertTrue(preview.updatedTrips[0].failSafeNote.contains("Costco Gas"))
    }
}
