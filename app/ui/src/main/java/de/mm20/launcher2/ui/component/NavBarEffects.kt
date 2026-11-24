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
import androidx.compose.animation.core.LinearOutSlowInEasing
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
 * Drawn on top of the launcher while charging.
 *
 * Plugging in: a shockwave and a burst of sparks from the bottom edge (where the cable goes), two
 * comets racing up both screen edges drawing a glowing border, a flash where they meet at the top,
 * and the battery percentage counting up in the middle.
 *
 * While charging: the border keeps flowing and breathing with comets running along it, faster
 * with more current. Colors follow the battery level.
 */
@Composable
fun ChargingOverlay(modifier: Modifier = Modifier) {
    val info = rememberChargingInfo()
    val view = LocalView.current
    val density = LocalDensity.current

    val visible = remember { Animatable(0f) }   // overall fade
    val draw = remember { Animatable(0f) }      // 0..1 border drawn by the comets
    val shock = remember { Animatable(1f) }     // 0..1 shockwave
    val sparksT = remember { Animatable(1f) }   // 0..1 spark burst
    val flash = remember { Animatable(0f) }     // flash where the comets meet
    val hero = remember { Animatable(0f) }      // percentage pop
    val count = remember { Animatable(0f) }     // 0..1 percentage counting up
    val sparks = remember { mutableStateOf(emptyList<Spark>()) }

    LaunchedEffect(info.charging) {
        if (info.charging && info.initial) {
            // Already charging when the launcher started: no show, just the border
            visible.snapTo(1f)
            draw.snapTo(1f)
        } else if (info.charging) {
            view.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
            sparks.value = List(46) { Spark.random() }
            visible.snapTo(1f)
            draw.snapTo(0f)
            shock.snapTo(0f)
            sparksT.snapTo(0f)
            count.snapTo(0f)
            hero.snapTo(0f)
            launch { shock.animateTo(1f, tween(1100, easing = LinearOutSlowInEasing)) }
            launch { sparksT.animateTo(1f, tween(1300, easing = LinearEasing)) }
            launch {
                draw.animateTo(1f, tween(1100, easing = FastOutSlowInEasing))
                view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                flash.snapTo(1f)
                flash.animateTo(0f, tween(900, easing = LinearOutSlowInEasing))
            }
            launch {
                delay(150)
                launch { count.animateTo(1f, tween(1200, easing = FastOutSlowInEasing)) }
                hero.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessLow))
                delay(2000)
                hero.animateTo(0f, tween(600))
            }
        } else {
            hero.snapTo(0f)
            visible.animateTo(0f, tween(500))
        }
    }

    // Flow speed depends on the charging current
    val speed = (6000 - info.intensity.coerceIn(1, 30) * 140).coerceAtLeast(1800)
    val flow by rememberInfiniteTransition(label = "flow").animateFloat(
        0f, 360f,
        infiniteRepeatable(tween(speed, easing = LinearEasing)),
        label = "rotation",
    )
    val comet by rememberInfiniteTransition(label = "comet").animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(speed / 2, easing = LinearEasing)),
        label = "comet",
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
    val bright = lerp(color, Color.White, 0.65f)
    val paint = remember { android.graphics.Paint() }
    val dp = density.density

    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 4f * dp
            val inset = stroke / 2f
            val r = (cornerPx - inset).coerceAtLeast(0f)
            val rect = Rect(inset, inset, size.width - inset, size.height - inset)
            val cx = size.width / 2f
            val origin = Offset(cx, size.height)

            // Shockwave from the bottom edge
            if (shock.value < 1f) {
                val t = shock.value
                drawCircle(
                    color = color,
                    radius = t * size.maxDimension * 1.1f,
                    center = origin,
                    alpha = (1f - t) * 0.8f,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = (1f - t) * 34f * dp + 2f * dp),
                )
                drawCircle(
                    brush = androidx.compose.ui.graphics.Brush.radialGradient(
                        listOf(bright.copy(alpha = (1f - t) * 0.5f), Color.Transparent),
                        center = origin,
                        radius = (t * size.maxDimension * 0.7f).coerceAtLeast(1f),
                    ),
                    radius = (t * size.maxDimension * 0.7f).coerceAtLeast(1f),
                    center = origin,
                )
            }

            // Spark burst
            if (sparksT.value < 1f) {
                val t = sparksT.value
                for (spark in sparks.value) {
                    val dist = spark.speed * size.height * 0.55f * (1f - (1f - t) * (1f - t))
                    val gravity = t * t * size.height * 0.18f
                    val p = Offset(
                        origin.x + spark.dx * dist,
                        origin.y + spark.dy * dist + gravity,
                    )
                    val tail = Offset(
                        origin.x + spark.dx * dist * 0.85f,
                        origin.y + spark.dy * dist * 0.85f + gravity * 0.8f,
                    )
                    val a = (1f - t).coerceIn(0f, 1f)
                    drawLine(bright, tail, p, strokeWidth = spark.size * dp, alpha = a, cap = StrokeCap.Round)
                    drawCircle(color, radius = spark.size * 2f * dp, center = p, alpha = a * 0.35f)
                }
            }

            // Border: two halves from the bottom center to the top center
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
                    bright.toArgb(),
                    color.copy(alpha = 0.35f).toArgb(),
                    lerp(color, Color.Cyan, 0.35f).toArgb(),
                    color.toArgb(),
                ),
                null,
            ).apply {
                setLocalMatrix(Matrix().apply { setRotate(flow, cx, size.height / 2f) })
            }

            val drawing = draw.value < 1f
            val alpha = visible.value * (if (drawing) 1f else breath)
            for (left in listOf(true, false)) {
                val full = half(left)
                val measure = PathMeasure().apply { setPath(full, false) }
                val segment = Path()
                measure.getSegment(0f, measure.length * draw.value, segment, true)
                drawIntoCanvas { canvas ->
                    paint.reset()
                    paint.isAntiAlias = true
                    paint.style = android.graphics.Paint.Style.STROKE
                    paint.strokeCap = android.graphics.Paint.Cap.ROUND
                    paint.shader = shader
                    // Wide outer glow
                    paint.alpha = (alpha * 0.6f * 255).toInt()
                    paint.strokeWidth = stroke * 6f
                    paint.maskFilter = BlurMaskFilter(stroke * 5f, BlurMaskFilter.Blur.NORMAL)
                    canvas.nativeCanvas.drawPath(segment.asAndroidPath(), paint)
                    // Crisp line
                    paint.maskFilter = null
                    paint.alpha = (alpha * 255).toInt()
                    paint.strokeWidth = stroke
                    canvas.nativeCanvas.drawPath(segment.asAndroidPath(), paint)
                }

                // Comet heads: drawing the border on plug in, then running laps
                val headAt = if (drawing) draw.value else comet
                if (drawing || visible.value > 0f) {
                    val pos = measure.getPosition(measure.length * headAt)
                    val headAlpha = if (drawing) 1f else visible.value * 0.85f
                    drawCircle(
                        brush = androidx.compose.ui.graphics.Brush.radialGradient(
                            listOf(bright.copy(alpha = headAlpha), color.copy(alpha = headAlpha * 0.4f), Color.Transparent),
                            center = pos,
                            radius = 26f * dp,
                        ),
                        radius = 26f * dp,
                        center = pos,
                    )
                    drawCircle(Color.White, radius = 3.5f * dp, center = pos, alpha = headAlpha)
                }
            }

            // Flash where the comets meet
            if (flash.value > 0f) {
                val top = Offset(cx, 0f)
                val radius = (1.2f - flash.value) * size.width * 0.6f
                drawCircle(
                    brush = androidx.compose.ui.graphics.Brush.radialGradient(
                        listOf(Color.White.copy(alpha = flash.value), color.copy(alpha = flash.value * 0.6f), Color.Transparent),
                        center = top,
                        radius = radius.coerceAtLeast(1f),
                    ),
                    radius = radius.coerceAtLeast(1f),
                    center = top,
                )
            }
        }

        // Big percentage, only right after plugging in
        if (hero.value > 0.01f) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .graphicsLayer {
                        val s = 0.6f + 0.4f * hero.value
                        scaleX = s
                        scaleY = s
                        alpha = hero.value.coerceIn(0f, 1f)
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "⚡",
                    fontSize = 56.sp,
                    color = color,
                    modifier = Modifier.graphicsLayer {
                        // A little jolt while counting
                        rotationZ = (1f - count.value) * 18f * kotlin.math.sin(count.value * 30f)
                    },
                )
                Text(
                    "${(info.level * 100 * count.value).roundToInt()}%",
                    fontSize = 96.sp,
                    fontWeight = FontWeight.Black,
                    color = Color.White,
                    style = MaterialTheme.typography.displayLarge.copy(
                        shadow = androidx.compose.ui.graphics.Shadow(
                            color = color,
                            blurRadius = 60f,
                        )
                    ),
                )
            }
        }
    }
}

/** A spark of the plug in burst: direction (upwards), speed and size. */
private class Spark(val dx: Float, val dy: Float, val speed: Float, val size: Float) {
    companion object {
        fun random(): Spark {
            val angle = Math.PI + Math.random() * Math.PI // upper half
            return Spark(
                dx = kotlin.math.cos(angle).toFloat(),
                dy = kotlin.math.sin(angle).toFloat(),
                speed = (0.4 + Math.random() * 0.8).toFloat(),
                size = (1.5 + Math.random() * 2.5).toFloat(),
            )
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
