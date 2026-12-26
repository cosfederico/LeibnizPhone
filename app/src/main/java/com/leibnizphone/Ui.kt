package com.leibnizphone

import android.graphics.BitmapFactory
import android.util.LruCache
import android.view.Gravity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Building blocks shared by every screen, drawn after One UI.

/** The font of One UI on the phones that have it, so that text has the size and shape of the stock apps. */
val PhoneFont: FontFamily = File("/system/fonts/OneUISans-VF.ttf").let { file ->
    if (!file.canRead()) FontFamily.Default
    else FontFamily(listOf(400, 500, 600, 700).map { Font(file, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })
}

/** Puts the baseline of a text [y] below the top of its place, whatever the font's own margins. */
fun Modifier.baselineAt(y: Dp) = layout { measurable, constraints ->
    val text = measurable.measure(constraints)
    layout(text.width, 0) { text.place(0, y.roundToPx() - text[FirstBaseline]) }
}

@Composable
fun icon(id: Int): ImageVector = ImageVector.vectorResource(id)

/** Compact toolbar icon: the stock app packs them ~36dp apart. */
@Composable
fun TopIcon(icon: ImageVector, label: String, modifier: Modifier = Modifier, width: Dp = 40.6.dp, onClick: () -> Unit) {
    Box(
        modifier.size(width, 48.dp).clickable(
            interactionSource = null,
            indication = ripple(bounded = false, radius = 20.dp),
            onClick = onClick,
        ),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label) }
}

/** Label of a menu entry that draws a dotted line instead. */
const val SEPARATOR = 0

@Composable
private fun DottedLine() {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp).height(1.5.dp)) {
        val line = size.height
        drawLine(
            color, Offset(0f, line / 2), Offset(size.width, line / 2), line, StrokeCap.Round,
            PathEffect.dashPathEffect(floatArrayOf(0.1f, 4.dp.toPx())),
        )
    }
}

/** Overflow button; opens over the toolbar, right-aligned near the screen edge, like the stock popup. */
@Composable
fun OverflowMenu(items: List<Pair<Int, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        TopIcon(icon(R.drawable.ic_more), stringResource(R.string.more), width = 30.6.dp) { open = true }
        DropdownMenu(
            open, { open = false },
            offset = DpOffset(9.dp, (-56).dp),
            shape = RoundedCornerShape(26.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 0.dp,
        ) {
            for ((label, action) in items) if (label == SEPARATOR) DottedLine() else Text(
                // Not a DropdownMenuItem: those stop at 280dp and would wrap the longer labels.
                stringResource(label),
                Modifier.fillMaxWidth().clickable(role = Role.Button) { open = false; action() }.padding(horizontal = 25.dp, vertical = 14.dp),
                fontSize = 16.sp, maxLines = 1,
            )
        }
    }
}

/** Icons and overflow menu at the top of every tab, like the stock app. */
@Composable
fun TopActions(
    menu: List<Pair<Int, () -> Unit>>,
    modifier: Modifier = Modifier,
    icons: @Composable () -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().padding(top = 11.8.dp, end = 21.5.dp).height(56.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icons()
        OverflowMenu(menu)
    }
}

/** Thin "<" back chevron as drawn by One UI. */
@Composable
private fun Chevron() {
    val color = MaterialTheme.colorScheme.onBackground
    Canvas(Modifier.size(7.5.dp, 16.5.dp)) {
        val path = Path().apply {
            moveTo(size.width, 0f)
            lineTo(0f, size.height / 2)
            lineTo(size.width, size.height)
        }
        drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun BackBar(title: String, onBack: () -> Unit, content: @Composable RowScope.() -> Unit = {}) {
    val backLabel = stringResource(R.string.back)
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp, end = 12.dp).height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.padding(start = 12.dp).size(48.dp).clip(CircleShape).clickable(onClick = onBack)
                .semantics { contentDescription = backLabel },
            contentAlignment = Alignment.Center,
        ) { Chevron() }
        if (title.isNotEmpty()) Text(
            title, Modifier.weight(1f), fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        content()
    }
}

/** Back bar over scrolling content. */
@Composable
fun Page(
    title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit,
) = Column(Modifier.fillMaxSize().imePadding()) {
    BackBar(title, onBack, actions)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp), content = content)
}

@Composable
fun SectionTitle(text: String) = Text(
    text,
    Modifier.padding(start = 28.dp, top = 15.dp, bottom = 5.dp),
    fontSize = 13.sp,
    fontWeight = FontWeight.Bold,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
fun EmptyText(label: Int) = Text(
    stringResource(label),
    Modifier.fillMaxWidth().padding(48.dp),
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
)

/** Rounded surface holding a group of rows. */
@Composable
fun Section(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.padding(horizontal = 10.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.surface),
    content = content,
)

/** Same surface built from lazy list items: only the outer corners of the first and last row are rounded. */
fun cardShape(first: Boolean, last: Boolean): RoundedCornerShape {
    val top = if (first) 26.dp else 0.dp
    val bottom = if (last) 26.dp else 0.dp
    return RoundedCornerShape(top, top, bottom, bottom)
}

@Composable
fun RowDivider(start: Dp = 18.dp) =
    HorizontalDivider(Modifier.padding(start = start, end = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)

/** Title, optional summary and trailing content; the row inside every [Section]. */
@Composable
fun ItemRow(
    title: String,
    summary: String? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    leading: @Composable () -> Unit = {},
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null || onLongClick != null) Modifier.combinedClickable(onLongClick = onLongClick) { onClick?.invoke() } else Modifier)
            .heightIn(min = 60.dp).padding(start = 18.dp, end = 13.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, fontSize = 17.sp)
            if (!summary.isNullOrEmpty()) Text(
                summary, Modifier.padding(top = 2.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        trailing()
    }
}

@Composable
fun SwitchRow(title: Int, checked: Boolean, summary: Int? = null, onChange: (Boolean) -> Unit) =
    ItemRow(stringResource(title), summary?.let { stringResource(it) }, onClick = { onChange(!checked) }) {
        Switch(
            checked, onChange,
            Modifier.scale(0.65f), // One UI switch is ~34x20dp
            thumbContent = {}, // same thumb size on and off, like One UI
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White, checkedTrackColor = Green, checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = Color.White, uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }

@Composable
fun IconAction(icon: ImageVector, label: Int, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, onClick: () -> Unit) = Icon(
    icon, stringResource(label),
    Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick).padding(11.dp),
    tint = tint,
)

@Composable
fun RoundAction(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(color).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, Modifier.size(22.dp), tint = Color.White) }
}

/** Icon over label, for the bars that act on a selection or a contact. */
@Composable
fun RowScope.BarAction(icon: ImageVector, label: Int, onClick: () -> Unit) = Column(
    Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Icon(icon, null, Modifier.size(22.dp))
    Text(stringResource(label), Modifier.padding(top = 3.dp), fontSize = 12.sp, maxLines = 1)
}

private val AVATAR_COLORS = listOf(0xFF5A8DEE, 0xFF4CAF7A, 0xFFE0895A, 0xFFB57BDB, 0xFFD9667A).map(::Color)

/** Decoded thumbnails, so scrolling back doesn't read them again. Emptied on every reload, as a new photo keeps its address. */
val avatars = LruCache<String, ImageBitmap>(300)

/** Photo of a contact, or the initial of its name. */
@Composable
fun Avatar(name: String, photo: String?, size: Dp = 38.dp) {
    val context = LocalContext.current
    val picture = produceState(photo?.let(avatars::get), photo) {
        if (photo == null) value = null
        else if (value == null) value = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(android.net.Uri.parse(photo))?.use(BitmapFactory::decodeStream)?.asImageBitmap()
            }.getOrNull()?.also { avatars.put(photo, it) }
        }
    }.value
    Box(
        Modifier.size(size).clip(CircleShape).background(AVATAR_COLORS[Math.floorMod(name.hashCode(), AVATAR_COLORS.size)]),
        contentAlignment = Alignment.Center,
    ) {
        if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(name.take(1).uppercase(), color = Color.White, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.SemiBold)
    }
}

// Dialogs

/** Bottom-anchored One UI dialog. */
@Composable
fun BottomDialog(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as DialogWindowProvider).window
        SideEffect {
            window.setGravity(Gravity.BOTTOM)
            window.setDimAmount(0.65f)
        }
        Column(
            Modifier.fillMaxWidth().imePadding().padding(start = 12.dp, end = 12.dp, bottom = 15.dp).clip(RoundedCornerShape(26.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(top = 25.dp, bottom = 19.dp),
        ) {
            if (title.isNotEmpty()) Text(title, Modifier.padding(horizontal = 25.dp).padding(bottom = 6.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

/** Split "Annulla | OK" footer. */
@Composable
fun DialogButtons(onDismiss: () -> Unit, ok: Int = R.string.ok, onOk: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        DialogButton(R.string.cancel, onDismiss)
        Box(Modifier.size(1.dp, 16.dp).background(MaterialTheme.colorScheme.outlineVariant))
        DialogButton(ok, onOk)
    }
}

@Composable
private fun RowScope.DialogButton(label: Int, onClick: () -> Unit) {
    Box(Modifier.weight(1f).fillMaxHeight().clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(stringResource(label), fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

/** List of choices, closed as soon as one is picked. */
@Composable
fun ChoiceDialog(title: String, choices: List<Pair<String, () -> Unit>>, onDismiss: () -> Unit) =
    BottomDialog(title, onDismiss) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            for ((label, action) in choices) Text(
                label,
                Modifier.fillMaxWidth().clickable { onDismiss(); action() }.padding(horizontal = 25.dp, vertical = 17.dp),
                fontSize = 17.sp,
            )
        }
    }

@Composable
fun ConfirmDialog(text: String, ok: Int, onDismiss: () -> Unit, onOk: () -> Unit) = BottomDialog("", onDismiss) {
    Text(text, Modifier.padding(horizontal = 25.dp).padding(bottom = 22.dp), fontSize = 16.sp)
    DialogButtons(onDismiss, ok) { onDismiss(); onOk() }
}

@Composable
fun TextDialog(title: String, initial: String, onDismiss: () -> Unit, keyboard: KeyboardType = KeyboardType.Text, onOk: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    BottomDialog(title, onDismiss) {
        LaunchedEffect(Unit) { focus.requestFocus() }
        OutlinedTextField(
            text, { text = it },
            Modifier.fillMaxWidth().padding(horizontal = 25.dp).padding(top = 6.dp, bottom = 20.dp).focusRequester(focus),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        )
        DialogButtons(onDismiss) { onDismiss(); onOk(text) }
    }
}
