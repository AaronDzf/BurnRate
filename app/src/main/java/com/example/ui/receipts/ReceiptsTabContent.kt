package com.example.ui.receipts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.domain.engine.FuelCostEngine
import com.example.domain.engine.ReceiptRateEngine
import com.example.domain.model.FuelReceipt
import com.example.domain.model.FuelVolumeUnit
import com.example.domain.model.TripRecord
import com.example.domain.model.UnitConfig
import com.example.ui.theme.TabularTelemetryStyle
import com.example.viewmodel.ScanState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
fun ReceiptsTabContent(
    receipts: List<FuelReceipt>,
    trips: List<TripRecord>,
    unitConfig: UnitConfig,
    isGuestMode: Boolean,
    isDemoMode: Boolean = false,
    scanState: ScanState,
    openScannerInitially: Boolean = false,
    onConsumedInitialScanner: () -> Unit = {},
    onScanReceiptPhoto: (Bitmap) -> Unit,
    onResetScanState: () -> Unit,
    onSaveReceipt: (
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
    onApplyReceiptToDates: (receipt: FuelReceipt, startLocalMs: Long, endLocalMs: Long) -> Unit,
    onDeleteReceipt: (FuelReceipt) -> Unit
) {
    var showScanDialog by remember { mutableStateOf(false) }
    var receiptToApply by remember { mutableStateOf<FuelReceipt?>(null) }
    var receiptPendingDelete by remember { mutableStateOf<FuelReceipt?>(null) }

    LaunchedEffect(openScannerInitially) {
        if (openScannerInitially) {
            onResetScanState()
            showScanDialog = true
            onConsumedInitialScanner()
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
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
                            text = "Gas Receipts & Fill-Up Rates",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Text(
                        text = "Take a photo of your gas receipt to OCR the fuel cost per ${unitConfig.fuelVolumeUnit.shortLabel}. Tap any saved receipt to apply its actual fill-up rate to trip history dates.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Button(
                        onClick = {
                            onResetScanState()
                            showScanDialog = true
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("scan_gas_receipt_button")
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Scan or Add Gas Receipt")
                    }
                    Text(
                        text = when {
                            isDemoMode -> "Saved locally in this demo session."
                            isGuestMode -> "Saved locally in this device's database. Sign in with Google in Profile to sync receipts across devices."
                            else -> "Synced with your Google account and saved offline."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                    )
                }
            }
        }

        if (receipts.isEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("No Saved Receipts Yet", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Scan your next fill-up receipt to lock in the exact pump rate, then pick the dates covered by that tank to update your past trip costs.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            item {
                Text(
                    text = "Saved Receipts (${receipts.size})",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            items(receipts, key = { it.id }) { receipt ->
                SavedReceiptCard(
                    receipt = receipt,
                    unitConfig = unitConfig,
                    onClick = { receiptToApply = receipt },
                    onDeleteClick = { receiptPendingDelete = receipt }
                )
            }
        }
    }

    if (showScanDialog) {
        ScanGasReceiptDialog(
            unitConfig = unitConfig,
            scanState = scanState,
            onScanPhoto = onScanReceiptPhoto,
            onSave = { price, unit, vol, total, station, dateMs, fromAi, setActive, notes ->
                onSaveReceipt(price, unit, vol, total, station, dateMs, fromAi, setActive, notes)
                showScanDialog = false
            },
            onDismiss = { showScanDialog = false }
        )
    }

    receiptToApply?.let { selected ->
        ApplyReceiptToDatesDialog(
            receipt = selected,
            trips = trips,
            unitConfig = unitConfig,
            onApply = { startMs, endMs ->
                onApplyReceiptToDates(selected, startMs, endMs)
                receiptToApply = null
            },
            onDismiss = { receiptToApply = null }
        )
    }

    receiptPendingDelete?.let { pending ->
        AlertDialog(
            onDismissRequest = { receiptPendingDelete = null },
            title = { Text("Delete Receipt?") },
            text = {
                Text(
                    "Remove the saved receipt for ${pending.stationName} (${
                        FuelCostEngine.formatFuelUnitPrice(pending.pricePerLitreLocal, unitConfig)
                    })? Previously updated trip costs will stay intact."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteReceipt(pending)
                        receiptPendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("confirm_delete_receipt_button")
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { receiptPendingDelete = null },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SavedReceiptCard(
    receipt: FuelReceipt,
    unitConfig: UnitConfig,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("receipt_card_${receipt.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = receipt.stationName.ifBlank { "Gas Receipt" },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = ReceiptRateEngine.formatShortDate(receipt.effectiveReceiptDateMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDeleteClick,
                    modifier = Modifier.testTag("delete_receipt_${receipt.id}")
                ) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = "Delete ${receipt.stationName} receipt",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text(
                        text = "Fill-Up Rate",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = FuelCostEngine.formatFuelUnitPrice(receipt.pricePerLitreLocal, unitConfig),
                        style = TabularTelemetryStyle.copy(
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }

                val summaryBits = buildList {
                    receipt.fuelVolumeLitres?.takeIf { it > 0.0 }?.let {
                        add(FuelCostEngine.formatVolume(it, unitConfig.fuelVolumeUnit))
                    }
                    receipt.totalPaidLocal?.takeIf { it > 0.0 }?.let {
                        add(FuelCostEngine.formatCurrency(it, unitConfig))
                    }
                }
                if (summaryBits.isNotEmpty()) {
                    Text(
                        text = summaryBits.joinToString(" • "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))

            val appliedFrom = receipt.appliedFromEpochMs
            val appliedTo = receipt.appliedToEpochMs
            val hasApplied = appliedFrom != null && appliedTo != null
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (hasApplied) Icons.Default.CheckCircle else Icons.Default.CalendarMonth,
                        contentDescription = null,
                        tint = if (hasApplied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (appliedFrom != null && appliedTo != null) {
                            val rangeText = ReceiptRateEngine.formatDateRange(appliedFrom, appliedTo)
                            val noun = if (receipt.appliedTripCount == 1) "trip" else "trips"
                            "Applied to ${receipt.appliedTripCount} $noun ($rangeText)"
                        } else {
                            "Tap to select dates & update trip costs"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (hasApplied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = if (hasApplied) "Edit Dates" else "Apply",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScanGasReceiptDialog(
    unitConfig: UnitConfig,
    scanState: ScanState,
    onScanPhoto: (Bitmap) -> Unit,
    onSave: (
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
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pendingCaptureUri by remember { mutableStateOf<Uri?>(null) }
    var selectedVolumeUnit by remember { mutableStateOf(unitConfig.fuelVolumeUnit) }
    var unitPriceText by remember {
        mutableStateOf(
            String.format(
                Locale.US,
                "%.3f",
                FuelCostEngine.pricePerLitreToDisplayUnit(
                    unitConfig.defaultFuelPricePerLitreLocal,
                    unitConfig.fuelVolumeUnit
                )
            )
        )
    }
    var volumeText by remember { mutableStateOf("") }
    var totalPaidText by remember { mutableStateOf("") }
    var stationNameText by remember { mutableStateOf("") }
    var receiptDateEpochMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var alsoSetAsCurrentFuelPrice by remember { mutableStateOf(true) }
    var usedAiScan by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }

    LaunchedEffect(scanState.extracted) {
        val data = scanState.extracted ?: return@LaunchedEffect
        usedAiScan = true
        val parsedUnit = when {
            data.fuelVolumeUnit.contains("GAL", ignoreCase = true) -> FuelVolumeUnit.US_GALLON
            data.fuelVolumeUnit.contains("L", ignoreCase = true) -> FuelVolumeUnit.LITRE
            else -> unitConfig.fuelVolumeUnit
        }
        selectedVolumeUnit = parsedUnit
        data.pricePerUnit?.let { raw ->
            val (_, normalizedDisplay) = ReceiptRateEngine.normalizeOcrUnitPriceToPerLitre(
                rawPrice = raw,
                volumeUnit = parsedUnit,
                currencyCode = unitConfig.currencyCode
            )
            if (normalizedDisplay > 0.0) {
                unitPriceText = String.format(Locale.US, "%.3f", normalizedDisplay)
            }
        }
        data.fuelVolume?.let { volumeText = String.format(Locale.US, "%.2f", it) }
        data.totalPaid?.let { totalPaidText = String.format(Locale.US, "%.2f", it) }
        if (data.stationName.isNotBlank()) {
            stationNameText = data.stationName
        }
        ReceiptRateEngine.parseReceiptDateIsoToEpochMs(data.receiptDateIso)?.let { parsedMs ->
            receiptDateEpochMs = parsedMs
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = decodeScaledReceiptBitmap(context, uri)
                if (bmp != null) {
                    onScanPhoto(bmp)
                }
            }
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCaptureUri
        if (success && uri != null) {
            scope.launch {
                val bmp = decodeScaledReceiptBitmap(context, uri)
                if (bmp != null) {
                    onScanPhoto(bmp)
                }
            }
        }
    }

    val parsedPrice = unitPriceText.toDoubleOrNull() ?: 0.0
    val (previewPerLitre, _) = ReceiptRateEngine.normalizeOcrUnitPriceToPerLitre(
        rawPrice = parsedPrice,
        volumeUnit = selectedVolumeUnit,
        currencyCode = unitConfig.currencyCode
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Scan Gas Receipt", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "Snap or pick a gas receipt to auto-extract cost per ${selectedVolumeUnit.shortLabel}, station, and date.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val uri = createTempReceiptCaptureUri(context)
                            pendingCaptureUri = uri
                            takePictureLauncher.launch(uri)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("receipt_take_photo_button")
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Camera")
                    }
                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("receipt_pick_photo_button")
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Photos")
                    }
                }

                if (scanState.isScanning) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("Reading gas receipt with OCR...", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                } else if (scanState.extracted != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Receipt scanned—review the unit rate and date below.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                if (scanState.errorMessage != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = scanState.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = selectedVolumeUnit == FuelVolumeUnit.LITRE,
                        onClick = { selectedVolumeUnit = FuelVolumeUnit.LITRE },
                        label = { Text("Per Litre (L)") }
                    )
                    FilterChip(
                        selected = selectedVolumeUnit == FuelVolumeUnit.US_GALLON,
                        onClick = { selectedVolumeUnit = FuelVolumeUnit.US_GALLON },
                        label = { Text("Per Gallon (gal)") }
                    )
                }

                OutlinedTextField(
                    value = unitPriceText,
                    onValueChange = { unitPriceText = it },
                    label = { Text("Fuel Price (${unitConfig.currencySymbol}/${selectedVolumeUnit.shortLabel})") },
                    placeholder = {
                        Text(if (selectedVolumeUnit == FuelVolumeUnit.LITRE) "e.g. 1.559" else "e.g. 3.499")
                    },
                    supportingText = {
                        if (previewPerLitre > 0.0) {
                            Text(
                                "Stored as ${FuelCostEngine.formatFuelUnitPrice(previewPerLitre, unitConfig)}"
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("receipt_unit_price_input")
                )

                OutlinedTextField(
                    value = stationNameText,
                    onValueChange = { stationNameText = it },
                    label = { Text("Station Name") },
                    placeholder = { Text("e.g. Costco Gas, Shell, Petro-Canada") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("receipt_station_input")
                )

                OutlinedButton(
                    onClick = { showDatePicker = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("receipt_date_picker_button")
                ) {
                    Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Receipt Date: ${ReceiptRateEngine.formatShortDate(receiptDateEpochMs)}")
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = volumeText,
                        onValueChange = { volumeText = it },
                        label = { Text("Volume (${selectedVolumeUnit.shortLabel})") },
                        placeholder = { Text("Optional") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = totalPaidText,
                        onValueChange = { totalPaidText = it },
                        label = { Text("Total (${unitConfig.currencyCode})") },
                        placeholder = { Text("Optional") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { alsoSetAsCurrentFuelPrice = !alsoSetAsCurrentFuelPrice },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = alsoSetAsCurrentFuelPrice,
                        onCheckedChange = { alsoSetAsCurrentFuelPrice = it }
                    )
                    Text(
                        text = "Also set as my active fuel price",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        parsedPrice,
                        selectedVolumeUnit,
                        volumeText.toDoubleOrNull(),
                        totalPaidText.toDoubleOrNull(),
                        stationNameText,
                        receiptDateEpochMs,
                        usedAiScan,
                        alsoSetAsCurrentFuelPrice,
                        ""
                    )
                },
                enabled = previewPerLitre > 0.0 && !scanState.isScanning,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("save_gas_receipt_button")
            ) {
                Text("Save Receipt")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.height(48.dp)
            ) {
                Text("Cancel")
            }
        }
    )

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = ReceiptRateEngine.localEpochToUtcMidnight(receiptDateEpochMs)
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { utcMs ->
                            receiptDateEpochMs = ReceiptRateEngine.utcDayMillisToLocalNoon(utcMs)
                        }
                        showDatePicker = false
                    }
                ) {
                    Text("Set Date")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancel")
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ApplyReceiptToDatesDialog(
    receipt: FuelReceipt,
    trips: List<TripRecord>,
    unitConfig: UnitConfig,
    onApply: (startLocalMs: Long, endLocalMs: Long) -> Unit,
    onDismiss: () -> Unit
) {
    val initialRange = remember(receipt.id) {
        if (receipt.appliedFromEpochMs != null && receipt.appliedToEpochMs != null) {
            receipt.appliedFromEpochMs to receipt.appliedToEpochMs
        } else {
            ReceiptRateEngine.rollingLocalBounds(receipt.effectiveReceiptDateMs, daysSpan = 7)
        }
    }
    var startLocalMs by remember(receipt.id) { mutableLongStateOf(initialRange.first) }
    var endLocalMs by remember(receipt.id) { mutableLongStateOf(initialRange.second) }
    var activePreset by remember(receipt.id) {
        mutableStateOf(
            if (receipt.appliedFromEpochMs != null) "CUSTOM" else "7D"
        )
    }
    var showRangePicker by remember { mutableStateOf(false) }

    val preview = remember(trips, receipt.id, startLocalMs, endLocalMs, unitConfig) {
        ReceiptRateEngine.previewReceiptApplication(
            trips = trips,
            receipt = receipt,
            startLocalMs = startLocalMs,
            endLocalMs = endLocalMs,
            unitConfig = unitConfig
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Apply Fill-Up Rate to Trips", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "${receipt.stationName} • ${
                        FuelCostEngine.formatFuelUnitPrice(receipt.pricePerLitreLocal, unitConfig)
                    }",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Select the dates covered by this fill-up. All trips recorded in that range will recalculate their fuel cost at this receipt's rate.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = activePreset == "DAY",
                        onClick = {
                            val (s, e) = ReceiptRateEngine.localDayBounds(receipt.effectiveReceiptDateMs)
                            startLocalMs = s
                            endLocalMs = e
                            activePreset = "DAY"
                        },
                        label = { Text("Receipt Day") }
                    )
                    FilterChip(
                        selected = activePreset == "7D",
                        onClick = {
                            val (s, e) = ReceiptRateEngine.rollingLocalBounds(receipt.effectiveReceiptDateMs, 7)
                            startLocalMs = s
                            endLocalMs = e
                            activePreset = "7D"
                        },
                        label = { Text("7 Days") }
                    )
                    FilterChip(
                        selected = activePreset == "14D",
                        onClick = {
                            val (s, e) = ReceiptRateEngine.rollingLocalBounds(receipt.effectiveReceiptDateMs, 14)
                            startLocalMs = s
                            endLocalMs = e
                            activePreset = "14D"
                        },
                        label = { Text("14 Days") }
                    )
                    FilterChip(
                        selected = activePreset == "30D",
                        onClick = {
                            val (s, e) = ReceiptRateEngine.rollingLocalBounds(receipt.effectiveReceiptDateMs, 30)
                            startLocalMs = s
                            endLocalMs = e
                            activePreset = "30D"
                        },
                        label = { Text("30 Days") }
                    )
                }

                OutlinedButton(
                    onClick = { showRangePicker = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("open_receipt_date_range_picker_button")
                ) {
                    Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(ReceiptRateEngine.formatDateRange(startLocalMs, endLocalMs))
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (preview.matchingTrips.isEmpty()) {
                            Text(
                                text = "No trips found in this date range",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Tap the date range button above to select custom dates that include your saved trips.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${preview.matchingTrips.size} ${if (preview.matchingTrips.size == 1) "trip" else "trips"} matched",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                val sign = if (preview.costDelta >= 0.0) "+" else "-"
                                val deltaFormatted = "$sign${
                                    FuelCostEngine.formatCurrency(kotlin.math.abs(preview.costDelta), unitConfig)
                                }"
                                Text(
                                    text = deltaFormatted,
                                    style = TabularTelemetryStyle.copy(
                                        color = if (preview.costDelta <= 0.0) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.tertiary
                                        }
                                    )
                                )
                            }

                            Text(
                                text = "Total: ${FuelCostEngine.formatCurrency(preview.previousTotalCost, unitConfig)} → ${
                                    FuelCostEngine.formatCurrency(preview.updatedTotalCost, unitConfig)
                                }",
                                style = TabularTelemetryStyle,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                            val shownPairs = preview.matchingTrips.zip(preview.updatedTrips).take(5)
                            shownPairs.forEach { (oldTrip, newTrip) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = oldTrip.destinationLabel.ifBlank { "Trip #${oldTrip.tripNumber}" },
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = ReceiptRateEngine.formatShortDate(oldTrip.effectiveTimestampMs),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = "${FuelCostEngine.formatCurrency(oldTrip.totalCostLocal, unitConfig)} → ${
                                            FuelCostEngine.formatCurrency(newTrip.totalCostLocal, unitConfig)
                                        }",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            if (preview.matchingTrips.size > 5) {
                                Text(
                                    text = "+${preview.matchingTrips.size - 5} more trips",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val count = preview.matchingTrips.size
            Button(
                onClick = { onApply(startLocalMs, endLocalMs) },
                enabled = count > 0,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("apply_receipt_dates_button")
            ) {
                Text(if (count == 1) "Apply to 1 Trip" else "Apply to $count Trips")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.height(48.dp)
            ) {
                Text("Cancel")
            }
        }
    )

    if (showRangePicker) {
        val rangeState = rememberDateRangePickerState(
            initialSelectedStartDateMillis = ReceiptRateEngine.localEpochToUtcMidnight(startLocalMs),
            initialSelectedEndDateMillis = ReceiptRateEngine.localEpochToUtcMidnight(endLocalMs)
        )
        DatePickerDialog(
            onDismissRequest = { showRangePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val sUtc = rangeState.selectedStartDateMillis
                        val eUtc = rangeState.selectedEndDateMillis ?: sUtc
                        if (sUtc != null && eUtc != null) {
                            val (sLocal, eLocal) = ReceiptRateEngine.utcDayMillisToLocalBounds(sUtc, eUtc)
                            startLocalMs = sLocal
                            endLocalMs = eLocal
                            activePreset = "CUSTOM"
                        }
                        showRangePicker = false
                    },
                    enabled = rangeState.selectedStartDateMillis != null
                ) {
                    Text("Use Dates")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRangePicker = false }) {
                    Text("Cancel")
                }
            }
        ) {
            DateRangePicker(
                state = rangeState,
                title = {
                    Text(
                        text = "Select Trip Dates",
                        modifier = Modifier.padding(start = 24.dp, top = 16.dp, end = 12.dp)
                    )
                },
                modifier = Modifier.height(460.dp)
            )
        }
    }
}

private fun createTempReceiptCaptureUri(context: Context): Uri {
    val capturesDir = File(context.cacheDir, "captures").apply { mkdirs() }
    val file = File(capturesDir, "receipt_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}

private suspend fun decodeScaledReceiptBitmap(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val maxDim = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
        var sampleSize = 1
        while (maxDim / sampleSize > 1600) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }
    }.getOrNull()
}
