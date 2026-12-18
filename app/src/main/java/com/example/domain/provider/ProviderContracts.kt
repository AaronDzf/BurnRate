package com.example.domain.provider

import android.graphics.Bitmap
import com.example.domain.model.ExtractedReceiptData
import com.example.domain.model.FuelGrade
import com.example.domain.model.FuelStationQuote
import com.example.domain.model.LatLngPoint
import com.example.domain.model.LocationFix
import com.example.domain.model.PlaceSuggestion
import com.example.domain.model.RawRoute
import com.example.domain.model.RoadPreferences
import com.example.domain.model.UnitConfig
import com.example.domain.model.VehicleOptionSummary
import com.example.domain.model.VehicleSpecResult
import kotlinx.coroutines.flow.Flow

interface RouteProvider {
    val providerName: String
    val supportsLiveTraffic: Boolean
    suspend fun fetchRoutes(
        origin: LatLngPoint,
        destination: LatLngPoint,
        roadPreferences: RoadPreferences = RoadPreferences(),
        departureEpochMs: Long? = null
    ): Result<List<RawRoute>>
}

interface PlaceSearchProvider {
    val providerName: String
    suspend fun searchPlaces(
        query: String,
        biasCenter: LatLngPoint
    ): Result<List<PlaceSuggestion>>

    suspend fun reverseGeocode(point: LatLngPoint): Result<String>
}

interface FuelPriceProvider {
    val providerName: String
    val supportsLiveStations: Boolean
    suspend fun fetchNearbyStations(
        center: LatLngPoint,
        fuelGrade: FuelGrade,
        currencyCode: String,
        preferredBrands: List<String>,
        restrictToPreferred: Boolean
    ): Result<List<FuelStationQuote>>
}

interface VehicleCatalogProvider {
    suspend fun getYears(): Result<List<Int>>
    suspend fun getMakes(year: Int): Result<List<String>>
    suspend fun getModels(year: Int, make: String): Result<List<String>>
    suspend fun getOptions(year: Int, make: String, model: String): Result<List<VehicleOptionSummary>>
    suspend fun getVehicleSpecs(vehicleId: String): Result<VehicleSpecResult>
}

interface ReceiptScanner {
    suspend fun scanOdometerAndReceipt(
        images: List<Bitmap>,
        unitConfig: UnitConfig
    ): Result<ExtractedReceiptData>
}

interface LocationTracker {
    fun observeLocationUpdates(): Flow<LocationFix>
    suspend fun getLastKnownLocation(): LatLngPoint?
}
