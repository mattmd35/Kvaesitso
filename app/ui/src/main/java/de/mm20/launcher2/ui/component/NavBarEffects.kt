package de.mm20.launcher2.ui.component

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BlurMaskFilter
import android.graphics.Matrix
import android.graphics.SweepGradient
import android.os.BatteryManager
import android.os.Build
import android.view.RoundedCorner
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Battery state for the charging effects.
 * @param intensity rough charging current, 0 when not charging, otherwise ≥ 1
 * @param level battery level 0..1
 */
private data class ChargingInfo(
    val charging: Boolean,
    val intensity: Int,
    val level: Float,
    /** From the sticky broadcast at start: the charger was already plugged in before */
    val initial: Boolean = false,
)

@Composable
private fun rememberChargingInfo(): ChargingInfo {
    val context = LocalContext.current
    var info by remember { mutableStateOf(ChargingInfo(false, 0, 0f)) }
    val scope = rememberCoroutineScope()

    DisposableEffect(null) {
        suspend fun update(intent: Intent?, retryOnZeroCurrent: Boolean = false, initial: Boolean = false) {
            if (intent == null) return
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val levelRaw = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val level = if (levelRaw >= 0 && scale > 0) levelRaw / scale.toFloat() else 0f
            val charging =
                status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            if (!charging) {
                info = ChargingInfo(false, 0, level, initial)
                return
            }
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val current = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            if (current <= 0) {
                info = ChargingInfo(true, 5, level, initial)
                // Workaround for delayed current updates
                if (retryOnZeroCurrent) {
                    delay(1000)
                    update(intent, initial = initial)
                }
                return
            }
            info = ChargingInfo(true, (current / 100000f).roundToInt().coerceAtLeast(1), level, initial)
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                scope.launch { update(intent, false) }
            }
        }
        val intent = context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        scope.launch { update(intent, true, initial = true) }
        onDispose { context.unregisterReceiver(receiver) }
    }
    return info
}

/** Red when low, amber in the middle, green when nearly full. */
private fun levelColor(level: Float): Color {
    val red = Color(0xFFFF5A5F)
    val amber = Color(0xFFFFC145)
    val green = Color(0xFF3DDC84)
    return if (level < 0.5f) lerp(red, amber, (level / 0.5f).coerceIn(0f, 1f))
    else lerp(amber, green, ((level - 0.5f) / 0.5f).coerceIn(0f, 1f))
}

/**
 * Bubbles rising from the bottom while charging. Drawn behind the launcher UI.
 */
@Composable
fun NavBarEffects(
    modifier: Modifier = Modifier
) {
    val info = rememberChargingInfo()
    // Capped, so a fast charger doesn't turn into a snow storm
    val intensity = info.intensity.coerceAtMost(30)
    val tint = levelColor(info.level)

    var bubbles by remember { mutableStateOf(arrayOf<Bubble>()) }
    val dp = LocalDensity.current.density

    LaunchedEffect(intensity) {
        bubbles = Array(intensity) { FloatArray(6) { 0f } }
        if (intensity == 0) return@LaunchedEffect
        while (isActive) {
            val newBubbles = Array(intensity) { FloatArray(6) { 0f } }
            withInfiniteAnimationFrameMillis {}
            for (i in 0 until intensity) {
                val bubble = newBubbles[i]
                val oldBubble = bubbles[i]
                if (oldBubble.lifetime <= 0f) {
                    bubble.posX = (Math.random() * 96 - 48).toFloat() * dp
                    bubble.posY = 0f
                    bubble.deltaX = (Math.random() - 0.5).toFloat() * 1.2f * dp
                    bubble.deltaY = (Math.random().toFloat() * 3f + 1f) * dp
                    bubble.radius = (Math.random() * 4 + 3).toFloat() * dp
                    bubble.lifetime = (Math.random() * 100 + 60).toInt().toFloat()
                } else {
                    bubble.posX = oldBubble.deltaX + oldBubble.posX
                    bubble.posY = oldBubble.deltaY + oldBubble.posY
                    bubble.lifetime = oldBubble.lifetime - 1
                    bubble.deltaX = oldBubble.deltaX
                    bubble.deltaY = oldBubble.deltaY
                    bubble.radius = oldBubble.radius
                }
            }
            bubbles = newBubbles
        }
    }

    Canvas(modifier = modifier) {
        for (bubble in bubbles) {
            val x = size.width / 2 + bubble.posX
            val y = size.height - bubble.posY
            val alpha = (bubble.lifetime / 160f).coerceIn(0f, 1f)
            // soft halo + bright core
            drawCircle(color = tint, radius = bubble.radius * 2.2f, alpha = alpha * 0.18f, center = Offset(x, y))
            drawCircle(color = lerp(tint, Color.White, 0.6f), radius = bubble.radius, alpha = alpha * 0.9f, center = Offset(x, y))
        }
    }
}

/**
 * Drawn on top of the launcher while charging:
 * - on plug in, a glowing border draws itself along the screen edge (from the bottom, meeting at
 *   the top) and a big battery percentage pops in the middle for a moment
 * - after that the border keeps slowly flowing and breathing; faster with more current
 */
@Composable
fun ChargingOverlay(modifier: Modifier = Modifier) {
    val info = rememberChargingInfo()
    val view = LocalView.current
    val density = LocalDensity.current

    val draw = remember { Animatable(0f) }      // 0..1 border drawn
    val visible = remember { Animatable(0f) }   // overall fade
    val hero = remember { Animatable(0f) }      // percentage pop
    LaunchedEffect(info.charging) {
        if (info.charging && info.initial) {
            // Already charging when the launcher started: no entrance show
            visible.snapTo(1f)
            draw.snapTo(1f)
        } else if (info.charging) {
            launch { visible.animateTo(1f, tween(300)) }
            draw.snapTo(0f)
            launch { draw.animateTo(1f, tween(1400, easing = FastOutSlowInEasing)) }
            launch {
                hero.snapTo(0f)
                hero.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow))
                delay(1600)
                hero.animateTo(0f, tween(500))
            }
        } else {
            hero.snapTo(0f)
            visible.animateTo(0f, tween(500))
        }
    }

    // Flow speed and breathing depend on the charging current
    val speed = (6000 - info.intensity.coerceIn(1, 30) * 140).coerceAtLeast(1800)
    val flow by rememberInfiniteTransition(label = "flow").animateFloat(
        0f, 360f,
        infiniteRepeatable(tween(speed, easing = LinearEasing)),
        label = "rotation",
    )
    val breath by rememberInfiniteTransition(label = "breath").animateFloat(
        0.55f, 1f,
        infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breath",
    )

    if (visible.value <= 0f && !info.charging) return

    // Match the display's rounded corners where Android tells us
    val cornerPx = remember(view) {
        val insets = view.rootWindowInsets
        val fromDisplay = if (Build.VERSION.SDK_INT >= 31 && insets != null) {
            insets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius?.toFloat()
        } else null
        fromDisplay ?: (36f * density.density)
    }
    val color = levelColor(info.level)
    val glowPaint = remember { android.graphics.Paint() }
    val strokeDp = density.density

    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 3.5f * strokeDp
            val inset = stroke / 2f
            val r = (cornerPx - inset).coerceAtLeast(0f)
            val rect = Rect(inset, inset, size.width - inset, size.height - inset)
            val cx = size.width / 2f

            // Two halves starting at the bottom center, meeting at the top center
            fun half(left: Boolean): Path = Path().apply {
                val x = if (left) rect.left else rect.right
                val sign = if (left) 1f else -1f
                moveTo(cx, rect.bottom)
                lineTo(x + sign * r, rect.bottom)
                arcTo(
                    Rect(if (left) x else x - 2 * r, rect.bottom - 2 * r, if (left) x + 2 * r else x, rect.bottom),
                    90f, if (left) 90f else -90f, false
                )
                lineTo(x, rect.top + r)
                arcTo(
                    Rect(if (left) x else x - 2 * r, rect.top, if (left) x + 2 * r else x, rect.top + 2 * r),
                    if (left) 180f else 0f, if (left) 90f else -90f, false
                )
                lineTo(cx, rect.top)
            }

            val shader = SweepGradient(
                cx, size.height / 2f,
                intArrayOf(
                    color.toArgb(),
                    lerp(color, Color.White, 0.55f).toArgb(),
                    color.copy(alpha = 0.35f).toArgb(),
                    lerp(color, Color.Cyan, 0.3f).toArgb(),
                    color.toArgb(),
                ),
                null,
            ).apply {
                setLocalMatrix(Matrix().apply { setRotate(flow, cx, size.height / 2f) })
            }

            val alpha = visible.value * (if (draw.value < 1f) 1f else breath)
            for (left in listOf(true, false)) {
                val full = half(left)
                val measure = PathMeasure().apply { setPath(full, false) }
                val segment = Path()
                measure.getSegment(0f, measure.length * draw.value, segment, true)
                drawIntoCanvas { canvas ->
                    val p = glowPaint
                    p.reset()
                    p.isAntiAlias = true
                    p.style = android.graphics.Paint.Style.STROKE
                    p.strokeCap = android.graphics.Paint.Cap.ROUND
                    p.shader = shader
                    // Outer glow
                    p.alpha = (alpha * 0.55f * 255).toInt()
                    p.strokeWidth = stroke * 5f
                    p.maskFilter = BlurMaskFilter(stroke * 4f, BlurMaskFilter.Blur.NORMAL)
                    canvas.nativeCanvas.drawPath(segment.asAndroidPath(), p)
                    // Crisp line
                    p.maskFilter = null
                    p.alpha = (alpha * 255).toInt()
                    p.strokeWidth = stroke
                    canvas.nativeCanvas.drawPath(segment.asAndroidPath(), p)
                }
            }
        }

        // Big percentage, only right after plugging in
        if (hero.value > 0.01f) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .graphicsLayer {
                        val s = 0.7f + 0.3f * hero.value
                        scaleX = s
                        scaleY = s
                        alpha = hero.value.coerceIn(0f, 1f)
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "⚡",
                    fontSize = 40.sp,
                    color = color,
                )
                Text(
                    "${(info.level * 100).roundToInt()}%",
                    fontSize = 72.sp,
                    fontWeight = FontWeight.Black,
                    color = Color.White,
                    style = MaterialTheme.typography.displayLarge.copy(
                        shadow = androidx.compose.ui.graphics.Shadow(
                            color = color.copy(alpha = 0.8f),
                            blurRadius = 40f,
                        )
                    ),
                )
            }
        }
    }
}

typealias Bubble = FloatArray

inline var Bubble.posX: Float
    get() = this[0]
    set(value) {
        this[0] = value
    }

inline var Bubble.posY: Float
    get() = this[1]
    set(value) {
        this[1] = value
    }

inline var Bubble.deltaX: Float
    get() = this[2]
    set(value) {
        this[2] = value
    }

inline var Bubble.deltaY: Float
    get() = this[3]
    set(value) {
        this[3] = value
    }

inline var Bubble.radius: Float
    get() = this[4]
    set(value) {
        this[4] = value
    }

inline var Bubble.lifetime: Float
    get() = this[5]
    set(value) {
        this[5] = value
    }
