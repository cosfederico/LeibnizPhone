package com.leibnizphone

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

// Colors sampled from the stock app.
val MessageBlue = Color(0xFF31A4F4)
private val CallGreen = Color(0xFF11A960)
private val InfoGrey = Color(0xFF8D8D8F)

/** One UI touch feedback: the whole row lights up for a moment. A quick tap still shows it in full. */
data class FlatHighlight(private val color: Color, private val strength: Float = 0.2f) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = HighlightNode(interactionSource, color, strength)
}

private class HighlightNode(private val source: InteractionSource, private val color: Color, private val strength: Float) : Modifier.Node(), DrawModifierNode {
    private val light = Animatable(0f)

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.filterIsInstance<PressInteraction>().collectLatest {
                if (it !is PressInteraction.Cancel) light.animateTo(1f, tween(90))
                if (it !is PressInteraction.Press) light.animateTo(0f, tween(300))
            }
        }
    }

    override fun ContentDrawScope.draw() {
        if (light.value > 0f) drawRect(color, alpha = strength * light.value)
        drawContent()
    }
}

/**
 * Row of the call log or the address book that unfolds into a preview.
 * Swiping it right calls and swiping it left writes a message; both return false when nothing was started.
 */
@Composable
fun PreviewRow(
    title: String,
    open: Boolean,
    first: Boolean,
    last: Boolean,
    /** The row above is unfolded, so there is a gap instead of a line. */
    afterOpen: Boolean,
    height: Dp,
    /** Where the title starts when folded and unfolded. */
    titleStart: Dp,
    openTitleStart: Dp,
    onCall: (() -> Boolean)?,
    onMessage: (() -> Boolean)?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    /** Drawn at the sides of the title; they read how far the row is unfolded, 0 to 1. */
    leading: @Composable BoxScope.(() -> Float) -> Unit,
    trailing: @Composable BoxScope.(() -> Float) -> Unit,
    /** Lines of the preview, each with the modifier for its place in the fade, top to bottom. */
    details: @Composable ColumnScope.((Int) -> Modifier) -> Unit,
) {
    val state = animateFloatAsState(if (open) 1f else 0f, tween(350, easing = FastOutSlowInEasing))
    val progress = { state.value }
    val unfolded by remember { derivedStateOf { state.value > 0f } }
    val surface = MaterialTheme.colorScheme.surface
    val gap = lerp(surface, MaterialTheme.colorScheme.background, 0.36f)
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(open) {
        if (open) {
            delay(350)
            view.bringIntoView()
        }
    }
    Column(
        Modifier.padding(horizontal = 10.dp).bringIntoViewRequester(view).clip(cardShape(first, last)).background(surface)
    ) {
        if (!first) {
            Gap(gap, progress)
            if (!afterOpen) Box(Modifier.graphicsLayer { alpha = 1 - progress() }) { RowDivider(titleStart) }
        }
        SwipeActions(onCall.takeIf { !open }, onMessage.takeIf { !open }) {
            Box(
                Modifier.fillMaxWidth().combinedClickable(onLongClick = onLongClick, onClick = onClick).layout { measurable, constraints ->
                    val h = (height.toPx() + (69.dp - height).toPx() * progress()).roundToInt()
                    val placeable = measurable.measure(constraints.copy(minHeight = h, maxHeight = h))
                    layout(placeable.width, h) { placeable.place(0, 0) }
                },
                contentAlignment = Alignment.CenterStart,
            ) {
                leading(progress)
                Text(
                    title,
                    // Laid out for its unfolded size, so that it never reaches the picture.
                    Modifier.padding(start = titleStart, end = 74.dp).fillMaxWidth(if (open) 0.75f else 1f).graphicsLayer {
                        val scale = 1 + 0.28f * progress()
                        scaleX = scale
                        scaleY = scale
                        translationX = (openTitleStart - titleStart).toPx() * progress()
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    },
                    fontSize = 17.sp, fontWeight = if (open) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Box(Modifier.align(Alignment.CenterEnd).padding(end = 19.dp), contentAlignment = Alignment.CenterEnd) { trailing(progress) }
            }
        }
        if (open || unfolded) Column(
            Modifier.fillMaxWidth().clipToBounds().layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, (placeable.height * progress()).roundToInt()) { placeable.place(0, 0) }
            }
        ) {
            details { line ->
                Modifier.graphicsLayer { alpha = ((progress() - 0.15f - 0.12f * line) / 0.4f).coerceIn(0f, 1f) }
            }
        }
        if (!last) Gap(gap, progress)
    }
}

@Composable
private fun Gap(color: Color, progress: () -> Float) = Box(
    Modifier.fillMaxWidth().background(color).layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(constraints.maxWidth, (7.dp.toPx() * progress()).roundToInt()) { placeable.place(0, 0) }
    }
)

@Composable
fun PreviewText(text: String, start: Dp, modifier: Modifier, strong: Boolean = false) = Text(
    text, modifier.padding(start = start, end = 20.dp, bottom = 3.dp),
    fontSize = 14.sp, fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal,
    color = if (strong) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
)

/** The round buttons at the bottom of a preview. The first three are left out when there is no number. */
@Composable
fun PreviewActions(
    modifier: Modifier, onCall: (() -> Unit)?, onMessage: () -> Unit, onVideo: () -> Unit, onInfo: () -> Unit, extra: @Composable () -> Unit = {},
) = Row(modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 15.dp, bottom = 21.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
    if (onCall != null) {
        PreviewButton(painterResource(R.drawable.ic_handset), R.string.call, CallGreen, 19.dp, onCall)
        PreviewButton(painterResource(R.drawable.ic_message), R.string.message, MessageBlue, 19.dp, onMessage)
        MeetButton(onVideo)
    }
    extra()
    PreviewButton(rememberVectorPainter(Icons.AutoMirrored.Filled.FormatListBulleted), R.string.info, InfoGrey, 23.dp, onInfo)
}

@Composable
fun PreviewButton(icon: Painter, label: Int, color: Color, iconSize: Dp, onClick: () -> Unit) = Box(
    Modifier.size(44.dp).clip(CircleShape).background(color).clickable(onClick = onClick), contentAlignment = Alignment.Center,
) { Icon(icon, stringResource(label), Modifier.size(iconSize), tint = Color.White) }

@Composable
fun MeetButton(onClick: () -> Unit) = Box(Modifier.size(44.dp).clip(CircleShape).background(Color.White).clickable(onClick = onClick)) {
    Icon(painterResource(R.drawable.ic_meet), stringResource(R.string.video_call), Modifier.size(44.dp), tint = Color.Unspecified)
}

/** Slides [content] sideways over "Chiama" (to the right) and "Messaggio" (to the left). */
@Composable
private fun SwipeActions(onCall: (() -> Boolean)?, onMessage: (() -> Boolean)?, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    // Set directly while dragging: moves applied from coroutines could land after the release and stop the way back.
    var slide by remember { mutableFloatStateOf(0f) }
    var settling by remember { mutableStateOf<Job?>(null) }
    suspend fun slideTo(target: Float, millis: Int) = animate(slide, target, animationSpec = tween(millis)) { value, _ -> slide = value }
    var width by remember { mutableFloatStateOf(1f) }
    // While an action runs, new swipes are ignored.
    var busy by remember { mutableStateOf(false) }
    val side by remember { derivedStateOf { slide.compareTo(0f) } }
    fun share() = abs(slide) / width
    val drag = rememberDraggableState { delta ->
        val before = share() >= TRIGGER
        slide = (slide + delta).coerceIn(-width, width)
        if (share() >= TRIGGER != before) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }
    val surface = MaterialTheme.colorScheme.surface
    Box(
        Modifier.onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }.clipToBounds().draggable(
            drag, Orientation.Horizontal, enabled = onCall != null && onMessage != null && !busy,
            onDragStarted = { settling?.cancel() },
            onDragStopped = { velocity ->
                val right = slide > 0
                val flung = abs(velocity) > 1800 && velocity > 0 == right && share() > 0.08f
                if (share() < TRIGGER && !flung) {
                    settling = scope.launch { slideTo(0f, 250) }
                    return@draggable
                }
                busy = true
                // Outside the gesture's scope: disabling the drag cancels that one.
                scope.launch {
                    slideTo(if (right) width else -width, 200)
                    val started = (if (right) onCall else onMessage)?.invoke() == true
                    if (started) delay(700) // the other screen covers this one before the row returns
                    slideTo(0f, 250)
                    busy = false
                }
            },
        )
    ) {
        if (side != 0) {
            val color = if (side > 0) CallGreen else MessageBlue
            Row(
                Modifier.matchParentSize().background(color).padding(horizontal = 22.dp),
                horizontalArrangement = if (side > 0) Arrangement.Start else Arrangement.End, verticalAlignment = Alignment.CenterVertically,
            ) {
                if (side > 0) {
                    Icon(painterResource(R.drawable.ic_handset), null, Modifier.size(18.dp), tint = Color.White)
                    Text(stringResource(R.string.call), Modifier.padding(start = 24.dp), color = Color.White, fontSize = 17.sp)
                } else {
                    Text(stringResource(R.string.message), Modifier.padding(end = 21.dp), color = Color.White, fontSize = 17.sp)
                    Icon(painterResource(R.drawable.ic_message), null, Modifier.size(19.dp), tint = Color.White)
                }
            }
        }
        // The row thins out as it moves, letting the color through.
        Box(
            Modifier.offset { IntOffset(slide.roundToInt(), 0) }.graphicsLayer { alpha = if (side == 0) 1f else (1 - 2.1f * share()).coerceIn(0f, 1f) }
                .drawBehind { if (side != 0) drawRect(surface) }
        ) { content() }
    }
}

private const val TRIGGER = 0.3f // share of the width after which letting go starts the action
