package com.leibnizphone

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CallLog.Calls
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.PhoneLookup
import android.telephony.PhoneNumberUtils
import android.widget.Toast
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshots.SnapshotStateMap
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

data class Call(val id: Long, val number: String, val name: String?, val type: Int, val date: Long, val duration: Long) {
    val day = Instant.ofEpochMilli(date).atZone(ZoneId.systemDefault()).toLocalDate()!!
}

fun Context.granted(permission: String) =
    checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

/** Formats the number itself; anything from the first pause (,) or wait (;) on is left as typed. */
fun formatNumber(number: String): String {
    val main = number.takeWhile { it != ',' && it != ';' }
    return (PhoneNumberUtils.formatNumber(main, Locale.getDefault().country) ?: main) + number.drop(main.length)
}

fun loadContacts(context: Context): List<Contact> {
    if (!context.granted(Manifest.permission.READ_CONTACTS)) return emptyList()
    val cursor = context.contentResolver.query(
        Phone.CONTENT_URI,
        arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER, Phone.TYPE, Phone.LABEL, Phone.CONTACT_ID, Phone.PHOTO_THUMBNAIL_URI),
        null, null, Phone.DISPLAY_NAME,
    ) ?: return emptyList()
    return cursor.use { c ->
        buildList {
            while (c.moveToNext()) add(
                Contact(
                    name = c.getString(0) ?: "",
                    number = c.getString(1) ?: "",
                    label = Phone.getTypeLabel(context.resources, c.getInt(2), c.getString(3)).toString(),
                    id = c.getLong(4),
                    photo = c.getString(5),
                )
            )
        }
    }.distinctBy { it.name to PhoneNumberUtils.normalizeNumber(it.number) }
}

/** Call log, newest first. Names come from [contacts] because nobody refreshes the cached ones for us. */
fun loadCalls(context: Context, contacts: List<Contact>): List<Call> {
    if (!context.granted(Manifest.permission.READ_CALL_LOG)) return emptyList()
    val names = contacts.associate { numberKey(it.number) to it.name }
    val cursor = context.contentResolver.query(
        Calls.CONTENT_URI,
        arrayOf(Calls.NUMBER, Calls.CACHED_NAME, Calls.TYPE, Calls.DATE, Calls._ID, Calls.DURATION),
        null, null, "${Calls.DATE} DESC",
    ) ?: return emptyList()
    return cursor.use { c ->
        buildList {
            while (c.moveToNext()) {
                val number = c.getString(0) ?: ""
                val name = names[numberKey(number)].takeIf { number.isNotBlank() } ?: c.getString(1)?.ifBlank { null }
                add(Call(c.getLong(4), number, name, c.getInt(2), c.getLong(3), c.getLong(5)))
            }
        }
    }
}

/** Name of the contact that owns [number], or null if the number isn't saved. Pauses and waits are ignored. */
fun savedName(context: Context, number: String): String? = lookup(context, number, PhoneLookup.DISPLAY_NAME)

/** Path of the contact that owns [number], as used by [Person.path]. */
fun savedPath(context: Context, number: String): String? {
    val key = lookup(context, number, PhoneLookup.LOOKUP_KEY) ?: return null
    return "$key/${lookup(context, number, PhoneLookup.CONTACT_ID)}"
}

private fun lookup(context: Context, dialed: String, column: String): String? {
    val number = PhoneNumberUtils.extractNetworkPortion(dialed) ?: return null
    return if (number.isBlank() || !context.granted(Manifest.permission.READ_CONTACTS)) null
    else context.contentResolver.query(
        Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)),
        arrayOf(column), null, null, null,
    )?.use { if (it.moveToFirst()) it.getString(0) else null }
}

/** Opens the system "new contact" editor with [number] prefilled. */
fun addContact(context: Context, number: String) = context.launch(
    Intent(ContactsContract.Intents.Insert.ACTION)
        .setType(ContactsContract.RawContacts.CONTENT_TYPE)
        .putExtra(ContactsContract.Intents.Insert.PHONE, number)
        .putExtra("finishActivityOnSaveCompleted", true)
)

/** Lets the user pick an existing contact and adds [number] to it in the system editor. */
fun addToExisting(context: Context, number: String) = context.launch(
    Intent(Intent.ACTION_INSERT_OR_EDIT)
        .setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE)
        .putExtra(ContactsContract.Intents.Insert.PHONE, number)
        .putExtra("finishActivityOnSaveCompleted", true)
)

fun sendMessage(context: Context, numbers: String) =
    context.launch(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", numbers, null)))

/** Starts [intent], telling the user when no installed app can handle it. */
fun Context.launch(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        toast(getString(R.string.no_app))
    }
}

fun Context.toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

/** String map kept in its own preferences file and observable from Compose. */
class Store(context: Context, name: String) {
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    val all: SnapshotStateMap<String, String> =
        mutableStateMapOf<String, String>().apply { prefs.all.forEach { (k, v) -> put(k, v.toString()) } }

    operator fun get(key: String): String? = all[key]
    fun flag(key: String, default: Boolean) = all[key]?.toBoolean() ?: default

    operator fun set(key: String, value: String?) {
        if (value == null) all.remove(key) else all[key] = value
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }
}

class Stores(context: Context) {
    val settings = Store(context, "settings")
    val tags = Store(context, "tags") // numberKey -> "number\ntag"
    val speedDial = Store(context, "speed_dial") // "2".."999" -> number
    val searches = Store(context, "searches") // text -> "last use in ms|times used"

    fun tag(number: String): String? = tags[numberKey(number)]?.substringAfter('\n')
    fun setTag(number: String, tag: String) {
        tags[numberKey(number)] = if (tag.isBlank()) null else "$number\n${tag.trim()}"
    }

    fun recordSearch(text: String) {
        val times = searches[text]?.substringAfter('|')?.toIntOrNull() ?: 0
        searches[text] = "${System.currentTimeMillis()}|${times + 1}"
    }

    fun quickReplies(context: Context): List<String> = settings["quick_replies"]?.split('\n')?.filter { it.isNotBlank() }
        ?: context.resources.getStringArray(R.array.quick_replies).toList()
}
