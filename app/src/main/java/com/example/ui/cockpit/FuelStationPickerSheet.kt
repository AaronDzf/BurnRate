package com.example.ui.cockpit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.domain.engine.FuelCostEngine
import com.example.domain.model.FuelGrade
import com.example.domain.model.FuelStationQuote
import com.example.domain.model.PlaceSuggestion
import com.example.domain.model.StationSearchScope
import com.example.domain.model.UnitConfig
import com.example.ui.theme.TabularTelemetryStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FuelStationPickerSheet(
    activePricePerLitreLocal: Double,
    nearbyStations: List<FuelStationQuote>,
    isRefreshingStations: Boolean,
    lastUpdatedLabel: String,
    unitConfig: UnitConfig,
    preferredGrade: FuelGrade,
    supportsLiveStations: Boolean,
    stationSearchScope: StationSearchScope,
    stationSearchAnchorLabel: String,
    hasDestination: Boolean,
    destinationLabel: String,
    customLocationLabel: String,
    stationPlaceResults: List<PlaceSuggestion>,
    isSearchingStationPlaces: Boolean,
    onSelectFuelGrade: (FuelGrade) -> Unit,
    onSelectStationSearchScope: (StationSearchScope) -> Unit,
    onSearchStationLocations: (String) -> Unit,
    onSelectCustomStationLocation: (PlaceSuggestion) -> Unit,
    onClearStationLocationSearch: () -> Unit,
    onSelectStation: (FuelStationQuote) -> Unit,
    onApplyManualPrice: (Double) -> Unit,
    onRefreshStations: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val focusManager = LocalFocusManager.current
    val initialDisplay = FuelCostEngine.pricePerLitreToDisplayUnit(
        activePricePerLitreLocal,
        unitConfig.fuelVolumeUnit
    )
    var manualPriceText by remember(activePricePerLitreLocal, unitConfig.fuelVolumeUnit) {
        mutableStateOf(String.format(Locale.US, "%.3f", initialDisplay))
    }
    var customLocationQuery by remember(customLocationLabel) {
        mutableStateOf(customLocationLabel)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header + Live Refresh Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Fuel Price & Stations",
                        style = MaterialTheme.typography.titleLarge
                    )
                    val subtitle = buildString {
                        append(if (supportsLiveStations) "Live pump prices" else "OSM stations & regional est.")
                        append(" • Near ")
                        append(stationSearchAnchorLabel)
                        if (lastUpdatedLabel.isNotBlank()) {
                            append(" • ")
                            append(lastUpdatedLabel)
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                }
                IconButton(
                    onClick = onRefreshStations,
                    enabled = !isRefreshingStations,
                    modifier = Modifier.testTag("refresh_stations_button")
                ) {
                    if (isRefreshingStations) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh nearby stations")
                    }
                }
            }

            // 1. Fuel Type Selector (Octanes + Diesel)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Fuel Type",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FuelGrade.PUMP_GRADES.forEach { grade ->
                        FilterChip(
                            selected = preferredGrade == grade ||
                                (preferredGrade == FuelGrade.HYBRID && grade == FuelGrade.REGULAR),
                            onClick = { onSelectFuelGrade(grade) },
                            label = { Text(grade.displayName) },
                            modifier = Modifier.testTag("fuel_grade_chip_${grade.name}")
                        )
                    }
                }
            }

            // 2. Search Location Selector: Current Location | Destination | Select Location
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Search Stations Near",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = stationSearchScope == StationSearchScope.CURRENT_LOCATION,
                        onClick = { onSelectStationSearchScope(StationSearchScope.CURRENT_LOCATION) },
                        leadingIcon = {
                            Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("Current Location") },
                        modifier = Modifier.testTag("station_scope_current")
                    )
                    FilterChip(
                        selected = stationSearchScope == StationSearchScope.DESTINATION,
                        onClick = { onSelectStationSearchScope(StationSearchScope.DESTINATION) },
                        leadingIcon = {
                            Icon(Icons.Default.Flag, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = {
                            Text(
                                if (hasDestination && destinationLabel.isNotBlank()) {
                                    "Destination (${destinationLabel.take(14)})"
                                } else {
                                    "Destination"
                                }
                            )
                        },
                        modifier = Modifier.testTag("station_scope_destination")
                    )
                    FilterChip(
                        selected = stationSearchScope == StationSearchScope.CUSTOM_LOCATION,
                        onClick = { onSelectStationSearchScope(StationSearchScope.CUSTOM_LOCATION) },
                        leadingIcon = {
                            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("Select Location") },
                        modifier = Modifier.testTag("station_scope_custom")
                    )
                }

                if (stationSearchScope == StationSearchScope.DESTINATION && !hasDestination) {
                    Text(
                        text = "No destination set on the map yet — showing stations near your current location. Set Point B or choose Select Location.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }

                if (stationSearchScope == StationSearchScope.CUSTOM_LOCATION) {
                    OutlinedTextField(
                        value = customLocationQuery,
                        onValueChange = {
                            customLocationQuery = it
                            onSearchStationLocations(it)
                        },
                        label = { Text("Search area, intersection, or address") },
                        placeholder = { Text("e.g. Markham, Yonge & Eglinton, Mississauga") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (isSearchingStationPlaces) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else if (customLocationQuery.isNotEmpty()) {
                                IconButton(onClick = {
                                    customLocationQuery = ""
                                    onClearStationLocationSearch()
                                }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear location search")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("station_location_search_input")
                    )

                    if (stationPlaceResults.isNotEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 160.dp)
                            ) {
                                items(stationPlaceResults, key = { it.id }) { place ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                focusManager.clearFocus()
                                                customLocationQuery = place.title
                                                onSelectCustomStationLocation(place)
                                            }
                                            .padding(horizontal = 12.dp, vertical = 10.dp)
                                            .testTag("station_place_suggestion"),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Default.Place,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Column {
                                            Text(place.title, style = MaterialTheme.typography.titleSmall)
                                            if (place.subtitle.isNotBlank()) {
                                                Text(
                                                    text = place.subtitle,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                                }
                            }
                        }
                    }
                }
            }

            // 3. Manual Custom Price Override Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = manualPriceText,
                    onValueChange = { manualPriceText = it },
                    label = {
                        Text("Custom ${preferredGrade.shortLabel} (${unitConfig.currencySymbol}/${unitConfig.fuelVolumeUnit.shortLabel} ${unitConfig.currencyCode})")
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("manual_fuel_price_input")
                )
                Button(
                    onClick = {
                        val parsed = manualPriceText.toDoubleOrNull()
                        if (parsed != null && parsed > 0.0) {
                            val perLitre = FuelCostEngine.displayUnitPriceToPerLitre(
                                parsed,
                                unitConfig.fuelVolumeUnit
                            )
                            onApplyManualPrice(perLitre)
                            onDismiss()
                        }
                    },
                    modifier = Modifier
                        .height(54.dp)
                        .testTag("apply_manual_price_button")
                ) {
                    Text("Set")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Stations (${nearbyStations.size}) • ${preferredGrade.displayName}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (isRefreshingStations) {
                    Text(
                        text = "Searching...",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // 4. Nearby Stations List
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(nearbyStations, key = { it.stationId }) { station ->
                    val isSelected = kotlin.math.abs(station.pricePerLitreLocal - activePricePerLitreLocal) < 0.002
                    Surface(
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        },
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectStation(station)
                                onDismiss()
                            }
                            .testTag("station_quote_${station.stationId}")
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = if (station.isPreferredBrand) Icons.Default.Star else Icons.Default.LocalGasStation,
                                    contentDescription = null,
                                    tint = if (station.isPreferredBrand) {
                                        MaterialTheme.colorScheme.tertiary
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    }
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = station.stationName,
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    val locationMeta = buildString {
                                        station.distanceFromSearchKm?.let { d ->
                                            append(FuelCostEngine.formatDistance(d, unitConfig.distanceUnit))
                                            append(" away")
                                        }
                                        if (station.addressSubtitle.isNotBlank()) {
                                            if (isNotEmpty()) append(" • ")
                                            append(station.addressSubtitle)
                                        }
                                    }
                                    if (locationMeta.isNotBlank()) {
                                        Text(
                                            text = locationMeta,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                    Text(
                                        text = station.updatedHint,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = FuelCostEngine.formatFuelUnitPrice(station.pricePerLitreLocal, unitConfig),
                                    style = TabularTelemetryStyle.copy(
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                )
                                if (isSelected) {
                                    Spacer(Modifier.width(6.dp))
                                    Icon(
                                        Icons.Default.CheckCircle,
                                        contentDescription = "Active price",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
