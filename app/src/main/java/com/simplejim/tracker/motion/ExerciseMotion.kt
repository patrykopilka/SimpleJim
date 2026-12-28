package com.simplejim.tracker.motion

import android.content.Context
import android.provider.Settings
import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.simplejim.tracker.ui.theme.LocalDesign
import kotlin.math.abs
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Flat figures are drawn at most this many pixels wide and scaled up from there, to keep them quick on large screens. */
private const val MAX_PIXELS = 900

private object MotionStore {
    @Volatile var catalog: MotionCatalog? = null

    /** Set when this phone cannot draw the 3D figure. It then gets the flat one. */
    @Volatile var flat = false

    fun load(context: Context): MotionCatalog? = catalog ?: try {
        val machines = context.assets.open(Machine.ASSET).use { it.readBytes() }
        context.assets.open(MotionCatalog.ASSET).bufferedReader().use { MotionCatalog.parse(it.readText(), machines) }
            .also { catalog = it }
    } catch (e: Exception) {
        // The rest of the app works without the animations.
        Log.w("ExerciseMotion", "Could not read the exercise animations", e)
        null
    }
}

internal suspend fun loadMotionCatalog(context: Context): MotionCatalog? =
    withContext(Dispatchers.IO) { MotionStore.load(context) }

/** The animated exercises, or null until they have been read. */
@Composable
internal fun rememberMotionCatalog(): MotionCatalog? {
    val context = LocalContext.current.applicationContext
    val catalog by produceState(MotionStore.catalog) {
        if (value == null) value = loadMotionCatalog(context)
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
    // Start still when the phone is set to remove animations.
    val calm = isCalm()
    var playing by rememberSaveable { mutableStateOf(!calm) }
    val camera = rememberSaveable(motion.id, saver = MotionCamera.saver(motion)) { MotionCamera(motion) }
    var flat by remember { mutableStateOf(MotionStore.flat) }
    var step by remember { mutableIntStateOf(0) }
    val colors = motionColors()
    // Leaves room for the text and buttons when the phone is on its side.
    val largest = maxOf(200.dp, LocalConfiguration.current.screenHeightDp.dp * .62f)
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
            val figure = Modifier.align(Alignment.CenterHorizontally).widthIn(max = largest).fillMaxWidth().aspectRatio(1f)
                .semantics {
                    contentDescription = "Animation of ${motion.name}"
                    role = Role.Image
                }
            if (flat) {
                MotionFigure(
                    motion, colors, playing, { camera.turn }, onStep = { step = it },
                    modifier = figure.pointerInput(camera) {
                        detectHorizontalDragGestures { change, drag ->
                            change.consume()
                            camera.drag(drag.toDp().value, 0f)
                        }
                    },
                )
            } else {
                MotionFigure3D(
                    motion, colors.palette, playing, calm, camera, onStep = { step = it },
                    onFailure = {
                        MotionStore.flat = true
                        flat = true
                    },
                    modifier = figure.pointerInput(camera) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            camera.drag(drag.x.toDp().value, drag.y.toDp().value)
                        }
                    },
                )
            }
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
                if (!flat) {
                    TextButton(onClick = { camera.close = !camera.close }) { Text(if (camera.close) "Whole body" else "Close-up") }
                }
                TextButton(onClick = { camera.face(90.0) }) { Text("Front") }
                TextButton(onClick = { camera.face(0.0) }) { Text("Side") }
                TextButton(onClick = { camera.face(-90.0) }) { Text("Behind") }
                TextButton(onClick = { camera.reset() }) { Text("Reset") }
            }
        }
    }
}

/** True when the phone is set to remove animations. */
@Composable
private fun isCalm(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

/** Where the figure is seen from. */
@Stable
internal class MotionCamera(private val motion: Motion) {
    var turn by mutableDoubleStateOf(motion.turn)
        private set
    var height by mutableDoubleStateOf(motion.height)
        private set

    /** Shows the main muscle large instead of the whole body. */
    var close: Boolean
        get() = closeUp
        set(value) {
            closeUp = value
            gliding = value
        }
    private var closeUp by mutableStateOf(false)

    /** How far in the picture is, from the whole body at 0 to the main muscle at 1. */
    var zoom by mutableDoubleStateOf(0.0)
        private set

    /** On the way to the best side to see the main muscle from. */
    private var gliding by mutableStateOf(false)

    fun drag(x: Float, y: Float) {
        gliding = false
        turn -= x * .6
        height = (height + y * .4).coerceIn(-25.0, 85.0)
    }

    fun face(turn: Double) {
        gliding = false
        this.turn = turn
        height = motion.height
    }

    fun reset() {
        close = false
        face(motion.turn)
    }

    /** Moves the picture on by [seconds]. False once it has arrived. */
    fun move(seconds: Double): Boolean {
        val goal = if (close) 1.0 else 0.0
        if (zoom == goal && !gliding) return false
        val part = min(1.0, seconds * 7)
        zoom += (goal - zoom) * part
        val there = abs(goal - zoom) < .003
        if (there) zoom = goal
        if (gliding) {
            // The short way round.
            turn += (((motion.closeUp.turn - turn) % 360 + 540) % 360 - 180) * part
            height += (motion.closeUp.height - height) * part
            if (there) gliding = false
        }
        return true
    }

    companion object {
        fun saver(motion: Motion) = listSaver<MotionCamera, Any>(
            save = { listOf(it.turn, it.height, it.close) },
            restore = { (turn, height, close) ->
                MotionCamera(motion).apply {
                    this.turn = turn as Double
                    this.height = height as Double
                    closeUp = close as Boolean
                    zoom = if (closeUp) 1.0 else 0.0
                }
            },
        )
    }
}

/** The moving 3D figure on its own. It stops by itself while the app is in the background. */
@Composable
internal fun MotionFigure3D(
    motion: Motion, palette: MotionPalette, playing: Boolean, calm: Boolean, camera: MotionCamera,
    onStep: (Int) -> Unit, onFailure: () -> Unit, modifier: Modifier = Modifier,
) {
    val player = remember(motion) { MotionPlayer(motion) }
    val clock = remember(player) { doubleArrayOf(0.0) }
    val failed by rememberUpdatedState(onFailure)
    var surface by remember { mutableStateOf<MotionSurface?>(null) }
    LaunchedEffect(surface, player, palette, playing, calm, camera) {
        val target = surface ?: return@LaunchedEffect
        withContext(Dispatchers.Default) { player.prepare() }
        var last = withFrameNanos { it }
        while (true) {
            target.show(MotionShot(player, clock[0], camera.turn, camera.height, camera.zoom, palette))
            onStep(player.step(clock[0]))
            if (!playing && !camera.move(0.0)) {
                // Nothing moves until someone turns the figure.
                val seen = listOf(camera.turn, camera.height, camera.close)
                snapshotFlow { listOf(camera.turn, camera.height, camera.close) }.first { it != seen }
                last = withFrameNanos { it }
            }
            val now = withFrameNanos { it }
            val passed = min(.1, (now - last) / 1e9)
            last = now
            if (playing) clock[0] = (clock[0] + passed) % motion.duration
            camera.move(if (calm) 1.0 else passed)
        }
    }
    Box(modifier) {
        AndroidView(
            factory = { context -> MotionSurface(context) { failed() }.also { surface = it } },
            modifier = Modifier.fillMaxSize(),
            onRelease = {
                surface = null
                it.release()
            },
        )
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
 * The flat figure, for phones without OpenGL ES 3.0. It is drawn into a bitmap away from the main thread, so a slow phone shows fewer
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
        modifier.onSizeChanged { pixels = min(MAX_PIXELS, min(it.width, it.height)) },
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
