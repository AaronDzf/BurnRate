package com.example.ui.calibration

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.domain.engine.FuelCostEngine
import com.example.domain.model.DistanceUnit
import com.example.domain.model.FuelVolumeUnit
import com.example.domain.model.UnitConfig
import com.example.domain.model.VehicleProfile
import com.example.viewmodel.ScanState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
fun CalibratePhotoDialog(
    activeVehicle: VehicleProfile,
    unitConfig: UnitConfig,
    scanState: ScanState,
    onScanImages: (List<Bitmap>) -> Unit,
    onSaveCalibration: (
        odometerInput: Double,
        odometerInMiles: Boolean,
        volumeInput: Double,
        volumeInGallons: Boolean,
        pricePerDisplayUnit: Double,
        totalPaid: Double,
        stationName: String,
        fromAiScan: Boolean
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var capturedBitmaps by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    var pendingCaptureUri by remember { mutableStateOf<Uri?>(null) }

    var odometerText by remember { mutableStateOf("") }
    var odometerInMiles by remember { mutableStateOf(unitConfig.distanceUnit == DistanceUnit.MILES) }
    var volumeText by remember { mutableStateOf("") }
    var volumeInGallons by remember { mutableStateOf(unitConfig.fuelVolumeUnit == FuelVolumeUnit.US_GALLON) }
    var unitPriceText by remember {
        mutableStateOf(
            String.format(
                Locale.US,
                "%.3f",
                FuelCostEngine.pricePerLitreToDisplayUnit(unitConfig.defaultFuelPricePerLitreLocal, unitConfig.fuelVolumeUnit)
            )
        )
    }
    var totalPaidText by remember { mutableStateOf("") }
    var stationNameText by remember { mutableStateOf("") }
    var usedAiScan by remember { mutableStateOf(false) }

    LaunchedEffect(scanState.extracted) {
        val data = scanState.extracted ?: return@LaunchedEffect
        usedAiScan = true
        data.odometerValue?.let { odometerText = String.format(Locale.US, "%.0f", it) }
        odometerInMiles = data.odometerUnit.equals("MI", ignoreCase = true) ||
            data.odometerUnit.equals("MILES", ignoreCase = true)
        data.fuelVolume?.let { volumeText = String.format(Locale.US, "%.2f", it) }
        volumeInGallons = data.fuelVolumeUnit.contains("GAL", ignoreCase = true)
        data.pricePerUnit?.let { unitPriceText = String.format(Locale.US, "%.3f", it) }
        data.totalPaid?.let { totalPaidText = String.format(Locale.US, "%.2f", it) }
        if (data.stationName.isNotBlank()) {
            stationNameText = data.stationName
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 2)
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val decoded = uris.mapNotNull { decodeScaledBitmap(context, it) }
                if (decoded.isNotEmpty()) {
                    capturedBitmaps = decoded
                    onScanImages(decoded)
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
                val bmp = decodeScaledBitmap(context, uri)
                if (bmp != null) {
                    val updated = (capturedBitmaps + bmp).takeLast(2)
                    capturedBitmaps = updated
                    onScanImages(updated)
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(
                    text = "Calibrate ${activeVehicle.displayTitle}",
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = "Snap or pick odometer & gas receipt photos to update real L/100km & station brand preference.",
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
                            val uri = createTempCaptureUri(context)
                            pendingCaptureUri = uri
                            takePictureLauncher.launch(uri)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("calibrate_take_photo_button")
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
                            .testTag("calibrate_pick_photo_button")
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
                            Text("Reading odometer & receipt with AI...", style = MaterialTheme.typography.bodyMedium)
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
                                text = "Fields extracted—verify values below before saving.",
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

                OutlinedTextField(
                    value = odometerText,
                    onValueChange = { odometerText = it },
                    label = { Text("Odometer Reading") },
                    placeholder = {
                        Text(
                            if (activeVehicle.lastOdometerKm > 0.0) {
                                "Prev: ${activeVehicle.lastOdometerKm.toInt()} km"
                            } else {
                                "e.g. 64210"
                            }
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("calibrate_odometer_input")
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !odometerInMiles,
                        onClick = { odometerInMiles = false },
                        label = { Text("km") }
                    )
                    FilterChip(
                        selected = odometerInMiles,
                        onClick = { odometerInMiles = true },
                        label = { Text("miles") }
                    )
                }

                OutlinedTextField(
                    value = volumeText,
                    onValueChange = { volumeText = it },
                    label = { Text("Fuel Added (${if (volumeInGallons) "gal" else "L"})") },
                    placeholder = { Text("e.g. 38.45") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("calibrate_volume_input")
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !volumeInGallons,
                        onClick = { volumeInGallons = false },
                        label = { Text("Litres (L)") }
                    )
                    FilterChip(
                        selected = volumeInGallons,
                        onClick = { volumeInGallons = true },
                        label = { Text("US Gallons") }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = unitPriceText,
                        onValueChange = { unitPriceText = it },
                        label = { Text("Price / ${if (volumeInGallons) "gal" else "L"}") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = totalPaidText,
                        onValueChange = { totalPaidText = it },
                        label = { Text("Total (${unitConfig.currencyCode})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = stationNameText,
                    onValueChange = { stationNameText = it },
                    label = { Text("Gas Station Brand (optional)") },
                    placeholder = { Text("e.g. Shell, Costco, Petro-Canada") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("calibrate_station_input")
                )
            }
        },
        confirmButton = {
            val odoVal = odometerText.toDoubleOrNull() ?: 0.0
            val volVal = volumeText.toDoubleOrNull() ?: 0.0
            val priceVal = unitPriceText.toDoubleOrNull() ?: 0.0
            val totalVal = totalPaidText.toDoubleOrNull() ?: (volVal * priceVal)
            val isValid = odoVal > 0.0 && volVal > 0.5 && !scanState.isScanning

            Button(
                onClick = {
                    onSaveCalibration(
                        odoVal,
                        odometerInMiles,
                        volVal,
                        volumeInGallons,
                        priceVal,
                        totalVal,
                        stationNameText,
                        usedAiScan
                    )
                },
                enabled = isValid,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("calibrate_save_button")
            ) {
                Text("Save Fill-Up")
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
}

private fun createTempCaptureUri(context: Context): Uri {
    val capturesDir = File(context.cacheDir, "captures").apply { mkdirs() }
    val file = File(capturesDir, "fuellens_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}

private suspend fun decodeScaledBitmap(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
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
