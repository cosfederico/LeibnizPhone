package com.leibnizphone

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.provider.CallLog.Calls
import android.provider.Settings
import android.telephony.TelephonyManager
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.insert
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext

@Composable
fun DialerScreen(number: TextFieldState, contacts: List<Contact>, calls: List<Call>, stores: Stores, nav: Nav) {
    val context = LocalContext.current
    val digits = number.text.toString()
    val matches = remember(contacts, digits) { contacts.matching(digits) }
    // Same lookup dial() uses; keyed on contacts so a newly saved number is picked up.
    val saved = produceState<String?>(null, digits, contacts) {
        value = withContext(Dispatchers.IO) { savedName(context, digits) }
    }.value
    val blocked = saved != null && stores.settings.flag(PHONETIC_ONLY, true)
    var addTo by remember { mutableStateOf<String?>(null) }
    var tagFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(digits) { if (runCode(context, digits)) number.clearText() }

    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    // The cursor shows up with the first digit, or when the field is tapped.
    fun type(text: String) {
        number.edit { replace(selection.min, selection.max, text) }
        focus.requestFocus()
    }
    fun placed() {
        number.clearText()
        focusManager.clearFocus()
    }
    // From the menu a selected number must be extended, not replaced.
    fun append(text: String) = number.edit {
        selection = TextRange(selection.max)
        insert(selection.max, text)
    }
    Column(Modifier.fillMaxSize()) {
        TopActions(
            buildList {
                if (digits.isNotEmpty()) {
                    add(R.string.add_pause to { append(",") })
                    add(R.string.add_wait to { append(";") })
                    add(R.string.send_message to { sendMessage(context, digits) })
                }
                add(R.string.speed_dial to { nav.go(Screen.SpeedDial, "") })
                add(R.string.settings to { nav.go(Screen.Settings, "") })
            },
        ) {
            if (digits.isNotEmpty() && saved == null) {
                TopIcon(icon(R.drawable.ic_add), stringResource(R.string.add_contact)) { addTo = digits }
                TopIcon(icon(R.drawable.ic_tag), stringResource(R.string.add_tag)) { tagFor = digits }
            }
            TopIcon(icon(R.drawable.ic_search), stringResource(R.string.search)) { nav.go(Screen.Search, "") }
        }
        ContactList(matches, Modifier.weight(1f)) { if (nav.dial(it.number, true)) placed() }
        NumberField(number, focus)
        Text(
            saved?.let { stringResource(R.string.saved_number, it) } ?: stores.tag(digits).takeIf { digits.isNotEmpty() }.orEmpty(),
            Modifier.fillMaxWidth().height(20.dp).padding(horizontal = 24.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Keypad(stores.settings.flag("show_sounds", false), onLong = { key ->
            val slot = digits + key
            when {
                key == '0' -> type("+")
                slot == "1" -> nav.dial(VOICEMAIL, false)
                // Like the stock app, "1" then a long "2" is speed dial number 12.
                stores.speedDial[slot] != null -> { number.clearText(); nav.dial(stores.speedDial[slot]!!, false) }
                key.isDigit() && digits.isEmpty() -> nav.go(Screen.SpeedDial, slot)
                else -> type(key.toString())
            }
        }) { type(it.toString()) }
        Row(
            Modifier.fillMaxWidth().padding(start = KEYPAD_SIDE, end = KEYPAD_SIDE, top = 18.7.dp, bottom = 18.8.dp).height(65.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                KeypadFade(digits.isNotEmpty()) { MeetButton { nav.video(digits) } }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Box(
                    // Still tappable when dimmed: dial() explains why the call is refused.
                    Modifier.size(65.dp).clip(CircleShape).background(if (blocked) Green.copy(alpha = 0.35f) else Green)
                        .clickable {
                            if (digits.isNotEmpty()) { if (nav.dial(digits, false)) placed() }
                            // An empty keypad recalls the last number called.
                            else calls.firstOrNull { it.type == Calls.OUTGOING_TYPE }
                                ?.let { number.setTextAndPlaceCursorAtEnd(dialable(it.number)) }
                        },
                    contentAlignment = Alignment.Center,
                ) { Icon(icon(R.drawable.ic_handset), stringResource(R.string.call), tint = Color.White) }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                KeypadFade(digits.isNotEmpty()) { BackspaceButton(number) }
            }
        }
    }
    addTo?.let { AddContactDialog(it) { addTo = null } }
    tagFor?.let { TagDialog(it, stores) { tagFor = null } }
}

/** "Aggiungi alla Rubrica": new contact or an existing one. */
@Composable
fun AddContactDialog(number: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    ChoiceDialog(
        stringResource(R.string.add_contact),
        listOf(
            stringResource(R.string.create_contact) to { addContact(context, number) },
            stringResource(R.string.update_contact) to { addToExisting(context, number) },
        ), onDismiss,
    )
}

/** Note shown in place of a number that isn't in the address book. */
@Composable
fun TagDialog(number: String, stores: Stores, onDismiss: () -> Unit) =
    TextDialog(stringResource(R.string.tag_for, formatNumber(number)), stores.tag(number).orEmpty(), onDismiss) { stores.setTag(number, it) }

/** Runs the codes handled by the dialer instead of the network. */
private fun runCode(context: Context, digits: String): Boolean {
    if (digits == "*#06#") {
        context.launch(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
        return true
    }
    val code = Regex("\\*#\\*#(\\d+)#\\*#\\*").matchEntire(digits)?.groupValues?.get(1) ?: return false
    // Android only lets the default phone app send these.
    return runCatching { context.getSystemService(TelephonyManager::class.java).sendDialerSpecialCode(code) }.isSuccess
}

/** The number being dialed: cursor, selection, cut, copy and paste, but no on-screen keyboard. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun NumberField(number: TextFieldState, focus: FocusRequester) {
    val label = stringResource(R.string.number)
    Box {
        InterceptPlatformTextInput({ _, _ -> awaitCancellation() }) {
            BasicTextField(
                number,
                Modifier.fillMaxWidth().padding(horizontal = 24.dp).height(62.dp).focusRequester(focus).semantics { contentDescription = label },
                inputTransformation = InputTransformation {
                    val clean = dialable(asCharSequence())
                    if (clean.length != length) replace(0, length, clean)
                },
                outputTransformation = OutputTransformation {
                    insertions(toString(), formatNumber(toString()))?.asReversed()?.forEach { (at, char) -> insert(at, char.toString()) }
                },
                textStyle = TextStyle(
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                    fontFamily = PhoneFont,
                    lineHeight = 50.5.sp, // height of the cursor
                    baselineShift = BaselineShift(0.024f), // 1dp up, as in the stock app
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
                    fontSize = when (number.text.length) { in 0..11 -> 43.sp; in 12..15 -> 33.sp; in 16..19 -> 26.sp; else -> 21.sp },
                ),
                cursorBrush = SolidColor(Green),
                lineLimits = TextFieldLineLimits.SingleLine,
                decorator = { field -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { field() } },
            )
        }
        if (number.text.isEmpty()) PasteArea(number, focus, Modifier.matchParentSize())
    }
}

/** Long press on the empty field: the text field itself only shows its menu once there is something to select. */
@Composable
private fun PasteArea(number: TextFieldState, focus: FocusRequester, modifier: Modifier) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val paste = stringResource(R.string.paste)
    val label = stringResource(R.string.number)
    Box(
        modifier.semantics { contentDescription = label }.combinedClickable(interactionSource = null, indication = null, onLongClickLabel = paste, onLongClick = { open = true }) { focus.requestFocus() },
        contentAlignment = Alignment.TopCenter,
    ) {
        Box { // zero-sized, so the menu hangs from the centre
            DropdownMenu(
                open, { open = false },
                shape = RoundedCornerShape(26.dp), containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 0.dp,
            ) {
                DropdownMenuItem(text = { Text(paste, fontSize = 16.sp) }, onClick = {
                    open = false
                    val copied = context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(context)
                    val digits = dialable(copied ?: "")
                    if (digits.isEmpty()) context.toast(context.getString(R.string.nothing_to_paste)) else number.setTextAndPlaceCursorAtEnd(digits)
                })
            }
        }
    }
}

private val KEY_ROWS = listOf("123", "456", "789", "*0#")
private val KEYPAD_SIDE = 28.5.dp
private val KEY_HEIGHT = 76.dp
private val LETTERS = mapOf(
    '2' to "ABC", '3' to "DEF", '4' to "GHI", '5' to "JKL", '6' to "MNO", '7' to "PQRS", '8' to "TUV", '9' to "WXYZ",
)

/** Keypad with the letters of the stock app, or the phonetic sounds when [showSounds] is on. */
@Composable
fun Keypad(showSounds: Boolean, onLong: ((Char) -> Unit)? = null, onKey: (Char) -> Unit) {
    val view = LocalView.current
    val context = LocalContext.current
    // Key tones follow the system's "dial pad tones" setting. There may be no audio track left for them.
    val tones by produceState<ToneGenerator?>(null) {
        val opened = withContext(Dispatchers.IO) {
            val on = Settings.System.getInt(context.contentResolver, Settings.System.DTMF_TONE_WHEN_DIALING, 1) == 1 &&
                context.getSystemService(AudioManager::class.java).ringerMode == AudioManager.RINGER_MODE_NORMAL
            if (on) runCatching { ToneGenerator(AudioManager.STREAM_DTMF, 80) }.getOrNull() else null
        }
        value = opened
        awaitDispose { opened?.release() }
    }
    val highlight = FlatHighlight(MaterialTheme.colorScheme.onBackground, 0.173f)
    fun press(key: Char, action: (Char) -> Unit) {
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        tones?.startTone("0123456789*#".indexOf(key), 120) // same order as ToneGenerator.TONE_DTMF_*
        action(key)
    }
    Column(Modifier.padding(horizontal = KEYPAD_SIDE)) {
        for (row in KEY_ROWS) Row {
            for (key in row) {
                val touches = remember { MutableInteractionSource() }
                val height = if (row == KEY_ROWS.last()) 69.dp else KEY_HEIGHT
                val middle = height / 2
                Box(
                    Modifier.weight(1f).height(height).combinedClickable(
                        touches, indication = null, onLongClick = onLong?.let { { press(key, it) } },
                    ) { press(key, onKey) },
                    contentAlignment = Alignment.TopCenter,
                ) {
                    // The round highlight is taller than the cell. All heights are measured on the stock app.
                    Box(Modifier.align(Alignment.Center).requiredSize(79.3.dp).clip(CircleShape).indication(touches, highlight))
                    val label = when {
                        showSounds -> listOfNotNull("+".takeIf { key == '0' }, SOUNDS[key]).joinToString("  ")
                        else -> LETTERS[key].orEmpty()
                    }
                    if (key == '*') Icon(icon(R.drawable.ic_star_key), "*", Modifier.padding(top = middle - 20.6.dp))
                    else Text(
                        "$key",
                        Modifier.baselineAt(middle + when { key == '1' && !showSounds -> 6.4.dp; key == '0' -> 5.2.dp; key == '#' -> 4.4.dp; else -> 5.dp }),
                        fontSize = 35.sp,
                    )
                    val grey = MaterialTheme.colorScheme.onSurfaceVariant
                    if (label.isNotEmpty()) Text(label, Modifier.baselineAt(middle + 20.3.dp), fontSize = 12.sp, color = grey, maxLines = 1)
                    else if (key == '0') Text("+", Modifier.baselineAt(middle + 25.9.dp), fontSize = 18.sp, color = grey)
                    else if (key == '1') Icon(
                        icon(R.drawable.ic_voicemail), stringResource(R.string.voicemail), Modifier.padding(top = middle + 11.2.dp), tint = grey,
                    )
                }
            }
        }
    }
}

/** Tap deletes the selection or the digit before the cursor, long press clears everything. */
@Composable
private fun BackspaceButton(number: TextFieldState) {
    Icon(
        icon(R.drawable.ic_backspace),
        stringResource(R.string.delete),
        Modifier.size(56.dp).clip(CircleShape)
            .combinedClickable(onLongClick = { number.clearText() }) {
                number.edit {
                    if (!selection.collapsed) replace(selection.min, selection.max, "")
                    else if (selection.min > 0) replace(selection.min - 1, selection.min, "")
                }
            }
            .wrapContentSize(),
    )
}

@Composable
fun ContactList(contacts: List<Contact>, modifier: Modifier, onClick: (Contact) -> Unit) {
    LazyColumn(modifier.fillMaxWidth()) {
        items(contacts) { ContactRow(it) { onClick(it) } }
    }
}

@Composable
fun ContactRow(contact: Contact, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(contact.name, contact.photo, 44.dp)
        Column(Modifier.padding(start = 16.dp)) {
            Text(contact.name, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${contact.label} ${contact.number}",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
