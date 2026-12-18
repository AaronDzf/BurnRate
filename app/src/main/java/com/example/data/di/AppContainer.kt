package com.example.data.di

import android.content.Context
import com.example.BuildConfig
import com.example.R
import com.example.data.ai.FirebaseReceiptScanner
import com.example.data.firebase.FuelLensRepository
import com.example.data.fuel.SmartFuelPriceProvider
import com.example.data.location.FusedLocationTracker
import com.example.data.preferences.BurnRatePreferencesDataStore
import com.example.data.receipts.HybridReceiptStorageRepository
import com.example.data.receipts.ReceiptStore
import com.example.data.routes.HybridSavedRouteStorageRepository
import com.example.data.routes.SavedRouteStore
import com.example.data.routing.GoogleRoutesProvider
import com.example.data.routing.OsrmRouteProvider
import com.example.data.routing.SmartRouteProvider
import com.example.data.search.GooglePlacesSearchProvider
import com.example.data.search.PhotonPlaceSearchProvider
import com.example.data.search.SmartPlaceSearchProvider
import com.example.data.trips.FuelLensLocalDatabase
import com.example.data.trips.HybridTripStorageRepository
import com.example.data.trips.TripStore
import com.example.data.vehicle.FuelEconomyCatalogProvider
import com.example.domain.provider.FuelPriceProvider
import com.example.domain.provider.LocationTracker
import com.example.domain.provider.PlaceSearchProvider
import com.example.domain.provider.ReceiptScanner
import com.example.domain.provider.RouteProvider
import com.example.domain.provider.VehicleCatalogProvider
import com.google.firebase.firestore.FirebaseFirestore
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * Modular Dependency Injection Container.
 * Swap any external vendor (e.g., OSM -> Google Maps, OSRM -> Google Routes, FuelEconomy -> NRCan)
 * in one place here without modifying ViewModels, domain math, or Compose screens.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    private val ipv4PreferredDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            return Dns.SYSTEM.lookup(hostname)
                .sortedBy { addr -> if (addr is Inet4Address) 0 else 1 }
        }
    }

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(ipv4PreferredDns)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val configuredMapsApiKey: String? = BuildConfig.MAPS_API_KEY
        .takeIf { it.isNotBlank() && !it.startsWith("MY_MAPS_API_KEY") }

    val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(
            appContext.getString(R.string.firestore_database_id)
        )
    }

    val repository: FuelLensRepository by lazy {
        FuelLensRepository(firestore)
    }

    val localDatabase: FuelLensLocalDatabase by lazy {
        FuelLensLocalDatabase.getInstance(appContext)
    }

    val tripStore: TripStore by lazy {
        HybridTripStorageRepository(
            tripDao = localDatabase.tripDao(),
            cloudRepository = repository
        )
    }

    val receiptStore: ReceiptStore by lazy {
        HybridReceiptStorageRepository(
            receiptDao = localDatabase.receiptDao(),
            cloudRepository = repository
        )
    }

    val savedRouteStore: SavedRouteStore by lazy {
        HybridSavedRouteStorageRepository(
            savedRouteDao = localDatabase.savedRouteDao(),
            cloudRepository = repository
        )
    }

    val preferencesDataStore: BurnRatePreferencesDataStore by lazy {
        BurnRatePreferencesDataStore(appContext)
    }

    val routeProvider: RouteProvider by lazy {
        SmartRouteProvider(
            googleRoutesProvider = configuredMapsApiKey?.let { GoogleRoutesProvider(okHttpClient, it) },
            osrmRouteProvider = OsrmRouteProvider(okHttpClient)
        )
    }

    val placeSearchProvider: PlaceSearchProvider by lazy {
        SmartPlaceSearchProvider(
            googlePlacesSearchProvider = configuredMapsApiKey?.let { GooglePlacesSearchProvider(okHttpClient, it) },
            photonPlaceSearchProvider = PhotonPlaceSearchProvider(okHttpClient, appContext)
        )
    }

    val fuelPriceProvider: FuelPriceProvider by lazy {
        SmartFuelPriceProvider(okHttpClient, configuredMapsApiKey)
    }

    val vehicleCatalogProvider: VehicleCatalogProvider by lazy {
        FuelEconomyCatalogProvider(okHttpClient)
    }

    val receiptScanner: ReceiptScanner by lazy {
        FirebaseReceiptScanner()
    }

    val locationTracker: LocationTracker by lazy {
        FusedLocationTracker(appContext)
    }
}
