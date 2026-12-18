package com.example.ui.garage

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.domain.model.EfficiencyUnit
import com.example.domain.model.FuelGrade
import com.example.domain.model.VehicleOptionSummary
import com.example.viewmodel.VehicleWizardState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VehicleCatalogWizardSection(
    wizardState: VehicleWizardState,
    onLoadYears: () -> Unit,
    onSelectYear: (Int) -> Unit,
    onSelectMake: (String) -> Unit,
    onSelectModel: (String) -> Unit,
    onSelectOption: (VehicleOptionSummary, String) -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(Unit) {
        onLoadYears()
    }

    var makeFilter by remember { mutableStateOf("") }
    var modelFilter by remember { mutableStateOf("") }
    var catalogNickname by remember { mutableStateOf("") }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Search Vehicle Database",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Select Year -> Make -> Model -> Trim to auto-fill fuel specs",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (wizardState.isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                }
            }

            if (wizardState.errorMessage != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = wizardState.errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = onLoadYears, modifier = Modifier.height(40.dp)) {
                        Text("Retry")
                    }
                }
            }

            OutlinedTextField(
                value = catalogNickname,
                onValueChange = { catalogNickname = it.take(50) },
                label = { Text("Nickname (optional)") },
                placeholder = { Text("e.g. Daily Commuter, Family Outback") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("catalog_nickname_input")
            )

            // Step 1: Year
            if (wizardState.years.isNotEmpty()) {
                Text("1. Select Year", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    wizardState.years.take(17).forEach { yr ->
                        FilterChip(
                            selected = wizardState.selectedYear == yr,
                            onClick = {
                                makeFilter = ""
                                modelFilter = ""
                                onSelectYear(yr)
                            },
                            label = { Text(yr.toString()) }
                        )
                    }
                }
            }

            // Step 2: Make
            if (wizardState.makes.isNotEmpty()) {
                Text("2. Select Make (${wizardState.selectedYear})", style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(
                    value = makeFilter,
                    onValueChange = { makeFilter = it },
                    placeholder = { Text("Filter make (e.g. Subaru, Toyota)...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wizard_make_filter")
                )
                val filteredMakes = remember(wizardState.makes, makeFilter) {
                    if (makeFilter.isBlank()) wizardState.makes
                    else wizardState.makes.filter { it.contains(makeFilter.trim(), ignoreCase = true) }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 170.dp)
                ) {
                    items(filteredMakes, key = { it }) { make ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    modelFilter = ""
                                    onSelectMake(make)
                                }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = make,
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (wizardState.selectedMake == make) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    }
                }
            }

            // Step 3: Model
            if (wizardState.models.isNotEmpty()) {
                Text("3. Select Model (${wizardState.selectedMake})", style = MaterialTheme.typography.labelLarge)
                if (wizardState.models.size > 6) {
                    OutlinedTextField(
                        value = modelFilter,
                        onValueChange = { modelFilter = it },
                        placeholder = { Text("Filter model (e.g. Outback)...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("wizard_model_filter")
                    )
                }
                val filteredModels = remember(wizardState.models, modelFilter) {
                    if (modelFilter.isBlank()) wizardState.models
                    else wizardState.models.filter { it.contains(modelFilter.trim(), ignoreCase = true) }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 170.dp)
                ) {
                    items(filteredModels, key = { it }) { model ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectModel(model) }
                                .padding(vertical = 10.dp, horizontal = 8.dp)
                        ) {
                            Text(
                                text = model,
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (wizardState.selectedModel == model) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    }
                }
            }

            // Step 4: Trim / Engine Option
            if (wizardState.options.isNotEmpty()) {
                Text("4. Tap Trim to Save Vehicle", style = MaterialTheme.typography.labelLarge)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    wizardState.options.forEach { opt ->
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !wizardState.isLoading) {
                                    onSelectOption(opt, catalogNickname)
                                }
                                .testTag("wizard_option_${opt.vehicleId}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = opt.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.size(8.dp))
                                Text(
                                    text = "Add",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ManualVehicleSetupSection(
    defaultUnit: EfficiencyUnit,
    onSaveCustomVehicle: (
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
    modifier: Modifier = Modifier
) {
    var selectedUnit by remember { mutableStateOf(defaultUnit) }
    var nicknameText by remember { mutableStateOf("") }
    var yearText by remember { mutableStateOf("2023") }
    var makeText by remember { mutableStateOf("") }
    var modelText by remember { mutableStateOf("") }
    var trimText by remember { mutableStateOf("") }
    var combinedText by remember(selectedUnit) {
        mutableStateOf(
            when (selectedUnit) {
                EfficiencyUnit.L_PER_100KM -> "8.3"
                EfficiencyUnit.MPG_US -> "28.3"
                EfficiencyUnit.KM_PER_L -> "12.0"
            }
        )
    }
    var cityText by remember { mutableStateOf("") }
    var hwyText by remember { mutableStateOf("") }
    var idleText by remember { mutableStateOf("0.78") }
    var fuelGrade by remember { mutableStateOf(FuelGrade.REGULAR) }
    var isTaxiRef by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Manual Vehicle Setup",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "Skip the database and enter your own vehicle nickname and fuel specs.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = nicknameText,
                onValueChange = { nicknameText = it.take(50) },
                label = { Text("Nickname (e.g. My Outback, Work Van)") },
                placeholder = { Text("Optional if Make & Model provided") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("manual_vehicle_nickname_input")
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = yearText,
                    onValueChange = { yearText = it.filter { ch -> ch.isDigit() }.take(4) },
                    label = { Text("Year") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(0.32f)
                )
                OutlinedTextField(
                    value = makeText,
                    onValueChange = { makeText = it },
                    label = { Text("Make") },
                    placeholder = { Text("Subaru") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(0.68f)
                        .testTag("manual_vehicle_make_input")
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = modelText,
                    onValueChange = { modelText = it },
                    label = { Text("Model") },
                    placeholder = { Text("Outback") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("manual_vehicle_model_input")
                )
                OutlinedTextField(
                    value = trimText,
                    onValueChange = { trimText = it },
                    label = { Text("Trim / Notes") },
                    placeholder = { Text("2.5i AWD") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            Text("Fuel Efficiency Unit", style = MaterialTheme.typography.labelLarge)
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
                label = { Text("Combined Efficiency (${selectedUnit.shortLabel}) *") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("manual_vehicle_combined_input")
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = cityText,
                    onValueChange = { cityText = it },
                    label = { Text("City (opt)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = hwyText,
                    onValueChange = { hwyText = it },
                    label = { Text("Highway (opt)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = idleText,
                    onValueChange = { idleText = it },
                    label = { Text("Idle L/hr") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            Text("Fuel Grade", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FuelGrade.entries.forEach { g ->
                    FilterChip(
                        selected = fuelGrade == g,
                        onClick = {
                            fuelGrade = g
                            if (g == FuelGrade.HYBRID && idleText == "0.78") {
                                idleText = "0.15"
                            }
                        },
                        label = { Text(g.displayName) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Taxi / Rideshare Estimator Profile", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "Tag as a reference car for estimating cab fuel costs abroad",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = isTaxiRef, onCheckedChange = { isTaxiRef = it })
            }

            val combinedVal = combinedText.toDoubleOrNull() ?: 0.0
            val yearVal = yearText.toLongOrNull() ?: 2023L
            val idleVal = idleText.toDoubleOrNull() ?: 0.78
            val hasName = nicknameText.isNotBlank() || (makeText.isNotBlank() && modelText.isNotBlank()) || modelText.isNotBlank()

            Button(
                onClick = {
                    onSaveCustomVehicle(
                        nicknameText,
                        yearVal,
                        makeText,
                        modelText,
                        trimText,
                        cityText.toDoubleOrNull(),
                        hwyText.toDoubleOrNull(),
                        combinedVal,
                        selectedUnit,
                        idleVal,
                        fuelGrade,
                        isTaxiRef
                    )
                },
                enabled = hasName && combinedVal > 0.5,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("save_manual_vehicle_button")
            ) {
                Text("Save My Vehicle")
            }
        }
    }
}
