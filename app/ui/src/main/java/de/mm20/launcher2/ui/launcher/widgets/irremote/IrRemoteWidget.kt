package de.mm20.launcher2.ui.launcher.widgets.irremote

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.widgets.IrRemoteWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Sends a key and tells the widget about it, so the glow bar can react to every send.
 */
private class IrSender(
    private val transmitter: IrTransmitter,
    private val onSend: () -> Unit,
) {
    suspend fun send(key: IrKey) {
        onSend()
        withContext(Dispatchers.IO) { transmitter.send(key.code) }
    }
}

/** Springy press: quick to go down, a little bounce on release. */
private val PressSpring = spring<Float>(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)

/**
 * Layout, top to bottom:
 * - a "glow" bar tinted with the last color sent, holding power and brightness
 * - the colors as spectrum strips (one per hue family, segments touching)
 * - all effects as a scrollable row of chips
 *
 * IR is one way, so the glow only shows the last color *sent*, not what the strip actually shows.
 */
@Composable
fun IrRemoteWidget(widget: IrRemoteWidget) {
    val context = LocalContext.current
    val transmitter = remember { IrTransmitter(context.applicationContext) }

    if (!transmitter.isAvailable) {
        Text(
            stringResource(R.string.ir_remote_no_emitter),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp),
        )
        return
    }

    val layout = IrRemotes.keys(widget.config.layout)
    val flat = remember(layout) { layout.flatten() }
    val powerOn = remember(flat) { flat.firstOrNull { it.kind == IrKey.Kind.PowerOn } }
    val powerOff = remember(flat) { flat.firstOrNull { it.kind == IrKey.Kind.PowerOff } }
    val brightnessUp = remember(flat) { flat.firstOrNull { it.kind == IrKey.Kind.BrightnessUp } }
    val brightnessDown = remember(flat) { flat.firstOrNull { it.kind == IrKey.Kind.BrightnessDown } }
    val playPause = remember(flat) { flat.firstOrNull { it.kind == IrKey.Kind.PlayPause } }
    // The remotes lay colors out in hue columns (reds → yellow, greens → cyan, ...), so
    // transposing the rows gives one strip per hue family.
    val strips = remember(layout) {
        val rows = layout.map { row -> row.map { it.takeIf { k -> k.kind == IrKey.Kind.Color } } }
        val columns = rows.maxOfOrNull { it.size } ?: 0
        (0 until columns).map { i -> rows.mapNotNull { it.getOrNull(i) } }.filter { it.isNotEmpty() }
    }
    val effects = remember(flat) { flat.filter { it.kind == IrKey.Kind.Text } }

    var lastColorArgb by rememberSaveable { mutableStateOf<Int?>(null) }
    var lit by rememberSaveable { mutableStateOf(true) }
    val lastColor = lastColorArgb?.let { Color(it) }
    var sends by remember { mutableIntStateOf(0) }
    val sender = remember(transmitter) { IrSender(transmitter) { sends++ } }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 400.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GlowBar(color = lastColor, lit = lit, sends = sends) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Stateless: each half fires its own code, so a missed pulse never leaves a
                // toggle showing the wrong state.
                if (powerOn != null || powerOff != null) {
                    SegmentedPill(Modifier.weight(1f)) {
                        if (powerOn != null) {
                            Segment(
                                icon = R.drawable.lightbulb_24px,
                                label = stringResource(R.string.ir_remote_on),
                                sender = sender,
                                key = powerOn,
                                repeat = false,
                                active = lit,
                                onPress = { lit = true },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (powerOff != null) {
                            Segment(
                                icon = R.drawable.power_settings_new_24px,
                                label = stringResource(R.string.ir_remote_off),
                                sender = sender,
                                key = powerOff,
                                repeat = false,
                                active = !lit,
                                onPress = { lit = false },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                if (brightnessDown != null && brightnessUp != null) {
                    SegmentedPill {
                        Segment(
                            icon = R.drawable.light_mode_24px,
                            contentDescription = stringResource(R.string.ir_remote_dimmer),
                            sender = sender,
                            key = brightnessDown,
                            modifier = Modifier.width(52.dp),
                        )
                        Segment(
                            icon = R.drawable.light_mode_24px_filled,
                            contentDescription = stringResource(R.string.ir_remote_brighter),
                            sender = sender,
                            key = brightnessUp,
                            modifier = Modifier.width(52.dp),
                        )
                    }
                }
                if (playPause != null) {
                    SegmentedPill {
                        Segment(
                            icon = R.drawable.play_arrow_24px,
                            contentDescription = stringResource(R.string.ir_remote_play_pause),
                            sender = sender,
                            key = playPause,
                            repeat = false,
                            modifier = Modifier.width(52.dp),
                        )
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (strip in strips) {
                SpectrumStrip(
                    keys = strip,
                    selected = if (lit) lastColor else null,
                    sender = sender,
                    onPress = {
                        lastColorArgb = it.toArgb()
                        lit = true
                    },
                )
            }
        }

        if (effects.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (key in effects) {
                    EffectChip(key, sender)
                }
            }
        }
    }
}

/**
 * Send once on press, then (if [repeat]) keep sending while held, with a light tick per repeat
 * so holding brightness feels like turning a dial.
 */
@Composable
private fun Modifier.irPress(
    sender: IrSender,
    key: IrKey,
    repeat: Boolean = true,
    onPress: () -> Unit = {},
    onPressedChange: (Boolean) -> Unit,
): Modifier {
    val scope: CoroutineScope = rememberCoroutineScope()
    val haptic: HapticFeedback = LocalHapticFeedback.current
    val currentOnPress by rememberUpdatedState(onPress)
    val currentOnPressedChange by rememberUpdatedState(onPressedChange)
    return pointerInput(key, repeat) {
        detectTapGestures(
            onPress = {
                currentOnPressedChange(true)
                haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                currentOnPress()
                val job = scope.launch {
                    sender.send(key)
                    if (!repeat) return@launch
                    delay(400)
                    while (isActive) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        sender.send(key)
                        delay(200)
                    }
                }
                tryAwaitRelease()
                if (repeat) job.cancel()
                currentOnPressedChange(false)
            }
        )
    }
}

/** Shrinks a little while pressed and springs back. */
@Composable
private fun Modifier.pressScale(pressed: Boolean, amount: Float = 0.92f): Modifier {
    val scale by animateFloatAsState(if (pressed) amount else 1f, PressSpring, label = "pressScale")
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

@Composable
private fun GlowBar(color: Color?, lit: Boolean, sends: Int, content: @Composable () -> Unit) {
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    val tint = color ?: MaterialTheme.colorScheme.primary
    val target = when {
        !lit -> base
        else -> lerp(base, tint, 0.45f)
    }
    val glow by animateColorAsState(
        target,
        animationSpec = tween(600, easing = FastOutSlowInEasing),
        label = "glow",
    )
    // A short flash on every send that fades back out
    val flash = remember { Animatable(0f) }
    LaunchedEffect(sends) {
        if (sends == 0) return@LaunchedEffect
        flash.snapTo(1f)
        flash.animateTo(0f, tween(450, easing = FastOutSlowInEasing))
    }
    val flashColor = if (lit) tint else MaterialTheme.colorScheme.onSurface
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(68.dp)
            .clip(MaterialTheme.shapes.extraLarge)
            .background(base)
            .background(
                Brush.horizontalGradient(
                    0f to base,
                    0.5f to lerp(glow, flashColor, flash.value * 0.25f),
                    1f to base,
                )
            ),
    ) {
        content()
    }
}

@Composable
private fun SegmentedPill(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxHeight()
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.7f))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        content = content,
    )
}

/**
 * @param active highlighted as the current choice (e.g. "On" while lit). Only a hint: IR is one
 * way, every tap still sends its code.
 */
@Composable
private fun Segment(
    icon: Int,
    sender: IrSender,
    key: IrKey,
    modifier: Modifier = Modifier,
    label: String? = null,
    contentDescription: String? = null,
    repeat: Boolean = true,
    active: Boolean = false,
    onPress: () -> Unit = {},
) {
    var pressed by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        when {
            pressed -> colors.primary
            active -> colors.primaryContainer
            else -> Color.Transparent
        },
        animationSpec = tween(220),
        label = "bg",
    )
    val fg by animateColorAsState(
        when {
            pressed -> colors.onPrimary
            active -> colors.onPrimaryContainer
            else -> colors.onSurface
        },
        animationSpec = tween(220),
        label = "fg",
    )
    Row(
        modifier = modifier
            .fillMaxHeight()
            .pressScale(pressed)
            .clip(CircleShape)
            .background(bg)
            .irPress(sender, key, repeat, onPress) { pressed = it },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(painterResource(icon), contentDescription = contentDescription, tint = fg, modifier = Modifier.size(20.dp))
        if (label != null) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = fg,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
}

/**
 * One hue family as a continuous pill, segments touching. The last color sent gets a dot.
 */
@Composable
private fun SpectrumStrip(
    keys: List<IrKey>,
    selected: Color?,
    sender: IrSender,
    onPress: (Color) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), CircleShape),
    ) {
        for (key in keys) {
            val color = key.color ?: continue
            SpectrumSegment(
                color = color,
                selected = selected == color,
                sender = sender,
                key = key,
                onPress = { onPress(color) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SpectrumSegment(
    color: Color,
    selected: Boolean,
    sender: IrSender,
    key: IrKey,
    onPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pressed by remember { mutableStateOf(false) }
    val mark = if (color.luminance() > 0.5f) Color.Black else Color.White
    val shade by animateFloatAsState(
        if (pressed) 0.22f else 0f,
        animationSpec = tween(if (pressed) 60 else 300),
        label = "shade",
    )
    // The dot pops in with a bounce and shrinks away when another color is picked
    val dot by animateFloatAsState(
        if (selected) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium),
        label = "dot",
    )
    Box(
        modifier = modifier
            .fillMaxHeight()
            .background(lerp(color, mark, shade))
            .irPress(sender, key, repeat = false, onPress = onPress) { pressed = it },
        contentAlignment = Alignment.Center,
    ) {
        if (dot > 0.01f) {
            Box(
                Modifier
                    .size(12.dp)
                    .graphicsLayer {
                        scaleX = dot
                        scaleY = dot
                        alpha = dot.coerceIn(0f, 1f)
                    }
                    .clip(CircleShape)
                    .background(mark.copy(alpha = 0.85f))
            )
        }
    }
}

@Composable
private fun EffectChip(key: IrKey, sender: IrSender) {
    var pressed by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        if (pressed) colors.secondary else colors.secondaryContainer,
        animationSpec = tween(200),
        label = "bg",
    )
    val fg by animateColorAsState(
        if (pressed) colors.onSecondary else colors.onSecondaryContainer,
        animationSpec = tween(200),
        label = "fg",
    )
    Box(
        modifier = Modifier
            .height(38.dp)
            .pressScale(pressed, 0.9f)
            .clip(CircleShape)
            .background(bg)
            .irPress(sender, key) { pressed = it }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            key.label ?: "",
            style = MaterialTheme.typography.labelLarge,
            color = fg,
            maxLines = 1,
        )
    }
}
