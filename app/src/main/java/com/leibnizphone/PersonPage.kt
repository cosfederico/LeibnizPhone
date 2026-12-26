package com.leibnizphone

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.RingtoneManager
import android.net.Uri
import android.provider.ContactsContract.Contacts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A contact's page, or the user's own profile. */
@Composable
fun PersonScreen(path: String, resumes: Int, calls: List<Call>, stores: Stores, nav: Nav) {
    val context = LocalContext.current
    var gone by remember { mutableStateOf(false) }
    val person = produceState<Details?>(null, path, resumes) {
        value = withContext(Dispatchers.IO) { loadDetails(context, path) }
        gone = value == null
    }.value
    if (person == null) {
        Page("", nav.back) { if (gone) EmptyText(R.string.contact_gone) }
        return
    }
    var qr by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    var split by remember { mutableStateOf(false) }
    var phoneMenu by remember { mutableStateOf<Field?>(null) }
    // Asks which number to use when there are several.
    var choose by remember { mutableStateOf<((String) -> Unit)?>(null) }
    fun withNumber(action: (String) -> Unit) {
        val preferred = person.phones.firstOrNull { it.primary } ?: person.phones.singleOrNull()
        if (preferred != null) action(preferred.value) else choose = action
    }
    val ringtone = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        @Suppress("DEPRECATION")
        val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        if (result.resultCode == android.app.Activity.RESULT_OK) change(context, nav) {
            setRingtone(context, person.id, uri.takeIf { it != RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE) })
        }
    }

    Page("", nav.back, {
        Row(Modifier.weight(1f), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End) {
            if (!person.isProfile) TopIcon(
                if (person.starred) Icons.Filled.Star else Icons.Outlined.StarOutline, stringResource(R.string.favorites),
            ) { change(context, nav) { setStarred(context, listOf(person.id), !person.starred) } }
            TopIcon(Icons.Outlined.Edit, stringResource(R.string.edit)) {
                context.launch(
                    Intent(Intent.ACTION_EDIT).setDataAndType(person.uri, Contacts.CONTENT_ITEM_TYPE).putExtra("finishActivityOnSaveCompleted", true)
                )
            }
            OverflowMenu(buildList {
                add(R.string.qr_code to { qr = true })
                if (!person.isProfile) {
                    add(R.string.share to { shareContacts(context, listOf(path)) })
                    if (person.linked > 1) add(R.string.split to { split = true })
                    add(R.string.erase to { delete = true })
                }
            })
        }
    }) {
        Column(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Avatar(person.name, person.photo, 104.dp)
            Text(person.name, Modifier.padding(top = 12.dp, start = 24.dp, end = 24.dp), fontSize = 25.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            if (person.company.isNotEmpty()) Text(person.company, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (person.phones.isNotEmpty() || person.emails.isNotEmpty()) Section {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                if (person.phones.isNotEmpty()) {
                    BarAction(Icons.Filled.Call, R.string.call) { withNumber { nav.dial(it, false) } }
                    BarAction(Icons.AutoMirrored.Filled.Message, R.string.message) { withNumber { sendMessage(context, it) } }
                    BarAction(Icons.Filled.Videocam, R.string.video) { withNumber(nav.video) }
                }
                if (person.emails.isNotEmpty()) BarAction(Icons.Filled.Email, R.string.email) { sendEmail(context, person.emails[0].value) }
            }
        }
        Fields(person.phones, { formatNumber(it.value) }, { phoneMenu = it }) { nav.dial(it.value, false) }
        Fields(person.emails, onLongClick = { copy(context, it.value) }) { sendEmail(context, it.value) }
        Fields(person.addresses, onLongClick = { copy(context, it.value) }) {
            context.launch(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(it.value)}")))
        }
        Fields(person.others, onLongClick = { copy(context, it.value) }) {}
        if (person.isProfile) return@Page
        SectionTitle("")
        Section {
            val name = remember(person.ringtone) { person.ringtone?.let { RingtoneManager.getRingtone(context, Uri.parse(it))?.getTitle(context) } }
            ItemRow(stringResource(R.string.ringtone), name ?: stringResource(R.string.default_ringtone), onClick = {
                val current = person.ringtone?.let(Uri::parse) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                runCatching {
                    ringtone.launch(
                        Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, current)
                    )
                }.onFailure { context.toast(context.getString(R.string.no_app)) }
            })
            for (phone in person.phones) {
                RowDivider()
                BlockRow(phone.value)
            }
        }
        val keys = person.phones.map { numberKey(it.value) }
        History(remember(calls, keys) { calls.filter { it.number.isNotBlank() && numberKey(it.number) in keys } })
    }

    if (qr) BottomDialog(person.name, { qr = false }) {
        val code = remember(person) {
            // Too many fields don't fit in a code.
            runCatching { qrCode(toVcard(Card(person.name, person.phones.map { it.value }, person.emails.map { it.value }, person.company))) }.getOrNull()
        }
        if (code == null) EmptyText(R.string.failed)
        else Image(code.asImageBitmap(), stringResource(R.string.qr_code), Modifier.align(Alignment.CenterHorizontally).padding(12.dp).size(260.dp).background(Color.White))
    }
    if (delete) ConfirmDialog(stringResource(R.string.trash_contacts, 1), R.string.move_to_trash, { delete = false }) {
        change(context, nav, nav.back) { moveToTrash(context, person.id, person.name) }
    }
    if (split) ConfirmDialog(stringResource(R.string.split_question, person.linked), R.string.split, { split = false }) {
        change(context, nav, nav.back) { link(context, listOf(person.id), together = false) }
    }
    choose?.let { action ->
        ChoiceDialog(person.name, person.phones.map { "${it.label}  ${formatNumber(it.value)}" to { action(it.value) } }) { choose = null }
    }
    phoneMenu?.let { phone ->
        ChoiceDialog(
            formatNumber(phone.value),
            listOf(
                stringResource(R.string.copy) to { copy(context, phone.value) },
                stringResource(R.string.send_message) to { sendMessage(context, phone.value) },
                stringResource(R.string.set_default_number) to { change(context, nav) { setDefaultNumber(context, phone.id) } },
            ),
        ) { phoneMenu = null }
    }
}

@Composable
private fun Fields(fields: List<Field>, text: (Field) -> String = { it.value }, onLongClick: (Field) -> Unit, onClick: (Field) -> Unit) {
    if (fields.isEmpty()) return
    SectionTitle("")
    Section {
        fields.forEachIndexed { i, field ->
            if (i > 0) RowDivider()
            ItemRow(
                text(field), if (field.primary && fields.size > 1) "${field.label} ✓" else field.label,
                { onLongClick(field) }, { onClick(field) },
            )
        }
    }
}

private fun sendEmail(context: Context, address: String) = context.launch(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", address, null)))

private fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, text))
    // From Android 13 on the system confirms it by itself.
    if (android.os.Build.VERSION.SDK_INT < 33) context.toast(context.getString(R.string.copied))
}

private fun qrCode(text: String): Bitmap {
    val bits = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 600, 600, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
    val pixels = IntArray(bits.width * bits.height) { if (bits[it % bits.width, it / bits.width]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(pixels, bits.width, bits.height, Bitmap.Config.ARGB_8888)
}
