package com.example.ui.cockpit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.model.TripScheduleConfig
import com.example.domain.model.TripScheduleMode
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TripScheduleDialog(
    currentSchedule: TripScheduleConfig,
    onApplySchedule: (TripScheduleConfig) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedMode by remember(currentSchedule) { mutableStateOf(currentSchedule.mode) }
    var useTomorrow by remember(currentSchedule) {
        val cal = Calendar.getInstance()
        val nowDay = cal.get(Calendar.DAY_OF_YEAR)
        val targetMs = currentSchedule.targetEpochMs
        val tomorrow = if (targetMs != null) {
            val tCal = Calendar.getInstance().apply { timeInMillis = targetMs }
            tCal.get(Calendar.DAY_OF_YEAR) != nowDay
        } else {
            false
        }
        mutableStateOf(tomorrow)
    }

    val initialCal = remember(currentSchedule) {
        Calendar.getInstance().apply {
            if (currentSchedule.targetEpochMs != null) {
                timeInMillis = currentSchedule.targetEpochMs
            } else {
                add(Calendar.MINUTE, 15)
            }
        }
    }

    val timePickerState = rememberTimePickerState(
        initialHour = initialCal.get(Calendar.HOUR_OF_DAY),
        initialMinute = initialCal.get(Calendar.MINUTE),
        is24Hour = false
    )

    val computedEpochMs = resolveScheduledTargetEpochMs(
        hourOfDay = timePickerState.hour,
        minute = timePickerState.minute,
        forceTomorrow = useTomorrow,
        nowEpochMs = System.currentTimeMillis()
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Departure & Arrival Time", style = MaterialTheme.typography.titleLarge)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TripScheduleMode.entries.forEach { mode ->
                        FilterChip(
                            selected = selectedMode == mode,
                            onClick = { selectedMode = mode },
                            label = { Text(mode.displayName) },
                            modifier = Modifier.testTag("schedule_mode_${mode.name.lowercase()}")
                        )
                    }
                }

                if (selectedMode == TripScheduleMode.LEAVE_NOW) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Routes will estimate live traffic fuel cost and arrival time leaving right now.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !useTomorrow,
                            onClick = { useTomorrow = false },
                            label = { Text("Today") }
                        )
                        FilterChip(
                            selected = useTomorrow,
                            onClick = { useTomorrow = true },
                            label = { Text("Tomorrow") }
                        )
                    }

                    TimePicker(
                        state = timePickerState,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )

                    val previewLabel = SimpleDateFormat("EEE, MMM d • h:mm a", Locale.US)
                        .format(Date(computedEpochMs))
                    Text(
                        text = if (selectedMode == TripScheduleMode.DEPART_AT) {
                            "Planned departure: $previewLabel"
                        } else {
                            "Target arrival: $previewLabel"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val config = if (selectedMode == TripScheduleMode.LEAVE_NOW) {
                        TripScheduleConfig(TripScheduleMode.LEAVE_NOW, null)
                    } else {
                        TripScheduleConfig(selectedMode, computedEpochMs)
                    }
                    onApplySchedule(config)
                    onDismiss()
                },
                modifier = Modifier
                    .height(48.dp)
                    .testTag("apply_schedule_button")
            ) {
                Text("Apply")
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

internal fun resolveScheduledTargetEpochMs(
    hourOfDay: Int,
    minute: Int,
    forceTomorrow: Boolean,
    nowEpochMs: Long
): Long {
    val cal = Calendar.getInstance().apply {
        timeInMillis = nowEpochMs
        set(Calendar.HOUR_OF_DAY, hourOfDay)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        if (forceTomorrow) {
            add(Calendar.DAY_OF_YEAR, 1)
        }
    }
    return cal.timeInMillis
}
