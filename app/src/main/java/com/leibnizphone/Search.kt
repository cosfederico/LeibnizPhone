package com.leibnizphone

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId

private const val SHOWN = 20 // calls and past searches listed at most

/**
 * Search by name or number. Digits are also read as a phonetic code: only those matches can be called
 * straight away, the others open the contact.
 */
@Composable
fun SearchScreen(people: List<Person>, contacts: List<Contact>, calls: List<Call>, stores: Stores, nav: Nav) {
    var query by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK)
            result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { query = it }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val text = query.trim()
    val phonetic = remember(contacts, text) { contacts.matching(text) }
    val digits = numberKey(text)
    val found = remember(people, contacts, text) {
        if (text.isEmpty()) return@remember emptyList()
        val byNumber = if (digits.length < 3) emptySet()
        else contacts.filter { digits in it.number.filter(Char::isDigit) }.map { it.id }.toSet()
        people.filter { matchesName(it.name, text) || it.id in byNumber }
    }
    val foundCalls = remember(calls, text, stores.tags.all.toMap()) {
        if (text.isEmpty()) emptyList()
        else calls.filter { call ->
            call.name == null && call.number.isNotBlank() &&
                (digits.length >= 3 && digits in call.number.filter(Char::isDigit) || stores.tag(call.number)?.let { matchesName(it, text) } == true)
        }.distinctBy { numberKey(it.number) }.take(SHOWN)
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        BackBar("", nav.back) {
            val label = stringResource(R.string.search)
            BasicTextField(
                query, { query = it },
                Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = label },
                textStyle = TextStyle(color = MaterialTheme.colorScheme.onBackground, fontSize = 21.sp, fontWeight = FontWeight.Bold, fontFamily = PhoneFont),
                singleLine = true,
                cursorBrush = SolidColor(Green),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    if (text.isNotEmpty()) stores.recordSearch(text)
                    focusManager.clearFocus()
                }),
                decorationBox = { field ->
                    if (query.isEmpty()) Text(label, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    field()
                },
            )
            if (query.isNotEmpty()) TopIcon(Icons.Filled.Close, stringResource(R.string.delete)) { query = "" }
            else TopIcon(Icons.Filled.Mic, stringResource(R.string.voice_search)) {
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                runCatching { voice.launch(intent) }.onFailure { context.toast(context.getString(R.string.no_app)) }
            }
            OverflowMenu(listOf(R.string.search_settings to { nav.go(Screen.SearchSettings, "") }))
        }
        LazyColumn(Modifier.weight(1f)) {
            if (text.isEmpty()) {
                val past = stores.searches.all.entries.map { (name, use) ->
                    Triple(name, use.substringBefore('|').toLong(), use.substringAfter('|').toInt())
                }
                val recent = past.sortedByDescending { it.second }.take(SHOWN)
                if (recent.isNotEmpty() && stores.settings.flag("recent_searches", true)) item {
                    SectionTitle(stringResource(R.string.recent_searches))
                    Section { for ((name, last) in recent) PastSearch(name, last, { stores.searches[name] = null }) { query = name } }
                }
                val frequent = past.filter { it.third > 1 }.sortedByDescending { it.third }.take(5)
                if (frequent.isNotEmpty() && stores.settings.flag("frequent_searches", true)) item {
                    SectionTitle(stringResource(R.string.frequent_searches))
                    Section { for ((name) in frequent) PastSearch(name, null, { stores.searches[name] = null }) { query = name } }
                }
                return@LazyColumn
            }
            if (phonetic.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.phonetic_matches)) }
                items(phonetic.size) { i ->
                    ContactRow(phonetic[i]) { stores.recordSearch(phonetic[i].name); nav.dial(phonetic[i].number, true) }
                }
            }
            if (found.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.contacts)) }
                items(found.size) { i ->
                    PersonRow(found[i], i == 0, i == found.lastIndex) {
                        stores.recordSearch(found[i].name)
                        nav.go(Screen.Person, found[i].path)
                    }
                }
            }
            if (foundCalls.isNotEmpty()) item {
                SectionTitle(stringResource(R.string.recents))
                Section {
                    for (call in foundCalls) ItemRow(
                        formatNumber(call.number), stores.tag(call.number), onClick = { nav.go(Screen.CallInfo, call.number) },
                    )
                }
            }
            if (phonetic.isEmpty() && found.isEmpty() && foundCalls.isEmpty()) item { EmptyText(R.string.no_results) }
        }
    }
}

@Composable
private fun PastSearch(name: String, last: Long?, onRemove: () -> Unit, onClick: () -> Unit) = ItemRow(name, onClick = onClick) {
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    if (last != null) Text(dayLabel(LocalContext.current, Instant.ofEpochMilli(last).atZone(ZoneId.systemDefault()).toLocalDate()), fontSize = 14.sp, color = grey)
    IconAction(Icons.Filled.Close, R.string.delete, grey, onRemove)
}

@Composable
fun SearchSettingsScreen(stores: Stores, nav: Nav) = Page(stringResource(R.string.search_settings), nav.back) {
    Section {
        SwitchRow(R.string.show_recent_searches, stores.settings.flag("recent_searches", true)) { stores.settings["recent_searches"] = "$it" }
        RowDivider()
        SwitchRow(R.string.show_frequent_searches, stores.settings.flag("frequent_searches", true)) { stores.settings["frequent_searches"] = "$it" }
    }
}
