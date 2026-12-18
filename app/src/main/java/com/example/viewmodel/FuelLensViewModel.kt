package com.example.viewmodel

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.di.AppContainer
import com.example.data.fuel.SmartFuelPriceProvider
import com.example.data.trips.HybridTripStorageRepository
import com.example.data.trips.TripRouteCodec
import com.example.data.vehicle.FuelEconomyCatalogProvider
import com.example.domain.engine.EfficiencyCalibrator
import com.example.domain.engine.FuelCostEngine
import com.example.domain.engine.GpsStepClassification
import com.example.domain.engine.PreferenceLearningEngine
import com.example.domain.engine.ReceiptRateEngine
import com.example.domain.engine.TripRecoveryEngine
import com.example.domain.model.AccountType
import com.example.domain.model.CalibrationSource
import com.example.domain.model.CompassRotationMode
import com.example.domain.model.EfficiencyUnit
import com.example.domain.model.ExtractedReceiptData
import com.example.domain.model.FillUpCalibration
import com.example.domain.model.FuelGrade
import com.example.domain.model.FuelReceipt
import com.example.domain.model.FuelStationQuote
import com.example.domain.model.FuelVolumeUnit
import com.example.domain.model.LatLngPoint
import com.example.domain.model.LearnedBrandSuggestion
import com.example.domain.model.LiveNavigationViewMode
import com.example.domain.model.LiveTripState
import com.example.domain.model.PlaceSuggestion
import com.example.domain.model.RawRoute
import com.example.domain.model.RoadPreferences
import com.example.domain.model.RouteOption
import com.example.domain.model.RoutePriority
import com.example.domain.model.SavedRoute
import com.example.domain.model.StationSearchScope
import com.example.domain.model.TripRecord
import com.example.domain.model.TripScheduleConfig
import com.example.domain.model.TripScheduleMode
import com.example.domain.model.UnitConfig
import com.example.domain.model.UserPreferences
import com.example.domain.model.VehicleOptionSummary
import com.example.domain.model.VehicleProfile
import com.example.domain.model.VehicleRole
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "BurnRateVM"

sealed interface CloudSyncState {
    data object Loading : CloudSyncState
    data object Ready : CloudSyncState
    data class Error(val message: String) : CloudSyncState
}

data class VehicleWizardState(
    val years: List<Int> = emptyList(),
    val makes: List<String> = emptyList(),
    val models: List<String> = emptyList(),
    val options: List<VehicleOptionSummary> = emptyList(),
    val selectedYear: Int? = null,
    val selectedMake: String? = null,
    val selectedModel: String? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

data class ScanState(
    val isScanning: Boolean = false,
    val extracted: ExtractedReceiptData? = null,
    val errorMessage: String? = null
)

data class FuelLensUiState(
    val syncState: CloudSyncState = CloudSyncState.Loading,
    val vehicles: List<VehicleProfile> = emptyList(),
    val activeVehicle: VehicleProfile = FuelEconomyCatalogProvider.DEFAULT_BASELINE_VEHICLE,
    val preferences: UserPreferences = UserPreferences(),
    val unitConfig: UnitConfig = UnitConfig.CANADA_METRIC,
    val trips: List<TripRecord> = emptyList(),
    val fillUps: List<FillUpCalibration> = emptyList(),
    val receipts: List<FuelReceipt> = emptyList(),
    val savedRoutes: List<SavedRoute> = emptyList(),
    val tripSchedule: TripScheduleConfig = TripScheduleConfig(),
    val navViewMode: LiveNavigationViewMode = LiveNavigationViewMode.OVERVIEW,
    val compassMode: CompassRotationMode = CompassRotationMode.NORTH_UP,
    val liveGpsBearingDegrees: Float? = null,
    val currentGpsLocation: LatLngPoint? = null,
    val hasLocationPermission: Boolean = false,
    val originPoint: LatLngPoint = LatLngPoint.TORONTO_BASELINE,
    val originLabel: String = "Current Location",
    val isOriginCurrentLocation: Boolean = true,
    val destinationPoint: LatLngPoint? = null,
    val destinationLabel: String = "",
    val searchResults: List<PlaceSuggestion> = emptyList(),
    val isSearchingPlaces: Boolean = false,
    val activeFuelPricePerLitreLocal: Double = 1.559,
    val activeFuelGrade: FuelGrade = FuelGrade.REGULAR,
    val nearbyStations: List<FuelStationQuote> = emptyList(),
    val isRefreshingStations: Boolean = false,
    val stationsLastUpdatedLabel: String = "",
    val stationSearchScope: StationSearchScope = StationSearchScope.CURRENT_LOCATION,
    val stationSearchAnchorLabel: String = "Current Location",
    val customStationSearchPoint: LatLngPoint? = null,
    val customStationSearchLabel: String = "",
    val stationPlaceResults: List<PlaceSuggestion> = emptyList(),
    val isSearchingStationPlaces: Boolean = false,
    val routeOptions: List<RouteOption> = emptyList(),
    val selectedRouteId: String? = null,
    val isCalculatingRoutes: Boolean = false,
    val routeError: String? = null,
    val liveTrip: LiveTripState = LiveTripState(),
    val lastCompletedTrip: TripRecord? = null,
    val selectedHistoryTrip: TripRecord? = null,
    val routeProviderName: String = "OpenStreetMap (OSRM)",
    val supportsLiveTraffic: Boolean = false,
    val supportsLiveStations: Boolean = false,
    val learnedBrandSuggestion: LearnedBrandSuggestion? = null,
    val statusBanner: String? = null,
    val needsFirstVehicleOnboarding: Boolean = false,
    val isGuestMode: Boolean = false,
    val isDemoMode: Boolean = com.example.BuildConfig.IS_DEMO_MODE
)

class FuelLensViewModel(
    private val container: AppContainer,
    private val currentUserId: String?
) : ViewModel() {

    private val repo = container.repository
    private val tripStore = container.tripStore
    private val receiptStore = container.receiptStore
    private val savedRouteStore = container.savedRouteStore
    private val prefsDataStore = container.preferencesDataStore
    private val isGuest = currentUserId == null
    private val tripOwnerKey = currentUserId ?: HybridTripStorageRepository.GUEST_OWNER_KEY

    private val guestVehicles = MutableStateFlow<List<VehicleProfile>>(emptyList())
    private val guestFillUps = MutableStateFlow<List<FillUpCalibration>>(emptyList())
    private val guestPrefs = MutableStateFlow<UserPreferences?>(UserPreferences(userId = "guest"))

    private val _localState = MutableStateFlow(
        FuelLensUiState(
            routeProviderName = container.routeProvider.providerName,
            supportsLiveTraffic = container.routeProvider.supportsLiveTraffic,
            supportsLiveStations = container.fuelPriceProvider.supportsLiveStations,
            isGuestMode = isGuest
        )
    )

    private val _wizardState = MutableStateFlow(VehicleWizardState())
    val wizardState: StateFlow<VehicleWizardState> = _wizardState.asStateFlow()

    private val _scanState = MutableStateFlow(ScanState())
    val scanState: StateFlow<ScanState> = _scanState.asStateFlow()

    private var rawRoutesCache: List<RawRoute> = emptyList()
    private var locationJob: Job? = null
    private var tripTickerJob: Job? = null
    private var lastFixPoint: LatLngPoint? = null
    private var lastFixTimeMs: Long = 0L
    private var searchJob: Job? = null
    private var stationSearchJob: Job? = null
    private var stationsRefreshJob: Job? = null
    private var optimisticFuelGrade: FuelGrade? = null

    private val vehiclesFlow = if (currentUserId != null) {
        repo.observeVehicles(currentUserId)
            .catch { err ->
                unwrapFirestoreOrThrow(err)
                emit(emptyList())
            }
    } else {
        guestVehicles
    }

    private val tripsFlow = tripStore.observeLocalTrips(tripOwnerKey)
    private val receiptsFlow = receiptStore.observeLocalReceipts(tripOwnerKey)
    private val savedRoutesFlow = savedRouteStore.observeLocalSavedRoutes(tripOwnerKey)

    private val fillUpsFlow = if (currentUserId != null) {
        repo.observeFillUps(currentUserId)
            .catch { err ->
                unwrapFirestoreOrThrow(err)
                emit(emptyList())
            }
    } else {
        guestFillUps
    }

    private val prefsFlow = if (currentUserId != null) {
        repo.observePreferences(currentUserId)
            .catch { err ->
                unwrapFirestoreOrThrow(err)
                emit(null)
            }
    } else {
        guestPrefs
    }

    private data class LocalHistoryBundle(
        val trips: List<TripRecord>,
        val receipts: List<FuelReceipt>,
        val savedRoutes: List<SavedRoute>
    )

    private val localHistoryFlow = combine(tripsFlow, receiptsFlow, savedRoutesFlow) { trips, receipts, savedRoutes ->
        LocalHistoryBundle(trips, receipts, savedRoutes)
    }

    val uiState: StateFlow<FuelLensUiState> = combine(
        _localState,
        vehiclesFlow,
        prefsFlow,
        localHistoryFlow,
        fillUpsFlow
    ) { local, vehicles, prefsOpt, history, fillUps ->
        val trips = history.trips
        val receipts = history.receipts
        val savedRoutes = history.savedRoutes
        val prefs = prefsOpt ?: UserPreferences(userId = currentUserId ?: "guest")
        val unitConfig = prefs.toUnitConfig()
        val activeVehicle = vehicles.firstOrNull { it.primary }
            ?: vehicles.firstOrNull()
            ?: FuelEconomyCatalogProvider.DEFAULT_BASELINE_VEHICLE

        val effectivePrice = if (local.activeFuelPricePerLitreLocal > 0.0 &&
            local.unitConfig.currencyCode == unitConfig.currencyCode
        ) {
            local.activeFuelPricePerLitreLocal
        } else {
            unitConfig.defaultFuelPricePerLitreLocal
        }

        val recomputedRoutes = if (rawRoutesCache.isNotEmpty()) {
            sortRoutes(
                FuelCostEngine.evaluateRoutes(
                    rawRoutes = rawRoutesCache,
                    vehicle = activeVehicle,
                    fuelPricePerLitreLocal = effectivePrice,
                    config = unitConfig,
                    roadPreferences = prefs.roadPreferences,
                    scheduleConfig = local.tripSchedule
                ),
                prefs.routePriorityEnum
            )
        } else {
            emptyList()
        }

        val resolvedGrade = optimisticFuelGrade ?: prefs.fuelGradeEnum.let {
            if (it == FuelGrade.HYBRID) FuelGrade.REGULAR else it
        }
        val (_, anchorLabel) = resolveStationAnchor(local)

        local.copy(
            syncState = if (local.syncState is CloudSyncState.Error) local.syncState else CloudSyncState.Ready,
            vehicles = vehicles,
            activeVehicle = activeVehicle,
            preferences = prefs.copy(preferredFuelGrade = resolvedGrade.name),
            unitConfig = unitConfig,
            trips = trips,
            fillUps = fillUps,
            receipts = receipts,
            savedRoutes = savedRoutes,
            activeFuelPricePerLitreLocal = effectivePrice,
            activeFuelGrade = resolvedGrade,
            stationSearchAnchorLabel = anchorLabel,
            routeOptions = recomputedRoutes,
            selectedRouteId = local.selectedRouteId?.takeIf { id -> recomputedRoutes.any { it.routeId == id } }
                ?: recomputedRoutes.firstOrNull()?.routeId,
            needsFirstVehicleOnboarding = vehicles.isEmpty() && local.syncState !is CloudSyncState.Error,
            isGuestMode = isGuest || com.example.BuildConfig.IS_DEMO_MODE,
            isDemoMode = com.example.BuildConfig.IS_DEMO_MODE
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = FuelLensUiState(
            isGuestMode = isGuest || com.example.BuildConfig.IS_DEMO_MODE,
            isDemoMode = com.example.BuildConfig.IS_DEMO_MODE
        )
    )

    init {
        viewModelScope.launch {
            val storedRole = prefsDataStore.selectedAccountType.firstOrNull()
            val storedRoadPrefs = prefsDataStore.roadPreferences.firstOrNull() ?: RoadPreferences()
            if (currentUserId != null) {
                repo.ensureDefaultPreferences(currentUserId)
                if (storedRole != null) {
                    val cloudPrefs = repo.observePreferences(currentUserId).firstOrNull()
                    if (cloudPrefs != null && cloudPrefs.accountType != storedRole.name) {
                        repo.savePreferences(
                            currentUserId,
                            cloudPrefs.copy(
                                accountType = storedRole.name,
                                avoidTolls = cloudPrefs.avoidTolls || storedRoadPrefs.avoidTolls,
                                avoidHighways = cloudPrefs.avoidHighways || storedRoadPrefs.avoidHighways,
                                avoidFerries = cloudPrefs.avoidFerries || storedRoadPrefs.avoidFerries
                            )
                        )
                    }
                }
            } else {
                guestPrefs.update { curr ->
                    (curr ?: UserPreferences(userId = "guest")).copy(
                        accountType = (storedRole ?: AccountType.INDIVIDUAL).name,
                        avoidTolls = storedRoadPrefs.avoidTolls,
                        avoidHighways = storedRoadPrefs.avoidHighways,
                        avoidFerries = storedRoadPrefs.avoidFerries
                    )
                }
            }
            refreshNearbyStations()
        }
        if (currentUserId != null) {
            viewModelScope.launch {
                repo.observeTrips(currentUserId)
                    .catch { err -> unwrapFirestoreOrThrow(err) }
                    .collect { remoteTrips ->
                        tripStore.syncFromCloud(currentUserId, remoteTrips)
                    }
            }
            viewModelScope.launch {
                repo.observeReceipts(currentUserId)
                    .catch { err -> unwrapFirestoreOrThrow(err) }
                    .collect { remoteReceipts ->
                        receiptStore.syncFromCloud(currentUserId, remoteReceipts)
                    }
            }
            viewModelScope.launch {
                repo.observeSavedRoutes(currentUserId)
                    .catch { err -> unwrapFirestoreOrThrow(err) }
                    .collect { remoteRoutes ->
                        savedRouteStore.syncFromCloud(currentUserId, remoteRoutes)
                    }
            }
        }
    }

    private suspend fun persistPreferences(updated: UserPreferences) {
        prefsDataStore.saveRoadPreferences(updated.roadPreferences)
        if (currentUserId == null) {
            guestPrefs.value = updated
        } else {
            repo.savePreferences(currentUserId, updated)
        }
    }

    private fun unwrapFirestoreOrThrow(error: Throwable) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val root = firestoreError ?: error
        Log.e(TAG, "Firestore stream failure", root)
        _localState.update {
            it.copy(syncState = CloudSyncState.Error(root.message ?: "Cloud sync error"))
        }
    }

    fun onLocationPermissionResult(granted: Boolean) {
        _localState.update { it.copy(hasLocationPermission = granted) }
        if (granted) {
            startObservingLocation()
        }
    }

    fun startObservingLocation() {
        if (locationJob?.isActive == true) return
        viewModelScope.launch {
            val last = container.locationTracker.getLastKnownLocation()
            if (last != null) {
                _localState.update { state ->
                    state.copy(
                        currentGpsLocation = last,
                        originPoint = if (state.isOriginCurrentLocation) last else state.originPoint
                    )
                }
                refreshNearbyStations()
            }
        }
        locationJob = viewModelScope.launch {
            container.locationTracker.observeLocationUpdates().collect { fix ->
                val prevState = _localState.value
                _localState.update { state ->
                    state.copy(
                        currentGpsLocation = fix.point,
                        liveGpsBearingDegrees = fix.bearingDegrees ?: state.liveGpsBearingDegrees,
                        originPoint = if (state.isOriginCurrentLocation && !state.liveTrip.isActive) fix.point else state.originPoint
                    )
                }

                if (prevState.liveTrip.isActive && !prevState.liveTrip.isPaused && !prevState.liveTrip.isFinalizingTrip) {
                    val nowMs = fix.timestampMs.takeIf { it > 0L } ?: System.currentTimeMillis()
                    val prevPt = lastFixPoint
                    val prevTimeMs = lastFixTimeMs
                    val actualGapSec = if (prevTimeMs > 0L) ((nowMs - prevTimeMs) / 1000.0).coerceAtLeast(0.5) else 2.0

                    when (TripRecoveryEngine.classifyGpsStep(prevPt, fix.point, actualGapSec, fix.accuracyMeters)) {
                        GpsStepClassification.IGNORE_JITTER -> {
                            // Ignore transient cell-tower bounce / supersonic teleport
                        }
                        GpsStepClassification.GPS_GAP -> {
                            val fromPt = prevPt ?: fix.point
                            lastFixPoint = fix.point
                            lastFixTimeMs = nowMs

                            _localState.update { state ->
                                val t = state.liveTrip
                                val wallElapsed = TripRecoveryEngine.computeWallClockElapsedSeconds(
                                    t.startedAtEpochMs,
                                    nowMs,
                                    t.totalPausedMs,
                                    t.pausedAtEpochMs
                                )
                                state.copy(
                                    liveTrip = t.copy(
                                        lastGpsFixEpochMs = nowMs,
                                        isGpsSignalLost = false,
                                        isHealingGap = true,
                                        elapsedSeconds = maxOf(t.elapsedSeconds, wallElapsed)
                                    )
                                )
                            }

                            val activeState = uiState.value
                            val estimate = TripRecoveryEngine.estimateGapLeg(
                                from = fromPt,
                                to = fix.point,
                                gapSeconds = actualGapSec.toLong().coerceAtLeast(1L),
                                vehicle = activeState.activeVehicle,
                                fuelPricePerLitreLocal = activeState.activeFuelPricePerLitreLocal,
                                unitConfig = activeState.unitConfig,
                                plannedRoute = activeState.liveTrip.plannedRoute,
                                routeProvider = container.routeProvider
                            )
                            val price = uiState.value.activeFuelPricePerLitreLocal
                            val repairNowMs = System.currentTimeMillis()
                            _localState.update { state ->
                                val t = state.liveTrip
                                if (!t.isActive || t.isFinalizingTrip) return@update state
                                val wallElapsed = TripRecoveryEngine.computeWallClockElapsedSeconds(
                                    t.startedAtEpochMs,
                                    repairNowMs,
                                    t.totalPausedMs,
                                    t.pausedAtEpochMs
                                )
                                val newTotalFuel = t.fuelUsedLitres + estimate.fuelUsedLitres
                                val newIdleFuel = t.idleFuelLitres + estimate.idleFuelLitres
                                val splicedCrumbs = TripRecoveryEngine.appendRouteVertices(
                                    existing = t.breadcrumbs,
                                    segment = estimate.roadPoints
                                )
                                val avgGapSpeedKmh = if (actualGapSec > 1.0) {
                                    (estimate.distanceKm / (actualGapSec / 3600.0)).coerceIn(0.0, 160.0)
                                } else {
                                    0.0
                                }
                                state.copy(
                                    liveTrip = t.copy(
                                        distanceKm = t.distanceKm + estimate.distanceKm,
                                        elapsedSeconds = maxOf(t.elapsedSeconds, wallElapsed),
                                        idleSeconds = (t.idleSeconds + estimate.idleSeconds).coerceAtMost(maxOf(t.elapsedSeconds, wallElapsed)),
                                        currentSpeedKmh = (fix.speedMetersPerSecond * 3.6).takeIf { it > 0.5 } ?: avgGapSpeedKmh,
                                        isCurrentlyIdling = (fix.speedMetersPerSecond * 3.6) <= FuelCostEngine.IDLE_SPEED_THRESHOLD_KMH && avgGapSpeedKmh <= FuelCostEngine.IDLE_SPEED_THRESHOLD_KMH,
                                        fuelUsedLitres = newTotalFuel,
                                        idleFuelLitres = newIdleFuel,
                                        costLocal = newTotalFuel * price,
                                        idleCostLocal = newIdleFuel * price,
                                        breadcrumbs = splicedCrumbs,
                                        isHealingGap = false,
                                        repairedGapCount = t.repairedGapCount + 1,
                                        estimatedGapDistanceKm = t.estimatedGapDistanceKm + estimate.distanceKm
                                    )
                                )
                            }
                        }
                        GpsStepClassification.NORMAL -> {
                            val deltaKm = if (prevPt != null) FuelCostEngine.haversineKm(prevPt, fix.point) else 0.0
                            val stepSec = actualGapSec.coerceIn(0.5, 20.0)
                            lastFixPoint = fix.point
                            lastFixTimeMs = nowMs

                            val speedKmh = (fix.speedMetersPerSecond * 3.6).let { s ->
                                if (s > 0.5) s else if (stepSec > 0) (deltaKm / (stepSec / 3600.0)) else 0.0
                            }
                            val activeState = uiState.value
                            val (burnedL, idleL) = FuelCostEngine.calculateIncrementalFuelBurnLitres(
                                deltaKm = deltaKm,
                                deltaSeconds = stepSec,
                                speedKmh = speedKmh,
                                vehicle = activeState.activeVehicle
                            )
                            val price = activeState.activeFuelPricePerLitreLocal
                            _localState.update { state ->
                                val t = state.liveTrip
                                val wallElapsed = TripRecoveryEngine.computeWallClockElapsedSeconds(
                                    t.startedAtEpochMs,
                                    nowMs,
                                    t.totalPausedMs,
                                    t.pausedAtEpochMs
                                )
                                val newTotalFuel = t.fuelUsedLitres + burnedL
                                val newIdleFuel = t.idleFuelLitres + idleL
                                state.copy(
                                    liveTrip = t.copy(
                                        distanceKm = t.distanceKm + deltaKm,
                                        elapsedSeconds = maxOf(t.elapsedSeconds, wallElapsed),
                                        lastGpsFixEpochMs = nowMs,
                                        isGpsSignalLost = false,
                                        currentSpeedKmh = speedKmh,
                                        isCurrentlyIdling = speedKmh <= FuelCostEngine.IDLE_SPEED_THRESHOLD_KMH,
                                        fuelUsedLitres = newTotalFuel,
                                        idleFuelLitres = newIdleFuel,
                                        costLocal = newTotalFuel * price,
                                        idleCostLocal = newIdleFuel * price,
                                        breadcrumbs = TripRecoveryEngine.appendRouteVertices(t.breadcrumbs, listOf(fix.point))
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    fun searchPlaces(query: String) {
        searchJob?.cancel()
        if (query.trim().length < 2) {
            _localState.update { it.copy(searchResults = emptyList(), isSearchingPlaces = false) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(280)
            _localState.update { it.copy(isSearchingPlaces = true) }
            val bias = _localState.value.currentGpsLocation ?: _localState.value.originPoint
            val res = container.placeSearchProvider.searchPlaces(query, bias)
            res.onSuccess { items ->
                _localState.update { it.copy(searchResults = items, isSearchingPlaces = false) }
            }.onFailure { err ->
                _localState.update {
                    it.copy(
                        searchResults = emptyList(),
                        isSearchingPlaces = false,
                        statusBanner = err.localizedMessage ?: "Place search unavailable"
                    )
                }
            }
        }
    }

    fun clearSearchResults() {
        _localState.update { it.copy(searchResults = emptyList()) }
    }

    fun setOriginToCurrentLocation() {
        val gps = _localState.value.currentGpsLocation ?: LatLngPoint.TORONTO_BASELINE
        _localState.update {
            it.copy(
                originPoint = gps,
                originLabel = "Current Location",
                isOriginCurrentLocation = true,
                searchResults = emptyList()
            )
        }
        recalculateRoutesIfReady()
    }

    fun setOriginPlace(place: PlaceSuggestion) {
        _localState.update {
            it.copy(
                originPoint = place.point,
                originLabel = place.title,
                isOriginCurrentLocation = false,
                searchResults = emptyList()
            )
        }
        refreshNearbyStations()
        recalculateRoutesIfReady()
    }

    fun setDestinationPlace(place: PlaceSuggestion) {
        _localState.update {
            it.copy(
                destinationPoint = place.point,
                destinationLabel = place.title,
                searchResults = emptyList(),
                lastCompletedTrip = null,
                selectedHistoryTrip = null
            )
        }
        if (_localState.value.stationSearchScope == StationSearchScope.DESTINATION) {
            refreshNearbyStations()
        }
        recalculateRoutesIfReady()
    }

    fun updateTripSchedule(schedule: TripScheduleConfig) {
        _localState.update { it.copy(tripSchedule = schedule) }
        recalculateRoutesIfReady()
    }

    fun setNavViewMode(mode: LiveNavigationViewMode) {
        _localState.update { state ->
            val updatedCompass = when (mode) {
                LiveNavigationViewMode.OVERVIEW -> CompassRotationMode.NORTH_UP
                LiveNavigationViewMode.GYRO_ROTATE -> CompassRotationMode.GYRO_AUTO
                LiveNavigationViewMode.ZOOMED_FOLLOW -> state.compassMode
            }
            state.copy(
                navViewMode = mode,
                compassMode = updatedCompass
            )
        }
    }

    fun setCompassMode(mode: CompassRotationMode) {
        _localState.update { state ->
            val updatedView = if (mode == CompassRotationMode.GYRO_AUTO && state.navViewMode == LiveNavigationViewMode.OVERVIEW) {
                LiveNavigationViewMode.GYRO_ROTATE
            } else {
                state.navViewMode
            }
            state.copy(
                compassMode = mode,
                navViewMode = updatedView
            )
        }
    }

    fun cycleCompassMode() {
        val next = when (_localState.value.compassMode) {
            CompassRotationMode.NORTH_UP -> CompassRotationMode.GYRO_AUTO
            CompassRotationMode.GYRO_AUTO -> CompassRotationMode.COURSE_UP
            CompassRotationMode.COURSE_UP -> CompassRotationMode.NORTH_UP
        }
        setCompassMode(next)
    }

    fun applySavedRoute(route: SavedRoute) {
        _localState.update {
            it.copy(
                originPoint = route.originPoint,
                originLabel = route.originLabel,
                isOriginCurrentLocation = false,
                destinationPoint = route.destinationPoint,
                destinationLabel = route.destinationLabel,
                searchResults = emptyList(),
                lastCompletedTrip = null,
                selectedHistoryTrip = null
            )
        }
        viewModelScope.launch {
            val current = uiState.value.preferences
            persistPreferences(
                current.copy(
                    avoidTolls = route.avoidTolls,
                    avoidHighways = route.avoidHighways,
                    avoidFerries = route.avoidFerries
                )
            )
            if (_localState.value.stationSearchScope == StationSearchScope.DESTINATION) {
                refreshNearbyStations()
            }
            recalculateRoutesIfReady()
        }
    }

    fun saveSavedRoute(
        name: String,
        originLabel: String,
        originPoint: LatLngPoint,
        destinationLabel: String,
        destinationPoint: LatLngPoint,
        roadPreferences: RoadPreferences,
        onDone: (String) -> Unit = {}
    ) {
        val cleanName = name.trim().ifBlank { "${originLabel.substringBefore(",")} -> ${destinationLabel.substringBefore(",")}" }
        val route = SavedRoute(
            id = "",
            userId = currentUserId.orEmpty(),
            name = cleanName.take(80),
            originLabel = originLabel.trim().take(200),
            originLat = originPoint.lat,
            originLon = originPoint.lon,
            destinationLabel = destinationLabel.trim().take(200),
            destinationLat = destinationPoint.lat,
            destinationLon = destinationPoint.lon,
            avoidTolls = roadPreferences.avoidTolls,
            avoidHighways = roadPreferences.avoidHighways,
            avoidFerries = roadPreferences.avoidFerries,
            createdAtEpochMs = System.currentTimeMillis()
        )
        viewModelScope.launch {
            savedRouteStore.saveSavedRoute(currentUserId, route)
                .onSuccess { saved ->
                    onDone("Saved route \"${saved.displayTitle}\"")
                }
                .onFailure { err ->
                    _localState.update {
                        it.copy(statusBanner = err.localizedMessage ?: "Saved locally; cloud sync pending")
                    }
                    onDone("Saved route locally")
                }
        }
    }

    fun deleteSavedRoute(route: SavedRoute, onDone: (String) -> Unit = {}) {
        if (route.id.isBlank()) return
        viewModelScope.launch {
            savedRouteStore.deleteSavedRoute(currentUserId, route.id)
                .onSuccess { onDone("Removed \"${route.displayTitle}\"") }
                .onFailure { err ->
                    _localState.update {
                        it.copy(statusBanner = err.localizedMessage ?: "Removed locally; cloud delete failed")
                    }
                }
        }
    }

    fun selectRoute(routeId: String) {
        _localState.update { it.copy(selectedRouteId = routeId) }
    }

    fun recalculateRoutesIfReady() {
        val state = _localState.value
        val dest = state.destinationPoint ?: return
        val currentPrefs = uiState.value.preferences
        val roadPrefs = currentPrefs.roadPreferences
        val departureForApi = when (state.tripSchedule.mode) {
            TripScheduleMode.DEPART_AT -> state.tripSchedule.targetEpochMs
            else -> null
        }
        viewModelScope.launch {
            _localState.update { it.copy(isCalculatingRoutes = true, routeError = null) }
            val result = container.routeProvider.fetchRoutes(
                origin = state.originPoint,
                destination = dest,
                roadPreferences = roadPrefs,
                departureEpochMs = departureForApi
            )
            result.onSuccess { raw ->
                rawRoutesCache = raw
                val current = uiState.value
                val evaluated = sortRoutes(
                    FuelCostEngine.evaluateRoutes(
                        rawRoutes = raw,
                        vehicle = current.activeVehicle,
                        fuelPricePerLitreLocal = current.activeFuelPricePerLitreLocal,
                        config = current.unitConfig,
                        roadPreferences = current.preferences.roadPreferences,
                        scheduleConfig = current.tripSchedule
                    ),
                    current.preferences.routePriorityEnum
                )
                _localState.update {
                    it.copy(
                        isCalculatingRoutes = false,
                        routeOptions = evaluated,
                        selectedRouteId = evaluated.firstOrNull()?.routeId,
                        routeError = null
                    )
                }
            }.onFailure { err ->
                _localState.update {
                    it.copy(
                        isCalculatingRoutes = false,
                        routeError = err.localizedMessage ?: "Could not calculate routes."
                    )
                }
            }
        }
    }

    private fun sortRoutes(routes: List<RouteOption>, priority: RoutePriority): List<RouteOption> {
        return when (priority) {
            RoutePriority.CHEAPEST -> routes.sortedBy { it.estimatedCostLocal }
            RoutePriority.FASTEST -> routes.sortedBy { it.durationMinutes }
            RoutePriority.BALANCED -> routes.sortedBy { it.estimatedCostLocal + (it.durationMinutes * 0.05) }
        }
    }

    private fun resolveStationAnchor(state: FuelLensUiState): Pair<LatLngPoint, String> {
        return when (state.stationSearchScope) {
            StationSearchScope.CURRENT_LOCATION -> {
                val pt = state.currentGpsLocation ?: state.originPoint
                val label = if (state.currentGpsLocation != null) "Current Location" else state.originLabel
                pt to label
            }
            StationSearchScope.DESTINATION -> {
                val dest = state.destinationPoint
                if (dest != null) {
                    dest to state.destinationLabel.ifBlank { "Destination" }
                } else {
                    (state.currentGpsLocation ?: state.originPoint) to "Current Location"
                }
            }
            StationSearchScope.CUSTOM_LOCATION -> {
                val custom = state.customStationSearchPoint
                if (custom != null) {
                    custom to state.customStationSearchLabel.ifBlank { "Selected Location" }
                } else {
                    (state.currentGpsLocation ?: state.originPoint) to "Select a location"
                }
            }
        }
    }

    fun setStationSearchScope(scope: StationSearchScope) {
        _localState.update {
            it.copy(
                stationSearchScope = scope,
                stationPlaceResults = emptyList()
            )
        }
        val state = _localState.value
        val readyToFetch = when (scope) {
            StationSearchScope.CURRENT_LOCATION -> true
            StationSearchScope.DESTINATION -> state.destinationPoint != null
            StationSearchScope.CUSTOM_LOCATION -> state.customStationSearchPoint != null
        }
        if (readyToFetch) {
            refreshNearbyStations()
        }
    }

    fun searchStationLocations(query: String) {
        stationSearchJob?.cancel()
        if (query.trim().length < 2) {
            _localState.update { it.copy(stationPlaceResults = emptyList(), isSearchingStationPlaces = false) }
            return
        }
        stationSearchJob = viewModelScope.launch {
            delay(280)
            _localState.update { it.copy(isSearchingStationPlaces = true) }
            val bias = _localState.value.currentGpsLocation ?: _localState.value.originPoint
            val res = container.placeSearchProvider.searchPlaces(query, bias)
            res.onSuccess { items ->
                _localState.update { it.copy(stationPlaceResults = items, isSearchingStationPlaces = false) }
            }.onFailure { err ->
                _localState.update {
                    it.copy(
                        stationPlaceResults = emptyList(),
                        isSearchingStationPlaces = false,
                        statusBanner = err.localizedMessage ?: "Location search unavailable"
                    )
                }
            }
        }
    }

    fun selectCustomStationLocation(place: PlaceSuggestion) {
        _localState.update {
            it.copy(
                stationSearchScope = StationSearchScope.CUSTOM_LOCATION,
                customStationSearchPoint = place.point,
                customStationSearchLabel = place.title,
                stationPlaceResults = emptyList(),
                isSearchingStationPlaces = false
            )
        }
        refreshNearbyStations()
    }

    fun clearStationLocationSearch() {
        stationSearchJob?.cancel()
        _localState.update {
            it.copy(stationPlaceResults = emptyList(), isSearchingStationPlaces = false)
        }
    }

    fun refreshNearbyStations(
        gradeOverride: FuelGrade? = null,
        applyGradePriceToActive: Boolean = false
    ) {
        stationsRefreshJob?.cancel()
        stationsRefreshJob = viewModelScope.launch {
            _localState.update { it.copy(isRefreshingStations = true) }
            val state = uiState.value
            val local = _localState.value
            val (center, anchorLabel) = resolveStationAnchor(local)
            val grade = gradeOverride ?: state.activeFuelGrade
            val res = container.fuelPriceProvider.fetchNearbyStations(
                center = center,
                fuelGrade = grade,
                currencyCode = state.unitConfig.currencyCode,
                preferredBrands = state.preferences.pinnedStationBrands,
                restrictToPreferred = state.preferences.restrictToPreferredBrands
            )
            val timeStamp = SimpleDateFormat("h:mm:ss a", Locale.US).format(Date())
            res.onSuccess { quotes ->
                val newActivePrice = if (applyGradePriceToActive) {
                    quotes.firstOrNull()?.pricePerLitreLocal
                        ?: SmartFuelPriceProvider.basePricePerLitreFor(state.unitConfig.currencyCode, grade)
                } else {
                    null
                }
                _localState.update {
                    it.copy(
                        nearbyStations = quotes,
                        isRefreshingStations = false,
                        stationsLastUpdatedLabel = "Updated $timeStamp",
                        stationSearchAnchorLabel = anchorLabel,
                        activeFuelPricePerLitreLocal = newActivePrice ?: it.activeFuelPricePerLitreLocal
                    )
                }
                if (newActivePrice != null) {
                    persistPreferences(
                        uiState.value.preferences.copy(
                            preferredFuelGrade = grade.name,
                            defaultFuelPricePerLitreLocal = newActivePrice
                        )
                    )
                }
            }.onFailure { err ->
                _localState.update {
                    it.copy(
                        isRefreshingStations = false,
                        statusBanner = err.localizedMessage ?: "Could not refresh nearby stations"
                    )
                }
            }
        }
    }

    fun selectStationQuote(quote: FuelStationQuote) {
        _localState.update {
            it.copy(activeFuelPricePerLitreLocal = quote.pricePerLitreLocal)
        }
        val currentPrefs = uiState.value.preferences
        val (updatedPrefs, suggestion) = PreferenceLearningEngine.recordStationInteraction(
            currentPrefs,
            quote.stationName
        )
        viewModelScope.launch {
            persistPreferences(
                updatedPrefs.copy(defaultFuelPricePerLitreLocal = quote.pricePerLitreLocal)
            )
            if (suggestion != null) {
                _localState.update { it.copy(learnedBrandSuggestion = suggestion) }
            }
        }
    }

    fun setManualFuelPrice(pricePerLitreLocal: Double) {
        if (pricePerLitreLocal <= 0.0) return
        _localState.update { it.copy(activeFuelPricePerLitreLocal = pricePerLitreLocal) }
        viewModelScope.launch {
            val current = uiState.value.preferences
            persistPreferences(
                current.copy(defaultFuelPricePerLitreLocal = pricePerLitreLocal)
            )
        }
    }

    fun startLiveTrip() {
        val current = uiState.value
        val selected = current.routeOptions.firstOrNull { it.routeId == current.selectedRouteId }
        val startPoint = current.currentGpsLocation ?: current.originPoint
        val startEpochMs = System.currentTimeMillis()
        lastFixPoint = startPoint
        lastFixTimeMs = startEpochMs

        val scheduledDeparture = selected?.estimatedDepartureEpochMs ?: current.tripSchedule.targetEpochMs
        val scheduledArrival = selected?.estimatedArrivalEpochMs

        _localState.update {
            it.copy(
                lastCompletedTrip = null,
                selectedHistoryTrip = null,
                navViewMode = if (it.navViewMode == LiveNavigationViewMode.OVERVIEW) {
                    LiveNavigationViewMode.ZOOMED_FOLLOW
                } else {
                    it.navViewMode
                },
                liveTrip = LiveTripState(
                    isActive = true,
                    originLabel = current.originLabel,
                    destinationLabel = current.destinationLabel.ifBlank { "Free Drive" },
                    plannedRoute = selected,
                    startedAtEpochMs = startEpochMs,
                    totalPausedMs = 0L,
                    pausedAtEpochMs = null,
                    lastGpsFixEpochMs = startEpochMs,
                    isGpsSignalLost = false,
                    isHealingGap = false,
                    isFinalizingTrip = false,
                    repairedGapCount = 0,
                    estimatedGapDistanceKm = 0.0,
                    tickerElapsedSeconds = 0L,
                    elapsedSeconds = 0L,
                    isCurrentlyIdling = true,
                    scheduledDepartureEpochMs = scheduledDeparture,
                    scheduledArrivalEpochMs = scheduledArrival,
                    breadcrumbs = listOf(startPoint)
                )
            )
        }

        // Immediately resolve actual street address for Point A when starting from Current Location
        if (current.originLabel.equals("Current Location", ignoreCase = true)) {
            viewModelScope.launch {
                val resolvedAddress = container.placeSearchProvider.reverseGeocode(startPoint).getOrNull()
                if (!resolvedAddress.isNullOrBlank()) {
                    _localState.update { state ->
                        val activeLive = state.liveTrip
                        if (activeLive.isActive && activeLive.originLabel.equals("Current Location", ignoreCase = true)) {
                            state.copy(liveTrip = activeLive.copy(originLabel = resolvedAddress))
                        } else {
                            state
                        }
                    }
                }
            }
        }

        tripTickerJob?.cancel()
        tripTickerJob = viewModelScope.launch {
            while (true) {
                delay(1_000L)
                val now = System.currentTimeMillis()
                val snap = uiState.value
                val live = snap.liveTrip
                if (!live.isActive || live.isFinalizingTrip) break
                if (live.isPaused) continue

                val wallElapsedSec = TripRecoveryEngine.computeWallClockElapsedSeconds(
                    startedAtEpochMs = live.startedAtEpochMs,
                    nowEpochMs = now,
                    totalPausedMs = live.totalPausedMs,
                    pausedAtEpochMs = live.pausedAtEpochMs
                )
                val msSinceFix = if (lastFixTimeMs > 0L) (now - lastFixTimeMs) else (now - live.startedAtEpochMs)
                val gpsLost = msSinceFix > TripRecoveryEngine.GPS_SIGNAL_LOST_THRESHOLD_MS

                // Accumulate live stoplight idle fuel only when GPS is online (not during offline blackouts,
                // which are estimated via road routing once GPS reconnects or during end-of-trip back-test).
                val idling = !gpsLost && !live.isHealingGap && (live.isCurrentlyIdling || msSinceFix > 3_500L)
                val idleDeltaL = if (idling) snap.activeVehicle.idleBurnLPerHour / 3600.0 else 0.0
                val price = snap.activeFuelPricePerLitreLocal

                _localState.update { state ->
                    val t = state.liveTrip
                    if (!t.isActive || t.isPaused || t.isFinalizingTrip) return@update state
                    val newElapsed = maxOf(t.elapsedSeconds, wallElapsedSec)
                    val newFuel = t.fuelUsedLitres + idleDeltaL
                    val newIdleFuel = t.idleFuelLitres + idleDeltaL
                    state.copy(
                        liveTrip = t.copy(
                            elapsedSeconds = newElapsed,
                            tickerElapsedSeconds = t.tickerElapsedSeconds + 1L,
                            idleSeconds = if (idling) (t.idleSeconds + 1L).coerceAtMost(newElapsed) else t.idleSeconds,
                            isCurrentlyIdling = idling,
                            isGpsSignalLost = gpsLost,
                            fuelUsedLitres = newFuel,
                            idleFuelLitres = newIdleFuel,
                            costLocal = newFuel * price,
                            idleCostLocal = newIdleFuel * price
                        )
                    )
                }
            }
        }
    }

    fun togglePauseLiveTrip() {
        val current = _localState.value.liveTrip
        if (!current.isActive || current.isFinalizingTrip) return
        val now = System.currentTimeMillis()
        if (current.isPaused) {
            val pausedDurationMs = current.pausedAtEpochMs?.let { (now - it).coerceAtLeast(0L) } ?: 0L
            lastFixPoint = _localState.value.currentGpsLocation ?: current.breadcrumbs.lastOrNull()
            lastFixTimeMs = now
            _localState.update { state ->
                val t = state.liveTrip
                state.copy(
                    liveTrip = t.copy(
                        isPaused = false,
                        totalPausedMs = t.totalPausedMs + pausedDurationMs,
                        pausedAtEpochMs = null,
                        lastGpsFixEpochMs = now,
                        isGpsSignalLost = false,
                        isCurrentlyIdling = true
                    )
                )
            }
        } else {
            val frozenElapsed = TripRecoveryEngine.computeWallClockElapsedSeconds(
                startedAtEpochMs = current.startedAtEpochMs,
                nowEpochMs = now,
                totalPausedMs = current.totalPausedMs,
                pausedAtEpochMs = now
            )
            lastFixPoint = null
            lastFixTimeMs = 0L
            _localState.update { state ->
                val t = state.liveTrip
                state.copy(
                    liveTrip = t.copy(
                        isPaused = true,
                        pausedAtEpochMs = now,
                        elapsedSeconds = maxOf(t.elapsedSeconds, frozenElapsed),
                        currentSpeedKmh = 0.0,
                        isGpsSignalLost = false,
                        isCurrentlyIdling = false
                    )
                )
            }
        }
    }

    fun endLiveTrip() {
        val snap = uiState.value
        val t = snap.liveTrip
        if (!t.isActive || t.isFinalizingTrip) return

        tripTickerJob?.cancel()
        tripTickerJob = null

        val endEpochMs = System.currentTimeMillis()
        val wallClockSec = TripRecoveryEngine.computeWallClockElapsedSeconds(
            startedAtEpochMs = t.startedAtEpochMs,
            nowEpochMs = endEpochMs,
            totalPausedMs = t.totalPausedMs,
            pausedAtEpochMs = t.pausedAtEpochMs
        )

        _localState.update { state ->
            state.copy(
                liveTrip = state.liveTrip.copy(
                    isFinalizingTrip = true,
                    elapsedSeconds = maxOf(state.liveTrip.elapsedSeconds, wallClockSec)
                )
            )
        }

        viewModelScope.launch {
            val latestSnap = uiState.value
            val planned = t.plannedRoute
            val originPt = t.breadcrumbs.firstOrNull() ?: latestSnap.originPoint
            val endPt = latestSnap.currentGpsLocation
                ?: t.breadcrumbs.lastOrNull()
                ?: latestSnap.destinationPoint
                ?: originPt

            // Guarantee Point A (and Free Drive destination if moved) resolves to real street addresses before saving
            val finalOriginLabel = if (t.originLabel.equals("Current Location", ignoreCase = true)) {
                withTimeoutOrNull(2_500L) {
                    container.placeSearchProvider.reverseGeocode(originPt).getOrNull()
                }?.takeIf { it.isNotBlank() } ?: String.format(
                    Locale.US,
                    "Nearby (%.4f, %.4f)",
                    originPt.lat,
                    originPt.lon
                )
            } else {
                t.originLabel
            }

            val finalDestinationLabel = if (t.destinationLabel == "Free Drive") {
                withTimeoutOrNull(2_000L) {
                    container.placeSearchProvider.reverseGeocode(endPt).getOrNull()
                }?.takeIf { it.isNotBlank() } ?: t.destinationLabel
            } else {
                t.destinationLabel
            }

            val backTest = TripRecoveryEngine.runEndOfTripBackTest(
                originPoint = originPt,
                endPoint = endPt,
                trackedDistanceKm = t.distanceKm,
                trackedFuelLitres = t.fuelUsedLitres,
                trackedIdleLitres = t.idleFuelLitres,
                trackedIdleSeconds = t.idleSeconds,
                tickerElapsedSeconds = t.tickerElapsedSeconds,
                wallClockDurationSeconds = wallClockSec,
                breadcrumbs = t.breadcrumbs,
                priorRepairedGapCount = t.repairedGapCount,
                plannedRoute = planned,
                vehicle = latestSnap.activeVehicle,
                fuelPricePerLitreLocal = latestSnap.activeFuelPricePerLitreLocal,
                unitConfig = latestSnap.unitConfig,
                routeProvider = container.routeProvider
            )

            val effectiveL100 = if (backTest.finalDistanceKm >= 0.2) {
                ((backTest.finalFuelUsedLitres / backTest.finalDistanceKm) * 100.0).coerceIn(0.0, 99.0)
            } else {
                latestSnap.activeVehicle.calibratedLPer100Km
            }

            val recordedPoints = when {
                backTest.finalRoutePoints.size >= 2 && backTest.finalDistanceKm >= 0.05 -> backTest.finalRoutePoints
                !planned?.points.isNullOrEmpty() -> planned.points
                else -> backTest.finalRoutePoints
            }

            val stableId = "trip_${endEpochMs}_${(100..999).random()}"
            val record = TripRecord(
                id = stableId,
                tripNumber = 0L,
                schemaVersion = TripRecord.CURRENT_SCHEMA_VERSION,
                userId = currentUserId.orEmpty(),
                vehicleId = latestSnap.activeVehicle.id.ifBlank { "preset" },
                vehicleLabel = latestSnap.activeVehicle.displayTitle,
                originLabel = finalOriginLabel,
                destinationLabel = finalDestinationLabel,
                distanceKm = backTest.finalDistanceKm,
                durationSeconds = backTest.finalDurationSeconds,
                idleSeconds = backTest.finalIdleSeconds,
                fuelUsedLitres = backTest.finalFuelUsedLitres,
                idleFuelLitres = backTest.finalIdleFuelLitres,
                fuelPricePerLitreLocal = latestSnap.activeFuelPricePerLitreLocal,
                currencyCode = latestSnap.unitConfig.currencyCode,
                totalCostLocal = backTest.finalCostLocal,
                effectiveLPer100Km = effectiveL100,
                plannedRouteLabel = planned?.label.orEmpty(),
                estimatedDistanceKm = planned?.distanceKm,
                estimatedDurationSeconds = planned?.durationMinutes?.toLong()?.times(60L),
                estimatedCostLocal = planned?.estimatedCostLocal,
                routePointsEncoded = TripRouteCodec.encode(recordedPoints),
                createdAtEpochMs = endEpochMs,
                startedAtEpochMs = t.startedAtEpochMs,
                endedAtEpochMs = endEpochMs,
                plannedDepartureEpochMs = t.scheduledDepartureEpochMs,
                plannedArrivalEpochMs = t.scheduledArrivalEpochMs,
                failSafeNote = backTest.auditNote,
                wasFailSafeAdjusted = backTest.wasAdjusted
            )

            _localState.update {
                it.copy(
                    liveTrip = LiveTripState(),
                    navViewMode = LiveNavigationViewMode.OVERVIEW,
                    compassMode = CompassRotationMode.NORTH_UP,
                    lastCompletedTrip = record
                )
            }

            tripStore.saveTrip(currentUserId, record)
                .onSuccess { saved ->
                    _localState.update { state ->
                        if (state.lastCompletedTrip?.id == record.id) {
                            state.copy(lastCompletedTrip = saved)
                        } else {
                            state
                        }
                    }
                }
                .onFailure { err ->
                    _localState.update {
                        it.copy(statusBanner = err.localizedMessage ?: "Saved locally; cloud sync pending")
                    }
                }
        }
    }

    fun deleteTrip(trip: TripRecord, onDone: (String) -> Unit = {}) {
        if (trip.id.isBlank()) return
        val label = if (trip.tripNumber > 0L) "Trip #${trip.tripNumber}" else "Trip"
        viewModelScope.launch {
            if (_localState.value.selectedHistoryTrip?.id == trip.id) {
                _localState.update { it.copy(selectedHistoryTrip = null) }
            }
            tripStore.deleteTrip(currentUserId, trip.id)
                .onSuccess {
                    onDone("Deleted $label")
                }
                .onFailure { err ->
                    _localState.update {
                        it.copy(statusBanner = err.localizedMessage ?: "Deleted locally; cloud delete failed")
                    }
                }
        }
    }

    fun inspectTripOnMap(trip: TripRecord) {
        _localState.update {
            it.copy(
                selectedHistoryTrip = trip,
                searchResults = emptyList()
            )
        }
    }

    fun clearInspectedTrip() {
        _localState.update { it.copy(selectedHistoryTrip = null) }
    }

    fun dismissCompletedTripSummary() {
        _localState.update { it.copy(lastCompletedTrip = null) }
    }

    fun dismissStatusBanner() {
        _localState.update { it.copy(statusBanner = null) }
    }

    // --- Vehicle Catalog & Garage ---

    fun loadVehicleYears() {
        if (_wizardState.value.years.isNotEmpty()) return
        viewModelScope.launch {
            _wizardState.update { it.copy(isLoading = true, errorMessage = null) }
            container.vehicleCatalogProvider.getYears()
                .onSuccess { years ->
                    _wizardState.update { it.copy(years = years, isLoading = false) }
                }
                .onFailure { err ->
                    _wizardState.update {
                        it.copy(isLoading = false, errorMessage = err.localizedMessage ?: "Could not load vehicle years")
                    }
                }
        }
    }

    fun selectWizardYear(year: Int) {
        viewModelScope.launch {
            _wizardState.update {
                it.copy(
                    selectedYear = year,
                    selectedMake = null,
                    selectedModel = null,
                    makes = emptyList(),
                    models = emptyList(),
                    options = emptyList(),
                    isLoading = true,
                    errorMessage = null
                )
            }
            container.vehicleCatalogProvider.getMakes(year)
                .onSuccess { makes ->
                    _wizardState.update { it.copy(makes = makes, isLoading = false) }
                }
                .onFailure { err ->
                    _wizardState.update {
                        it.copy(isLoading = false, errorMessage = err.localizedMessage ?: "Failed loading makes")
                    }
                }
        }
    }

    fun selectWizardMake(make: String) {
        val year = _wizardState.value.selectedYear ?: return
        viewModelScope.launch {
            _wizardState.update {
                it.copy(
                    selectedMake = make,
                    selectedModel = null,
                    models = emptyList(),
                    options = emptyList(),
                    isLoading = true,
                    errorMessage = null
                )
            }
            container.vehicleCatalogProvider.getModels(year, make)
                .onSuccess { models ->
                    _wizardState.update { it.copy(models = models, isLoading = false) }
                }
                .onFailure { err ->
                    _wizardState.update {
                        it.copy(isLoading = false, errorMessage = err.localizedMessage ?: "Failed loading models")
                    }
                }
        }
    }

    fun selectWizardModel(model: String) {
        val year = _wizardState.value.selectedYear ?: return
        val make = _wizardState.value.selectedMake ?: return
        viewModelScope.launch {
            _wizardState.update {
                it.copy(selectedModel = model, options = emptyList(), isLoading = true, errorMessage = null)
            }
            container.vehicleCatalogProvider.getOptions(year, make, model)
                .onSuccess { opts ->
                    _wizardState.update { it.copy(options = opts, isLoading = false) }
                }
                .onFailure { err ->
                    _wizardState.update {
                        it.copy(isLoading = false, errorMessage = err.localizedMessage ?: "Failed loading trims")
                    }
                }
        }
    }

    fun addVehicleFromCatalogOption(
        option: VehicleOptionSummary,
        nickname: String = "",
        onDone: () -> Unit
    ) {
        viewModelScope.launch {
            _wizardState.update { it.copy(isLoading = true, errorMessage = null) }
            container.vehicleCatalogProvider.getVehicleSpecs(option.vehicleId)
                .onSuccess { spec ->
                    val newVehicle = VehicleProfile(
                        id = if (currentUserId == null) "guest_veh_${System.currentTimeMillis()}" else "",
                        userId = currentUserId.orEmpty(),
                        year = spec.year,
                        make = spec.make,
                        model = spec.model,
                        trim = spec.trim,
                        nickname = nickname.trim().take(50),
                        fuelType = spec.fuelType.name,
                        factoryCityLPer100Km = spec.cityLPer100Km,
                        factoryHwyLPer100Km = spec.highwayLPer100Km,
                        factoryCombinedLPer100Km = spec.combinedLPer100Km,
                        calibratedLPer100Km = spec.combinedLPer100Km,
                        idleBurnLPerHour = spec.idleBurnLPerHour,
                        primary = true
                    )
                    if (currentUserId == null) {
                        guestVehicles.update { existing ->
                            listOf(newVehicle) + existing.map { it.copy(primary = false) }
                        }
                        _wizardState.update { it.copy(isLoading = false) }
                        onDone()
                    } else {
                        repo.addVehicle(currentUserId, newVehicle, uiState.value.vehicles)
                            .onSuccess {
                                _wizardState.update { it.copy(isLoading = false) }
                                onDone()
                            }
                            .onFailure { err ->
                                _wizardState.update {
                                    it.copy(isLoading = false, errorMessage = err.localizedMessage ?: "Save failed")
                                }
                            }
                    }
                }
                .onFailure { err ->
                    _wizardState.update {
                        it.copy(isLoading = false, errorMessage = err.localizedMessage ?: "Specs lookup failed")
                    }
                }
        }
    }

    fun addCustomVehicle(
        nickname: String,
        year: Long,
        make: String,
        model: String,
        trim: String,
        cityInput: Double?,
        hwyInput: Double?,
        combinedInput: Double,
        efficiencyUnit: EfficiencyUnit,
        idleBurnLPerHour: Double,
        fuelGrade: FuelGrade,
        isTaxiReference: Boolean = false,
        onDone: () -> Unit = {}
    ) {
        val combinedL100 = efficiencyInputToLPer100Km(combinedInput, efficiencyUnit)
        val cityL100 = cityInput?.takeIf { it > 0.5 }
            ?.let { efficiencyInputToLPer100Km(it, efficiencyUnit) }
            ?: (combinedL100 * 1.12).coerceIn(1.0, 50.0)
        val hwyL100 = hwyInput?.takeIf { it > 0.5 }
            ?.let { efficiencyInputToLPer100Km(it, efficiencyUnit) }
            ?: (combinedL100 * 0.84).coerceIn(1.0, 50.0)

        val cleanNick = nickname.trim().take(50)
        val cleanMake = make.trim().take(60).ifBlank { if (isTaxiReference) "Taxi" else "Custom" }
        val cleanModel = model.trim().take(80).ifBlank { cleanNick.ifBlank { "Vehicle" } }
        val role = if (isTaxiReference || cleanMake.contains("taxi", ignoreCase = true) || cleanModel.contains("taxi", ignoreCase = true)) {
            VehicleRole.TAXI_REFERENCE.name
        } else {
            VehicleRole.PERSONAL.name
        }
        val newVehicle = VehicleProfile(
            id = if (currentUserId == null) "guest_veh_${System.currentTimeMillis()}" else "",
            userId = currentUserId.orEmpty(),
            year = year.coerceIn(1980L, 2035L),
            make = cleanMake,
            model = cleanModel,
            trim = trim.trim().take(100),
            nickname = cleanNick,
            vehicleRole = role,
            fuelType = fuelGrade.name,
            factoryCityLPer100Km = cityL100,
            factoryHwyLPer100Km = hwyL100,
            factoryCombinedLPer100Km = combinedL100,
            calibratedLPer100Km = combinedL100,
            idleBurnLPerHour = idleBurnLPerHour.coerceIn(0.05, 10.0),
            primary = true
        )
        if (currentUserId == null) {
            guestVehicles.update { existing ->
                listOf(newVehicle) + existing.map { it.copy(primary = false) }
            }
            onDone()
        } else {
            viewModelScope.launch {
                repo.addVehicle(currentUserId, newVehicle, uiState.value.vehicles)
                    .onSuccess { onDone() }
                    .onFailure { err ->
                        _localState.update {
                            it.copy(statusBanner = err.localizedMessage ?: "Could not save vehicle")
                        }
                    }
            }
        }
    }

    fun updateVehicleSpecsManually(
        vehicleId: String,
        nickname: String,
        cityInput: Double?,
        hwyInput: Double?,
        combinedInput: Double,
        efficiencyUnit: EfficiencyUnit,
        idleBurnLPerHour: Double,
        onDone: (String) -> Unit
    ) {
        if (vehicleId.isBlank() || combinedInput <= 0.1) return
        val newCombined = efficiencyInputToLPer100Km(combinedInput, efficiencyUnit)
        val newCity = cityInput?.takeIf { it > 0.5 }
            ?.let { efficiencyInputToLPer100Km(it, efficiencyUnit) }
            ?: (newCombined * 1.12).coerceIn(1.0, 50.0)
        val newHwy = hwyInput?.takeIf { it > 0.5 }
            ?.let { efficiencyInputToLPer100Km(it, efficiencyUnit) }
            ?: (newCombined * 0.84).coerceIn(1.0, 50.0)

        val formatted = FuelCostEngine.formatEfficiency(newCombined, efficiencyUnit)
        val label = nickname.trim().ifBlank { "vehicle" }
        if (currentUserId == null) {
            guestVehicles.update { list ->
                list.map { v ->
                    if (v.id == vehicleId) {
                        v.copy(
                            nickname = nickname.trim().take(50),
                            factoryCityLPer100Km = newCity,
                            factoryHwyLPer100Km = newHwy,
                            factoryCombinedLPer100Km = newCombined,
                            calibratedLPer100Km = newCombined,
                            idleBurnLPerHour = idleBurnLPerHour.coerceIn(0.0, 10.0)
                        )
                    } else {
                        v
                    }
                }
            }
            onDone("Updated $label to $formatted")
        } else {
            viewModelScope.launch {
                repo.updateVehicleSpecs(
                    userId = currentUserId,
                    vehicleId = vehicleId,
                    nickname = nickname,
                    cityLPer100Km = newCity,
                    hwyLPer100Km = newHwy,
                    calibratedLPer100Km = newCombined,
                    idleBurnLPerHour = idleBurnLPerHour
                ).onSuccess {
                    onDone("Updated $label to $formatted")
                }.onFailure { err ->
                    _localState.update {
                        it.copy(statusBanner = err.localizedMessage ?: "Could not update vehicle")
                    }
                }
            }
        }
    }

    fun deleteVehicle(vehicle: VehicleProfile, onDone: (String) -> Unit = {}) {
        if (vehicle.id.isBlank()) return
        if (currentUserId == null) {
            guestVehicles.update { list ->
                val remaining = list.filter { it.id != vehicle.id }
                if (vehicle.primary && remaining.isNotEmpty()) {
                    remaining.mapIndexed { idx, v -> v.copy(primary = idx == 0) }
                } else {
                    remaining
                }
            }
            onDone("Removed ${vehicle.displayTitle}")
        } else {
            val remaining = uiState.value.vehicles.filter { it.id != vehicle.id }
            viewModelScope.launch {
                repo.deleteVehicle(currentUserId, vehicle.id)
                    .onSuccess {
                        if (vehicle.primary && remaining.isNotEmpty()) {
                            repo.setPrimaryVehicle(currentUserId, remaining.first().id, remaining)
                        }
                        onDone("Removed ${vehicle.displayTitle}")
                    }
                    .onFailure { err ->
                        _localState.update {
                            it.copy(statusBanner = err.localizedMessage ?: "Could not delete vehicle")
                        }
                    }
            }
        }
    }

    fun selectPrimaryVehicle(vehicleId: String) {
        if (currentUserId == null) {
            guestVehicles.update { list ->
                list.map { it.copy(primary = it.id == vehicleId) }
                    .sortedByDescending { it.primary }
            }
        } else {
            viewModelScope.launch {
                repo.setPrimaryVehicle(currentUserId, vehicleId, uiState.value.vehicles)
            }
        }
    }

    private fun efficiencyInputToLPer100Km(value: Double, unit: EfficiencyUnit): Double {
        return when (unit) {
            EfficiencyUnit.L_PER_100KM -> value.coerceIn(1.5, 45.0)
            EfficiencyUnit.MPG_US -> FuelCostEngine.mpgToLPer100Km(value)
            EfficiencyUnit.KM_PER_L -> if (value <= 0.1) 8.5 else (100.0 / value).coerceIn(1.5, 45.0)
        }
    }

    // --- Adaptive Account Preferences & Region Profiles ---

    fun applyRegionConfig(newConfig: UnitConfig) {
        viewModelScope.launch {
            val current = uiState.value.preferences
            val updated = current.copy(
                regionProfileId = newConfig.regionProfileId.name,
                distanceUnit = newConfig.distanceUnit.name,
                efficiencyUnit = newConfig.efficiencyUnit.name,
                fuelVolumeUnit = newConfig.fuelVolumeUnit.name,
                currencyCode = newConfig.currencyCode,
                currencySymbol = newConfig.currencySymbol,
                defaultFuelPricePerLitreLocal = newConfig.defaultFuelPricePerLitreLocal
            )
            _localState.update { it.copy(activeFuelPricePerLitreLocal = newConfig.defaultFuelPricePerLitreLocal) }
            persistPreferences(updated)
            refreshNearbyStations()
        }
    }

    fun updateFuelGrade(grade: FuelGrade) {
        val normalized = if (grade == FuelGrade.HYBRID) FuelGrade.REGULAR else grade
        optimisticFuelGrade = normalized
        val state = uiState.value
        val gradeBasePrice = SmartFuelPriceProvider.basePricePerLitreFor(state.unitConfig.currencyCode, normalized)
        _localState.update {
            it.copy(
                activeFuelGrade = normalized,
                activeFuelPricePerLitreLocal = gradeBasePrice
            )
        }
        viewModelScope.launch {
            val current = uiState.value.preferences
            persistPreferences(
                current.copy(
                    preferredFuelGrade = normalized.name,
                    defaultFuelPricePerLitreLocal = gradeBasePrice
                )
            )
            refreshNearbyStations(gradeOverride = normalized, applyGradePriceToActive = true)
        }
    }

    fun updateRoutePriority(priority: RoutePriority) {
        viewModelScope.launch {
            val current = uiState.value.preferences
            persistPreferences(current.copy(routePriority = priority.name))
        }
    }

    fun setAccountType(accountType: AccountType) {
        viewModelScope.launch {
            prefsDataStore.saveAccountType(accountType)
            val current = uiState.value.preferences
            persistPreferences(current.copy(accountType = accountType.name))
        }
    }

    fun toggleRoadPreferences(
        avoidTolls: Boolean? = null,
        avoidHighways: Boolean? = null,
        avoidFerries: Boolean? = null
    ) {
        viewModelScope.launch {
            val current = uiState.value.preferences
            val updated = current.copy(
                avoidTolls = avoidTolls ?: current.avoidTolls,
                avoidHighways = avoidHighways ?: current.avoidHighways,
                avoidFerries = avoidFerries ?: current.avoidFerries
            )
            persistPreferences(updated)
            recalculateRoutesIfReady()
        }
    }

    fun togglePreferredStationBrand(brand: String) {
        val clean = brand.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            val current = uiState.value.preferences
            val list = current.pinnedStationBrands.toMutableList()
            if (list.any { it.equals(clean, ignoreCase = true) }) {
                list.removeAll { it.equals(clean, ignoreCase = true) }
            } else {
                list.add(clean)
            }
            persistPreferences(current.copy(pinnedStationBrands = list.take(15)))
            refreshNearbyStations()
        }
    }

    fun toggleRestrictToPreferredBrands(enabled: Boolean) {
        viewModelScope.launch {
            val current = uiState.value.preferences
            persistPreferences(current.copy(restrictToPreferredBrands = enabled))
            refreshNearbyStations()
        }
    }

    fun acceptBrandSuggestion(brand: String) {
        _localState.update { it.copy(learnedBrandSuggestion = null) }
        viewModelScope.launch {
            val current = uiState.value.preferences
            val list = (current.pinnedStationBrands + brand).distinct().take(15)
            persistPreferences(
                current.copy(pinnedStationBrands = list, restrictToPreferredBrands = true)
            )
            refreshNearbyStations()
        }
    }

    fun dismissBrandSuggestion() {
        _localState.update { it.copy(learnedBrandSuggestion = null) }
    }

    // --- AI Photo Odometer & Receipt Calibration ---

    fun scanReceiptAndOdometer(images: List<Bitmap>) {
        viewModelScope.launch {
            _scanState.value = ScanState(isScanning = true)
            val res = container.receiptScanner.scanOdometerAndReceipt(images, uiState.value.unitConfig)
            res.onSuccess { data ->
                _scanState.value = ScanState(isScanning = false, extracted = data)
            }.onFailure { err ->
                _scanState.value = ScanState(
                    isScanning = false,
                    errorMessage = err.localizedMessage ?: "Failed to analyze photo"
                )
            }
        }
    }

    fun resetScanState() {
        _scanState.value = ScanState()
    }

    fun saveCalibratedFillUp(
        odometerInput: Double,
        odometerInMiles: Boolean,
        volumeInput: Double,
        volumeInGallons: Boolean,
        pricePerDisplayUnit: Double,
        totalPaid: Double,
        stationName: String,
        fromAiScan: Boolean,
        onSaved: (String) -> Unit
    ) {
        val state = uiState.value
        val activeVeh = state.activeVehicle
        if (activeVeh.id.isBlank()) {
            _scanState.update { it.copy(errorMessage = "Please save a vehicle in your Garage first.") }
            return
        }

        val odometerKm = if (odometerInMiles) odometerInput * FuelCostEngine.KM_PER_MILE else odometerInput
        val litres = if (volumeInGallons) volumeInput * FuelCostEngine.LITRES_PER_US_GALLON else volumeInput
        val pricePerLitre = if (volumeInGallons) {
            pricePerDisplayUnit / FuelCostEngine.LITRES_PER_US_GALLON
        } else {
            pricePerDisplayUnit
        }

        val outcome = EfficiencyCalibrator.calibrateFromFillUp(activeVeh, odometerKm, litres)
        val normalizedBrand = PreferenceLearningEngine.normalizeStationBrand(stationName)

        val fillUp = FillUpCalibration(
            id = if (currentUserId == null) "guest_fill_${System.currentTimeMillis()}" else "",
            userId = currentUserId.orEmpty(),
            vehicleId = activeVeh.id,
            odometerKm = odometerKm,
            litres = litres,
            pricePerLitreLocal = pricePerLitre,
            currencyCode = state.unitConfig.currencyCode,
            totalPaidLocal = totalPaid,
            stationName = stationName.trim(),
            normalizedStationBrand = normalizedBrand,
            computedLPer100Km = outcome.observedLPer100Km,
            source = if (fromAiScan) CalibrationSource.AI_PHOTO_SCAN.name else CalibrationSource.MANUAL.name
        )

        viewModelScope.launch {
            val isSuccess = if (currentUserId == null) {
                guestFillUps.update { listOf(fillUp) + it }
                guestVehicles.update { list ->
                    list.map { v ->
                        if (v.id == activeVeh.id) {
                            v.copy(
                                calibratedLPer100Km = outcome.updatedCalibratedLPer100Km,
                                lastOdometerKm = outcome.updatedOdometerKm
                            )
                        } else {
                            v
                        }
                    }
                }
                true
            } else {
                val res = repo.saveFillUpAndUpdateVehicle(
                    userId = currentUserId,
                    fillUp = fillUp,
                    updatedCalibratedLPer100Km = outcome.updatedCalibratedLPer100Km,
                    updatedOdometerKm = outcome.updatedOdometerKm
                )
                if (res.isFailure) {
                    _scanState.update {
                        it.copy(
                            errorMessage = res.exceptionOrNull()?.localizedMessage ?: "Could not save fill-up"
                        )
                    }
                }
                res.isSuccess
            }

            if (isSuccess) {
                val (updatedPrefs, suggestion) = PreferenceLearningEngine.recordStationInteraction(
                    state.preferences,
                    stationName
                )
                persistPreferences(
                    updatedPrefs.copy(
                        defaultFuelPricePerLitreLocal = if (pricePerLitre > 0.0) pricePerLitre else updatedPrefs.defaultFuelPricePerLitreLocal
                    )
                )
                if (pricePerLitre > 0.0) {
                    _localState.update { it.copy(activeFuelPricePerLitreLocal = pricePerLitre) }
                }
                if (suggestion != null) {
                    _localState.update { it.copy(learnedBrandSuggestion = suggestion) }
                }
                val effText = FuelCostEngine.formatEfficiency(
                    outcome.updatedCalibratedLPer100Km,
                    state.unitConfig.efficiencyUnit
                )
                val msg = if (outcome.didCalibrate) {
                    "Calibrated ${activeVeh.displayTitle} to $effText"
                } else {
                    "Fill-up logged! Add one more fill-up after driving 25+ km to calibrate efficiency."
                }
                onSaved(msg)
            }
        }
    }

    // --- Saved Gas Receipts & Retroactive Trip Fuel Rate Updates ---

    fun scanGasReceiptImage(bitmap: Bitmap) {
        viewModelScope.launch {
            _scanState.value = ScanState(isScanning = true)
            val res = container.receiptScanner.scanOdometerAndReceipt(listOf(bitmap), uiState.value.unitConfig)
            res.onSuccess { data ->
                _scanState.value = ScanState(isScanning = false, extracted = data)
            }.onFailure { err ->
                _scanState.value = ScanState(
                    isScanning = false,
                    errorMessage = err.localizedMessage ?: "Could not read gas receipt"
                )
            }
        }
    }

    fun saveGasReceipt(
        priceInput: Double,
        volumeUnit: FuelVolumeUnit,
        volumeInput: Double?,
        totalPaidInput: Double?,
        stationName: String,
        receiptDateEpochMs: Long,
        fromAiScan: Boolean,
        alsoSetAsActiveFuelPrice: Boolean,
        notes: String = "",
        onSaved: (String) -> Unit
    ) {
        val state = uiState.value
        val (pricePerLitre, normalizedDisplayPrice) = ReceiptRateEngine.normalizeOcrUnitPriceToPerLitre(
            rawPrice = priceInput,
            volumeUnit = volumeUnit,
            currencyCode = state.unitConfig.currencyCode
        )
        if (pricePerLitre <= 0.0) {
            _scanState.update { it.copy(errorMessage = "Enter a valid fuel unit price.") }
            return
        }

        val volumeLitres = volumeInput?.takeIf { it > 0.0 }?.let { v ->
            when (volumeUnit) {
                FuelVolumeUnit.LITRE -> v
                FuelVolumeUnit.US_GALLON -> v * FuelCostEngine.LITRES_PER_US_GALLON
            }
        }
        val cleanStation = stationName.trim().ifBlank { "Gas Receipt" }
        val normalizedBrand = PreferenceLearningEngine.normalizeStationBrand(cleanStation)

        val receipt = FuelReceipt(
            id = "",
            userId = currentUserId.orEmpty(),
            stationName = cleanStation.take(120),
            normalizedStationBrand = normalizedBrand.take(60),
            pricePerLitreLocal = pricePerLitre,
            displayUnitPrice = normalizedDisplayPrice,
            volumeUnit = volumeUnit.name,
            fuelVolumeLitres = volumeLitres,
            totalPaidLocal = totalPaidInput?.takeIf { it > 0.0 },
            currencyCode = state.unitConfig.currencyCode,
            receiptDateEpochMs = receiptDateEpochMs,
            appliedTripCount = 0,
            source = if (fromAiScan) CalibrationSource.AI_PHOTO_SCAN.name else CalibrationSource.MANUAL.name,
            notes = notes.trim().take(300)
        )

        viewModelScope.launch {
            receiptStore.saveReceipt(currentUserId, receipt)
                .onSuccess { saved ->
                    if (stationName.isNotBlank()) {
                        val (updatedPrefs, suggestion) = PreferenceLearningEngine.recordStationInteraction(
                            state.preferences,
                            cleanStation
                        )
                        val prefsToSave = if (alsoSetAsActiveFuelPrice) {
                            updatedPrefs.copy(defaultFuelPricePerLitreLocal = pricePerLitre)
                        } else {
                            updatedPrefs
                        }
                        persistPreferences(prefsToSave)
                        if (suggestion != null) {
                            _localState.update { it.copy(learnedBrandSuggestion = suggestion) }
                        }
                    } else if (alsoSetAsActiveFuelPrice) {
                        persistPreferences(
                            state.preferences.copy(defaultFuelPricePerLitreLocal = pricePerLitre)
                        )
                    }
                    if (alsoSetAsActiveFuelPrice) {
                        _localState.update { it.copy(activeFuelPricePerLitreLocal = pricePerLitre) }
                    }
                    val rateLabel = FuelCostEngine.formatFuelUnitPrice(saved.pricePerLitreLocal, state.unitConfig)
                    onSaved("Saved ${saved.stationName} receipt ($rateLabel)")
                }
                .onFailure { err ->
                    _localState.update {
                        it.copy(statusBanner = err.localizedMessage ?: "Receipt saved locally; cloud sync pending")
                    }
                    onSaved("Saved receipt locally")
                }
        }
    }

    fun deleteGasReceipt(receipt: FuelReceipt, onDone: (String) -> Unit = {}) {
        if (receipt.id.isBlank()) return
        viewModelScope.launch {
            receiptStore.deleteReceipt(currentUserId, receipt.id)
                .onSuccess { onDone("Deleted ${receipt.stationName} receipt") }
                .onFailure { err ->
                    _localState.update {
                        it.copy(statusBanner = err.localizedMessage ?: "Deleted locally; cloud delete failed")
                    }
                }
        }
    }

    fun applyReceiptRateToDateRange(
        receipt: FuelReceipt,
        startLocalMs: Long,
        endLocalMs: Long,
        onDone: (String) -> Unit
    ) {
        val state = uiState.value
        val preview = ReceiptRateEngine.previewReceiptApplication(
            trips = state.trips,
            receipt = receipt,
            startLocalMs = startLocalMs,
            endLocalMs = endLocalMs,
            unitConfig = state.unitConfig
        )
        if (preview.updatedTrips.isEmpty()) {
            onDone("No trips found between ${ReceiptRateEngine.formatDateRange(startLocalMs, endLocalMs)}.")
            return
        }

        viewModelScope.launch {
            val tripRes = tripStore.updateTrips(currentUserId, preview.updatedTrips)
            receiptStore.updateAppliedRange(
                userId = currentUserId,
                receipt = receipt,
                appliedFromEpochMs = startLocalMs,
                appliedToEpochMs = endLocalMs,
                appliedTripCount = preview.updatedTrips.size
            )
            // Keep selectedHistoryTrip / lastCompletedTrip fresh if one of them was updated
            val updatedById = preview.updatedTrips.associateBy { it.id }
            _localState.update { local ->
                local.copy(
                    selectedHistoryTrip = local.selectedHistoryTrip?.let { updatedById[it.id] ?: it },
                    lastCompletedTrip = local.lastCompletedTrip?.let { updatedById[it.id] ?: it }
                )
            }
            val rateLabel = FuelCostEngine.formatFuelUnitPrice(receipt.pricePerLitreLocal, state.unitConfig)
            val count = preview.updatedTrips.size
            val noun = if (count == 1) "trip" else "trips"
            if (tripRes.isSuccess) {
                onDone("Updated $count $noun to $rateLabel")
            } else {
                _localState.update {
                    it.copy(statusBanner = tripRes.exceptionOrNull()?.localizedMessage ?: "Updated locally; cloud sync pending")
                }
                onDone("Updated $count $noun locally to $rateLabel")
            }
        }
    }
}
