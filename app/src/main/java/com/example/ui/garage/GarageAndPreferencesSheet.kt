package com.example.ui.garage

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Edit
import android.graphics.Bitmap
import androidx.compose.material.icons.filled.LocalTaxi
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.domain.engine.FuelCostEngine
import com.example.domain.model.DistanceUnit
import com.example.domain.model.EfficiencyUnit
import com.example.domain.model.FuelGrade
import com.example.domain.model.FuelReceipt
import com.example.domain.model.FuelVolumeUnit
import com.example.domain.model.RegionProfileId
import com.example.domain.model.RoutePriority
import com.example.domain.model.TripRecord
import com.example.domain.model.UnitConfig
import com.example.domain.model.VehicleOptionSummary
import com.example.domain.model.VehicleProfile
import com.example.domain.model.VehicleRole
import com.example.ui.receipts.ReceiptsTabContent
import com.example.ui.theme.TabularTelemetryStyle
import com.example.ui.trips.TripsTabContent
import com.example.viewmodel.FuelLensUiState
import com.example.viewmodel.ScanState
import com.example.viewmodel.VehicleWizardState
import java.util.Locale

enum class AddVehicleMode {
    NONE,
    DATABASE,
    MANUAL
}

private val SUGGESTED_BRANDS = listOf(
    "Costco",
    "Shell",
    "Petro-Canada",
    "Esso",
    "Mobil",
    "Canadian Tire",
    "Pioneer",
    "Chevron",
    "BP"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GarageAndPreferencesSheet(
    uiState: FuelLensUiState,
    wizardState: VehicleWizardState,
    scanState: ScanState,
    initialTab: Int = 0,
    initialAddMode: AddVehicleMode = AddVehicleMode.NONE,
    onSelectPrimaryVehicle: (String) -> Unit,
    onDeleteVehicle: (VehicleProfile) -> Unit,
    onUpdateSpecsManually: (
        vehicleId: String,
        nickname: String,
        cityInput: Double?,
        hwyInput: Double?,
        combinedInput: Double,
        efficiencyUnit: EfficiencyUnit,
        idleBurnLPerHour: Double
    ) -> Unit,
    onAddCustomVehicle: (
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
        isTaxiReference: Boolean
    ) -> Unit,
    onLoadYears: () -> Unit,
    onSelectYear: (Int) -> Unit,
    onSelectMake: (String) -> Unit,
    onSelectModel: (String) -> Unit,
    onAddCatalogOption: (VehicleOptionSummary, String) -> Unit,
    onOpenCalibratePhoto: () -> Unit,
    onScanGasReceiptPhoto: (Bitmap) -> Unit,
    onResetScanState: () -> Unit,
    onSaveGasReceipt: (
        priceInput: Double,
        volumeUnit: FuelVolumeUnit,
        volumeInput: Double?,
        totalPaidInput: Double?,
        stationName: String,
        receiptDateEpochMs: Long,
        fromAiScan: Boolean,
        alsoSetAsActiveFuelPrice: Boolean,
        notes: String
    ) -> Unit,
    onApplyReceiptToDates: (FuelReceipt, Long, Long) -> Unit,
    onDeleteGasReceipt: (FuelReceipt) -> Unit,
    onApplyRegionConfig: (UnitConfig) -> Unit,
    onUpdateFuelGrade: (FuelGrade) -> Unit,
    onUpdateRoutePriority: (RoutePriority) -> Unit,
    onTogglePreferredBrand: (String) -> Unit,
    onToggleRestrictBrands: (Boolean) -> Unit,
    onSetAccountType: (com.example.domain.model.AccountType) -> Unit = {},
    onToggleRoadPreferences: (avoidTolls: Boolean?, avoidHighways: Boolean?, avoidFerries: Boolean?) -> Unit = { _, _, _ -> },
    onViewTripRoute: (TripRecord) -> Unit,
    onDeleteTrip: (TripRecord) -> Unit,
    onSignInToSave: () -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 3)) }
    var openReceiptScannerOnTab by remember { mutableStateOf(false) }
    var addMode by remember(initialAddMode, uiState.vehicles.isEmpty()) {
        mutableStateOf(
            when {
                initialAddMode != AddVehicleMode.NONE -> initialAddMode
                uiState.vehicles.isEmpty() -> AddVehicleMode.MANUAL
                else -> AddVehicleMode.NONE
            }
        )
    }
    var showManualSpecsDialog by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .navigationBarsPadding()
        ) {
            SecondaryTabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Garage", maxLines = 1) },
                    modifier = Modifier.testTag("garage_tab")
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = {
                        Text(
                            if (uiState.receipts.isNotEmpty()) "Receipts (${uiState.receipts.size})" else "Receipts",
                            maxLines = 1
                        )
                    },
                    modifier = Modifier.testTag("receipts_tab")
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = {
                        Text(
                            if (uiState.trips.isNotEmpty()) "Trips (${uiState.trips.size})" else "Trips",
                            maxLines = 1
                        )
                    },
                    modifier = Modifier.testTag("trips_tab")
                )
                Tab(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    text = { Text("Profile", maxLines = 1) },
                    modifier = Modifier.testTag("preferences_tab")
                )
            }

            when (selectedTab) {
                0 -> GarageTabContent(
                    uiState = uiState,
                    wizardState = wizardState,
                    addMode = addMode,
                    onChangeAddMode = { mode ->
                        addMode = if (addMode == mode) AddVehicleMode.NONE else mode
                    },
                    onSelectPrimaryVehicle = onSelectPrimaryVehicle,
                    onDeleteVehicle = onDeleteVehicle,
                    onLoadYears = onLoadYears,
                    onSelectYear = onSelectYear,
                    onSelectMake = onSelectMake,
                    onSelectModel = onSelectModel,
                    onAddCatalogOption = { opt, nick ->
                        onAddCatalogOption(opt, nick)
                        addMode = AddVehicleMode.NONE
                    },
                    onAddCustomVehicle = { nick, y, mk, md, tr, city, hwy, comb, unit, idle, grade, taxi ->
                        onAddCustomVehicle(nick, y, mk, md, tr, city, hwy, comb, unit, idle, grade, taxi)
                        addMode = AddVehicleMode.NONE
                    },
                    onOpenEditSpecs = { showManualSpecsDialog = true },
                    onOpenCalibratePhoto = onOpenCalibratePhoto
                )
                1 -> ReceiptsTabContent(
                    receipts = uiState.receipts,
                    trips = uiState.trips,
                    unitConfig = uiState.unitConfig,
                    isGuestMode = uiState.isGuestMode,
                    isDemoMode = uiState.isDemoMode,
                    scanState = scanState,
                    openScannerInitially = openReceiptScannerOnTab,
                    onConsumedInitialScanner = { openReceiptScannerOnTab = false },
                    onScanReceiptPhoto = onScanGasReceiptPhoto,
                    onResetScanState = onResetScanState,
                    onSaveReceipt = onSaveGasReceipt,
                    onApplyReceiptToDates = onApplyReceiptToDates,
                    onDeleteReceipt = onDeleteGasReceipt
                )
                2 -> TripsTabContent(
                    trips = uiState.trips,
                    unitConfig = uiState.unitConfig,
                    isGuestMode = uiState.isGuestMode,
                    onViewTripRoute = onViewTripRoute,
                    onDeleteTrip = onDeleteTrip
                )
                3 -> PreferencesTabContent(
                    uiState = uiState,
                    onOpenReceiptsTab = { launchScanner ->
                        openReceiptScannerOnTab = launchScanner
                        selectedTab = 1
                    },
                    onApplyRegionConfig = onApplyRegionConfig,
                    onUpdateFuelGrade = onUpdateFuelGrade,
                    onUpdateRoutePriority = onUpdateRoutePriority,
                    onTogglePreferredBrand = onTogglePreferredBrand,
                    onToggleRestrictBrands = onToggleRestrictBrands,
                    onSetAccountType = onSetAccountType,
                    onToggleRoadPreferences = onToggleRoadPreferences,
                    onSignInToSave = onSignInToSave,
                    onSignOut = onSignOut
                )
            }
        }
    }

    if (showManualSpecsDialog && uiState.activeVehicle.id.isNotBlank()) {
        ManualSpecsDialog(
            vehicle = uiState.activeVehicle,
            defaultUnit = uiState.unitConfig.efficiencyUnit,
            onSave = { nick, city, hwy, comb, unit, idle ->
                onUpdateSpecsManually(uiState.activeVehicle.id, nick, city, hwy, comb, unit, idle)
                showManualSpecsDialog = false
            },
            onDismiss = { showManualSpecsDialog = false }
        )
    }
}

@Composable
private fun GarageTabContent(
    uiState: FuelLensUiState,
    wizardState: VehicleWizardState,
    addMode: AddVehicleMode,
    onChangeAddMode: (AddVehicleMode) -> Unit,
    onSelectPrimaryVehicle: (String) -> Unit,
    onDeleteVehicle: (VehicleProfile) -> Unit,
    onLoadYears: () -> Unit,
    onSelectYear: (Int) -> Unit,
    onSelectMake: (String) -> Unit,
    onSelectModel: (String) -> Unit,
    onAddCatalogOption: (VehicleOptionSummary, String) -> Unit,
    onAddCustomVehicle: (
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
        isTaxiReference: Boolean
    ) -> Unit,
    onOpenEditSpecs: () -> Unit,
    onOpenCalibratePhoto: () -> Unit
) {
    val active = uiState.activeVehicle
    val config = uiState.unitConfig

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (uiState.vehicles.isNotEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "ACTIVE VEHICLE",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = active.displayTitle,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        val detailLine = buildString {
                            if (active.nickname.isNotBlank()) {
                                append(active.modelTitle)
                                append(" • ")
                            }
                            append(active.trim.ifBlank { active.fuelGradeEnum.displayName })
                            append(" • Idle ")
                            append(String.format(Locale.US, "%.2f", active.idleBurnLPerHour))
                            append(" L/hr")
                        }
                        Text(
                            text = detailLine,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("City / Hwy", style = MaterialTheme.typography.labelMedium)
                                Text(
                                    text = "${FuelCostEngine.formatEfficiency(active.factoryCityLPer100Km, config.efficiencyUnit).substringBefore(" ")} / ${FuelCostEngine.formatEfficiency(active.factoryHwyLPer100Km, config.efficiencyUnit)}",
                                    style = TabularTelemetryStyle
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Active Combined", style = MaterialTheme.typography.labelMedium)
                                Text(
                                    text = FuelCostEngine.formatEfficiency(active.calibratedLPer100Km, config.efficiencyUnit),
                                    style = TabularTelemetryStyle.copy(color = MaterialTheme.colorScheme.primary)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onOpenEditSpecs,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("edit_efficiency_button")
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Edit Specs")
                            }
                            Button(
                                onClick = onOpenCalibratePhoto,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("open_calibrate_button")
                            ) {
                                Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Photo Scan")
                            }
                        }
                    }
                }
            }

            item {
                Text("Saved Vehicles", style = MaterialTheme.typography.titleMedium)
            }

            items(uiState.vehicles, key = { it.id }) { vehicle ->
                Surface(
                    color = if (vehicle.primary) {
                        MaterialTheme.colorScheme.surfaceVariant
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectPrimaryVehicle(vehicle.id) }
                        .testTag("garage_vehicle_${vehicle.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (vehicle.roleEnum == VehicleRole.TAXI_REFERENCE) {
                                    Icons.Default.LocalTaxi
                                } else {
                                    Icons.Default.DirectionsCar
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(vehicle.displayTitle, style = MaterialTheme.typography.titleMedium)
                                val sub = buildString {
                                    if (vehicle.nickname.isNotBlank()) {
                                        append(vehicle.modelTitle)
                                        append(" • ")
                                    }
                                    append(FuelCostEngine.formatEfficiency(vehicle.calibratedLPer100Km, config.efficiencyUnit))
                                }
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (vehicle.primary) {
                                Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = "Active vehicle",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(
                                onClick = { onDeleteVehicle(vehicle) },
                                modifier = Modifier.testTag("delete_vehicle_${vehicle.id}")
                            ) {
                                Icon(
                                    Icons.Default.DeleteOutline,
                                    contentDescription = "Delete ${vehicle.displayTitle}",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        } else {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Add Your Vehicle", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Set up your own vehicle manually with a nickname & specs, or search our car database.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Two equal-prominence ways to add a vehicle: Manual Setup vs Search Database
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (addMode == AddVehicleMode.MANUAL) {
                    Button(
                        onClick = { onChangeAddMode(AddVehicleMode.MANUAL) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("add_manual_vehicle_button")
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Manual Setup")
                    }
                } else {
                    OutlinedButton(
                        onClick = { onChangeAddMode(AddVehicleMode.MANUAL) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("add_manual_vehicle_button")
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Manual Setup")
                    }
                }

                if (addMode == AddVehicleMode.DATABASE) {
                    Button(
                        onClick = { onChangeAddMode(AddVehicleMode.DATABASE) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("toggle_vehicle_catalog_button")
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Database")
                    }
                } else {
                    OutlinedButton(
                        onClick = { onChangeAddMode(AddVehicleMode.DATABASE) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("toggle_vehicle_catalog_button")
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Database")
                    }
                }
            }
        }

        if (addMode == AddVehicleMode.MANUAL) {
            item {
                ManualVehicleSetupSection(
                    defaultUnit = config.efficiencyUnit,
                    onSaveCustomVehicle = onAddCustomVehicle
                )
            }
        } else if (addMode == AddVehicleMode.DATABASE) {
            item {
                VehicleCatalogWizardSection(
                    wizardState = wizardState,
                    onLoadYears = onLoadYears,
                    onSelectYear = onSelectYear,
                    onSelectMake = onSelectMake,
                    onSelectModel = onSelectModel,
                    onSelectOption = onAddCatalogOption
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManualSpecsDialog(
    vehicle: VehicleProfile,
    defaultUnit: EfficiencyUnit,
    onSave: (String, Double?, Double?, Double, EfficiencyUnit, Double) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedUnit by remember { mutableStateOf(defaultUnit) }
    var nicknameText by remember(vehicle.id) { mutableStateOf(vehicle.nickname) }

    fun formatForUnit(l100: Double, unit: EfficiencyUnit): String {
        val raw = when (unit) {
            EfficiencyUnit.L_PER_100KM -> l100
            EfficiencyUnit.MPG_US -> FuelCostEngine.lPer100KmToMpg(l100)
            EfficiencyUnit.KM_PER_L -> FuelCostEngine.lPer100KmToKmPerL(l100)
        }
        return String.format(Locale.US, "%.1f", raw)
    }

    var combinedText by remember(selectedUnit) { mutableStateOf(formatForUnit(vehicle.calibratedLPer100Km, selectedUnit)) }
    var cityText by remember(selectedUnit) { mutableStateOf(formatForUnit(vehicle.factoryCityLPer100Km, selectedUnit)) }
    var hwyText by remember(selectedUnit) { mutableStateOf(formatForUnit(vehicle.factoryHwyLPer100Km, selectedUnit)) }
    var idleText by remember { mutableStateOf(String.format(Locale.US, "%.2f", vehicle.idleBurnLPerHour)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Edit Vehicle Specs", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = vehicle.modelTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = nicknameText,
                    onValueChange = { nicknameText = it.take(50) },
                    label = { Text("Nickname (optional)") },
                    placeholder = { Text("e.g. Daily Commuter") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_vehicle_nickname_input")
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EfficiencyUnit.entries.forEach { u ->
                        FilterChip(
                            selected = selectedUnit == u,
                            onClick = { selectedUnit = u },
                            label = { Text(u.shortLabel) }
                        )
                    }
                }
                OutlinedTextField(
                    value = combinedText,
                    onValueChange = { combinedText = it },
                    label = { Text("Combined Efficiency (${selectedUnit.shortLabel})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_efficiency_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = cityText,
                        onValueChange = { cityText = it },
                        label = { Text("City") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = hwyText,
                        onValueChange = { hwyText = it },
                        label = { Text("Highway") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = idleText,
                    onValueChange = { idleText = it },
                    label = { Text("Idle Burn (L/hour at stoplights)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_idle_burn_input")
                )
            }
        },
        confirmButton = {
            val combVal = combinedText.toDoubleOrNull() ?: 0.0
            val idleVal = idleText.toDoubleOrNull() ?: vehicle.idleBurnLPerHour
            Button(
                onClick = {
                    onSave(
                        nicknameText,
                        cityText.toDoubleOrNull(),
                        hwyText.toDoubleOrNull(),
                        combVal,
                        selectedUnit,
                        idleVal
                    )
                },
                enabled = combVal > 0.5,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("save_manual_efficiency_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreferencesTabContent(
    uiState: FuelLensUiState,
    onOpenReceiptsTab: (launchScanner: Boolean) -> Unit,
    onApplyRegionConfig: (UnitConfig) -> Unit,
    onUpdateFuelGrade: (FuelGrade) -> Unit,
    onUpdateRoutePriority: (RoutePriority) -> Unit,
    onTogglePreferredBrand: (String) -> Unit,
    onToggleRestrictBrands: (Boolean) -> Unit,
    onSetAccountType: (com.example.domain.model.AccountType) -> Unit,
    onToggleRoadPreferences: (avoidTolls: Boolean?, avoidHighways: Boolean?, avoidFerries: Boolean?) -> Unit,
    onSignInToSave: () -> Unit,
    onSignOut: () -> Unit
) {
    val prefs = uiState.preferences
    val currentConfig = uiState.unitConfig

    var customBrandInput by remember { mutableStateOf("") }
    var showCustomRegionEditor by remember { mutableStateOf(false) }
    var customCurrencyCode by remember(currentConfig.currencyCode) { mutableStateOf(currentConfig.currencyCode) }
    var customCurrencySymbol by remember(currentConfig.currencySymbol) { mutableStateOf(currentConfig.currencySymbol) }
    var customPriceInput by remember(currentConfig.defaultFuelPricePerLitreLocal) {
        mutableStateOf(String.format(Locale.US, "%.2f", currentConfig.defaultFuelPricePerLitreLocal))
    }
    var customDistanceUnit by remember(currentConfig.distanceUnit) { mutableStateOf(currentConfig.distanceUnit) }
    var customEfficiencyUnit by remember(currentConfig.efficiencyUnit) { mutableStateOf(currentConfig.efficiencyUnit) }
    var customVolumeUnit by remember(currentConfig.fuelVolumeUnit) { mutableStateOf(currentConfig.fuelVolumeUnit) }

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ReceiptLong,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = "Gas Receipts (${uiState.receipts.size} saved)",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Text(
                        text = "Scan a gas receipt to capture the actual fill-up price per ${currentConfig.fuelVolumeUnit.shortLabel} and apply it to past trip dates.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onOpenReceiptsTab(true) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("profile_scan_receipt_button")
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Scan Receipt")
                        }
                        OutlinedButton(
                            onClick = { onOpenReceiptsTab(false) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("profile_view_receipts_button")
                        ) {
                            Text("View Saved")
                        }
                    }
                }
            }
        }

        item { HorizontalDivider() }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Region, Currency & Units (Global Ready)", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Defaults to Toronto / Canada Metric (CAD). Switch anytime when driving in the USA or estimating taxi fuel costs abroad.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    UnitConfig.GLOBAL_PRESETS.forEach { (label, preset) ->
                        FilterChip(
                            selected = currentConfig.currencyCode == preset.currencyCode &&
                                currentConfig.distanceUnit == preset.distanceUnit,
                            onClick = { onApplyRegionConfig(preset) },
                            label = { Text(label) }
                        )
                    }
                    FilterChip(
                        selected = showCustomRegionEditor,
                        onClick = { showCustomRegionEditor = !showCustomRegionEditor },
                        label = { Text("Custom Country...") }
                    )
                }

                if (showCustomRegionEditor) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = customCurrencyCode,
                                    onValueChange = { customCurrencyCode = it.uppercase().take(4) },
                                    label = { Text("Code (e.g. THB)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = customCurrencySymbol,
                                    onValueChange = { customCurrencySymbol = it.take(4) },
                                    label = { Text("Symbol (e.g. ฿)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = customPriceInput,
                                    onValueChange = { customPriceInput = it },
                                    label = { Text("Price / L") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                DistanceUnit.entries.forEach { du ->
                                    FilterChip(
                                        selected = customDistanceUnit == du,
                                        onClick = { customDistanceUnit = du },
                                        label = { Text(du.shortLabel) }
                                    )
                                }
                                EfficiencyUnit.entries.forEach { eu ->
                                    FilterChip(
                                        selected = customEfficiencyUnit == eu,
                                        onClick = { customEfficiencyUnit = eu },
                                        label = { Text(eu.shortLabel) }
                                    )
                                }
                                FuelVolumeUnit.entries.forEach { vu ->
                                    FilterChip(
                                        selected = customVolumeUnit == vu,
                                        onClick = { customVolumeUnit = vu },
                                        label = { Text(vu.shortLabel) }
                                    )
                                }
                            }
                            Button(
                                onClick = {
                                    val price = customPriceInput.toDoubleOrNull()?.takeIf { it > 0.0 }
                                        ?: currentConfig.defaultFuelPricePerLitreLocal
                                    onApplyRegionConfig(
                                        UnitConfig(
                                            regionProfileId = RegionProfileId.GLOBAL_CUSTOM,
                                            distanceUnit = customDistanceUnit,
                                            efficiencyUnit = customEfficiencyUnit,
                                            fuelVolumeUnit = customVolumeUnit,
                                            currencyCode = customCurrencyCode.ifBlank { "CAD" },
                                            currencySymbol = customCurrencySymbol.ifBlank { "$" },
                                            defaultFuelPricePerLitreLocal = price
                                        )
                                    )
                                    showCustomRegionEditor = false
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                Text("Apply Custom Region")
                            }
                        }
                    }
                }
            }
        }

        item { HorizontalDivider() }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Adaptive Gas Station Brand Preferences", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Learns where you usually fuel up from receipts & station taps. Pin brands you trust to prioritize them.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (prefs.brandFillCounts.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        prefs.brandFillCounts.entries
                            .sortedByDescending { it.value }
                            .forEach { (brand, count) ->
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = MaterialTheme.shapes.small
                                ) {
                                    Text(
                                        text = "$brand • ${count}x logged",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                    }
                }

                val allBrands = (SUGGESTED_BRANDS + prefs.pinnedStationBrands).distinct()
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    allBrands.forEach { brand ->
                        val pinned = prefs.pinnedStationBrands.any { it.equals(brand, ignoreCase = true) }
                        FilterChip(
                            selected = pinned,
                            onClick = { onTogglePreferredBrand(brand) },
                            label = { Text(brand) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = customBrandInput,
                        onValueChange = { customBrandInput = it },
                        label = { Text("Add station chain") },
                        placeholder = { Text("e.g. Costco, Ultramar") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (customBrandInput.isNotBlank()) {
                                onTogglePreferredBrand(customBrandInput.trim())
                                customBrandInput = ""
                            }
                        },
                        modifier = Modifier.height(54.dp)
                    ) {
                        Text("Pin")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Filter Stations to Pinned Brands", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = "Only show stations matching your pinned loyalty chains when available",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = prefs.restrictToPreferredBrands,
                        onCheckedChange = onToggleRestrictBrands,
                        modifier = Modifier.testTag("restrict_brands_switch")
                    )
                }
            }
        }

        item { HorizontalDivider() }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Account Profile", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.example.domain.model.AccountType.entries.forEach { role ->
                        FilterChip(
                            selected = prefs.accountTypeEnum == role,
                            onClick = { onSetAccountType(role) },
                            label = { Text(role.displayName) },
                            modifier = Modifier.testTag("profile_role_${role.name.lowercase()}")
                        )
                    }
                }
            }
        }

        item { HorizontalDivider() }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Road Avoidance & Routing", style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = prefs.avoidTolls,
                        onClick = { onToggleRoadPreferences(!prefs.avoidTolls, null, null) },
                        label = { Text("Avoid Tolls") },
                        modifier = Modifier.testTag("profile_avoid_tolls")
                    )
                    FilterChip(
                        selected = prefs.avoidHighways,
                        onClick = { onToggleRoadPreferences(null, !prefs.avoidHighways, null) },
                        label = { Text("Avoid Highways") },
                        modifier = Modifier.testTag("profile_avoid_highways")
                    )
                    FilterChip(
                        selected = prefs.avoidFerries,
                        onClick = { onToggleRoadPreferences(null, null, !prefs.avoidFerries) },
                        label = { Text("Avoid Ferries") },
                        modifier = Modifier.testTag("profile_avoid_ferries")
                    )
                }
                Text("Fuel Grade & Route Priority", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FuelGrade.PUMP_GRADES.forEach { grade ->
                        FilterChip(
                            selected = uiState.activeFuelGrade == grade,
                            onClick = { onUpdateFuelGrade(grade) },
                            label = { Text(grade.displayName) }
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoutePriority.entries.forEach { priority ->
                        FilterChip(
                            selected = prefs.routePriorityEnum == priority,
                            onClick = { onUpdateRoutePriority(priority) },
                            label = { Text(priority.displayName) }
                        )
                    }
                }
            }
        }

        item {
            if (uiState.isDemoMode) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Demo Mode (Guest Session)",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "Running in guest-only demo mode. Your vehicles, saved routes, gas receipts, and trip history are stored locally for this demo.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            } else if (uiState.isGuestMode) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Guest Mode (Session Only)",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "Your vehicles, preferences, and trips work locally for this session. Sign in with Google only if you want to save them to your account.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Button(
                            onClick = onSignInToSave,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("guest_google_sign_in_button")
                        ) {
                            Text("Sign in with Google to Save")
                        }
                    }
                }
            } else {
                OutlinedButton(
                    onClick = onSignOut,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Sign Out")
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

