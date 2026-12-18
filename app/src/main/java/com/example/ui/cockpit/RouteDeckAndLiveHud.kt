package com.example.ui.cockpit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.engine.FuelCostEngine
import com.example.domain.model.CompassRotationMode
import com.example.domain.model.LiveNavigationViewMode
import com.example.domain.model.LiveTripState
import com.example.domain.model.RouteOption
import com.example.domain.model.TripRecord
import com.example.domain.model.UnitConfig
import com.example.ui.theme.TabularTelemetryStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@Composable
fun PreTripRouteDeck(
    routeOptions: List<RouteOption>,
    selectedRouteId: String?,
    unitConfig: UnitConfig,
    isCalculating: Boolean,
    routeError: String?,
    hasDestination: Boolean,
    onSelectRoute: (String) -> Unit,
    onStartTrip: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        tonalElevation = 6.dp,
        shadowElevation = 10.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (isCalculating) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(
                        text = "Calculating Route A vs Route B fuel & idle cost...",
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            } else if (routeError != null) {
                Text(
                    text = routeError,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            } else if (routeOptions.isNotEmpty()) {
                val cheapest = routeOptions.minByOrNull { it.estimatedCostLocal }
                val mostExpensive = routeOptions.maxByOrNull { it.estimatedCostLocal }
                val maxSpread = ((mostExpensive?.estimatedCostLocal ?: 0.0) - (cheapest?.estimatedCostLocal ?: 0.0))
                if (routeOptions.size > 1 && maxSpread >= 0.02) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${routeOptions.size} Routes Compared",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(99.dp)
                        ) {
                            Text(
                                text = "Save up to ${FuelCostEngine.formatCurrency(maxSpread, unitConfig)}",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(routeOptions, key = { it.routeId }) { route ->
                        val isSelected = route.routeId == selectedRouteId
                        RouteComparisonCard(
                            route = route,
                            isSelected = isSelected,
                            unitConfig = unitConfig,
                            onClick = { onSelectRoute(route.routeId) }
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Ready to Drive",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Pick a destination above to compare routes, or start Free Drive tracking.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Button(
                onClick = onStartTrip,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(52.dp)
                    .testTag("start_trip_button")
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (hasDestination && routeOptions.isNotEmpty()) {
                        "Start Trip"
                    } else {
                        "Start Free Drive Tracker"
                    },
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}

@Composable
private fun RouteComparisonCard(
    route: RouteOption,
    isSelected: Boolean,
    unitConfig: UnitConfig,
    onClick: () -> Unit
) {
    val borderColor = when {
        isSelected && route.isCheapest -> MaterialTheme.colorScheme.primary
        isSelected -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
    }

    Surface(
        color = if (isSelected) {
            MaterialTheme.colorScheme.surfaceVariant
        } else {
            MaterialTheme.colorScheme.surface
        },
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(if (isSelected) 2.dp else 1.dp, borderColor),
        modifier = Modifier
            .width(236.dp)
            .clickable(onClick = onClick)
            .testTag("route_option_card_${route.routeId}")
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
                val badgeText = when {
                    route.isCheapest -> "CHEAPEST"
                    route.isFastest -> "FASTEST"
                    else -> route.providerTag.uppercase()
                }
                val badgeBg = when {
                    route.isCheapest -> MaterialTheme.colorScheme.primaryContainer
                    route.isFastest -> MaterialTheme.colorScheme.secondaryContainer
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }
                val badgeFg = when {
                    route.isCheapest -> MaterialTheme.colorScheme.onPrimaryContainer
                    route.isFastest -> MaterialTheme.colorScheme.onSecondaryContainer
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Surface(color = badgeBg, shape = RoundedCornerShape(6.dp)) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeFg,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }

                if (abs(route.deltaCostVsFastestLocal) >= 0.01) {
                    val sign = if (route.deltaCostVsFastestLocal < 0) "-" else "+"
                    val color = if (route.deltaCostVsFastestLocal < 0) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.tertiary
                    }
                    Text(
                        text = "$sign${FuelCostEngine.formatCurrency(abs(route.deltaCostVsFastestLocal), unitConfig)} vs fast",
                        style = MaterialTheme.typography.labelSmall,
                        color = color
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = FuelCostEngine.formatCurrency(route.estimatedCostLocal, unitConfig),
                    style = MaterialTheme.typography.headlineMedium.merge(TabularTelemetryStyle),
                    color = if (route.isCheapest) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = unitConfig.currencyCode,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 3.dp)
                )
            }

            Text(
                text = route.label,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1
            )

            Text(
                text = "${route.durationMinutes} min • ${FuelCostEngine.formatDistance(route.distanceKm, unitConfig.distanceUnit)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (route.estimatedDepartureEpochMs != null && route.estimatedArrivalEpochMs != null) {
                Text(
                    text = "${formatClockTime(route.estimatedDepartureEpochMs)} -> ${formatClockTime(route.estimatedArrivalEpochMs)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (route.avoidsSummary.isNotBlank()) {
                Text(
                    text = route.avoidsSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1
                )
            }

            Text(
                text = "${FuelCostEngine.formatVolume(route.estimatedFuelLitres, unitConfig.fuelVolumeUnit)} total • ${FuelCostEngine.formatCurrency(route.estimatedIdleCostLocal, unitConfig)} idle",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary
            )
        }
    }
}

@Composable
fun LiveNavigationControlsOverlay(
    navViewMode: LiveNavigationViewMode,
    compassMode: CompassRotationMode,
    headingDegrees: Float,
    onSelectNavViewMode: (LiveNavigationViewMode) -> Unit,
    onCycleCompassMode: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Interactive Compass / Rotation Mode Dial
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 6.dp,
            shadowElevation = 6.dp,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clickable(onClick = onCycleCompassMode)
                .testTag("live_compass_button")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = if (compassMode == CompassRotationMode.NORTH_UP) {
                        MaterialTheme.colorScheme.surfaceVariant
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    shape = CircleShape,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Explore,
                        contentDescription = "Compass mode ${compassMode.label}",
                        tint = if (compassMode == CompassRotationMode.NORTH_UP) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier
                            .padding(5.dp)
                            .graphicsLayer { rotationZ = -headingDegrees }
                    )
                }
                Column {
                    Text(
                        text = when (compassMode) {
                            CompassRotationMode.NORTH_UP -> "North Up"
                            CompassRotationMode.GYRO_AUTO -> "Gyro Rotate"
                            CompassRotationMode.COURSE_UP -> "GPS Heading"
                        },
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        text = "Tap to switch",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Navigation View Modes (Overview, Zoomed Follow, Gyro Nav)
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 5.dp,
            shadowElevation = 5.dp
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                horizontalAlignment = Alignment.End
            ) {
                LiveNavigationViewMode.entries.forEach { mode ->
                    FilterChip(
                        selected = navViewMode == mode,
                        onClick = { onSelectNavViewMode(mode) },
                        label = { Text(mode.label) },
                        modifier = Modifier.testTag("nav_view_${mode.name.lowercase()}")
                    )
                }
            }
        }

        // Zoom +/- Controls (48dp touch targets)
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 5.dp,
            shadowElevation = 5.dp
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(
                    onClick = onZoomIn,
                    modifier = Modifier.testTag("map_zoom_in_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Zoom in map")
                }
                HorizontalDivider(modifier = Modifier.width(32.dp))
                IconButton(
                    onClick = onZoomOut,
                    modifier = Modifier.testTag("map_zoom_out_button")
                ) {
                    Icon(Icons.Default.Remove, contentDescription = "Zoom out map")
                }
            }
        }
    }
}

@Composable
fun LiveTripHudCard(
    liveTrip: LiveTripState,
    unitConfig: UnitConfig,
    onTogglePause: () -> Unit,
    onEndTrip: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        tonalElevation = 8.dp,
        shadowElevation = 12.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${liveTrip.originLabel} -> ${liveTrip.destinationLabel}",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1
                    )
                    val startTimeStr = if (liveTrip.startedAtEpochMs > 0L) {
                        " • Started ${formatClockTime(liveTrip.startedAtEpochMs)}"
                    } else {
                        ""
                    }
                    Text(
                        text = if (liveTrip.isPaused) {
                            "Paused at ${formatElapsed(liveTrip.elapsedSeconds)}$startTimeStr"
                        } else {
                            "Elapsed ${formatElapsed(liveTrip.elapsedSeconds)}$startTimeStr"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (liveTrip.isPaused) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    if (liveTrip.scheduledDepartureEpochMs != null && liveTrip.scheduledArrivalEpochMs != null) {
                        Text(
                            text = "Planned: ${formatClockTime(liveTrip.scheduledDepartureEpochMs)} -> ${formatClockTime(liveTrip.scheduledArrivalEpochMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                val badgeBg = when {
                    liveTrip.isFinalizingTrip || liveTrip.isHealingGap -> MaterialTheme.colorScheme.secondaryContainer
                    liveTrip.isGpsSignalLost -> MaterialTheme.colorScheme.errorContainer
                    liveTrip.isPaused -> MaterialTheme.colorScheme.secondaryContainer
                    liveTrip.isCurrentlyIdling -> MaterialTheme.colorScheme.tertiaryContainer
                    else -> MaterialTheme.colorScheme.primaryContainer
                }
                val badgeFg = when {
                    liveTrip.isFinalizingTrip || liveTrip.isHealingGap -> MaterialTheme.colorScheme.onSecondaryContainer
                    liveTrip.isGpsSignalLost -> MaterialTheme.colorScheme.onErrorContainer
                    liveTrip.isPaused -> MaterialTheme.colorScheme.onSecondaryContainer
                    liveTrip.isCurrentlyIdling -> MaterialTheme.colorScheme.onTertiaryContainer
                    else -> MaterialTheme.colorScheme.onPrimaryContainer
                }
                val badgeLabel = when {
                    liveTrip.isFinalizingTrip -> "BACK-TESTING"
                    liveTrip.isHealingGap -> "ROUTING GAP"
                    liveTrip.isGpsSignalLost -> "GPS OFFLINE"
                    liveTrip.isPaused -> "PAUSED"
                    liveTrip.isCurrentlyIdling -> "IDLING"
                    else -> "MOVING"
                }

                Surface(
                    color = badgeBg,
                    shape = RoundedCornerShape(99.dp)
                ) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeFg,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            if (liveTrip.isFinalizingTrip) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            text = "Running A->B road back-test & verifying phone clock...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            } else if (liveTrip.isGpsSignalLost) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "GPS offline — fail-safe active. Missing road leg & phone-clock time will auto-recover when signal returns or at trip end.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            } else if (liveTrip.repairedGapCount > 0) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "GPS Fail-Safe repaired ${liveTrip.repairedGapCount} offline leg(s) (+${FuelCostEngine.formatDistance(liveTrip.estimatedGapDistanceKm, unitConfig.distanceUnit)} road-routed)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text("Live Fuel Cost", style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = "${FuelCostEngine.formatCurrency(liveTrip.costLocal, unitConfig)} ${unitConfig.currencyCode}",
                        style = MaterialTheme.typography.displaySmall.merge(TabularTelemetryStyle),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Fuel Burned", style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = FuelCostEngine.formatVolume(liveTrip.fuelUsedLitres, unitConfig.fuelVolumeUnit),
                        style = MaterialTheme.typography.titleLarge.merge(TabularTelemetryStyle)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("Distance", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = FuelCostEngine.formatDistance(liveTrip.distanceKm, unitConfig.distanceUnit),
                        style = TabularTelemetryStyle
                    )
                }
                Column {
                    Text("Speed", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = FuelCostEngine.formatSpeed(liveTrip.currentSpeedKmh, unitConfig.distanceUnit),
                        style = TabularTelemetryStyle
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Idle Burn", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = "${formatElapsed(liveTrip.idleSeconds)} • ${FuelCostEngine.formatCurrency(liveTrip.idleCostLocal, unitConfig)}",
                        style = TabularTelemetryStyle.copy(color = MaterialTheme.colorScheme.tertiary)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (liveTrip.isPaused) {
                    Button(
                        onClick = onTogglePause,
                        enabled = !liveTrip.isFinalizingTrip,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("pause_resume_trip_button")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Resume", style = MaterialTheme.typography.labelLarge)
                    }
                } else {
                    OutlinedButton(
                        onClick = onTogglePause,
                        enabled = !liveTrip.isFinalizingTrip,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("pause_resume_trip_button")
                    ) {
                        Icon(Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pause", style = MaterialTheme.typography.labelLarge)
                    }
                }

                Button(
                    onClick = onEndTrip,
                    enabled = !liveTrip.isFinalizingTrip,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("end_trip_button")
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (liveTrip.isFinalizingTrip) "Verifying..." else "End Trip",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
fun EndTripConfirmationDialog(
    liveTrip: LiveTripState,
    unitConfig: UnitConfig,
    isGuestMode: Boolean,
    onConfirmEnd: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("End Current Trip?", style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (isGuestMode) {
                        "Are you sure you want to stop tracking and view your trip summary?"
                    } else {
                        "Are you sure you want to stop live tracking and save this trip?"
                    },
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
                            text = "${FuelCostEngine.formatCurrency(liveTrip.costLocal, unitConfig)} ${unitConfig.currencyCode}",
                            style = MaterialTheme.typography.titleLarge.merge(TabularTelemetryStyle),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "${FuelCostEngine.formatDistance(liveTrip.distanceKm, unitConfig.distanceUnit)} • ${formatReadableDuration(liveTrip.elapsedSeconds)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmEnd,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("confirm_end_trip_button")
            ) {
                Text("End Trip")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("cancel_end_trip_button")
            ) {
                Text("Keep Driving")
            }
        }
    )
}

@Composable
fun CompletedTripSummaryDialog(
    trip: TripRecord,
    unitConfig: UnitConfig,
    isGuestMode: Boolean = false,
    isDemoMode: Boolean = false,
    onDismiss: () -> Unit
) {
    val idleCost = trip.idleFuelLitres * trip.fuelPricePerLitreLocal
    val estCost = trip.estimatedCostLocal
    val estDist = trip.estimatedDistanceKm
    val estDurSec = trip.estimatedDurationSeconds

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val numberTag = if (trip.tripNumber > 0L) " #${trip.tripNumber}" else ""
                Text(
                    text = if (isGuestMode) "Trip$numberTag Saved Locally" else "Trip$numberTag Saved",
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = "${trip.originLabel} -> ${trip.destinationLabel}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (estCost != null) {
                    val delta = trip.totalCostLocal - estCost
                    val deltaText = when {
                        abs(delta) < 0.01 -> "Matched initial estimate"
                        delta < 0.0 -> "${trip.currencyCode} ${String.format(Locale.US, "%.2f", abs(delta))} under initial estimate"
                        else -> "${trip.currencyCode} ${String.format(Locale.US, "%.2f", delta)} over initial estimate"
                    }
                    val deltaContainerColor = if (delta <= 0.0) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.tertiaryContainer
                    }
                    val deltaContentColor = if (delta <= 0.0) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "INITIAL ESTIMATE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${trip.currencyCode} ${String.format(Locale.US, "%.2f", estCost)}",
                                    style = MaterialTheme.typography.titleLarge.merge(TabularTelemetryStyle)
                                )
                                if (estDist != null) {
                                    Text(
                                        text = FuelCostEngine.formatDistance(estDist, unitConfig.distanceUnit),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (estDurSec != null) {
                                    Text(
                                        text = "Est. ${formatReadableDuration(estDurSec)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "LIVE TRACKED",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "${trip.currencyCode} ${String.format(Locale.US, "%.2f", trip.totalCostLocal)}",
                                    style = MaterialTheme.typography.titleLarge.merge(TabularTelemetryStyle),
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = FuelCostEngine.formatDistance(trip.distanceKm, unitConfig.distanceUnit),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = "Time ${formatReadableDuration(trip.durationSeconds)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }

                    Surface(
                        color = deltaContainerColor,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = deltaText,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = deltaContentColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "LIVE TRACKED COST (FREE DRIVE)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "${trip.currencyCode} ${String.format(Locale.US, "%.2f", trip.totalCostLocal)}",
                                style = MaterialTheme.typography.displaySmall.merge(TabularTelemetryStyle),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "No pre-trip route selected; tracked live from GPS & time.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                HorizontalDivider()

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Vehicle: ${trip.vehicleLabel}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (trip.plannedRouteLabel.isNotBlank()) {
                        Text(
                            text = "Planned Route: ${trip.plannedRouteLabel}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "Distance Driven: ${FuelCostEngine.formatDistance(trip.distanceKm, unitConfig.distanceUnit)}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Time Spent Driving: ${formatReadableDuration(trip.durationSeconds)}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (trip.startedAtEpochMs > 0L && trip.endedAtEpochMs > 0L) {
                        Text(
                            text = "Phone Clock: ${formatClockTime(trip.startedAtEpochMs)} -> ${formatClockTime(trip.endedAtEpochMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (trip.plannedDepartureEpochMs != null && trip.plannedArrivalEpochMs != null) {
                        Text(
                            text = "Scheduled: ${formatClockTime(trip.plannedDepartureEpochMs)} -> ${formatClockTime(trip.plannedArrivalEpochMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Text(
                        text = "Fuel Used: ${FuelCostEngine.formatVolume(trip.fuelUsedLitres, unitConfig.fuelVolumeUnit)} (${FuelCostEngine.formatEfficiency(trip.effectiveLPer100Km, unitConfig.efficiencyUnit)})",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Idle / Traffic Wait: ${formatReadableDuration(trip.idleSeconds)} (${trip.currencyCode} ${String.format(Locale.US, "%.2f", idleCost)})",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }

                if (trip.failSafeNote.isNotBlank()) {
                    Surface(
                        color = if (trip.wasFailSafeAdjusted) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = trip.failSafeNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (trip.wasFailSafeAdjusted) {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }

                if (isDemoMode) {
                    Text(
                        text = "Saved locally in this guest demo session.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (isGuestMode) {
                    Text(
                        text = "Saved to your local trip database on this device. Sign in with Google in Preferences to also sync trips to the cloud.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("dismiss_trip_summary_button")
            ) {
                Text("Done")
            }
        }
    )
}

private fun formatElapsed(seconds: Long): String {
    val hrs = seconds / 3600L
    val mins = (seconds % 3600L) / 60L
    val secs = seconds % 60L
    return if (hrs > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format(Locale.US, "%d:%02d", mins, secs)
    }
}

private fun formatClockTime(epochMs: Long): String {
    return SimpleDateFormat("h:mm a", Locale.US).format(Date(epochMs))
}

private fun formatReadableDuration(seconds: Long): String {
    val hrs = seconds / 3600L
    val mins = (seconds % 3600L) / 60L
    val secs = seconds % 60L
    return if (hrs > 0L) {
        String.format(Locale.US, "%dh %02dm %02ds", hrs, mins, secs)
    } else {
        String.format(Locale.US, "%dm %02ds", mins, secs)
    }
}
