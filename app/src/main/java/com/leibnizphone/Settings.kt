package com.leibnizphone

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.BlockedNumberContract
import android.provider.BlockedNumberContract.BlockedNumbers
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Settings
import android.telecom.TelecomManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

const val BLOCK_UNKNOWN = "block_unknown"

@Composable
fun SettingsScreen(stores: Stores, nav: Nav, resumes: Int, requestRole: () -> Unit) {
    val context = LocalContext.current
    val default = remember(resumes) { context.isDefaultDialer() }
    Page(stringResource(R.string.call_settings), nav.back) {
        Section {
            ItemRow(
                stringResource(R.string.default_app), stringResource(if (default) R.string.default_app_on else R.string.default_app_off),
                onClick = { if (default) context.launch(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) else requestRole() },
            )
        }
        SectionTitle(stringResource(R.string.phonetic))
        Section {
            SwitchRow(R.string.show_sounds, stores.settings.flag("show_sounds", false), R.string.show_sounds_summary) { stores.settings["show_sounds"] = "$it" }
            RowDivider()
            SwitchRow(R.string.phonetic_only, stores.settings.flag(PHONETIC_ONLY, true), R.string.phonetic_only_summary) { stores.settings[PHONETIC_ONLY] = "$it" }
        }
        SectionTitle(stringResource(R.string.calls))
        Section {
            ItemRow(stringResource(R.string.block_numbers), onClick = { nav.go(Screen.Blocked, "") })
            RowDivider()
            ItemRow(stringResource(R.string.quick_replies), onClick = { nav.go(Screen.QuickReplies, "") })
            RowDivider()
            ItemRow(stringResource(R.string.speed_dial), onClick = { nav.go(Screen.SpeedDial, "") })
            RowDivider()
            ItemRow(stringResource(R.string.tags), onClick = { nav.go(Screen.Tags, "") })
            RowDivider()
            ItemRow(stringResource(R.string.search_settings), onClick = { nav.go(Screen.SearchSettings, "") })
            RowDivider()
            ItemRow(stringResource(R.string.contact_settings), onClick = { nav.go(Screen.ContactSettings, "") })
        }
        SectionTitle(stringResource(R.string.system))
        Section {
            ItemRow(stringResource(R.string.ringtones), onClick = { context.launch(Intent(Settings.ACTION_SOUND_SETTINGS)) })
            RowDivider()
            // Settings that belong to the SIM and can't be changed by apps: voicemail, forwarding, Wi-Fi calling, ...
            ItemRow(
                stringResource(R.string.system_call_settings), stringResource(R.string.call_settings_summary),
                onClick = { context.launch(Intent(TelecomManager.ACTION_SHOW_CALL_SETTINGS)) },
            )
        }
    }
}

/** Picks a phone number of a contact with the system picker. */
@Composable
private fun rememberNumberPicker(onPick: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data?.takeIf { result.resultCode == Activity.RESULT_OK } ?: return@rememberLauncherForActivityResult
        context.contentResolver.query(uri, arrayOf(Phone.NUMBER), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }?.let { onPick(dialable(it)) }
    }
    return {
        runCatching { launcher.launch(Intent(Intent.ACTION_PICK, Phone.CONTENT_URI)) }
            .onFailure { context.toast(context.getString(R.string.no_app)) }
    }
}

// Speed dial

/** [assign] is the key held on the keypad, empty when opened from a menu. */
@Composable
fun SpeedDialScreen(assign: String, contacts: List<Contact>, stores: Stores, nav: Nav) {
    var slot by rememberSaveable { mutableStateOf(assign.ifEmpty { null }) }
    var askSlot by remember { mutableStateOf(false) }
    var askNumber by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    fun save(number: String) {
        if (number.isNotEmpty()) stores.speedDial[slot!!] = number
        slot = null
    }
    val pick = rememberNumberPicker(::save)
    val names = remember(contacts) { contacts.associate { numberKey(it.number) to it.name } }
    Page(stringResource(R.string.speed_dial), nav.back, { TopIcon(Icons.Outlined.Add, stringResource(R.string.add)) { askSlot = true } }) {
        Text(
            stringResource(R.string.speed_dial_summary), Modifier.padding(horizontal = 28.dp).padding(bottom = 12.dp),
            fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Section {
            ItemRow("1", stringResource(R.string.voicemail))
            for ((key, number) in stores.speedDial.all.toList().sortedBy { it.first.toInt() }) {
                RowDivider()
                ItemRow(key, listOfNotNull(names[numberKey(number)], formatNumber(number)).joinToString("  "), onClick = { slot = key }) {
                    IconAction(Icons.Filled.Close, R.string.delete) { stores.speedDial[key] = null }
                }
            }
        }
    }
    if (askSlot) TextDialog(stringResource(R.string.speed_dial_slot), "", { askSlot = false }, KeyboardType.Number) {
        val key = it.trim().toIntOrNull()
        if (key != null && key in 2..999) slot = "$key" else context.toast(context.getString(R.string.speed_dial_slot))
    }
    if (askNumber) TextDialog(stringResource(R.string.number), "", { askNumber = false }, KeyboardType.Phone) { save(dialable(it)) }
    // Stays set while the picker or the number dialog is open.
    var choosing by rememberSaveable(slot) { mutableStateOf(slot != null) }
    if (choosing) ChoiceDialog(
        stringResource(R.string.speed_dial_for, slot.orEmpty()),
        listOf(stringResource(R.string.pick_contact) to pick, stringResource(R.string.type_number) to { askNumber = true }),
    ) { choosing = false }
}

// Blocked numbers: the list is the system's, shared with messages, and only the default phone app can open it

private fun blockedNumbers(context: Context): List<String> = runCatching {
    context.contentResolver.query(BlockedNumbers.CONTENT_URI, arrayOf(BlockedNumbers.COLUMN_ORIGINAL_NUMBER), null, null, null)
        ?.use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
}.getOrNull().orEmpty()

private fun setBlocked(context: Context, number: String, blocked: Boolean) {
    runCatching {
        if (blocked) context.contentResolver.insert(
            BlockedNumbers.CONTENT_URI, ContentValues().apply { put(BlockedNumbers.COLUMN_ORIGINAL_NUMBER, number) },
        ) else BlockedNumberContract.unblock(context, number)
    }.onFailure { context.toast(context.getString(R.string.needs_default)) }
}

/** Blocks or unblocks one number. */
@Composable
fun BlockRow(number: String) {
    val context = LocalContext.current
    var blocked by remember(number) { mutableStateOf(runCatching { BlockedNumberContract.isBlocked(context, number) }.getOrDefault(false)) }
    ItemRow(stringResource(if (blocked) R.string.unblock else R.string.block), formatNumber(number), onClick = {
        setBlocked(context, number, !blocked)
        blocked = runCatching { BlockedNumberContract.isBlocked(context, number) }.getOrDefault(false)
    })
}

@Composable
fun BlockedScreen(stores: Stores, nav: Nav) {
    val context = LocalContext.current
    var numbers by remember { mutableStateOf(blockedNumbers(context)) }
    var add by remember { mutableStateOf(false) }
    fun set(number: String, blocked: Boolean) {
        if (number.isNotEmpty()) setBlocked(context, number, blocked)
        numbers = blockedNumbers(context)
    }
    val pick = rememberNumberPicker { set(it, true) }
    Page(stringResource(R.string.block_numbers), nav.back) {
        if (!context.isDefaultDialer()) {
            EmptyText(R.string.needs_default)
            return@Page
        }
        Section {
            SwitchRow(R.string.block_unknown, stores.settings.flag(BLOCK_UNKNOWN, false), R.string.block_unknown_summary) { stores.settings[BLOCK_UNKNOWN] = "$it" }
        }
        SectionTitle("")
        Section {
            ItemRow(stringResource(R.string.type_number), onClick = { add = true })
            RowDivider()
            ItemRow(stringResource(R.string.pick_contact), onClick = pick)
            for (number in numbers) {
                RowDivider()
                ItemRow(formatNumber(number)) { IconAction(Icons.Filled.Close, R.string.unblock) { set(number, false) } }
            }
        }
    }
    if (add) TextDialog(stringResource(R.string.number), "", { add = false }, KeyboardType.Phone) { set(dialable(it), true) }
}

// Quick decline messages and tags

@Composable
fun QuickRepliesScreen(stores: Stores, nav: Nav) {
    val context = LocalContext.current
    val replies = stores.quickReplies(context)
    // Index being edited; the size of the list adds a new one.
    var edit by remember { mutableStateOf<Int?>(null) }
    fun save(list: List<String>) { stores.settings["quick_replies"] = list.joinToString("\n") }
    Page(stringResource(R.string.quick_replies), nav.back, { TopIcon(Icons.Outlined.Add, stringResource(R.string.add)) { edit = replies.size } }) {
        Section {
            replies.forEachIndexed { i, reply ->
                if (i > 0) RowDivider()
                ItemRow(reply, onClick = { edit = i }) { IconAction(Icons.Filled.Close, R.string.delete) { save(replies - reply) } }
            }
        }
    }
    edit?.let { i ->
        TextDialog(stringResource(R.string.quick_replies), replies.getOrElse(i) { "" }, { edit = null }) { text ->
            if (text.isNotBlank()) save(replies.take(i) + text.trim() + replies.drop(i + 1))
        }
    }
}

@Composable
fun TagsScreen(stores: Stores, nav: Nav) {
    var edit by remember { mutableStateOf<String?>(null) }
    val tags = stores.tags.all.values.map { it.substringBefore('\n') to it.substringAfter('\n') }.sortedBy { it.second.lowercase() }
    Page(stringResource(R.string.tags), nav.back) {
        if (tags.isEmpty()) EmptyText(R.string.no_tags)
        Section {
            tags.forEachIndexed { i, (number, tag) ->
                if (i > 0) RowDivider()
                ItemRow(tag, formatNumber(number), onClick = { edit = number }) {
                    IconAction(Icons.Filled.Close, R.string.delete) { stores.setTag(number, "") }
                }
            }
        }
    }
    edit?.let { TagDialog(it, stores) { edit = null } }
}
