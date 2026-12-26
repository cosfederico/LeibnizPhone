package com.leibnizphone

import android.Manifest
import android.accounts.AccountManager
import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.AggregationExceptions
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.GroupMembership
import android.provider.ContactsContract.CommonDataKinds.Nickname
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.CommonDataKinds.Website
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.Groups
import android.provider.ContactsContract.Profile
import android.provider.ContactsContract.RawContacts
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One entry of the address book; [Contact] is one of its phone numbers. */
data class Person(val id: Long, val path: String, val name: String, val photo: String?, val starred: Boolean, val letter: Char)

class Field(val value: String, val label: String, val id: Long = 0, val primary: Boolean = false)

class Details(
    val id: Long, val uri: Uri, val name: String, val photo: String?, val starred: Boolean, val ringtone: String?,
    val phones: List<Field>, val emails: List<Field>, val addresses: List<Field>, val others: List<Field>,
    val company: String, val linked: Int, val isProfile: Boolean,
)

private fun <T> Cursor?.list(row: (Cursor) -> T): List<T> =
    this?.use { c -> buildList { while (c.moveToNext()) add(row(c)) } }.orEmpty()

private val Context.canRead get() = granted(Manifest.permission.READ_CONTACTS)

fun loadPeople(context: Context, bySurname: Boolean): List<Person> {
    if (!context.canRead) return emptyList()
    val sort = if (bySurname) Contacts.SORT_KEY_ALTERNATIVE else Contacts.SORT_KEY_PRIMARY
    return context.contentResolver.query(
        Contacts.CONTENT_URI,
        arrayOf(Contacts._ID, Contacts.LOOKUP_KEY, Contacts.DISPLAY_NAME_PRIMARY, Contacts.PHOTO_THUMBNAIL_URI, Contacts.STARRED, sort),
        "${Contacts.IN_VISIBLE_GROUP}=1 OR ${Contacts.HAS_PHONE_NUMBER}=1", null, sort,
    ).list { c ->
        val name = c.getString(2) ?: ""
        val letter = plain(c.getString(5) ?: name).firstOrNull { !it.isWhitespace() }?.takeIf { it in 'a'..'z' }?.uppercaseChar() ?: '#'
        Person(c.getLong(0), "${c.getString(1)}/${c.getLong(0)}", name, c.getString(3), c.getInt(4) == 1, letter)
    }
}

fun loadProfile(context: Context): Person? {
    if (!context.canRead) return null
    return context.contentResolver.query(
        Profile.CONTENT_URI, arrayOf(Profile._ID, Profile.DISPLAY_NAME_PRIMARY, Profile.PHOTO_THUMBNAIL_URI), null, null, null,
    ).list { Person(it.getLong(0), PROFILE, it.getString(1) ?: "", it.getString(2), false, '#') }.firstOrNull()
}

const val PROFILE = "profile"

fun personUri(path: String): Uri =
    if (path == PROFILE) Profile.CONTENT_URI else Uri.withAppendedPath(Contacts.CONTENT_LOOKUP_URI, path)

/** Everything shown on a contact's page, or null once the contact is gone. */
fun loadDetails(context: Context, path: String): Details? {
    if (!context.canRead) return null
    val resolver = context.contentResolver
    val profile = path == PROFILE
    val uri = if (profile) Profile.CONTENT_URI else Contacts.lookupContact(resolver, personUri(path)) ?: return null
    val phones = mutableListOf<Field>()
    val emails = mutableListOf<Field>()
    val addresses = mutableListOf<Field>()
    val others = mutableListOf<Field>()
    var company = ""
    resolver.query(
        Uri.withAppendedPath(uri, "data"),
        arrayOf(Data.MIMETYPE, Data.DATA1, Data.DATA2, Data.DATA3, Data.DATA4, Data._ID, Data.IS_SUPER_PRIMARY), null, null, null,
    )?.use { c ->
        while (c.moveToNext()) {
            // Photos and app specific rows can hold blobs, so only known kinds are read.
            val kind = c.getString(0)
            val value = when (kind) {
                Phone.CONTENT_ITEM_TYPE, Email.CONTENT_ITEM_TYPE, StructuredPostal.CONTENT_ITEM_TYPE, Event.CONTENT_ITEM_TYPE,
                Note.CONTENT_ITEM_TYPE, Website.CONTENT_ITEM_TYPE, Nickname.CONTENT_ITEM_TYPE, Organization.CONTENT_ITEM_TYPE,
                -> c.getString(1).orEmpty()
                else -> continue
            }
            val res = context.resources
            fun field(label: CharSequence) = Field(value, label.toString(), c.getLong(5), c.getInt(6) == 1)
            if (kind == Organization.CONTENT_ITEM_TYPE) {
                company = listOf(c.getString(4), value).filter { !it.isNullOrBlank() }.joinToString(", ")
                continue
            }
            if (value.isBlank()) continue
            when (kind) {
                Phone.CONTENT_ITEM_TYPE -> phones += field(Phone.getTypeLabel(res, c.getInt(2), c.getString(3)))
                Email.CONTENT_ITEM_TYPE -> emails += field(Email.getTypeLabel(res, c.getInt(2), c.getString(3)))
                StructuredPostal.CONTENT_ITEM_TYPE -> addresses += field(StructuredPostal.getTypeLabel(res, c.getInt(2), c.getString(3)))
                Event.CONTENT_ITEM_TYPE -> others += field(Event.getTypeLabel(res, c.getInt(2), c.getString(3)))
                Note.CONTENT_ITEM_TYPE -> others += field(context.getString(R.string.note))
                Website.CONTENT_ITEM_TYPE -> others += field(context.getString(R.string.website))
                Nickname.CONTENT_ITEM_TYPE -> others += field(context.getString(R.string.nickname))
            }
        }
    }
    return resolver.query(
        uri, arrayOf(Contacts._ID, Contacts.DISPLAY_NAME_PRIMARY, Contacts.PHOTO_URI, Contacts.STARRED, Contacts.CUSTOM_RINGTONE),
        null, null, null,
    ).list { c ->
        Details(
            c.getLong(0), uri, c.getString(1) ?: "", c.getString(2), c.getInt(3) == 1, c.getString(4),
            // The same number synced by two accounts is shown once.
            phones.sortedByDescending { it.primary }.distinctBy { numberKey(it.value) }, emails.distinctBy { it.value },
            addresses.distinctBy { it.value }, others.distinctBy { it.value },
            company, if (profile) 1 else rawIds(context, listOf(c.getLong(0))).size, profile,
        )
    }.firstOrNull()
}

private fun placeholders(ids: Collection<*>) = ids.joinToString(",") { "?" }
private fun args(ids: Collection<Long>) = ids.map(Long::toString).toTypedArray()

fun setStarred(context: Context, ids: Collection<Long>, starred: Boolean) {
    for (id in ids) context.contentResolver.update(
        ContentUris.withAppendedId(Contacts.CONTENT_URI, id),
        ContentValues().apply { put(Contacts.STARRED, if (starred) 1 else 0) }, null, null,
    )
}

fun setRingtone(context: Context, id: Long, ringtone: Uri?) {
    context.contentResolver.update(
        ContentUris.withAppendedId(Contacts.CONTENT_URI, id),
        ContentValues().apply { put(Contacts.CUSTOM_RINGTONE, ringtone?.toString()) }, null, null,
    )
}

fun setDefaultNumber(context: Context, dataId: Long) {
    context.contentResolver.update(
        ContentUris.withAppendedId(Data.CONTENT_URI, dataId),
        ContentValues().apply { put(Data.IS_SUPER_PRIMARY, 1); put(Data.IS_PRIMARY, 1) }, null, null,
    )
}

// Joining and separating

private fun rawIds(context: Context, contacts: List<Long>): List<Long> = context.contentResolver.query(
    RawContacts.CONTENT_URI, arrayOf(RawContacts._ID),
    "${RawContacts.CONTACT_ID} IN (${placeholders(contacts)}) AND ${RawContacts.DELETED}=0", args(contacts), null,
).list { it.getLong(0) }

/** Links [contacts] into one, or splits a linked one. No data is touched, so either can be undone with the other. */
fun link(context: Context, contacts: List<Long>, together: Boolean) = linkRaw(context, rawIds(context, contacts), together)

private fun linkRaw(context: Context, raws: List<Long>, together: Boolean) {
    val type = if (together) AggregationExceptions.TYPE_KEEP_TOGETHER else AggregationExceptions.TYPE_KEEP_SEPARATE
    val operations = raws.flatMapIndexed { i, first ->
        raws.drop(i + 1).map { second ->
            ContentProviderOperation.newUpdate(AggregationExceptions.CONTENT_URI)
                .withValue(AggregationExceptions.TYPE, type)
                .withValue(AggregationExceptions.RAW_CONTACT_ID1, first)
                .withValue(AggregationExceptions.RAW_CONTACT_ID2, second)
                .build()
        }
    }
    for (batch in operations.chunked(400)) context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ArrayList(batch))
}

// Storage locations

class Storage(val key: String, val label: String, val contacts: Set<Long>)

fun loadStorages(context: Context): List<Storage> {
    if (!context.canRead) return emptyList()
    val labels = AccountManager.get(context).authenticatorTypes.associate { a ->
        a.type to runCatching { context.packageManager.getResourcesForApplication(a.packageName).getString(a.labelId) }.getOrNull()
    }
    return context.contentResolver.query(
        RawContacts.CONTENT_URI, arrayOf(RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME, RawContacts.CONTACT_ID),
        "${RawContacts.DELETED}=0", null, null,
    ).list { Triple(it.getString(0), it.getString(1), it.getLong(2)) }
        .groupBy({ it.first to it.second }, { it.third })
        .map { (account, ids) ->
            val (type, name) = account
            val label = when {
                type == null || type == "vnd.sec.contact.phone" -> context.getString(R.string.phone)
                type.contains(".sim") -> "SIM"
                else -> listOfNotNull(labels[type], name).distinct().joinToString(": ")
            }
            Storage("$type/$name", label, ids.toSet())
        }.sortedBy { it.label }
}

/** Accounts such as WhatsApp fill in their own contacts again: nothing can be written there. */
private fun readOnlyAccounts(): Set<String> = ContentResolver.getSyncAdapterTypes()
    .filter { it.authority == ContactsContract.AUTHORITY && !it.supportsUploading() }.map { it.accountType }.toSet()

// Groups: one with the same title in several accounts counts as one

class Group(val title: String, val ids: List<Long>, val members: Set<Long>)

fun loadGroups(context: Context): List<Group> {
    if (!context.canRead) return emptyList()
    val members = context.contentResolver.query(
        Data.CONTENT_URI, arrayOf(GroupMembership.GROUP_ROW_ID, Data.CONTACT_ID),
        "${Data.MIMETYPE}=?", arrayOf(GroupMembership.CONTENT_ITEM_TYPE), null,
    ).list { it.getLong(0) to it.getLong(1) }.groupBy({ it.first }, { it.second })
    return context.contentResolver.query(
        Groups.CONTENT_URI, arrayOf(Groups._ID, Groups.TITLE),
        "${Groups.DELETED}=0 AND ${Groups.AUTO_ADD}=0 AND ${Groups.FAVORITES}=0 AND ${Groups.TITLE} IS NOT NULL", null, Groups.TITLE,
    ).list { it.getLong(0) to it.getString(1) }
        .groupBy({ it.second }, { it.first })
        .map { (title, ids) -> Group(title, ids, ids.flatMap { members[it].orEmpty() }.toSet()) }
}

/** Makes [contacts] the members of the group called [title], creating it in their accounts where needed. */
fun setGroupMembers(context: Context, title: String, contacts: Set<Long>) {
    val resolver = context.contentResolver
    val group = loadGroups(context).find { it.title == title }
    val current = group?.members.orEmpty()
    if (group != null) for (contact in current - contacts) resolver.delete(
        Data.CONTENT_URI,
        "${Data.CONTACT_ID}=? AND ${Data.MIMETYPE}=? AND ${GroupMembership.GROUP_ROW_ID} IN (${placeholders(group.ids)})",
        arrayOf("$contact", GroupMembership.CONTENT_ITEM_TYPE, *args(group.ids)),
    )
    val readOnly = readOnlyAccounts()
    for (contact in contacts - current) {
        val (raw, type, name) = resolver.query(
            RawContacts.CONTENT_URI, arrayOf(RawContacts._ID, RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME),
            "${RawContacts.CONTACT_ID}=? AND ${RawContacts.DELETED}=0", arrayOf("$contact"), null,
        ).list { Triple(it.getLong(0), it.getString(1), it.getString(2)) }.firstOrNull { it.second !in readOnly } ?: continue
        val account = if (type == null) "${Groups.ACCOUNT_TYPE} IS NULL" else "${Groups.ACCOUNT_TYPE}=? AND ${Groups.ACCOUNT_NAME}=?"
        val existing = resolver.query(
            Groups.CONTENT_URI, arrayOf(Groups._ID), "${Groups.DELETED}=0 AND ${Groups.TITLE}=? AND $account",
            if (type == null) arrayOf(title) else arrayOf(title, type, name), null,
        ).list { it.getLong(0) }.firstOrNull()
        val id = existing ?: ContentUris.parseId(
            resolver.insert(Groups.CONTENT_URI, ContentValues().apply {
                put(Groups.TITLE, title)
                put(Groups.ACCOUNT_TYPE, type)
                put(Groups.ACCOUNT_NAME, name)
                put(Groups.GROUP_VISIBLE, 1)
            }) ?: continue
        )
        resolver.insert(Data.CONTENT_URI, ContentValues().apply {
            put(Data.RAW_CONTACT_ID, raw)
            put(Data.MIMETYPE, GroupMembership.CONTENT_ITEM_TYPE)
            put(GroupMembership.GROUP_ROW_ID, id)
        })
    }
}

fun renameGroup(context: Context, group: Group, title: String) {
    for (id in group.ids) context.contentResolver.update(
        ContentUris.withAppendedId(Groups.CONTENT_URI, id), ContentValues().apply { put(Groups.TITLE, title) }, null, null,
    )
}

/** Deletes the group only; its members stay in the address book. */
fun deleteGroup(context: Context, group: Group) {
    for (id in group.ids) context.contentResolver.delete(ContentUris.withAppendedId(Groups.CONTENT_URI, id), null, null)
}

// Trash: deleted contacts are kept as files in the app's private storage

class Trashed(val file: File, val name: String, val deleted: Long)

private const val TRASH_DAYS = 30L
private val COLUMNS = (1..15).map { "data$it" }

private fun trashDir(context: Context) = File(context.filesDir, "trash").apply { mkdirs() }

/** Lists the trash, dropping what has been there for more than 30 days. */
fun loadTrash(context: Context): List<Trashed> {
    val oldest = System.currentTimeMillis() - TRASH_DAYS * 24 * 60 * 60 * 1000
    return trashDir(context).listFiles { f -> f.extension == "json" }.orEmpty().mapNotNull { file ->
        val json = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return@mapNotNull null
        Trashed(file, json.getString("name"), json.getLong("deleted")).takeIf { it.deleted >= oldest || !file.delete() }
    }.sortedByDescending { it.deleted }
}

/** Saves the contact to the trash, then deletes it. Throws, leaving the contact alone, when it can't be saved. */
fun moveToTrash(context: Context, contact: Long, name: String) {
    val resolver = context.contentResolver
    val readOnly = readOnlyAccounts()
    val raws = JSONArray()
    val rows = resolver.query(
        RawContacts.CONTENT_URI,
        arrayOf(RawContacts._ID, RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME, RawContacts.STARRED),
        "${RawContacts.CONTACT_ID}=? AND ${RawContacts.DELETED}=0", arrayOf("$contact"), null,
    ).list { listOf(it.getString(0), it.getString(1), it.getString(2), it.getString(3)) }
    for ((raw, type, account, starred) in rows.filter { it[1] !in readOnly }.ifEmpty { rows }) {
        val data = JSONArray()
        resolver.query(
            Data.CONTENT_URI, (COLUMNS + Data.MIMETYPE).toTypedArray(), "${Data.RAW_CONTACT_ID}=?", arrayOf(raw), null,
        )?.use { c ->
            while (c.moveToNext()) data.put(JSONObject().apply {
                put("mimetype", c.getString(COLUMNS.size))
                COLUMNS.forEachIndexed { i, column ->
                    when (c.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> {}
                        Cursor.FIELD_TYPE_BLOB -> put(column, JSONObject().put("blob", Base64.encodeToString(c.getBlob(i), Base64.NO_WRAP)))
                        else -> put(column, c.getString(i))
                    }
                }
            })
        }
        val photo = runCatching { resolver.openInputStream(photoUri(raw.toString()))?.use { it.readBytes() } }.getOrNull()
        raws.put(JSONObject().apply {
            put("type", type)
            put("account", account)
            put("starred", starred)
            put("data", data)
            if (photo != null) put("photo", Base64.encodeToString(photo, Base64.NO_WRAP))
        })
    }
    check(raws.length() > 0) { "contact $contact has nothing to save" }
    val json = JSONObject().put("name", name).put("deleted", System.currentTimeMillis()).put("raws", raws)
    File(trashDir(context), "${System.currentTimeMillis()}-$contact.json").writeText(json.toString())
    resolver.delete(ContentUris.withAppendedId(Contacts.CONTENT_URI, contact), null, null)
}

private fun photoUri(raw: String) =
    Uri.withAppendedPath(Uri.withAppendedPath(RawContacts.CONTENT_URI, raw), RawContacts.DisplayPhoto.CONTENT_DIRECTORY)

fun restore(context: Context, trashed: Trashed) {
    val resolver = context.contentResolver
    val groups = resolver.query(Groups.CONTENT_URI, arrayOf(Groups._ID), "${Groups.DELETED}=0", null, null).list { it.getString(0) }.toSet()
    val raws = JSONObject(trashed.file.readText()).getJSONArray("raws")
    val created = mutableListOf<Long>()
    for (i in 0 until raws.length()) {
        val raw = raws.getJSONObject(i)
        val operations = arrayListOf(
            ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
                .withValue(RawContacts.ACCOUNT_TYPE, raw.optString("type").ifEmpty { null })
                .withValue(RawContacts.ACCOUNT_NAME, raw.optString("account").ifEmpty { null })
                .withValue(RawContacts.STARRED, raw.optString("starred", "0"))
                .build()
        )
        val data = raw.getJSONArray("data")
        for (j in 0 until data.length()) {
            val row = data.getJSONObject(j)
            val kind = row.getString("mimetype")
            if (kind == GroupMembership.CONTENT_ITEM_TYPE && row.optString("data1") !in groups) continue
            operations += ContentProviderOperation.newInsert(Data.CONTENT_URI)
                .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                .withValue(Data.MIMETYPE, kind)
                .apply {
                    for (column in COLUMNS) {
                        // data14 of a photo is the id of a file that is gone; the picture itself is written below.
                        if (!row.has(column) || kind == Photo.CONTENT_ITEM_TYPE && column == "data14") continue
                        val value = row.get(column)
                        withValue(column, if (value is JSONObject) Base64.decode(value.getString("blob"), Base64.NO_WRAP) else value)
                    }
                }.build()
        }
        val id = ContentUris.parseId(resolver.applyBatch(ContactsContract.AUTHORITY, operations)[0].uri!!)
        created += id
        if (raw.has("photo")) runCatching {
            resolver.openAssetFileDescriptor(photoUri(id.toString()), "rw")?.createOutputStream()?.use {
                it.write(Base64.decode(raw.getString("photo"), Base64.NO_WRAP))
            }
        }
    }
    linkRaw(context, created, together = true)
    trashed.file.delete()
}
