package com.example.ui.trips

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.TableRows
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.trips.TripRouteCodec
import com.example.domain.engine.FuelCostEngine
import com.example.domain.model.TripRecord
import com.example.domain.model.UnitConfig
import com.example.ui.theme.TabularTelemetryStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

enum class TripsViewMode {
    CARDS,
    TABLE
}

/**
 * Modular Trips History feature tab.
 * Designed as an independent feature module backed by the versioned `trips_table` Room database
 * and Cloud Firestore sync, supporting both Card and Relational Table layouts, deletion with
 * confirmation, and one-tap route replay on the map.
 */
@Composable
fun TripsTabContent(
    trips: List<TripRecord>,
    unitConfig: UnitConfig,
    isGuestMode: Boolean,
    onViewTripRoute: (TripRecord) -> Unit,
    onDeleteTrip: (TripRecord) -> Unit
) {
    var viewMode by remember { mutableStateOf(TripsViewMode.CARDS) }
    var pendingDeleteTrip by remember { mutableStateOf<TripRecord?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            TripSummaryMetricsCard(
                trips = trips,
                unitConfig = unitConfig,
                isGuestMode = isGuestMode
            )
        }

        if (trips.isNotEmpty()) {
            item {
                TripsViewModeHeader(
                    tripCount = trips.size,
                    viewMode = viewMode,
                    onSelectMode = { viewMode = it }
                )
            }
        }

        if (trips.isEmpty()) {
            item {
                TripsEmptyStateCard()
            }
        } else if (viewMode == TripsViewMode.TABLE) {
            item {
                TripsRelationalTable(
                    trips = trips,
                    unitConfig = unitConfig,
                    onViewRoute = onViewTripRoute,
                    onRequestDelete = { pendingDeleteTrip = it }
                )
            }
        } else {
            items(trips, key = { it.id }) { trip ->
                TripHistoryCard(
                    trip = trip,
                    unitConfig = unitConfig,
                    onViewRoute = { onViewTripRoute(trip) },
                    onRequestDelete = { pendingDeleteTrip = trip }
                )
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }

    pendingDeleteTrip?.let { target ->
        DeleteTripConfirmationDialog(
            trip = target,
            unitConfig = unitConfig,
            onConfirmDelete = {
                pendingDeleteTrip = null
                onDeleteTrip(target)
            },
            onDismiss = { pendingDeleteTrip = null }
        )
    }
}

@Composable
private fun TripSummaryMetricsCard(
    trips: List<TripRecord>,
    unitConfig: UnitConfig,
    isGuestMode: Boolean
) {
    val totalDistanceKm = trips.sumOf { it.distanceKm }
    val totalCost = trips.sumOf { it.totalCostLocal }
    val totalFuelL = trips.sumOf { it.fuelUsedLitres }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "TRIP LOGBOOK",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(99.dp)
                ) {
                    Text(
                        text = if (isGuestMode) "Local DB • v${TripRecord.CURRENT_SCHEMA_VERSION}" else "Local DB + Cloud Sync",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("Total Spent", style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = FuelCostEngine.formatCurrency(totalCost, unitConfig),
                        style = TabularTelemetryStyle.copy(color = MaterialTheme.colorScheme.primary)
                    )
                }
                Column {
                    Text("Distance", style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = FuelCostEngine.formatDistance(totalDistanceKm, unitConfig.distanceUnit),
                        style = TabularTelemetryStyle
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Fuel Used", style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = FuelCostEngine.formatVolume(totalFuelL, unitConfig.fuelVolumeUnit),
                        style = TabularTelemetryStyle
                    )
                }
            }
        }
    }
}

@Composable
private fun TripsViewModeHeader(
    tripCount: Int,
    viewMode: TripsViewMode,
    onSelectMode: (TripsViewMode) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "$tripCount Saved ${if (tripCount == 1) "Trip" else "Trips"}",
            style = MaterialTheme.typography.titleMedium
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = viewMode == TripsViewMode.CARDS,
                onClick = { onSelectMode(TripsViewMode.CARDS) },
                leadingIcon = {
                    Icon(Icons.Default.ViewAgenda, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                label = { Text("Cards") },
                modifier = Modifier.testTag("trips_view_cards_chip")
            )
            FilterChip(
                selected = viewMode == TripsViewMode.TABLE,
                onClick = { onSelectMode(TripsViewMode.TABLE) },
                leadingIcon = {
                    Icon(Icons.Default.TableRows, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                label = { Text("Table") },
                modifier = Modifier.testTag("trips_view_table_chip")
            )
        }
    }
}

@Composable
private fun TripsEmptyStateCard() {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "No Trips Logged Yet",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "Start a planned route or Free Drive trip from the map. Each completed trip is saved in your versioned trip database with its route path, cost, distance, and driving time.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TripHistoryCard(
    trip: TripRecord,
    unitConfig: UnitConfig,
    onViewRoute: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val hasRoute = remember(trip.routePointsEncoded) {
        TripRouteCodec.decode(trip.routePointsEncoded).isNotEmpty()
    }
    val tripNumberLabel = if (trip.tripNumber > 0L) "Trip #${trip.tripNumber}" else "Trip"

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("trip_card_${trip.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = tripNumberLabel,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = formatTripDate(trip.effectiveTimestampMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "${trip.currencyCode} ${String.format(Locale.US, "%.2f", trip.totalCostLocal)}",
                    style = MaterialTheme.typography.titleMedium.merge(TabularTelemetryStyle),
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Text(
                text = "${trip.originLabel} -> ${trip.destinationLabel}",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = "${trip.vehicleLabel} • ${FuelCostEngine.formatDistance(trip.distanceKm, unitConfig.distanceUnit)} • ${formatTripDuration(trip.durationSeconds)} • ${FuelCostEngine.formatVolume(trip.fuelUsedLitres, unitConfig.fuelVolumeUnit)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            trip.estimatedCostLocal?.let { est ->
                Text(
                    text = "Estimate: ${trip.currencyCode} ${String.format(Locale.US, "%.2f", est)} -> Actual: ${trip.currencyCode} ${String.format(Locale.US, "%.2f", trip.totalCostLocal)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (trip.plannedDepartureEpochMs != null && trip.plannedArrivalEpochMs != null) {
                Text(
                    text = "Schedule: ${formatClockOnly(trip.plannedDepartureEpochMs)} -> ${formatClockOnly(trip.plannedArrivalEpochMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (trip.idleSeconds > 0) {
                val idleCost = trip.idleFuelLitres * trip.fuelPricePerLitreLocal
                Text(
                    text = "Idle wait: ${formatTripDuration(trip.idleSeconds)} (${String.format(Locale.US, "%.2f", idleCost)} ${trip.currencyCode})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }

            if (trip.failSafeNote.isNotBlank() && trip.wasFailSafeAdjusted) {
                Text(
                    text = trip.failSafeNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onViewRoute,
                    enabled = hasRoute,
                    modifier = Modifier
                        .height(44.dp)
                        .testTag("view_trip_route_${trip.id}")
                ) {
                    Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (hasRoute) "View Route on Map" else "No Route Saved")
                }

                IconButton(
                    onClick = onRequestDelete,
                    modifier = Modifier.testTag("delete_trip_${trip.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete $tripNumberLabel",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun TripsRelationalTable(
    trips: List<TripRecord>,
    unitConfig: UnitConfig,
    onViewRoute: (TripRecord) -> Unit,
    onRequestDelete: (TripRecord) -> Unit
) {
    val hScroll = rememberScrollState()

    Surface(
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("trips_relational_table")
    ) {
        Column(modifier = Modifier.horizontalScroll(hScroll)) {
            // Table Header Row matching database columns
            Row(
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TableHeaderCell("#", 48.dp)
                TableHeaderCell("Date", 112.dp)
                TableHeaderCell("Route", 180.dp)
                TableHeaderCell("Cost", 86.dp)
                TableHeaderCell("Est. Cost", 86.dp)
                TableHeaderCell("Distance", 82.dp)
                TableHeaderCell("Time", 78.dp)
                TableHeaderCell("Fuel", 76.dp)
                TableHeaderCell("Idle", 72.dp)
                TableHeaderCell("Vehicle", 130.dp)
                TableHeaderCell("Actions", 104.dp)
            }
            HorizontalDivider()

            trips.forEachIndexed { index, trip ->
                val rowBg = if (index % 2 == 0) {
                    MaterialTheme.colorScheme.surface
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                }
                val hasRoute = remember(trip.routePointsEncoded) {
                    TripRouteCodec.decode(trip.routePointsEncoded).isNotEmpty()
                }
                Row(
                    modifier = Modifier
                        .background(rowBg)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TableBodyCell(
                        text = if (trip.tripNumber > 0L) "#${trip.tripNumber}" else "-",
                        width = 48.dp,
                        isBold = true
                    )
                    TableBodyCell(formatTripDate(trip.effectiveTimestampMs), 112.dp)
                    TableBodyCell("${trip.originLabel} -> ${trip.destinationLabel}", 180.dp)
                    TableBodyCell(
                        text = "${trip.currencyCode} ${String.format(Locale.US, "%.2f", trip.totalCostLocal)}",
                        width = 86.dp,
                        isBold = true
                    )
                    TableBodyCell(
                        text = trip.estimatedCostLocal?.let {
                            "${trip.currencyCode} ${String.format(Locale.US, "%.2f", it)}"
                        } ?: "—",
                        width = 86.dp
                    )
                    TableBodyCell(
                        FuelCostEngine.formatDistance(trip.distanceKm, unitConfig.distanceUnit),
                        82.dp
                    )
                    TableBodyCell(formatTripDuration(trip.durationSeconds), 78.dp)
                    TableBodyCell(
                        FuelCostEngine.formatVolume(trip.fuelUsedLitres, unitConfig.fuelVolumeUnit),
                        76.dp
                    )
                    TableBodyCell(formatTripDuration(trip.idleSeconds), 72.dp)
                    TableBodyCell(trip.vehicleLabel, 130.dp)
                    Row(
                        modifier = Modifier.width(104.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { onViewRoute(trip) },
                            enabled = hasRoute,
                            modifier = Modifier.testTag("table_view_route_${trip.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Map,
                                contentDescription = "View route for Trip #${trip.tripNumber}",
                                tint = if (hasRoute) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                }
                            )
                        }
                        IconButton(
                            onClick = { onRequestDelete(trip) },
                            modifier = Modifier.testTag("table_delete_trip_${trip.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Delete Trip #${trip.tripNumber}",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
                if (index < trips.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                }
            }
        }
    }
}

@Composable
private fun TableHeaderCell(text: String, width: Dp) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .width(width)
            .padding(end = 6.dp)
    )
}

@Composable
private fun TableBodyCell(text: String, width: Dp, isBold: Boolean = false) {
    Text(
        text = text,
        style = if (isBold) {
            MaterialTheme.typography.bodySmall.merge(TabularTelemetryStyle).copy(fontWeight = FontWeight.SemiBold)
        } else {
            MaterialTheme.typography.bodySmall
        },
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .width(width)
            .padding(end = 6.dp)
    )
}

@Composable
fun DeleteTripConfirmationDialog(
    trip: TripRecord,
    unitConfig: UnitConfig,
    onConfirmDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val label = if (trip.tripNumber > 0L) "Trip #${trip.tripNumber}" else "this trip"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Delete $label?", style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "This permanently removes the trip record and its saved route path from your trip database.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "${trip.originLabel} -> ${trip.destinationLabel}",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "${trip.currencyCode} ${String.format(Locale.US, "%.2f", trip.totalCostLocal)} • ${FuelCostEngine.formatDistance(trip.distanceKm, unitConfig.distanceUnit)} • ${formatTripDuration(trip.durationSeconds)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmDelete,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("confirm_delete_trip_button")
            ) {
                Text("Delete Trip")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("cancel_delete_trip_button")
            ) {
                Text("Cancel")
            }
        }
    )
}

/**
 * Floating bottom deck shown on the map when inspecting a saved historical trip's route.
 */
@Composable
fun InspectedTripMapCard(
    trip: TripRecord,
    unitConfig: UnitConfig,
    onClose: () -> Unit,
    onDeleteTrip: (TripRecord) -> Unit,
    modifier: Modifier = Modifier
) {
    var showDeleteConfirm by remember(trip.id) { mutableStateOf(false) }
    val tripLabel = if (trip.tripNumber > 0L) "TRIP #${trip.tripNumber} ROUTE" else "SAVED TRIP ROUTE"

    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        tonalElevation = 8.dp,
        shadowElevation = 12.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("inspected_trip_map_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = tripLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Text(
                        text = formatTripDate(trip.effectiveTimestampMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.testTag("delete_inspected_trip_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Delete trip",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("close_trip_replay_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close trip route view"
                        )
                    }
                }
            }

            Text(
                text = "${trip.originLabel} -> ${trip.destinationLabel}",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text("Trip Cost", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = "${trip.currencyCode} ${String.format(Locale.US, "%.2f", trip.totalCostLocal)}",
                        style = MaterialTheme.typography.headlineMedium.merge(TabularTelemetryStyle),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Distance • Time", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = "${FuelCostEngine.formatDistance(trip.distanceKm, unitConfig.distanceUnit)} • ${formatTripDuration(trip.durationSeconds)}",
                        style = TabularTelemetryStyle
                    )
                }
            }

            trip.estimatedCostLocal?.let { est ->
                val diff = trip.totalCostLocal - est
                val diffLabel = when {
                    abs(diff) < 0.01 -> "Matched estimate"
                    diff < 0.0 -> "${trip.currencyCode} ${String.format(Locale.US, "%.2f", abs(diff))} under est."
                    else -> "${trip.currencyCode} ${String.format(Locale.US, "%.2f", diff)} over est."
                }
                Text(
                    text = "Initial Est: ${trip.currencyCode} ${String.format(Locale.US, "%.2f", est)} ($diffLabel)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Text(
                text = "${trip.vehicleLabel} • Fuel ${FuelCostEngine.formatVolume(trip.fuelUsedLitres, unitConfig.fuelVolumeUnit)} • Idle ${formatTripDuration(trip.idleSeconds)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (trip.failSafeNote.isNotBlank()) {
                Text(
                    text = trip.failSafeNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (trip.wasFailSafeAdjusted) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.secondary
                    }
                )
            }

            OutlinedButton(
                onClick = onClose,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("done_trip_replay_button")
            ) {
                Text("Back to Route Planner")
            }
        }
    }

    if (showDeleteConfirm) {
        DeleteTripConfirmationDialog(
            trip = trip,
            unitConfig = unitConfig,
            onConfirmDelete = {
                showDeleteConfirm = false
                onDeleteTrip(trip)
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }
}

private fun formatTripDate(epochMs: Long): String {
    if (epochMs <= 0L) return "Saved"
    return SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(epochMs))
}

private fun formatClockOnly(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    return SimpleDateFormat("h:mm a", Locale.US).format(Date(epochMs))
}

private fun formatTripDuration(seconds: Long): String {
    val hrs = seconds / 3600L
    val mins = (seconds % 3600L) / 60L
    val secs = seconds % 60L
    return if (hrs > 0L) {
        String.format(Locale.US, "%dh %02dm", hrs, mins)
    } else if (mins > 0L) {
        String.format(Locale.US, "%dm %02ds", mins, secs)
    } else {
        "${secs}s"
    }
}
