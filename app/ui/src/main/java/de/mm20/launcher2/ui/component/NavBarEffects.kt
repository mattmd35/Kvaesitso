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
import de.mm20.launcher2.ui.R
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Icon
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.background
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
                    bubble.posX = (Math.random() * 64 - 32).toFloat() * dp
                    bubble.posY = 0f
                    bubble.deltaX = (Math.random() - 0.5).toFloat() * 1.2f * dp
                    bubble.deltaY = (Math.random().toFloat() * 3f + 1f) * dp
                    bubble.radius = (Math.random() * 2 + 2).toFloat() * dp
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
            drawCircle(color = tint, radius = bubble.radius * 1.8f, alpha = alpha * 0.12f, center = Offset(x, y))
            drawCircle(color = lerp(tint, Color.White, 0.6f), radius = bubble.radius, alpha = alpha * 0.7f, center = Offset(x, y))
        }
    }
}

/**
 * Drawn on top of the launcher while charging, kept calm:
 * - plugging in: a thin gradient line fades in along the screen edge, and a small pill with the
 *   battery level slides up near the bottom for a moment
 * - while charging: only a faint, slowly breathing edge glow
 */
@Composable
fun ChargingOverlay(modifier: Modifier = Modifier) {
    val info = rememberChargingInfo()
    val view = LocalView.current
    val density = LocalDensity.current

    val edge = remember { Animatable(0f) }   // 0..1 edge line strength
    val pill = remember { Animatable(0f) }   // 0..1 level pill

    LaunchedEffect(info.charging) {
        if (info.charging && info.initial) {
            edge.snapTo(0.35f)
        } else if (info.charging) {
            view.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
            launch {
                edge.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
                delay(900)
                edge.animateTo(0.35f, tween(1600, easing = FastOutSlowInEasing))
            }
            launch {
                pill.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow))
                delay(2200)
                pill.animateTo(0f, tween(450, easing = FastOutSlowInEasing))
            }
        } else {
            pill.snapTo(0f)
            edge.animateTo(0f, tween(600))
        }
    }

    val breath by rememberInfiniteTransition(label = "breath").animateFloat(
        0.7f, 1f,
        infiniteRepeatable(tween(3200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breath",
    )
    val flow by rememberInfiniteTransition(label = "flow").animateFloat(
        0f, 360f,
        infiniteRepeatable(tween(14000, easing = LinearEasing)),
        label = "rotation",
    )

    if (edge.value <= 0f && pill.value <= 0f && !info.charging) return

    val cornerPx = remember(view) {
        val insets = view.rootWindowInsets
        val fromDisplay = if (Build.VERSION.SDK_INT >= 31 && insets != null) {
            insets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius?.toFloat()
        } else null
        fromDisplay ?: (36f * density.density)
    }
    val color = levelColor(info.level)
    val paint = remember { android.graphics.Paint() }
    val dp = density.density

    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val strength = edge.value * (if (edge.value < 0.4f) breath else 1f)
            if (strength <= 0.01f) return@Canvas
            val stroke = 2f * dp
            val inset = stroke / 2f
            val r = (cornerPx - inset).coerceAtLeast(0f)
            val cx = size.width / 2f
            val cy = size.height / 2f
            // Strongest at the bottom (where the cable is), fading towards the top
            val shader = SweepGradient(
                cx, cy,
                intArrayOf(
                    color.copy(alpha = 0.15f).toArgb(),
                    color.toArgb(),
                    lerp(color, Color.White, 0.4f).toArgb(),
                    color.toArgb(),
                    color.copy(alpha = 0.15f).toArgb(),
                ),
                floatArrayOf(0f, 0.15f, 0.25f, 0.35f, 1f),
            ).apply {
                setLocalMatrix(Matrix().apply { setRotate(flow * 0.15f + 0f, cx, cy) })
            }
            drawIntoCanvas { canvas ->
                paint.reset()
                paint.isAntiAlias = true
                paint.style = android.graphics.Paint.Style.STROKE
                paint.shader = shader
                // soft glow
                paint.alpha = (strength * 0.5f * 255).toInt()
                paint.strokeWidth = stroke * 6f
                paint.maskFilter = BlurMaskFilter(stroke * 6f, BlurMaskFilter.Blur.NORMAL)
                canvas.nativeCanvas.drawRoundRect(inset, inset, size.width - inset, size.height - inset, r, r, paint)
                // fine line
                paint.maskFilter = null
                paint.alpha = (strength * 0.9f * 255).toInt()
                paint.strokeWidth = stroke
                canvas.nativeCanvas.drawRoundRect(inset, inset, size.width - inset, size.height - inset, r, r, paint)
            }
        }

        if (pill.value > 0.01f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 96.dp)
                    .graphicsLayer {
                        translationY = (1f - pill.value) * 24f * dp
                        alpha = pill.value.coerceIn(0f, 1f)
                        val s = 0.92f + 0.08f * pill.value
                        scaleX = s
                        scaleY = s
                    }
                    .clip(CircleShape)
                    .background(Color(0xCC1B1B1F))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painterResource(R.drawable.bolt_24px_filled),
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${(info.level * 100).roundToInt()}%",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                    Spacer(Modifier.width(12.dp))
                    Box(
                        Modifier
                            .width(56.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.15f))
                    ) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(info.level.coerceIn(0.03f, 1f))
                                .clip(CircleShape)
                                .background(color)
                        )
                    }
                }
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
