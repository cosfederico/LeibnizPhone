package com.leibnizphone

import android.Manifest
import android.content.Context
import android.provider.CallLog.Calls
import android.telecom.TelecomManager
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PhoneCallback
import androidx.compose.material.icons.automirrored.filled.PhoneForwarded
import androidx.compose.material.icons.automirrored.filled.PhoneMissed
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PhoneDisabled
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

enum class Filter(val label: Int, val type: Int?) {
    All(R.string.filter_all, null),
    Missed(R.string.filter_missed, Calls.MISSED_TYPE),
    Rejected(R.string.filter_rejected, Calls.REJECTED_TYPE),
    Outgoing(R.string.filter_outgoing, Calls.OUTGOING_TYPE),
    Incoming(R.string.filter_incoming, Calls.INCOMING_TYPE),
}

/** Consecutive calls with the same number, type and day collapse into one row: "Anna (2)". */
private fun group(calls: List<Call>): List<List<Call>> = buildList<MutableList<Call>> {
    for (call in calls) {
        val last = lastOrNull()?.first()
        if (last != null && last.number == call.number && last.type == call.type && last.day == call.day) last().add(call)
        else add(mutableListOf(call))
    }
}

@Composable
fun RecentsScreen(calls: List<Call>, contacts: List<Contact>, stores: Stores, nav: Nav) {
    val context = LocalContext.current
    var filter by rememberSaveable { mutableStateOf(Filter.All) }
    var showFilter by remember { mutableStateOf(false) }
    var showDuration by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf<Long?>(null) }
    // Ids of the calls picked for deletion; null outside selection mode.
    var selected by remember { mutableStateOf<Set<Long>?>(null) }
    val hideBlocked = stores.settings.flag("hide_blocked", false)
    val shown = remember(calls, filter, hideBlocked) {
        calls.filter { (filter.type == null || it.type == filter.type) && !(hideBlocked && it.type == Calls.BLOCKED_TYPE) }
    }
    // One entry per list item: a day alone is its heading, with calls it is a row.
    val rows = remember(shown) {
        group(shown).groupBy { it.first().day }.flatMap { (day, groups) -> listOf(day to null) + groups.map { day to it } }
    }
    val dayNames = remember(shown) { mutableMapOf<LocalDate, String>() }
    val label = remember(rows) {
        { index: Int -> rows.getOrNull(index - 1)?.let { (day) -> dayNames.getOrPut(day) { dayLabel(context, day) } }.orEmpty() }
    }
    val time = remember(context) { DateFormat.getTimeFormat(context) }
    val list = rememberLazyListState()
    val byNumber = remember(contacts) { contacts.associateBy { numberKey(it.number) } }
    BackHandler(selected != null) { selected = null }
    LaunchedEffect(calls) {
        // Seeing the list clears the missed call notification, which only the default phone app may do.
        if (context.isDefaultDialer()) runCatching { context.getSystemService(TelecomManager::class.java).cancelMissedCallsNotification() }
    }
    Column(Modifier.fillMaxSize()) {
        HeaderList(
            list,
            title = selected?.let { stringResource(R.string.selected_count, it.size) } ?: stringResource(R.string.phone),
            subtitle = "",
            menu = listOf(
                R.string.erase to { selected = emptySet() },
                (if (hideBlocked) R.string.show_blocked else R.string.hide_blocked) to
                    { stores.settings["hide_blocked"] = (!hideBlocked).toString() },
                R.string.total_duration to { showDuration = true },
                R.string.tags to { nav.go(Screen.Tags, "") },
                R.string.settings to { nav.go(Screen.Settings, "") },
            ),
            icons = {
                TopIcon(icon(R.drawable.ic_filter), stringResource(R.string.filter_calls)) { showFilter = true }
                TopIcon(icon(R.drawable.ic_search), stringResource(R.string.search)) { nav.go(Screen.Search, "") }
            },
            label = label,
            toTop = nav.toTop,
            modifier = Modifier.weight(1f),
            scroller = { visible, onDrag -> ScrollMark(list, visible, label, onDrag) },
        ) {
            if (rows.isEmpty()) item { EmptyText(R.string.no_calls) }
            items(
                rows.size, key = { rows[it].let { (day, group) -> group?.first()?.id ?: "$day" } },
                contentType = { rows[it].second == null },
            ) { i ->
                val (day, group) = rows[i]
                if (group == null) return@items SectionTitle(dayLabel(context, day))
                val first = rows[i - 1].second == null
                val id = group.first().id
                val ids = remember(group) { group.map { it.id }.toSet() }
                val picked = selected?.containsAll(ids)
                fun toggle() { selected = selected.orEmpty().let { if (it.containsAll(ids)) it - ids else it + ids } }
                CallRow(
                    group, byNumber[numberKey(group.first().number)], stores, time, expanded == id && picked == null, picked,
                    first, last = rows.getOrNull(i + 1)?.second == null, afterOpen = expanded != null && rows[i - 1].second?.first()?.id == expanded,
                    onClick = { if (picked != null) toggle() else expanded = if (expanded == id) null else id },
                    onLongClick = ::toggle, nav,
                )
            }
            item { Box(Modifier.height(16.dp)) }
        }
        selected?.let { ids ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
                BarAction(Icons.Outlined.SelectAll, R.string.select_all) {
                    selected = if (ids.size == shown.size) emptySet() else shown.map { it.id }.toSet()
                }
                BarAction(Icons.Outlined.Delete, R.string.erase) { if (ids.isNotEmpty()) confirmDelete = true }
            }
        }
    }
    if (showFilter) FilterDialog(filter, { filter = it; showFilter = false }) { showFilter = false }
    if (showDuration) DurationDialog(calls) { showDuration = false }
    if (confirmDelete) ConfirmDialog(stringResource(R.string.delete_calls, selected.orEmpty().size), R.string.erase, { confirmDelete = false }) {
        deleteCalls(context, selected.orEmpty(), nav)
        selected = null
    }
}

private fun deleteCalls(context: Context, ids: Set<Long>, nav: Nav) {
    if (!context.granted(Manifest.permission.WRITE_CALL_LOG)) return context.toast(context.getString(R.string.no_permission))
    for (chunk in ids.chunked(500)) context.contentResolver.delete(Calls.CONTENT_URI, "${Calls._ID} IN (${chunk.joinToString(",")})", null)
    nav.reload()
}

@Composable
private fun DurationDialog(calls: List<Call>, onDismiss: () -> Unit) = BottomDialog(stringResource(R.string.total_duration), onDismiss) {
    for ((label, type) in listOf(
        R.string.filter_all to null, R.string.filter_outgoing to Calls.OUTGOING_TYPE, R.string.filter_incoming to Calls.INCOMING_TYPE,
    )) Row(Modifier.fillMaxWidth().padding(horizontal = 25.dp, vertical = 14.dp)) {
        Text(stringResource(label), Modifier.weight(1f), fontSize = 17.sp)
        Text(clock(calls.filter { type == null || it.type == type }.sumOf { it.duration }), fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Every call with one number, and what can be done with it. */
@Composable
fun CallInfoScreen(number: String, calls: List<Call>, stores: Stores, nav: Nav) {
    val context = LocalContext.current
    val history = remember(calls, number) { calls.filter { numberKey(it.number) == numberKey(number) } }
    val name = history.firstOrNull()?.name
    var addTo by remember { mutableStateOf(false) }
    var tag by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    Page(formatNumber(number), nav.back) {
        Text(
            name ?: stores.tag(number).orEmpty(), Modifier.padding(start = 28.dp, bottom = 10.dp),
            fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Section {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                BarAction(Icons.Filled.Call, R.string.call) { nav.dial(number, false) }
                BarAction(Icons.AutoMirrored.Filled.Message, R.string.message) { sendMessage(context, number) }
                BarAction(Icons.Filled.Videocam, R.string.video) { nav.video(number) }
            }
        }
        SectionTitle("")
        Section {
            if (name == null) {
                ItemRow(stringResource(R.string.add_contact), onClick = { addTo = true })
                RowDivider()
                ItemRow(stringResource(R.string.add_tag), stores.tag(number), onClick = { tag = true })
                RowDivider()
            }
            BlockRow(number)
            RowDivider()
            ItemRow(stringResource(R.string.delete_history), onClick = { confirmDelete = true })
        }
        History(history)
    }
    if (addTo) AddContactDialog(number) { addTo = false }
    if (tag) TagDialog(number, stores) { tag = false }
    if (confirmDelete) ConfirmDialog(stringResource(R.string.delete_calls, history.size), R.string.erase, { confirmDelete = false }) {
        deleteCalls(context, history.map { it.id }.toSet(), nav)
        nav.back()
    }
}

@Composable
fun History(calls: List<Call>) {
    val context = LocalContext.current
    if (calls.isEmpty()) return
    SectionTitle(stringResource(R.string.recents))
    Section {
        // shortcut: the latest 100 calls are drawn at once, make the page a lazy list if more are ever needed
        calls.take(100).forEachIndexed { i, call ->
            if (i > 0) RowDivider(54.dp)
            val label = Filter.entries.firstOrNull { it.type == call.type }?.label ?: R.string.filter_blocked
            ItemRow(
                stringResource(label),
                "${dayLabel(context, call.day)}, ${DateFormat.getTimeFormat(context).format(Date(call.date))}",
                leading = { CallIcon(call.type); Box(Modifier.size(15.dp)) },
            ) { if (call.duration > 0) Text(clock(call.duration), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

fun dayLabel(context: Context, day: LocalDate): String {
    val today = LocalDate.now()
    return when (day) {
        today -> context.getString(R.string.today)
        today.minusDays(1) -> context.getString(R.string.yesterday)
        else -> day.format(DateTimeFormatter.ofPattern(
            DateFormat.getBestDateTimePattern(Locale.getDefault(), if (day.year == today.year) "EEEEdMMMM" else "EEEEdMMMMyyyy")
        ))
            .split(' ').joinToString(" ") { word -> word.replaceFirstChar { it.titlecase() } }
    }
}

@Composable
private fun CallIcon(type: Int) {
    val (icon, tint) = when (type) {
        Calls.OUTGOING_TYPE -> Icons.AutoMirrored.Filled.PhoneForwarded to Green
        Calls.MISSED_TYPE -> Icons.AutoMirrored.Filled.PhoneMissed to Red
        Calls.REJECTED_TYPE, Calls.BLOCKED_TYPE -> Icons.Filled.PhoneDisabled to Red
        else -> Icons.AutoMirrored.Filled.PhoneCallback to MaterialTheme.colorScheme.outline
    }
    Icon(icon, null, Modifier.size(20.dp), tint = tint)
}

/** [picked] is null outside selection mode. */
@Composable
private fun CallRow(
    group: List<Call>, contact: Contact?, stores: Stores, time: java.text.DateFormat, open: Boolean, picked: Boolean?,
    first: Boolean, last: Boolean, afterOpen: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, nav: Nav,
) {
    val call = group.first()
    val context = LocalContext.current
    var addTo by remember { mutableStateOf(false) }
    val number = remember(call.number) { formatNumber(call.number) }
    val title = call.name ?: if (call.number.isBlank()) stringResource(R.string.private_number) else stores.tag(call.number) ?: number
    val hour = remember(call.date) { time.format(Date(call.date)) }
    val reachable = call.number.isNotBlank()
    PreviewRow(
        if (group.size > 1) "$title (${group.size})" else title,
        open, first, last, afterOpen, height = 55.dp, titleStart = 53.dp, openTitleStart = 22.dp,
        onCall = { nav.dial(call.number, false) }.takeIf { reachable && picked == null },
        onMessage = { sendMessage(context, call.number); true }.takeIf { reachable && picked == null },
        onClick = onClick, onLongClick = onLongClick,
        leading = { progress ->
            Box(Modifier.padding(start = 18.dp).graphicsLayer { alpha = 1 - progress() }) {
                if (picked != null) Checkbox(picked, null) else CallIcon(call.type)
            }
        },
        trailing = { progress ->
            Text(hour, Modifier.graphicsLayer { alpha = 1 - 2 * progress() }, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val shown by remember { derivedStateOf { progress() > 0f } }
            if (open || shown) Box(Modifier.graphicsLayer {
                alpha = progress()
                scaleX = 0.4f + 0.6f * progress()
                scaleY = scaleX
            }) { Avatar(title, contact?.photo, 44.dp) }
        },
    ) { line ->
        if (reachable && title != number) PreviewText(listOfNotNull(contact?.label, number).joinToString(" "), 22.dp, line(0), strong = true)
        val kind = stringResource(
            when (call.type) {
                Calls.OUTGOING_TYPE -> R.string.outgoing_call
                Calls.MISSED_TYPE -> R.string.missed_call
                Calls.REJECTED_TYPE -> R.string.rejected_call
                Calls.BLOCKED_TYPE -> R.string.filter_blocked
                else -> R.string.incoming_call
            }
        )
        val talked = call.type == Calls.OUTGOING_TYPE || call.type == Calls.INCOMING_TYPE
        PreviewText(if (talked) "$kind, ${spoken(context, call.duration)}" else kind, 22.dp, line(1))
        PreviewText(hour, 22.dp, line(2))
        PreviewActions(
            line(3), onCall = { nav.dial(call.number, false); Unit }.takeIf { reachable },
            onMessage = { sendMessage(context, call.number) }, onVideo = { nav.video(call.number) },
            onInfo = {
                val path = savedPath(context, call.number)
                if (path != null) nav.go(Screen.Person, path) else nav.go(Screen.CallInfo, call.number)
            },
        ) {
            if (call.name == null && reachable) PreviewButton(
                rememberVectorPainter(Icons.Filled.PersonAdd), R.string.add_contact, MaterialTheme.colorScheme.outline, 23.dp,
            ) { addTo = true }
        }
    }
    if (addTo) AddContactDialog(call.number) { addTo = false }
}

/** "1 ora 2 minuti 5 secondi"; the hours only when there are any. */
private fun spoken(context: Context, seconds: Long): String {
    fun part(unit: Int, count: Long) = context.resources.getQuantityString(unit, count.toInt(), count.toInt())
    return listOfNotNull(
        if (seconds >= 3600) part(R.plurals.hours, seconds / 3600) else null,
        part(R.plurals.minutes, seconds / 60 % 60), part(R.plurals.seconds, seconds % 60),
    ).joinToString(" ")
}

/** Radio choices with a split Annulla | OK footer. */
@Composable
private fun FilterDialog(current: Filter, onPick: (Filter) -> Unit, onDismiss: () -> Unit) {
    var choice by remember { mutableStateOf(current) }
    BottomDialog(stringResource(R.string.filter_calls), onDismiss) {
        for (f in Filter.entries) Row(
            Modifier.fillMaxWidth().height(56.dp).clickable { choice = f }.padding(start = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(choice == f, { choice = f }, colors = RadioButtonDefaults.colors(unselectedColor = MaterialTheme.colorScheme.outline))
            Text(stringResource(f.label), Modifier.padding(start = 11.dp), fontSize = 17.sp)
        }
        DialogButtons(onDismiss) { onPick(choice) }
    }
}
