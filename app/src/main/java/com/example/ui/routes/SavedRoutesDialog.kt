package com.example.ui.routes

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Route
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
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import com.example.domain.model.LatLngPoint
import com.example.domain.model.PlaceSuggestion
import com.example.domain.model.RoadPreferences
import com.example.domain.model.SavedRoute

private enum class SavedRouteSearchField {
    NONE,
    ORIGIN,
    DESTINATION
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SavedRoutesDialog(
    savedRoutes: List<SavedRoute>,
    currentOriginLabel: String,
    currentOriginPoint: LatLngPoint,
    currentDestinationLabel: String,
    currentDestinationPoint: LatLngPoint?,
    currentRoadPreferences: RoadPreferences,
    searchResults: List<PlaceSuggestion>,
    isSearchingPlaces: Boolean,
    onSearchPlaces: (String) -> Unit,
    onClearSearch: () -> Unit,
    onSaveRoute: (
        name: String,
        originLabel: String,
        originPoint: LatLngPoint,
        destLabel: String,
        destPoint: LatLngPoint,
        roadPreferences: RoadPreferences
    ) -> Unit,
    onApplySavedRoute: (SavedRoute) -> Unit,
    onDeleteSavedRoute: (SavedRoute) -> Unit,
    onDismiss: () -> Unit
) {
    var showCreateForm by remember(savedRoutes.isEmpty()) {
        mutableStateOf(savedRoutes.isEmpty() || currentDestinationPoint != null)
    }

    var routeName by remember(currentOriginLabel, currentDestinationLabel) {
        mutableStateOf(
            if (currentDestinationPoint != null && currentDestinationLabel.isNotBlank()) {
                "${currentOriginLabel.substringBefore(",")} -> ${currentDestinationLabel.substringBefore(",")}".take(50)
            } else {
                ""
            }
        )
    }

    var draftOriginLabel by remember { mutableStateOf(currentOriginLabel.ifBlank { "Current Location" }) }
    var draftOriginPoint by remember { mutableStateOf(currentOriginPoint) }
    var draftDestLabel by remember { mutableStateOf(currentDestinationLabel) }
    var draftDestPoint by remember { mutableStateOf(currentDestinationPoint) }
    var avoidTolls by remember { mutableStateOf(currentRoadPreferences.avoidTolls) }
    var avoidHighways by remember { mutableStateOf(currentRoadPreferences.avoidHighways) }
    var avoidFerries by remember { mutableStateOf(currentRoadPreferences.avoidFerries) }

    var activeField by remember { mutableStateOf(SavedRouteSearchField.NONE) }
    var pendingDeleteRoute by remember { mutableStateOf<SavedRoute?>(null) }

    AlertDialog(
        onDismissRequest = {
            onClearSearch()
            onDismiss()
        },
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Bookmark, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Saved Routes", style = MaterialTheme.typography.titleLarge)
                }
                TextButton(
                    onClick = {
                        showCreateForm = !showCreateForm
                        activeField = SavedRouteSearchField.NONE
                        onClearSearch()
                    },
                    modifier = Modifier.testTag("toggle_new_saved_route_button")
                ) {
                    Icon(
                        imageVector = if (showCreateForm) Icons.Default.Route else Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (showCreateForm && savedRoutes.isNotEmpty()) "View List" else "New Route")
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (showCreateForm) {
                    Text(
                        text = "Set up an A -> B route to load anytime with one tap.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = routeName,
                        onValueChange = { routeName = it.take(80) },
                        label = { Text("Route Name") },
                        placeholder = { Text("e.g. Home to Office") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("saved_route_name_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = draftOriginLabel,
                            onValueChange = {
                                draftOriginLabel = it
                                activeField = SavedRouteSearchField.ORIGIN
                                onSearchPlaces(it)
                            },
                            label = { Text("Point A (Start)") },
                            singleLine = true,
                            trailingIcon = {
                                if (activeField == SavedRouteSearchField.ORIGIN && isSearchingPlaces) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("saved_route_origin_input")
                        )
                        IconButton(
                            onClick = {
                                draftOriginLabel = currentOriginLabel.ifBlank { "Current Location" }
                                draftOriginPoint = currentOriginPoint
                                activeField = SavedRouteSearchField.NONE
                                onClearSearch()
                            },
                            modifier = Modifier.testTag("saved_route_use_gps_button")
                        ) {
                            Icon(
                                Icons.Default.MyLocation,
                                contentDescription = "Use current GPS location",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    OutlinedTextField(
                        value = draftDestLabel,
                        onValueChange = {
                            draftDestLabel = it
                            activeField = SavedRouteSearchField.DESTINATION
                            onSearchPlaces(it)
                        },
                        label = { Text("Point B (Destination)") },
                        placeholder = { Text("Search destination address...") },
                        singleLine = true,
                        trailingIcon = {
                            if (activeField == SavedRouteSearchField.DESTINATION && isSearchingPlaces) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else if (draftDestLabel.isNotEmpty()) {
                                IconButton(onClick = {
                                    draftDestLabel = ""
                                    draftDestPoint = null
                                    onClearSearch()
                                }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear destination")
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("saved_route_dest_input")
                    )

                    if (activeField != SavedRouteSearchField.NONE && searchResults.isNotEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                searchResults.take(4).forEach { suggestion ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                if (activeField == SavedRouteSearchField.ORIGIN) {
                                                    draftOriginLabel = suggestion.title
                                                    draftOriginPoint = suggestion.point
                                                } else {
                                                    draftDestLabel = suggestion.title
                                                    draftDestPoint = suggestion.point
                                                }
                                                activeField = SavedRouteSearchField.NONE
                                                onClearSearch()
                                            }
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Default.Place,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Column {
                                            Text(suggestion.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                            if (suggestion.subtitle.isNotBlank()) {
                                                Text(
                                                    suggestion.subtitle,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                                }
                            }
                        }
                    }

                    Text("Road Preferences for This Route", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = avoidTolls,
                            onClick = { avoidTolls = !avoidTolls },
                            label = { Text("Avoid Tolls") }
                        )
                        FilterChip(
                            selected = avoidHighways,
                            onClick = { avoidHighways = !avoidHighways },
                            label = { Text("Avoid Highway") }
                        )
                        FilterChip(
                            selected = avoidFerries,
                            onClick = { avoidFerries = !avoidFerries },
                            label = { Text("Avoid Ferries") }
                        )
                    }

                    val canSave = draftDestPoint != null && draftDestLabel.isNotBlank() && draftOriginLabel.isNotBlank()
                    Button(
                        onClick = {
                            val dest = draftDestPoint ?: return@Button
                            onSaveRoute(
                                routeName,
                                draftOriginLabel,
                                draftOriginPoint,
                                draftDestLabel,
                                dest,
                                RoadPreferences(
                                    avoidTolls = avoidTolls,
                                    avoidHighways = avoidHighways,
                                    avoidFerries = avoidFerries
                                )
                            )
                            onClearSearch()
                            showCreateForm = false
                        },
                        enabled = canSave,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("save_route_confirm_button")
                    ) {
                        Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Save Route")
                    }
                }

                if (savedRoutes.isNotEmpty()) {
                    if (showCreateForm) {
                        HorizontalDivider()
                    }
                    Text(
                        text = "Your Saved Routes (${savedRoutes.size})",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        savedRoutes.forEach { route ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onApplySavedRoute(route)
                                        onClearSearch()
                                        onDismiss()
                                    }
                                    .testTag("saved_route_card_${route.id}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = route.displayTitle,
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            text = "${route.originLabel} -> ${route.destinationLabel}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2
                                        )
                                        if (route.roadPreferences.hasAnyAvoidance()) {
                                            Text(
                                                text = route.roadPreferences.summaryText(),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { pendingDeleteRoute = route },
                                        modifier = Modifier.testTag("delete_saved_route_${route.id}")
                                    ) {
                                        Icon(
                                            Icons.Default.DeleteOutline,
                                            contentDescription = "Delete ${route.displayTitle}",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else if (!showCreateForm) {
                    Text(
                        text = "No saved routes yet. Tap New Route above to set up an A -> B route.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onClearSearch()
                    onDismiss()
                },
                modifier = Modifier.height(48.dp)
            ) {
                Text("Close")
            }
        }
    )

    pendingDeleteRoute?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteRoute = null },
            title = { Text("Delete Saved Route?") },
            text = {
                Text("Remove \"${target.displayTitle}\" from your saved routes?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteRoute = null
                        onDeleteSavedRoute(target)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteRoute = null },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}
