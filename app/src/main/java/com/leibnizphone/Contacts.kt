package com.leibnizphone

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.Contacts
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val background = MainScope()

/** Runs [work] off the main thread, reports a failure, then reloads; survives leaving the screen that started it. */
fun change(context: Context, nav: Nav, then: () -> Unit = {}, work: () -> Unit) {
    background.launch {
        try {
            withContext(Dispatchers.IO) { work() }
            then()
        } catch (e: Exception) {
            Log.e("LeibnizPhone", "Change failed", e)
            context.toast(context.getString(if (e is SecurityException) R.string.no_permission else R.string.failed))
        }
        nav.reload()
    }
}

@Composable
fun PersonRow(
    person: Person, first: Boolean, last: Boolean, picked: Boolean? = null, onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) = Column(Modifier.padding(horizontal = 10.dp).clip(cardShape(first, last)).background(MaterialTheme.colorScheme.surface)) {
    if (!first) RowDivider(74.dp)
    Row(
        Modifier.fillMaxWidth().combinedClickable(onLongClick = onLongClick, onClick = onClick).height(60.dp).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (picked != null) {
            Checkbox(picked, null)
            Spacer(Modifier.width(14.dp))
        }
        Avatar(person.name, person.photo)
        Text(person.name, Modifier.padding(start = 18.dp), fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Row of the address book that unfolds into the numbers and what can be done with them. */
@Composable
private fun ContactCard(
    person: Person, numbers: List<Contact>, open: Boolean, first: Boolean, last: Boolean, afterOpen: Boolean, picked: Boolean?,
    onClick: () -> Unit, onLongClick: () -> Unit, nav: Nav,
) {
    val context = LocalContext.current
    // Asks which number to use when there are several.
    var choose by remember { mutableStateOf<((String) -> Unit)?>(null) }
    fun withNumber(action: (String) -> Boolean): Boolean {
        if (numbers.size == 1) return action(numbers[0].number)
        choose = { action(it) }
        return false
    }
    val reachable = numbers.isNotEmpty()
    val swipes = reachable && picked == null
    val shift = if (picked != null) 34.dp else 0.dp
    PreviewRow(
        person.name, open, first, last, afterOpen, height = 60.dp, titleStart = 74.dp + shift, openTitleStart = 80.dp,
        onCall = { withNumber { nav.dial(it, false) } }.takeIf { swipes },
        onMessage = { withNumber { sendMessage(context, it); true } }.takeIf { swipes },
        onClick = onClick, onLongClick = onLongClick,
        leading = { progress ->
            Row(Modifier.padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                if (picked != null) Checkbox(picked, null, Modifier.padding(end = 14.dp))
                Box(Modifier.graphicsLayer {
                    scaleX = 1 + 0.16f * progress()
                    scaleY = scaleX
                    transformOrigin = TransformOrigin(0f, 0.5f)
                }) { Avatar(person.name, person.photo) }
            }
        },
        trailing = {},
    ) { line ->
        numbers.forEachIndexed { i, it -> PreviewText("${it.label} ${formatNumber(it.number)}", 80.dp, line(minOf(i, 2)), strong = true) }
        PreviewActions(
            line(3), onCall = { withNumber { nav.dial(it, false) }; Unit }.takeIf { reachable },
            onMessage = { withNumber { sendMessage(context, it); true } }, onVideo = { withNumber { nav.video(it); true } },
            onInfo = { nav.go(Screen.Person, person.path) },
        )
    }
    choose?.let { action ->
        ChoiceDialog(person.name, numbers.map { "${it.label}  ${formatNumber(it.number)}" to { action(it.number) } }) { choose = null }
    }
}

@Composable
private fun ShortcutRow(icon: ImageVector, color: Color, label: Int, onClick: () -> Unit) = Section(Modifier.padding(top = 20.dp)) {
    ItemRow(stringResource(label), onClick = onClick, leading = {
        Box(Modifier.padding(end = 18.dp).size(38.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(22.dp), tint = Color.White)
        }
    })
}

@Composable
fun ContactsScreen(people: List<Person>, contacts: List<Contact>, profile: Person?, duplicates: Int, stores: Stores, nav: Nav) {
    val context = LocalContext.current
    var storage by rememberSaveable { mutableStateOf<String?>(null) }
    var showStorage by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    // Ids of the picked contacts; null outside selection mode.
    var selected by remember { mutableStateOf<Set<Long>?>(null) }
    val needStorages = showStorage || storage != null
    val storages = produceState(emptyList<Storage>(), people, needStorages) {
        if (needStorages) value = withContext(Dispatchers.IO) { loadStorages(context) }
    }.value
    val withNumber = remember(contacts) { contacts.distinctBy { it.id }.size }
    val place = storages.find { it.key == storage }
    val shown = remember(people, place) { if (place == null) people else people.filter { it.id in place.contacts } }
    val sections = remember(shown) { shown.groupBy { it.letter }.toList() }
    val list = rememberLazyListState()
    // Item 0 is the title, 1 the profile, 2 the favourites and groups; each letter then takes a heading and its rows.
    val stops = remember(sections) {
        var next = 3
        listOf(Stop(STAR, 2, 1)) + sections.map { (letter, group) -> Stop(letter, next, group.size + 1).also { next += it.size } }
    }
    BackHandler(selected != null) { selected = null }
    fun toggle(id: Long) { selected = selected.orEmpty().let { if (id in it) it - id else it + id } }
    // Key of the unfolded row; a favourite is listed twice, so its id alone would open both.
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    val numbers = remember(contacts) { contacts.groupBy { it.id } }
    val scan = rememberLauncherForActivityResult(ScanContract()) { result -> result.contents?.let { openCard(context, it, nav) } }

    Column(Modifier.fillMaxSize()) {
        HeaderList(
            list,
            title = selected?.let { stringResource(R.string.selected_count, it.size) } ?: stringResource(R.string.phone),
            subtitle = if (selected == null) stringResource(R.string.contacts_with_number, withNumber) else "",
            menu = listOf(
                R.string.select to { selected = emptySet() },
                R.string.view_by_storage to { showStorage = true },
                R.string.scan_qr to { scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt("").setBeepEnabled(false).setOrientationLocked(false)) },
                SEPARATOR to {},
                R.string.trash to { nav.go(Screen.Trash, "") },
                R.string.contact_settings to { nav.go(Screen.ContactSettings, "") },
                R.string.settings to { nav.go(Screen.Settings, "") },
            ),
            icons = {
                TopIcon(icon(R.drawable.ic_add), stringResource(R.string.create_contact)) { addContact(context, "") }
                TopIcon(icon(R.drawable.ic_search), stringResource(R.string.search)) { nav.go(Screen.Search, "") }
            },
            toTop = nav.toTop,
            label = remember(stops) { { index: Int -> stops.lastOrNull { it.start <= index && it.letter != STAR }?.letter?.toString().orEmpty() } },
            modifier = Modifier.weight(1f),
            scroller = { visible, onDrag -> if (sections.size > 1) LetterRail(list, stops, visible, onDrag) },
        ) {
            item(key = "profile") {
                if (place != null) SectionTitle(place.label)
                else if (selected == null) Column {
                    if (duplicates > 0 && stores.settings["duplicates_seen"] != "$duplicates") Section {
                        Text(stringResource(R.string.duplicates_found, duplicates), Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp), fontSize = 15.sp)
                        Row(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 6.dp), horizontalArrangement = Arrangement.End) {
                            CardButton(R.string.not_now) { stores.settings["duplicates_seen"] = "$duplicates" }
                            CardButton(R.string.merge) { nav.go(Screen.Duplicates, "") }
                        }
                    }
                    SectionTitle(stringResource(R.string.profile))
                    if (profile != null) PersonRow(profile, first = true, last = true) { nav.go(Screen.Person, PROFILE) }
                    else Section {
                        ItemRow(stringResource(R.string.create_profile), onClick = {
                            context.launch(Intent(Intent.ACTION_INSERT, Contacts.CONTENT_URI).putExtra("newLocalProfile", true))
                        })
                    }
                }
            }
            item(key = "favorites") {
                if (place == null && selected == null) Column {
                    val favorites = people.filter { it.starred }
                    if (favorites.isNotEmpty()) SectionTitle(stringResource(R.string.favorites))
                    favorites.forEachIndexed { i, person ->
                        val key = "favorite ${person.id}"
                        ContactCard(
                            person, numbers[person.id].orEmpty(), expanded == key, i == 0, i == favorites.lastIndex,
                            afterOpen = i > 0 && expanded == "favorite ${favorites[i - 1].id}", picked = null,
                            onClick = { expanded = if (expanded == key) null else key }, onLongClick = { toggle(person.id) }, nav,
                        )
                    }
                    ShortcutRow(Icons.Filled.Star, Color(0xFFFFB347), if (favorites.isEmpty()) R.string.add_favorites else R.string.edit_favorites) {
                        nav.go(Screen.Favorites, "")
                    }
                    ShortcutRow(Icons.Filled.Group, Color(0xFFB9B9B9), R.string.groups) { nav.go(Screen.Groups, "") }
                }
                if (shown.isEmpty()) EmptyText(R.string.no_contacts)
            }
            for ((letter, group) in sections) {
                item(key = "$letter", contentType = "letter") { SectionTitle("$letter") }
                items(group.size, key = { group[it].id }, contentType = { "person" }) { i ->
                    val person = group[i]
                    val key = "${person.id}"
                    ContactCard(
                        person, numbers[person.id].orEmpty(), expanded == key && selected == null, i == 0, i == group.lastIndex,
                        afterOpen = i > 0 && selected == null && expanded == "${group[i - 1].id}", picked = selected?.contains(person.id),
                        onClick = { if (selected != null) toggle(person.id) else expanded = if (expanded == key) null else key },
                        onLongClick = { toggle(person.id) }, nav,
                    )
                }
            }
        }
        selected?.let { ids ->
            val picked = people.filter { it.id in ids }
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
                BarAction(Icons.Outlined.SelectAll, R.string.select_all) {
                    selected = if (ids.size == shown.size) emptySet() else shown.map { it.id }.toSet()
                }
                if (picked.isNotEmpty()) {
                    BarAction(Icons.Outlined.StarOutline, R.string.favorites) {
                        selected = null
                        change(context, nav) { setStarred(context, ids, true) }
                    }
                    BarAction(Icons.Outlined.Share, R.string.share) { shareContacts(context, picked.map { it.path }) }
                    if (picked.size > 1) BarAction(Icons.Outlined.Link, R.string.merge) {
                        selected = null
                        change(context, nav) { link(context, ids.toList(), together = true) }
                    }
                    BarAction(Icons.Outlined.Delete, R.string.erase) { confirmDelete = true }
                }
            }
        }
    }
    if (showStorage) ChoiceDialog(
        stringResource(R.string.view_by_storage),
        listOf(stringResource(R.string.all_contacts) to { storage = null }) +
            storages.map { "${it.label} (${it.contacts.size})" to { storage = it.key } },
    ) { showStorage = false }
    if (confirmDelete) {
        val picked = people.filter { it.id in selected.orEmpty() }
        ConfirmDialog(stringResource(R.string.trash_contacts, picked.size), R.string.move_to_trash, { confirmDelete = false }) {
            selected = null
            change(context, nav) { for (person in picked) moveToTrash(context, person.id, person.name) }
        }
    }
}

@Composable
private fun CardButton(label: Int, onClick: () -> Unit) = TextButton(onClick) {
    Text(stringResource(label), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
}

fun duplicatesOf(people: List<Person>, contacts: List<Contact>) =
    findDuplicates(people.associate { it.id to it.name }, contacts.map { it.id to it.number })

private fun vcards(paths: List<String>): Uri =
    Uri.withAppendedPath(Contacts.CONTENT_MULTI_VCARD_URI, Uri.encode(paths.joinToString(":") { it.substringBeforeLast('/') }))

fun shareContacts(context: Context, paths: List<String>) = context.launch(
    Intent.createChooser(
        Intent(Intent.ACTION_SEND).setType(Contacts.CONTENT_VCARD_TYPE).putExtra(Intent.EXTRA_STREAM, vcards(paths)), null,
    )
)

/** Opens what a QR code holds: a number goes to the keypad, a contact to the editor. */
private fun openCard(context: Context, text: String, nav: Nav) {
    val card = parseCard(text) ?: return context.toast(context.getString(R.string.not_a_contact))
    if (card.name.isEmpty() && card.emails.isEmpty())
        return context.launch(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", card.phones.first(), null)).setPackage(context.packageName))
    val insert = Intent(ContactsContract.Intents.Insert.ACTION).setType(ContactsContract.RawContacts.CONTENT_TYPE)
        .putExtra(ContactsContract.Intents.Insert.NAME, card.name)
        .putExtra(ContactsContract.Intents.Insert.COMPANY, card.company)
        .putExtra("finishActivityOnSaveCompleted", true)
    listOf(ContactsContract.Intents.Insert.PHONE, ContactsContract.Intents.Insert.SECONDARY_PHONE, ContactsContract.Intents.Insert.TERTIARY_PHONE)
        .zip(card.phones).forEach { (key, value) -> insert.putExtra(key, value) }
    listOf(ContactsContract.Intents.Insert.EMAIL, ContactsContract.Intents.Insert.SECONDARY_EMAIL, ContactsContract.Intents.Insert.TERTIARY_EMAIL)
        .zip(card.emails).forEach { (key, value) -> insert.putExtra(key, value) }
    context.launch(insert)
}

// Pickers

@Composable
private fun PeoplePicker(title: String, people: List<Person>, initial: Set<Long>, nav: Nav, onDone: (Set<Long>) -> Unit) {
    var picked by remember(initial) { mutableStateOf(initial) }
    var query by remember { mutableStateOf("") }
    val shown = remember(people, query) { if (query.isBlank()) people else people.filter { matchesName(it.name, query) } }
    Column(Modifier.fillMaxSize().imePadding()) {
        BackBar(title, nav.back) { CardButton(R.string.done) { onDone(picked); nav.back() } }
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = { Text(stringResource(R.string.search)) }, singleLine = true,
        )
        LazyColumn(Modifier.weight(1f)) {
            items(shown.size, key = { shown[it].id }) { i ->
                val id = shown[i].id
                PersonRow(shown[i], i == 0, i == shown.lastIndex, id in picked) { picked = if (id in picked) picked - id else picked + id }
            }
        }
    }
}

@Composable
fun FavoritesPicker(people: List<Person>, nav: Nav) {
    val context = LocalContext.current
    val current = remember(people) { people.filter { it.starred }.map { it.id }.toSet() }
    PeoplePicker(stringResource(R.string.favorites), people, current, nav) { picked ->
        change(context, nav) {
            setStarred(context, picked - current, true)
            setStarred(context, current - picked, false)
        }
    }
}

@Composable
fun GroupMembersPicker(title: String, people: List<Person>, nav: Nav) {
    val context = LocalContext.current
    // Nothing can be saved before the current members are known, or they would all be removed.
    val current = produceState<Set<Long>?>(null, title) {
        value = withContext(Dispatchers.IO) { loadGroups(context).find { it.title == title }?.members.orEmpty() }
    }.value ?: return
    PeoplePicker(title, people, current, nav) { picked -> change(context, nav) { setGroupMembers(context, title, picked) } }
}

// Groups

@Composable
fun GroupsScreen(resumes: Int, nav: Nav) {
    val context = LocalContext.current
    var create by remember { mutableStateOf(false) }
    val groups = produceState<List<Group>?>(null, resumes) { value = withContext(Dispatchers.IO) { loadGroups(context) } }.value
    Page(stringResource(R.string.groups), nav.back, { TopIcon(icon(R.drawable.ic_add), stringResource(R.string.create_group)) { create = true } }) {
        if (groups?.isEmpty() == true) EmptyText(R.string.no_groups)
        Section {
            groups?.forEachIndexed { i, group ->
                if (i > 0) RowDivider()
                ItemRow(group.title, onClick = { nav.go(Screen.Group, group.title) }) {
                    Text("${group.members.size}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    if (create) TextDialog(stringResource(R.string.create_group), "", { create = false }) {
        if (it.isNotBlank()) nav.go(Screen.GroupMembers, it.trim())
    }
}

@Composable
fun GroupScreen(title: String, resumes: Int, people: List<Person>, contacts: List<Contact>, nav: Nav) {
    val context = LocalContext.current
    var rename by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    val group = produceState<Group?>(null, title, resumes) {
        value = withContext(Dispatchers.IO) { loadGroups(context).find { it.title == title } }
    }.value
    val members = people.filter { it.id in group?.members.orEmpty() }
    Column(Modifier.fillMaxSize()) {
        BackBar(title, nav.back) {
            if (group != null) OverflowMenu(
                listOf(
                    R.string.edit_members to { nav.go(Screen.GroupMembers, title) },
                    R.string.send_message to {
                        // One number each: the first saved one.
                        sendMessage(context, contacts.filter { it.id in group.members }.distinctBy { it.id }.joinToString(";") { it.number })
                    },
                    R.string.rename to { rename = true },
                    R.string.delete_group to { delete = true },
                )
            )
        }
        LazyColumn(Modifier.weight(1f)) {
            items(members.size, key = { members[it].id }) { i ->
                PersonRow(members[i], i == 0, i == members.lastIndex) { nav.go(Screen.Person, members[i].path) }
            }
            if (group != null && members.isEmpty()) item { EmptyText(R.string.no_contacts) }
        }
    }
    if (rename && group != null) TextDialog(stringResource(R.string.rename), title, { rename = false }) {
        if (it.isNotBlank()) change(context, nav, nav.back) { renameGroup(context, group, it.trim()) }
    }
    if (delete && group != null) ConfirmDialog(stringResource(R.string.delete_group_question, title), R.string.erase, { delete = false }) {
        change(context, nav, nav.back) { deleteGroup(context, group) }
    }
}

// Duplicates and trash

@Composable
fun DuplicatesScreen(people: List<Person>, contacts: List<Contact>, nav: Nav) {
    val context = LocalContext.current
    val duplicates = produceState<Duplicates?>(null, people, contacts) {
        value = withContext(Dispatchers.Default) { duplicatesOf(people, contacts) }
    }.value ?: return
    val byId = remember(people) { people.associateBy { it.id } }
    // A shared number can be a family's landline, so those start unselected.
    var picked by remember(duplicates) { mutableStateOf(duplicates.sameName.toSet()) }
    Column(Modifier.fillMaxSize()) {
        BackBar(stringResource(R.string.merge_contacts), nav.back) {
            if (picked.isNotEmpty()) CardButton(R.string.merge) {
                change(context, nav, nav.back) { for (group in picked) link(context, group, together = true) }
            }
        }
        LazyColumn(Modifier.weight(1f)) {
            for ((title, groups) in listOf(R.string.same_name to duplicates.sameName, R.string.same_number to duplicates.sameNumber)) {
                if (groups.isEmpty()) continue
                item { SectionTitle(stringResource(title)) }
                items(groups.size) { i ->
                    val group = groups[i]
                    fun toggle() { picked = if (group in picked) picked - setOf(group) else picked + setOf(group) }
                    Column(Modifier.padding(horizontal = 10.dp).clip(cardShape(i == 0, i == groups.lastIndex)).background(MaterialTheme.colorScheme.surface)) {
                        ItemRow(
                            group.mapNotNull { byId[it]?.name }.distinct().joinToString(", "),
                            contacts.filter { it.id in group }.map { formatNumber(it.number) }.distinct().joinToString("\n"),
                            onClick = ::toggle,
                            leading = { Checkbox(group in picked, null, Modifier.padding(end = 14.dp)) },
                        ) { Text("${group.size}", Modifier.padding(end = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            if (duplicates.sameName.isEmpty() && duplicates.sameNumber.isEmpty()) item { EmptyText(R.string.no_duplicates) }
        }
    }
}

@Composable
fun TrashScreen(nav: Nav) {
    val context = LocalContext.current
    var version by remember { mutableStateOf(0) }
    var open by remember { mutableStateOf<Trashed?>(null) }
    var erase by remember { mutableStateOf<List<Trashed>?>(null) }
    val trash = produceState(emptyList<Trashed>(), version) { value = withContext(Dispatchers.IO) { loadTrash(context) } }.value
    Page(stringResource(R.string.trash), nav.back, {
        if (trash.isNotEmpty()) CardButton(R.string.empty_trash) { erase = trash }
    }) {
        Text(
            stringResource(R.string.trash_summary), Modifier.padding(horizontal = 28.dp).padding(bottom = 12.dp),
            fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (trash.isEmpty()) EmptyText(R.string.trash_empty)
        Section {
            for (item in trash) ItemRow(
                item.name, dayLabel(context, java.time.Instant.ofEpochMilli(item.deleted).atZone(java.time.ZoneId.systemDefault()).toLocalDate()),
                onClick = { open = item },
            )
        }
    }
    open?.let { item ->
        ChoiceDialog(
            item.name,
            listOf(
                stringResource(R.string.restore) to { change(context, nav, { version++ }) { restore(context, item) } },
                stringResource(R.string.delete_forever) to { erase = listOf(item) },
            ),
        ) { open = null }
    }
    erase?.let { items ->
        ConfirmDialog(stringResource(R.string.delete_forever_question, items.size), R.string.erase, { erase = null }) {
            items.forEach { it.file.delete() }
            version++
        }
    }
}

// Contact settings

@Composable
fun ContactSettingsScreen(people: List<Person>, stores: Stores, nav: Nav) {
    val context = LocalContext.current
    val import = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        // The system contacts app reads the file and asks where to save it.
        if (uri != null) context.launch(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, Contacts.CONTENT_VCARD_TYPE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
    }
    val export = rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument(Contacts.CONTENT_VCARD_TYPE)
    ) { uri ->
        if (uri != null) change(context, nav, { context.toast(context.getString(R.string.exported, people.size)) }) {
            context.contentResolver.openOutputStream(uri)!!.use { out ->
                for (chunk in people.chunked(50)) context.contentResolver.openInputStream(vcards(chunk.map { it.path }))!!.use { it.copyTo(out) }
            }
        }
    }
    Page(stringResource(R.string.contact_settings), nav.back) {
        Section {
            ItemRow(stringResource(R.string.import_contacts), onClick = { import.launch(arrayOf("text/*", "application/octet-stream")) })
            RowDivider()
            ItemRow(stringResource(R.string.export_contacts), onClick = { export.launch("${context.getString(R.string.contacts)}.vcf") })
            RowDivider()
            ItemRow(stringResource(R.string.merge_contacts), onClick = { nav.go(Screen.Duplicates, "") })
        }
        SectionTitle("")
        Section {
            SwitchRow(R.string.sort_by_surname, stores.settings.flag("by_surname", false)) {
                stores.settings["by_surname"] = "$it"
                nav.reload()
            }
            RowDivider()
            ItemRow(stringResource(R.string.manage_accounts), onClick = { context.launch(Intent(android.provider.Settings.ACTION_SYNC_SETTINGS)) })
        }
    }
}
