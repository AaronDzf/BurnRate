package com.example.ui.cockpit

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.engine.FuelCostEngine
import com.example.domain.model.TripScheduleMode
import com.example.ui.auth.onGoogleSignInClicked
import com.example.ui.auth.signOut
import com.example.ui.calibration.CalibratePhotoDialog
import com.example.ui.garage.AddVehicleMode
import com.example.ui.garage.GarageAndPreferencesSheet
import com.example.ui.map.TripMapCanvas
import com.example.ui.routes.SavedRoutesDialog
import com.example.ui.trips.InspectedTripMapCard
import com.example.viewmodel.CloudSyncState
import com.example.viewmodel.FuelLensViewModel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class SearchTarget {
    ORIGIN,
    DESTINATION
}

@Composable
fun MapCockpitScreen(
    viewModel: FuelLensViewModel
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val wizardState by viewModel.wizardState.collectAsStateWithLifecycle()
    val scanState by viewModel.scanState.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    var showGarageSheet by remember { mutableStateOf(false) }
    var garageInitialTab by remember { mutableIntStateOf(0) }
    var garageAddMode by remember { mutableStateOf(AddVehicleMode.NONE) }
    var showFuelSheet by remember { mutableStateOf(false) }
    var showCalibrateDialog by remember { mutableStateOf(false) }
    var showEndTripConfirm by remember { mutableStateOf(false) }
    var showSavedRoutesDialog by remember { mutableStateOf(false) }
    var showTripScheduleDialog by remember { mutableStateOf(false) }
    var onboardingDismissed by remember { mutableStateOf(false) }
    var recenterTrigger by remember { mutableIntStateOf(0) }
    var zoomStepTrigger by remember { mutableStateOf(0 to 0.0) }
    var compassHeadingDeg by remember { mutableFloatStateOf(0f) }

    var searchTarget by remember { mutableStateOf(SearchTarget.DESTINATION) }
    var queryText by remember { mutableStateOf("") }
    var isEditingOrigin by remember { mutableStateOf(false) }

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        viewModel.onLocationPermissionResult(granted)
    }

    LaunchedEffect(Unit) {
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (hasFine || hasCoarse) {
            viewModel.onLocationPermissionResult(true)
        } else {
            locationLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    LaunchedEffect(uiState.statusBanner) {
        val msg = uiState.statusBanner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.dismissStatusBanner()
    }

    BackHandler(enabled = uiState.selectedHistoryTrip != null) {
        viewModel.clearInspectedTrip()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize()) {
            // Layer 1: Full-screen map canvas
            TripMapCanvas(
                origin = uiState.originPoint,
                destination = uiState.destinationPoint,
                currentGpsLocation = uiState.currentGpsLocation,
                routeOptions = uiState.routeOptions,
                selectedRouteId = uiState.selectedRouteId,
                liveTrip = uiState.liveTrip,
                nearbyStations = uiState.nearbyStations,
                unitConfig = uiState.unitConfig,
                onRouteSelected = viewModel::selectRoute,
                onStationSelected = { station ->
                    viewModel.selectStationQuote(station)
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            "Applied ${station.stationName}: ${
                                FuelCostEngine.formatFuelUnitPrice(station.pricePerLitreLocal, uiState.unitConfig)
                            }"
                        )
                    }
                },
                recenterTrigger = recenterTrigger,
                inspectedTrip = uiState.selectedHistoryTrip,
                navViewMode = uiState.navViewMode,
                compassMode = uiState.compassMode,
                gpsBearingDegrees = uiState.liveGpsBearingDegrees,
                zoomStepTrigger = zoomStepTrigger,
                onHeadingChanged = { compassHeadingDeg = it }
            )

            // Layer 2: Top Floating Controls (Pills + Point A -> Point B Search)
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Status Pills Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                        shape = RoundedCornerShape(99.dp),
                        tonalElevation = 4.dp,
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .clickable { showFuelSheet = true }
                            .testTag("fuel_price_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.LocalGasStation,
                                contentDescription = "Local fuel price",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "${
                                    FuelCostEngine.formatFuelUnitPrice(
                                        uiState.activeFuelPricePerLitreLocal,
                                        uiState.unitConfig
                                    )
                                } • ${uiState.activeFuelGrade.shortLabel}",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                        shape = RoundedCornerShape(99.dp),
                        tonalElevation = 4.dp,
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .clickable {
                                garageInitialTab = 0
                                garageAddMode = AddVehicleMode.NONE
                                showGarageSheet = true
                            }
                            .testTag("garage_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.DirectionsCar,
                                contentDescription = "Open Garage",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (uiState.vehicles.isEmpty()) {
                                    "Pick Your Car"
                                } else {
                                    "${uiState.activeVehicle.shortBadgeLabel} • ${
                                        FuelCostEngine.formatEfficiency(
                                            uiState.activeVehicle.calibratedLPer100Km,
                                            uiState.unitConfig.efficiencyUnit
                                        )
                                    }"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1
                            )
                        }
                    }
                }

                if (uiState.syncState is CloudSyncState.Error) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = (uiState.syncState as CloudSyncState.Error).message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                // Point A -> Point B Input Card (hidden during active drive or saved trip route replay to maximize map space)
                if (!uiState.liveTrip.isActive && uiState.selectedHistoryTrip == null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                        shape = MaterialTheme.shapes.large,
                        tonalElevation = 5.dp,
                        shadowElevation = 6.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Origin (Point A) row
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        searchTarget = SearchTarget.ORIGIN
                                        isEditingOrigin = true
                                        queryText = if (uiState.isOriginCurrentLocation) "" else uiState.originLabel
                                    }
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                                    .testTag("edit_origin_button"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        Icons.Default.MyLocation,
                                        contentDescription = "Origin Point A",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "From: ${uiState.originLabel}",
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1
                                    )
                                }
                                if (!uiState.isOriginCurrentLocation) {
                                    TextButton(
                                        onClick = {
                                            isEditingOrigin = false
                                            viewModel.setOriginToCurrentLocation()
                                        },
                                        modifier = Modifier.testTag("reset_origin_gps_button")
                                    ) {
                                        Text("Use GPS")
                                    }
                                }
                            }

                            if (isEditingOrigin) {
                                OutlinedTextField(
                                    value = queryText,
                                    onValueChange = {
                                        queryText = it
                                        searchTarget = SearchTarget.ORIGIN
                                        viewModel.searchPlaces(it)
                                    },
                                    placeholder = { Text("Search Point A (Origin)...") },
                                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                    trailingIcon = {
                                        IconButton(onClick = {
                                            isEditingOrigin = false
                                            queryText = uiState.destinationLabel
                                            searchTarget = SearchTarget.DESTINATION
                                            viewModel.clearSearchResults()
                                        }) {
                                            Icon(Icons.Default.Close, contentDescription = "Close origin search")
                                        }
                                    },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("origin_search_input")
                                )
                            } else {
                                OutlinedTextField(
                                    value = queryText.ifEmpty { uiState.destinationLabel },
                                    onValueChange = {
                                        queryText = it
                                        searchTarget = SearchTarget.DESTINATION
                                        viewModel.searchPlaces(it)
                                    },
                                    placeholder = { Text("Where to? (Point B)") },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Place,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.tertiary
                                        )
                                    },
                                    trailingIcon = {
                                        if (uiState.isSearchingPlaces) {
                                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                        } else if (queryText.isNotEmpty() || uiState.destinationLabel.isNotEmpty()) {
                                            IconButton(onClick = {
                                                queryText = ""
                                                viewModel.clearSearchResults()
                                            }) {
                                                Icon(Icons.Default.Close, contentDescription = "Clear destination")
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("destination_search_input")
                                )
                            }

                            if (uiState.searchResults.isNotEmpty()) {
                                HorizontalDivider()
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 200.dp)
                                ) {
                                    items(uiState.searchResults, key = { it.id }) { place ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    focusManager.clearFocus()
                                                    if (searchTarget == SearchTarget.ORIGIN) {
                                                        viewModel.setOriginPlace(place)
                                                        isEditingOrigin = false
                                                        queryText = uiState.destinationLabel
                                                    } else {
                                                        queryText = place.title
                                                        viewModel.setDestinationPlace(place)
                                                    }
                                                }
                                                .padding(vertical = 10.dp, horizontal = 6.dp)
                                                .testTag("place_suggestion_item"),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                Icons.Default.Place,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(10.dp))
                                            Column {
                                                Text(place.title, style = MaterialTheme.typography.titleMedium)
                                                if (place.subtitle.isNotBlank()) {
                                                    Text(
                                                        place.subtitle,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                                    }
                                }
                            } else if (!isEditingOrigin) {
                                // Schedule & Road Preferences Row
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    contentPadding = PaddingValues(horizontal = 2.dp)
                                ) {
                                    item {
                                        val schedLabel = when (uiState.tripSchedule.mode) {
                                            TripScheduleMode.LEAVE_NOW -> "Leave Now"
                                            TripScheduleMode.DEPART_AT -> {
                                                val t = uiState.tripSchedule.targetEpochMs?.let {
                                                    SimpleDateFormat("h:mm a", Locale.US).format(Date(it))
                                                } ?: ""
                                                "Depart $t".trim()
                                            }
                                            TripScheduleMode.ARRIVE_BY -> {
                                                val t = uiState.tripSchedule.targetEpochMs?.let {
                                                    SimpleDateFormat("h:mm a", Locale.US).format(Date(it))
                                                } ?: ""
                                                "Arrive $t".trim()
                                            }
                                        }
                                        FilterChip(
                                            selected = uiState.tripSchedule.mode != TripScheduleMode.LEAVE_NOW,
                                            onClick = { showTripScheduleDialog = true },
                                            leadingIcon = {
                                                Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                                            },
                                            label = { Text(schedLabel) },
                                            modifier = Modifier.testTag("trip_schedule_button")
                                        )
                                    }
                                    item {
                                        val tolls = uiState.preferences.avoidTolls
                                        FilterChip(
                                            selected = tolls,
                                            onClick = { viewModel.toggleRoadPreferences(avoidTolls = !tolls) },
                                            label = { Text("Avoid Tolls") },
                                            modifier = Modifier.testTag("avoid_tolls_chip")
                                        )
                                    }
                                    item {
                                        val highways = uiState.preferences.avoidHighways
                                        FilterChip(
                                            selected = highways,
                                            onClick = { viewModel.toggleRoadPreferences(avoidHighways = !highways) },
                                            label = { Text("Avoid Highway") },
                                            modifier = Modifier.testTag("avoid_highways_chip")
                                        )
                                    }
                                    item {
                                        val ferries = uiState.preferences.avoidFerries
                                        FilterChip(
                                            selected = ferries,
                                            onClick = { viewModel.toggleRoadPreferences(avoidFerries = !ferries) },
                                            label = { Text("Avoid ferries") },
                                            modifier = Modifier.testTag("avoid_ferries_chip")
                                        )
                                    }
                                }

                                // User-defined Saved Routes Row
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    contentPadding = PaddingValues(horizontal = 2.dp)
                                ) {
                                    item {
                                        SuggestionChip(
                                            onClick = { showSavedRoutesDialog = true },
                                            icon = {
                                                Icon(Icons.Default.Bookmark, contentDescription = null, modifier = Modifier.size(16.dp))
                                            },
                                            label = {
                                                Text(
                                                    if (uiState.savedRoutes.isEmpty()) "Saved Routes" else "Saved Routes (${uiState.savedRoutes.size})"
                                                )
                                            },
                                            modifier = Modifier.testTag("saved_routes_button")
                                        )
                                    }
                                    if (uiState.destinationPoint != null) {
                                        item {
                                            SuggestionChip(
                                                onClick = { showSavedRoutesDialog = true },
                                                icon = {
                                                    Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                                },
                                                label = { Text("Save A->B") },
                                                modifier = Modifier.testTag("quick_save_route_chip")
                                            )
                                        }
                                    }
                                    items(uiState.savedRoutes, key = { it.id }) { saved ->
                                        SuggestionChip(
                                            onClick = {
                                                queryText = saved.destinationLabel
                                                viewModel.applySavedRoute(saved)
                                            },
                                            label = { Text(saved.displayTitle) },
                                            modifier = Modifier.testTag("quick_saved_route_${saved.id}")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Learned Station Brand Suggestion Banner
                val learned = uiState.learnedBrandSuggestion
                if (learned != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Pin ${learned.brand} (${learned.fillCount}x used) as preferred chain?",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { viewModel.acceptBrandSuggestion(learned.brand) },
                                modifier = Modifier.testTag("accept_brand_suggestion_button")
                            ) {
                                Text("Pin")
                            }
                            TextButton(onClick = viewModel::dismissBrandSuggestion) {
                                Text("No")
                            }
                        }
                    }
                }

                // Non-blocking First-Time Vehicle Onboarding Banner
                if (uiState.needsFirstVehicleOnboarding && !onboardingDismissed && !uiState.liveTrip.isActive && uiState.selectedHistoryTrip == null) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = MaterialTheme.shapes.medium,
                        tonalElevation = 4.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Pick your car for exact fuel math",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                TextButton(onClick = { onboardingDismissed = true }) {
                                    Text("Later")
                                }
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    onClick = {
                                        garageInitialTab = 0
                                        garageAddMode = AddVehicleMode.MANUAL
                                        showGarageSheet = true
                                    },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("open_manual_vehicle_setup_button")
                                ) {
                                    Text("Manual Setup")
                                }
                                TextButton(
                                    onClick = {
                                        garageInitialTab = 0
                                        garageAddMode = AddVehicleMode.DATABASE
                                        showGarageSheet = true
                                    },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("open_vehicle_setup_button")
                                ) {
                                    Text("Search Database")
                                }
                            }
                        }
                    }
                }
            }

            if (uiState.liveTrip.isActive) {
                LiveNavigationControlsOverlay(
                    navViewMode = uiState.navViewMode,
                    compassMode = uiState.compassMode,
                    headingDegrees = compassHeadingDeg,
                    onSelectNavViewMode = viewModel::setNavViewMode,
                    onCycleCompassMode = viewModel::cycleCompassMode,
                    onZoomIn = { zoomStepTrigger = (zoomStepTrigger.first + 1) to 1.0 },
                    onZoomOut = { zoomStepTrigger = (zoomStepTrigger.first + 1) to -1.0 },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = 66.dp, end = 12.dp)
                )
            }

            // Layer 3: Recenter GPS Floating Action Button + Bottom Route Deck / Live HUD
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .navigationBarsPadding(),
                horizontalAlignment = Alignment.End
            ) {
                SmallFloatingActionButton(
                    onClick = {
                        recenterTrigger += 1
                        if (!uiState.hasLocationPermission) {
                            locationLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(end = 14.dp, bottom = 10.dp)
                        .testTag("recenter_gps_fab")
                ) {
                    Icon(Icons.Default.GpsFixed, contentDescription = "Recenter map on GPS")
                }

                val inspectedTrip = uiState.selectedHistoryTrip
                if (uiState.liveTrip.isActive) {
                    LiveTripHudCard(
                        liveTrip = uiState.liveTrip,
                        unitConfig = uiState.unitConfig,
                        onTogglePause = viewModel::togglePauseLiveTrip,
                        onEndTrip = { showEndTripConfirm = true }
                    )
                } else if (inspectedTrip != null) {
                    InspectedTripMapCard(
                        trip = inspectedTrip,
                        unitConfig = uiState.unitConfig,
                        onClose = viewModel::clearInspectedTrip,
                        onDeleteTrip = { trip ->
                            viewModel.deleteTrip(trip) { msg ->
                                scope.launch { snackbarHostState.showSnackbar(msg) }
                            }
                        }
                    )
                } else {
                    PreTripRouteDeck(
                        routeOptions = uiState.routeOptions,
                        selectedRouteId = uiState.selectedRouteId,
                        unitConfig = uiState.unitConfig,
                        isCalculating = uiState.isCalculatingRoutes,
                        routeError = uiState.routeError,
                        hasDestination = uiState.destinationPoint != null,
                        onSelectRoute = viewModel::selectRoute,
                        onStartTrip = viewModel::startLiveTrip
                    )
                }
            }
        }
    }

    if (showFuelSheet) {
        FuelStationPickerSheet(
            activePricePerLitreLocal = uiState.activeFuelPricePerLitreLocal,
            nearbyStations = uiState.nearbyStations,
            isRefreshingStations = uiState.isRefreshingStations,
            lastUpdatedLabel = uiState.stationsLastUpdatedLabel,
            unitConfig = uiState.unitConfig,
            preferredGrade = uiState.activeFuelGrade,
            supportsLiveStations = uiState.supportsLiveStations,
            stationSearchScope = uiState.stationSearchScope,
            stationSearchAnchorLabel = uiState.stationSearchAnchorLabel,
            hasDestination = uiState.destinationPoint != null,
            destinationLabel = uiState.destinationLabel,
            customLocationLabel = uiState.customStationSearchLabel,
            stationPlaceResults = uiState.stationPlaceResults,
            isSearchingStationPlaces = uiState.isSearchingStationPlaces,
            onSelectFuelGrade = viewModel::updateFuelGrade,
            onSelectStationSearchScope = viewModel::setStationSearchScope,
            onSearchStationLocations = viewModel::searchStationLocations,
            onSelectCustomStationLocation = viewModel::selectCustomStationLocation,
            onClearStationLocationSearch = viewModel::clearStationLocationSearch,
            onSelectStation = viewModel::selectStationQuote,
            onApplyManualPrice = viewModel::setManualFuelPrice,
            onRefreshStations = { viewModel.refreshNearbyStations() },
            onDismiss = { showFuelSheet = false }
        )
    }

    if (showGarageSheet) {
        GarageAndPreferencesSheet(
            uiState = uiState,
            wizardState = wizardState,
            scanState = scanState,
            initialTab = garageInitialTab,
            initialAddMode = garageAddMode,
            onSelectPrimaryVehicle = viewModel::selectPrimaryVehicle,
            onDeleteVehicle = { vehicle ->
                viewModel.deleteVehicle(vehicle) { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            },
            onUpdateSpecsManually = { vehicleId, nick, city, hwy, comb, unit, idleVal ->
                viewModel.updateVehicleSpecsManually(vehicleId, nick, city, hwy, comb, unit, idleVal) { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            },
            onAddCustomVehicle = { nick, year, make, model, trim, city, hwy, comb, unit, idle, grade, taxi ->
                viewModel.addCustomVehicle(nick, year, make, model, trim, city, hwy, comb, unit, idle, grade, taxi) {
                    val label = nick.trim().ifBlank { "$year $make $model".trim() }
                    scope.launch { snackbarHostState.showSnackbar("Saved $label") }
                }
            },
            onLoadYears = viewModel::loadVehicleYears,
            onSelectYear = viewModel::selectWizardYear,
            onSelectMake = viewModel::selectWizardMake,
            onSelectModel = viewModel::selectWizardModel,
            onAddCatalogOption = { opt, nick ->
                viewModel.addVehicleFromCatalogOption(opt, nick) {
                    val label = nick.trim().ifBlank { opt.label }
                    scope.launch { snackbarHostState.showSnackbar("Added $label") }
                }
            },
            onOpenCalibratePhoto = {
                showGarageSheet = false
                viewModel.resetScanState()
                showCalibrateDialog = true
            },
            onScanGasReceiptPhoto = viewModel::scanGasReceiptImage,
            onResetScanState = viewModel::resetScanState,
            onSaveGasReceipt = { price, unit, vol, total, station, dateMs, fromAi, setActive, notes ->
                viewModel.saveGasReceipt(
                    priceInput = price,
                    volumeUnit = unit,
                    volumeInput = vol,
                    totalPaidInput = total,
                    stationName = station,
                    receiptDateEpochMs = dateMs,
                    fromAiScan = fromAi,
                    alsoSetAsActiveFuelPrice = setActive,
                    notes = notes,
                    onSaved = { msg ->
                        scope.launch { snackbarHostState.showSnackbar(msg) }
                    }
                )
            },
            onApplyReceiptToDates = { receipt, startMs, endMs ->
                viewModel.applyReceiptRateToDateRange(receipt, startMs, endMs) { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            },
            onDeleteGasReceipt = { receipt ->
                viewModel.deleteGasReceipt(receipt) { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            },
            onApplyRegionConfig = viewModel::applyRegionConfig,
            onUpdateFuelGrade = viewModel::updateFuelGrade,
            onUpdateRoutePriority = viewModel::updateRoutePriority,
            onTogglePreferredBrand = viewModel::togglePreferredStationBrand,
            onToggleRestrictBrands = viewModel::toggleRestrictToPreferredBrands,
            onSetAccountType = viewModel::setAccountType,
            onToggleRoadPreferences = viewModel::toggleRoadPreferences,
            onViewTripRoute = { trip ->
                showGarageSheet = false
                viewModel.inspectTripOnMap(trip)
            },
            onDeleteTrip = { trip ->
                viewModel.deleteTrip(trip) { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            },
            onSignInToSave = {
                onGoogleSignInClicked(
                    context = context,
                    credentialManager = credentialManager,
                    onAuthSuccess = {
                        showGarageSheet = false
                        scope.launch {
                            snackbarHostState.showSnackbar("Signed in with Google — cloud sync active")
                        }
                    },
                    onAuthError = { msg ->
                        scope.launch { snackbarHostState.showSnackbar(msg) }
                    },
                    scope = scope
                )
            },
            onSignOut = {
                showGarageSheet = false
                signOut(credentialManager, scope)
            },
            onDismiss = { showGarageSheet = false }
        )
    }

    if (showSavedRoutesDialog) {
        SavedRoutesDialog(
            savedRoutes = uiState.savedRoutes,
            currentOriginLabel = uiState.originLabel,
            currentOriginPoint = uiState.originPoint,
            currentDestinationLabel = uiState.destinationLabel,
            currentDestinationPoint = uiState.destinationPoint,
            currentRoadPreferences = uiState.preferences.roadPreferences,
            searchResults = uiState.searchResults,
            isSearchingPlaces = uiState.isSearchingPlaces,
            onSearchPlaces = viewModel::searchPlaces,
            onClearSearch = viewModel::clearSearchResults,
            onSaveRoute = { name, origLbl, origPt, destLbl, destPt, roadPrefs ->
                viewModel.saveSavedRoute(name, origLbl, origPt, destLbl, destPt, roadPrefs) { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            },
            onApplySavedRoute = { route ->
                queryText = route.destinationLabel
                viewModel.applySavedRoute(route)
            },
            onDeleteSavedRoute = { route ->
                viewModel.deleteSavedRoute(route) { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            },
            onDismiss = { showSavedRoutesDialog = false }
        )
    }

    if (showTripScheduleDialog) {
        TripScheduleDialog(
            currentSchedule = uiState.tripSchedule,
            onApplySchedule = viewModel::updateTripSchedule,
            onDismiss = { showTripScheduleDialog = false }
        )
    }

    if (showCalibrateDialog) {
        CalibratePhotoDialog(
            activeVehicle = uiState.activeVehicle,
            unitConfig = uiState.unitConfig,
            scanState = scanState,
            onScanImages = viewModel::scanReceiptAndOdometer,
            onSaveCalibration = { odo, odoMiles, vol, volGal, price, total, station, fromAi ->
                viewModel.saveCalibratedFillUp(
                    odometerInput = odo,
                    odometerInMiles = odoMiles,
                    volumeInput = vol,
                    volumeInGallons = volGal,
                    pricePerDisplayUnit = price,
                    totalPaid = total,
                    stationName = station,
                    fromAiScan = fromAi,
                    onSaved = { msg ->
                        showCalibrateDialog = false
                        scope.launch { snackbarHostState.showSnackbar(msg) }
                    }
                )
            },
            onDismiss = { showCalibrateDialog = false }
        )
    }

    if (showEndTripConfirm && uiState.liveTrip.isActive) {
        EndTripConfirmationDialog(
            liveTrip = uiState.liveTrip,
            unitConfig = uiState.unitConfig,
            isGuestMode = uiState.isGuestMode,
            onConfirmEnd = {
                showEndTripConfirm = false
                viewModel.endLiveTrip()
            },
            onDismiss = { showEndTripConfirm = false }
        )
    }

    uiState.lastCompletedTrip?.let { completedTrip ->
        CompletedTripSummaryDialog(
            trip = completedTrip,
            unitConfig = uiState.unitConfig,
            isGuestMode = uiState.isGuestMode,
            isDemoMode = uiState.isDemoMode,
            onDismiss = viewModel::dismissCompletedTripSummary
        )
    }
}
