package app.storm.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

// Material 3 date and time pickers, themed with the app's colours. Call sites stay one-liners:
// pickDate(...) / pickTime(...) post a request, and PickerHost (in StormRoot) shows the dialog.

private class DateRequest(val initial: LocalDate, val onPicked: (LocalDate) -> Unit)
private class TimeRequest(val initial: LocalTime, val onPicked: (LocalTime) -> Unit)

private object PickerRequests {
    var date by mutableStateOf<DateRequest?>(null)
    var time by mutableStateOf<TimeRequest?>(null)
}

@Suppress("UNUSED_PARAMETER")
fun pickDate(context: Context, initial: LocalDate, onPicked: (LocalDate) -> Unit) {
    PickerRequests.date = DateRequest(initial, onPicked)
}

@Suppress("UNUSED_PARAMETER")
fun pickTime(context: Context, initial: LocalTime, onPicked: (LocalTime) -> Unit) {
    PickerRequests.time = TimeRequest(initial, onPicked)
}

/** Shows whichever picker was requested. Put once near the root of the UI. */
@Composable
fun PickerHost() {
    PickerRequests.date?.let { r ->
        StormDatePickerDialog(r.initial, onDismiss = { PickerRequests.date = null }) { d ->
            PickerRequests.date = null
            r.onPicked(d)
        }
    }
    PickerRequests.time?.let { r ->
        StormTimePickerDialog(r.initial, onDismiss = { PickerRequests.time = null }) { t ->
            PickerRequests.time = null
            r.onPicked(t)
        }
    }
}

// The Material date picker works in UTC midnight milliseconds.
private fun LocalDate.utcMillis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private fun Long.utcDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StormDatePickerDialog(initial: LocalDate, onDismiss: () -> Unit, onPicked: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = initial.utcMillis())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { state.selectedDateMillis?.let { onPicked(it.utcDate()) } ?: onDismiss() }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        colors = DatePickerDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        DatePicker(state, colors = DatePickerDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StormTimePickerDialog(initial: LocalTime, onDismiss: () -> Unit, onPicked: (LocalTime) -> Unit) {
    val context = LocalContext.current
    val state = rememberTimePickerState(initial.hour, initial.minute, DateFormat.is24HourFormat(context))
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Select time", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        text = {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) { TimePicker(state) }
        },
        confirmButton = { TextButton(onClick = { onPicked(LocalTime.of(state.hour, state.minute)) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

val dayFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
val timeFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
val dayHeaderFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMMM")
