package com.leibnizphone

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val TOOLBAR = 68.dp
private val EXPANDED = 244.dp // how far the toolbar travels between the open and the closed title
private val Pill = Color(0xE6606062)

/** Rounded window the rows scroll behind, inset like the cards inside it. */
private object ListWindow : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        Outline.Rounded(RoundRect(10.dp.toPx(), 0f, size.width - 10.dp.toPx(), size.height, CornerRadius(26.dp.toPx())))
    }
}

/**
 * One UI list page: a big title that folds into the toolbar as the list scrolls, and unfolds back at the top.
 * The room for the title is item 0 of the list, so the header only follows the scroll position while drawing.
 */
@Composable
fun HeaderList(
    list: LazyListState,
    title: String,
    subtitle: String,
    menu: List<Pair<Int, () -> Unit>>,
    icons: @Composable () -> Unit,
    /** What the pill at the top says about the first visible item, given its index. */
    label: (Int) -> String,
    toTop: SharedFlow<Unit>,
    modifier: Modifier = Modifier,
    /** Drawn over the list; gets whether the list moved recently. */
    scroller: @Composable BoxScope.(visible: Boolean, onDrag: (Boolean) -> Unit) -> Unit,
    content: LazyListScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val travel = with(LocalDensity.current) { EXPANDED.toPx() }
    fun offset() = if (list.firstVisibleItemIndex > 0) travel else list.firstVisibleItemScrollOffset.toFloat().coerceAtMost(travel)
    var dragging by remember { mutableStateOf(false) }
    val active by rememberLinger { list.isScrollInProgress || dragging }
    val folded by remember(list, travel) { derivedStateOf { offset() >= travel } }

    LaunchedEffect(list, toTop) { toTop.collect { launch { list.animateScrollToItem(0) } } }
    // Never rests half folded.
    LaunchedEffect(list, travel) {
        snapshotFlow { list.isScrollInProgress }.collect { moving ->
            val at = offset()
            if (!moving && at > 0 && at < travel) scope.launch { list.animateScrollBy(if (at < travel / 2) -at else travel - at) }
        }
    }
    Box(modifier) {
        LazyColumn(Modifier.fillMaxSize().padding(top = TOOLBAR).clip(ListWindow), list) {
            item(key = "title", contentType = "title") { Spacer(Modifier.height(EXPANDED)) }
            content()
        }
        Column(
            Modifier.fillMaxWidth().padding(top = 108.dp).graphicsLayer {
                translationY = -offset() / 2
                alpha = (1 - offset() / travel * 2).coerceAtLeast(0f)
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            if (subtitle.isNotEmpty()) Text(
                subtitle, Modifier.padding(top = 6.dp), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // The same title again, so screen readers skip it.
        Box(
            Modifier.padding(start = 28.dp, top = 12.dp).height(56.dp).clearAndSetSemantics {}
                .graphicsLayer { alpha = (offset() / travel * 2 - 1).coerceAtLeast(0f) },
            contentAlignment = Alignment.CenterStart,
        ) { Text(title, fontSize = 21.sp, fontWeight = FontWeight.Bold) }
        TopActions(menu, Modifier.graphicsLayer { translationY = travel - offset() }, icons = icons)

        Fade(active && folded && !dragging, Modifier.align(Alignment.TopCenter).padding(top = TOOLBAR + 8.dp)) {
            val text by remember(label) { derivedStateOf { label(list.firstVisibleItemIndex) } }
            if (text.isNotEmpty()) Box(
                Modifier.height(32.dp).widthIn(min = 120.dp).clip(CircleShape).background(Pill).padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) { Text(text, color = Color.White, fontSize = 14.sp) }
        }
        Fade(active && folded, Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp)) {
            val label = stringResource(R.string.to_top)
            Canvas(
                Modifier.size(43.dp).clip(CircleShape).background(Color(0xF03A3A3C)).clickable { scope.launch { list.animateScrollToItem(0) } }
                    .semantics { contentDescription = label }.padding(horizontal = 14.dp, vertical = 17.dp)
            ) {
                val stroke = 1.7.dp.toPx()
                fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
                    drawLine(Color.White, Offset(x1 * size.width, y1 * size.height), Offset(x2 * size.width, y2 * size.height), stroke, StrokeCap.Round)
                line(0f, 0f, 1f, 0f)
                line(0.05f, 1f, 0.5f, 0.4f)
                line(0.5f, 0.4f, 0.95f, 1f)
            }
        }
        Box(Modifier.fillMaxSize().padding(top = TOOLBAR)) { scroller(active && folded) { dragging = it } }
    }
}

@Composable
private fun Fade(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    AnimatedVisibility(visible, modifier, fadeIn(), fadeOut()) { content() }

/** Follows [moving], but turns off only once it has been false for a while. */
@Composable
private fun rememberLinger(moving: () -> Boolean): State<Boolean> {
    val current by rememberUpdatedState(moving)
    val on = remember { mutableStateOf(false) }
    val now by remember { derivedStateOf { current() } }
    LaunchedEffect(now) {
        if (!now) delay(1500)
        on.value = now
    }
    return on
}

/** Position of the list as a share of its items, 0 to 1. Rows are nearly all the same height. */
private fun LazyListState.progress(): Float {
    val info = layoutInfo
    val rows = info.totalItemsCount - info.visibleItemsInfo.size
    val first = info.visibleItemsInfo.firstOrNull() ?: return 0f
    if (rows <= 0) return 0f
    return ((first.index - first.offset.toFloat() / first.size.coerceAtLeast(1)) / rows).coerceIn(0f, 1f)
}

private val MARK = 48.dp // length of the scroll mark

/** Thin position mark of the call log. Dragging it moves through the list and shows what [label] says about the first visible item. */
@Composable
fun BoxScope.ScrollMark(list: LazyListState, visible: Boolean, label: (Int) -> String, onDrag: (Boolean) -> Unit) {
    val view = LocalView.current
    val length = with(LocalDensity.current) { MARK.toPx() }
    var height by remember { mutableStateOf(1f) }
    // Top of the mark while it is held, null otherwise.
    var held by remember { mutableStateOf<Float?>(null) }
    fun top() = held ?: (list.progress() * (height - length))
    Fade(visible, Modifier.align(Alignment.TopEnd)) {
        val grey = MaterialTheme.colorScheme.outline
        Box(Modifier.fillMaxHeight().padding(vertical = 24.dp).onSizeChanged { height = it.height.toFloat() }, contentAlignment = Alignment.TopEnd) {
            // Only the mark takes touches, so that the list still scrolls from the rest of the edge.
            var place by remember { mutableStateOf<LayoutCoordinates?>(null) }
            Canvas(
                Modifier.offset { IntOffset(0, top().roundToInt()) }.size(32.dp, MARK).onPlaced { place = it }.pointerInput(list) {
                    // The mark moves under the finger, so positions are read against the window.
                    fun y(change: PointerInputChange) = place?.takeIf { it.isAttached }?.localToRoot(change.position)?.y ?: 0f
                    awaitEachGesture {
                        var change = awaitFirstDown()
                        val grip = y(change) - top()
                        val rows = list.layoutInfo.run { totalItemsCount - visibleItemsInfo.size }
                        val row = list.layoutInfo.visibleItemsInfo.lastOrNull()?.size ?: 0
                        held = top()
                        onDrag(true)
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        try {
                            while (change.pressed) {
                                change.consume()
                                val at = (y(change) - grip).coerceIn(0f, height - length)
                                if (at != held) {
                                    held = at
                                    // From item 1 on: unfolding the title would take the mark away.
                                    val target = (at / (height - length) * rows).coerceAtLeast(1f)
                                    if (at >= height - length) list.requestScrollToItem(list.layoutInfo.totalItemsCount - 1)
                                    else list.requestScrollToItem(target.toInt(), (target % 1 * row).roundToInt())
                                }
                                val id = change.id
                                change = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: break
                            }
                        } finally {
                            held = null
                            onDrag(false)
                        }
                    }
                }
            ) {
                val width = (if (held != null) 5.dp else 3.dp).toPx()
                drawRoundRect(if (held != null) Green else grey, Offset(size.width - 10.dp.toPx() - width / 2, 0f), Size(width, size.height), CornerRadius(width))
            }
            if (held != null) Box(
                Modifier.offset { IntOffset(-44.dp.roundToPx(), (top() + (length - 32.dp.toPx()) / 2).roundToInt()) }
                    .height(32.dp).clip(CircleShape).background(Green.copy(alpha = 0.8f)).padding(horizontal = 17.dp),
                contentAlignment = Alignment.Center,
            ) {
                val text by remember(label) { derivedStateOf { label(list.firstVisibleItemIndex) } }
                Text(text, color = Color.White, fontSize = 16.sp, maxLines = 1)
            }
        }
    }
}

/** One stop of the [LetterRail]: the items from [start] on belong to [letter]. */
data class Stop(val letter: Char, val start: Int, val size: Int)

const val STAR = '★'

/** Rail with a dot per letter: dragging it moves through the list and shows the letter in a bubble. */
@Composable
fun BoxScope.LetterRail(list: LazyListState, stops: List<Stop>, visible: Boolean, onDrag: (Boolean) -> Unit) {
    val view = LocalView.current
    var height by remember { mutableStateOf(1) }
    // Finger position while dragging, null otherwise.
    var finger by remember { mutableStateOf<Float?>(null) }
    fun stopAt(y: Float) = (y / height * stops.size).toInt().coerceIn(stops.indices)
    /** Where the list is, in stops: 2.5 is halfway through the third letter. */
    fun position(): Float {
        val first = list.firstVisibleItemIndex
        val i = stops.indexOfLast { it.start <= first }.coerceAtLeast(0)
        return i + ((first - stops[i].start).toFloat() / stops[i].size).coerceIn(0f, 1f)
    }
    Fade(visible, Modifier.align(Alignment.TopEnd)) {
        val grey = MaterialTheme.colorScheme.onSurfaceVariant
        // Wide enough for the bubble, so that showing it doesn't move the rail.
        Box(Modifier.fillMaxHeight().padding(top = 36.dp, bottom = 15.dp).width(124.dp)) {
            Canvas(
                Modifier.align(Alignment.TopEnd).fillMaxHeight().width(38.dp).onSizeChanged { height = it.height.coerceAtLeast(1) }.pointerInput(stops) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        var change = down
                        var last = -1
                        onDrag(true)
                        try {
                            while (change.pressed) {
                                change.consume()
                                val y = change.position.y.coerceIn(0f, size.height.toFloat())
                                finger = y
                                val i = stopAt(y)
                                if (i != last) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                last = i
                                val within = (y / size.height * stops.size - i).coerceIn(0f, 1f)
                                list.requestScrollToItem(stops[i].start + (within * (stops[i].size - 1)).roundToInt())
                                change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            }
                        } finally {
                            finger = null
                            onDrag(false)
                        }
                    }
                }
            ) {
                val rail = 16.dp.toPx()
                val left = size.width - rail - 10.dp.toPx()
                val round = CornerRadius(rail / 2)
                drawRoundRect(grey.copy(alpha = 0.25f), Offset(left, 0f), Size(rail, size.height), round)
                val handle = 38.dp.toPx()
                val center = finger ?: ((position() + 0.5f) / stops.size * size.height)
                drawRoundRect(Green.copy(alpha = 0.35f), Offset(left, (center - handle / 2).coerceIn(0f, size.height - handle)), Size(rail, handle), round)
                for (i in stops.indices) drawCircle(grey, 0.9.dp.toPx(), Offset(left + rail / 2, (i + 0.5f) / stops.size * size.height))
            }
            finger?.let { y ->
                Box(
                    Modifier.align(Alignment.TopEnd).offset { IntOffset(-48.dp.roundToPx(), (y - 37.5.dp.toPx()).roundToInt()) }
                        .size(75.dp).clip(CircleShape).background(Green.copy(alpha = 0.75f)),
                    contentAlignment = Alignment.Center,
                ) {
                    val letter = stops[stopAt(y)].letter
                    if (letter == STAR) Icon(Icons.Filled.Star, null, Modifier.size(42.dp), tint = Color.White)
                    else Text("$letter", color = Color.White, fontSize = 40.sp)
                }
            }
        }
    }
}
