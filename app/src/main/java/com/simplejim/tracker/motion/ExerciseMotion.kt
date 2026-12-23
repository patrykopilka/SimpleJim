package com.simplejim.tracker.motion

import android.content.Context
import android.provider.Settings
import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.simplejim.tracker.ui.theme.LocalDesign
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Figures are drawn at most this many pixels wide and scaled up from there, to keep them quick on large screens. */
private const val MAX_PIXELS = 900

private object MotionStore {
    @Volatile var catalog: MotionCatalog? = null

    fun load(context: Context): MotionCatalog? = catalog ?: try {
        context.assets.open(MotionCatalog.ASSET).bufferedReader().use { MotionCatalog.parse(it.readText()) }
            .also { catalog = it }
    } catch (e: Exception) {
        // The rest of the app works without the animations.
        Log.w("ExerciseMotion", "Could not read the exercise animations", e)
        null
    }
}

/** The animated exercises, or null until they have been read. */
@Composable
internal fun rememberMotionCatalog(): MotionCatalog? {
    val context = LocalContext.current.applicationContext
    val catalog by produceState(MotionStore.catalog) {
        if (value == null) value = withContext(Dispatchers.IO) { MotionStore.load(context) }
    }
    return catalog
}

/** Opens the animation for [exerciseName]. Shows nothing when that exercise has none. */
@Composable
internal fun HowToButton(exerciseName: String, modifier: Modifier = Modifier) {
    val motion = rememberMotionCatalog()?.find(exerciseName) ?: return
    var open by rememberSaveable(motion.id) { mutableStateOf(false) }
    TextButton(
        onClick = { open = true },
        modifier = modifier.semantics { contentDescription = "How to do ${motion.name}" },
    ) {
        Text("How to", color = MaterialTheme.colorScheme.tertiary)
    }
    if (open) ExerciseMotionDialog(motion) { open = false }
}

@Composable
internal fun ExerciseMotionDialog(motion: Motion, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ExerciseMotionCard(motion, onDismiss, Modifier.systemBarsPadding().padding(12.dp).widthIn(max = 480.dp).fillMaxWidth())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExerciseMotionCard(motion: Motion, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // Start still when the phone is set to remove animations.
    var playing by rememberSaveable {
        mutableStateOf(Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f)
    }
    var turn by rememberSaveable { mutableDoubleStateOf(motion.turn) }
    var step by remember { mutableIntStateOf(0) }
    val colors = motionColors()
    Surface(modifier, shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    motion.name, Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
                TextButton(onClick = onDismiss) { Text("Close") }
            }
            MotionFigure(
                motion, colors, playing, { turn }, onStep = { step = it },
                modifier = Modifier.fillMaxWidth().aspectRatio(1f).pointerInput(motion) {
                    detectHorizontalDragGestures { change, drag ->
                        change.consume()
                        turn -= drag.toDp().value * .6
                    }
                },
            )
            Column(
                Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    motion.steps[step].label, color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                )
                MuscleLine(colors.main[0], "Main: ${motion.mainText}")
                if (motion.support.isNotEmpty()) MuscleLine(colors.support[0], "Supporting: ${motion.supportText}")
            }
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp)) {
                TextButton(onClick = { playing = !playing }) { Text(if (playing) "Pause" else "Play") }
                TextButton(onClick = { turn = 90.0 }) { Text("Front") }
                TextButton(onClick = { turn = 0.0 }) { Text("Side") }
                TextButton(onClick = { turn = -90.0 }) { Text("Behind") }
                TextButton(onClick = { turn = motion.turn }) { Text("Reset") }
            }
        }
    }
}

@Composable
private fun MuscleLine(color: Color, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).background(color, RoundedCornerShape(3.dp)))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun motionColors(): MotionColors {
    val design = LocalDesign.current
    val panel = MaterialTheme.colorScheme.surface
    val ink = MaterialTheme.colorScheme.onSurface
    return remember(design, panel, ink) { MotionColors.of(design, panel, ink, dark = panel.luminance() < .5f) }
}

/**
 * The moving figure on its own. It is drawn into a bitmap away from the main thread, so a slow phone shows fewer
 * frames instead of holding up the screen. It stops by itself while the app is in the background.
 */
@Composable
internal fun MotionFigure(
    motion: Motion, colors: MotionColors, playing: Boolean, turn: () -> Double,
    onStep: (Int) -> Unit, modifier: Modifier = Modifier,
) {
    var pixels by remember { mutableIntStateOf(0) }
    var picture by remember(motion) { mutableStateOf<ImageBitmap?>(null) }
    val drawing = remember(motion) { Drawing(motion) }
    LaunchedEffect(drawing, colors, playing, pixels) {
        if (pixels == 0) return@LaunchedEffect
        // Two pictures can still be on their way to the screen while the next is drawn.
        val pictures = List(3) { ImageBitmap(pixels, pixels) }
        var next = 0
        suspend fun show(angle: Double) {
            val target = pictures[next++ % pictures.size]
            drawing.draw(target, colors, angle)
            picture = target
            onStep(motion.sample(drawing.seconds).second)
        }
        if (!playing) {
            snapshotFlow(turn).collect { show(it) }
        } else {
            var last = withFrameNanos { it }
            while (true) {
                show(turn())
                val now = withFrameNanos { it }
                drawing.seconds = (drawing.seconds + min(.1, (now - last) / 1e9)) % motion.duration
                last = now
            }
        }
    }
    Canvas(
        modifier.onSizeChanged { pixels = min(MAX_PIXELS, min(it.width, it.height)) }
            .semantics {
                contentDescription = "Animation of ${motion.name}"
                role = Role.Image
            },
    ) {
        picture?.let { drawImage(it, dstSize = IntSize(size.width.toInt(), size.height.toInt())) }
    }
}

/** Keeps the place in the rep, and lets only one frame be drawn at a time. */
private class Drawing(motion: Motion) {
    var seconds = 0.0
    private val renderer = MotionRenderer(motion)
    private val busy = Mutex()
    private val eraser = Paint().apply { blendMode = BlendMode.Clear }

    suspend fun draw(target: ImageBitmap, colors: MotionColors, turn: Double) = busy.withLock {
        withContext(Dispatchers.Default) {
            val canvas = Canvas(target)
            canvas.drawRect(Rect(0f, 0f, target.width.toFloat(), target.height.toFloat()), eraser)
            renderer.draw(canvas, target.width, target.height, seconds, colors, turn)
        }
    }
}
