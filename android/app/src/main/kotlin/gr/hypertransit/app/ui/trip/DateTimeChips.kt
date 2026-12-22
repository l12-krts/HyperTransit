package gr.hypertransit.app.ui.trip

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.R
import gr.hypertransit.app.core.Format
import gr.hypertransit.app.core.nowSeconds
import gr.hypertransit.app.ui.components.TextAction
import gr.hypertransit.app.ui.components.ValueChip
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private enum class Part { DATE, TIME }

/** The compact iOS date picker: a date and a time, each opening its dialog. [at] is in unix seconds. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateTimeChips(at: Double, onChange: (Double) -> Unit) {
    var editing by remember { mutableStateOf<Part?>(null) }
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val current = Instant.ofEpochSecond(at.toLong()).atZone(zone)
    fun set(date: LocalDate, time: LocalTime) {
        editing = null
        // No planning into the past, except the last hour (a bus that is late).
        onChange(maxOf(ZonedDateTime.of(date, time, zone).toEpochSecond().toDouble(), nowSeconds() - 3600))
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ValueChip(current.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))) { editing = Part.DATE }
        ValueChip(Format.time(context, at)) { editing = Part.TIME }
    }

    when (editing) {
        null -> Unit
        Part.DATE -> {
            // The picker counts days in UTC.
            val today = LocalDate.now(zone).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            val state = rememberDatePickerState(
                current.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
                selectableDates = object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= today
                    override fun isSelectableYear(year: Int) = year >= LocalDate.now(zone).year
                },
            )
            DatePickerDialog(
                { editing = null },
                {
                    TextAction(stringResource(R.string.ok)) {
                        val day = state.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                        set(day ?: current.toLocalDate(), current.toLocalTime())
                    }
                },
                dismissButton = { TextAction(stringResource(R.string.cancel)) { editing = null } },
            ) { DatePicker(state) }
        }
        Part.TIME -> {
            val state = rememberTimePickerState(current.hour, current.minute, DateFormat.is24HourFormat(context))
            AlertDialog(
                { editing = null },
                { TextAction(stringResource(R.string.ok)) { set(current.toLocalDate(), LocalTime.of(state.hour, state.minute)) } },
                dismissButton = { TextAction(stringResource(R.string.cancel)) { editing = null } },
                text = { TimePicker(state) },
            )
        }
    }
}
