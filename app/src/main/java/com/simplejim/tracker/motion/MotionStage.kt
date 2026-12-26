package com.simplejim.tracker.motion

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import kotlin.math.PI
import kotlin.math.cos

/**
 * An OpenGL ES 3.0 connection with the 3D figure drawn on it. Everything here must be called on one thread. It throws
 * an exception when the phone cannot do it.
 */
internal class MotionStage(smoothEdges: Boolean = true) {
    private val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val config: EGLConfig
    private val context: EGLContext
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var painter: MotionPainter? = null

    init {
        val version = IntArray(2)
        check(display != EGL14.EGL_NO_DISPLAY && EGL14.eglInitialize(display, version, 0, version, 1)) { "No graphics" }
        config = checkNotNull((if (smoothEdges) choose(samples = 4) else null) ?: choose(samples = 0)) { "No OpenGL ES 3.0" }
        context = EGL14.eglCreateContext(
            display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0,
        )
        check(context != EGL14.EGL_NO_CONTEXT) { "No OpenGL ES 3.0: ${EGL14.eglGetError()}" }
    }

    private fun choose(samples: Int): EGLConfig? {
        val wanted = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, OPENGL_ES3, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, 16, EGL14.EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL14.EGL_SAMPLES, samples,
            EGL14.EGL_NONE,
        )
        val found = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        return if (EGL14.eglChooseConfig(display, wanted, 0, found, 0, 1, count, 0) && count[0] > 0) found[0] else null
    }

    /** Draws on [window] from now on: a surface texture. */
    fun open(window: Any) {
        // A window takes only one surface at a time, so the old one has to go first.
        close()
        use(EGL14.eglCreateWindowSurface(display, config, window, intArrayOf(EGL14.EGL_NONE), 0))
    }

    /** Draws out of sight from now on, for tests. */
    fun openHidden(size: Int) = use(
        EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, size, EGL14.EGL_HEIGHT, size, EGL14.EGL_NONE), 0),
    )

    private fun use(next: EGLSurface?) {
        check(next != null && next != EGL14.EGL_NO_SURFACE) { "No surface: ${EGL14.eglGetError()}" }
        surface = next
        check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "Cannot draw: ${EGL14.eglGetError()}" }
        if (painter == null) painter = MotionPainter()
    }

    /** Draws [shot], [size] pixels wide and high. False when the phone has thrown everything away, as after sleeping. */
    fun draw(shot: MotionShot, size: Int): Boolean {
        val painter = painter
        if (painter == null || surface == EGL14.EGL_NO_SURFACE) return true
        painter.draw(shot, size)
        return EGL14.eglSwapBuffers(display, surface) || EGL14.eglGetError() != EGL14.EGL_CONTEXT_LOST
    }

    /** Lets go of the surface, but keeps everything else for the next one. */
    fun close() {
        if (surface == EGL14.EGL_NO_SURFACE) return
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, surface)
        surface = EGL14.EGL_NO_SURFACE
    }

    fun release() {
        close()
        EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
        EGL14.eglTerminate(display)
    }

    private companion object {
        /** EGL_OPENGL_ES3_BIT_KHR. */
        const val OPENGL_ES3 = 0x40
    }
}

/** Sends the numbers of a [MotionScene] to the graphics chip and draws them. */
private class MotionPainter {
    private val scene = MotionScene()
    private val floor = Program(FLOOR_POINTS, FLOOR_COLORS)
    private val solids = Program(SOLID_POINTS, SOLID_COLORS)
    private val muscles = Program(MUSCLE_POINTS, MUSCLE_COLORS)
    private val shapes = IntArray(4).also { GLES30.glGenVertexArrays(4, it, 0) }
    private val buffers = IntArray(7).also { GLES30.glGenBuffers(7, it, 0) }
    private val textures = IntArray(2).also { GLES30.glGenTextures(2, it, 0) }

    /**
     * The rows of the muscles that wrap round the body. They get a finer mesh, so that their outline is round, and a table
     * of their own. In the big one their rows are empty, so nothing is drawn there.
     */
    private val broad = List(Lifter.MUSCLE_COUNT) { it }.filter { STRIPS[it % STRIPS.size].broad }
    private val empty = FloatArray(Lifter.NET)
    private val nets = floats(scene.nets.size)
    private val broadNets = floats(broad.size * Lifter.NET)
    private var corners = floats(0)
    private var order = ints(0)
    private var orderSent = -1

    init {
        patch(MUSCLES, ACROSS, buffers[0], buffers[1])
        patch(BROAD, ACROSS_BROAD, buffers[5], buffers[6])

        GLES30.glBindVertexArray(shapes[SOLIDS])
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, buffers[2])
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, buffers[3])
        attribute(0, 3, MeshBuilder.CORNER, 0)
        attribute(1, 3, MeshBuilder.CORNER, 3)
        attribute(2, 1, MeshBuilder.CORNER, 6)

        GLES30.glBindVertexArray(shapes[FLOOR])
        val square = floatArrayOf(-1f, -1f, 0f, 1f, -1f, 0f, 1f, 1f, 0f, -1f, -1f, 0f, 1f, 1f, 0f, -1f, 1f, 0f)
        fill(GLES30.GL_ARRAY_BUFFER, buffers[4], floats(square.size).put(square), GLES30.GL_STATIC_DRAW)
        attribute(0, 3, 0, 0)
        GLES30.glBindVertexArray(0)

        // The nets are read by place, never blended, so every chip with OpenGL ES 3.0 can use them.
        for ((texture, rows) in textures.zip(listOf(Lifter.MUSCLE_COUNT, broad.size))) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA32F, Lifter.WIDE, rows, 0, GLES30.GL_RGBA, GLES30.GL_FLOAT, null,
            )
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        }
        val problem = GLES30.glGetError()
        check(problem == GLES30.GL_NO_ERROR) { "Could not set up the 3D figure: $problem" }
    }

    /** One smooth patch, used for every muscle: [ALONG] pieces long and [across] wide. */
    private fun patch(shape: Int, across: Int, points: Int, triangles: Int) {
        val patch = floats((ALONG + 1) * (across + 1) * 2)
        for (i in 0..ALONG) for (j in 0..across) {
            patch.put(i / ALONG.toFloat()).put((.5 - .5 * cos(j / across.toDouble() * PI)).toFloat())
        }
        val places = ints(ALONG * across * 6)
        for (i in 0 until ALONG) for (j in 0 until across) {
            val a = i * (across + 1) + j
            val b = a + across + 1
            for (p in intArrayOf(a, b, b + 1, a, b + 1, a + 1)) places.put(p)
        }
        GLES30.glBindVertexArray(shapes[shape])
        fill(GLES30.GL_ARRAY_BUFFER, points, patch, GLES30.GL_STATIC_DRAW)
        attribute(0, 2, 0, 0)
        fill(GLES30.GL_ELEMENT_ARRAY_BUFFER, triangles, places, GLES30.GL_STATIC_DRAW)
    }

    fun draw(shot: MotionShot, size: Int) {
        scene.set(shot)
        val pixel = (scene.across / size).toFloat()
        val palette = shot.palette
        GLES30.glViewport(0, 0, size, size)
        GLES30.glClearColor(palette.panel[0], palette.panel[1], palette.panel[2], 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        scene.floor?.let { drawFloor(it, palette) }
        drawSolids(palette, pixel)
        drawMuscles(palette, pixel)
        GLES30.glBindVertexArray(0)
    }

    private fun drawFloor(place: Vec, palette: MotionPalette) {
        floor.use()
        GLES30.glDepthMask(false)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFuncSeparate(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA, GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        val middle = place.x.toFloat()
        val wide = place.y.toFloat()
        val deep = place.z.toFloat()
        GLES30.glUniformMatrix4fv(floor["view"], 1, false, scene.floorView, 0)
        GLES30.glUniformMatrix4fv(
            floor["lay"], 1, false, floatArrayOf(wide, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, deep, 0f, middle, 0f, 0f, 1f), 0,
        )
        GLES30.glUniform2f(floor["size"], wide, deep)
        GLES30.glUniform2f(floor["mid"], middle, 0f)
        GLES30.glUniform4fv(floor["line"], MotionScene.SHADOWS, scene.shadowLines, 0)
        GLES30.glUniform2fv(floor["soft"], MotionScene.SHADOWS, scene.shadowSizes, 0)
        GLES30.glUniform3fv(floor["ground"], 1, palette.tone, Material.Floor.ordinal * 3)
        GLES30.glUniform3fv(floor["shadow"], 1, palette.deep, Material.Floor.ordinal * 3)
        GLES30.glBindVertexArray(shapes[FLOOR])
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDepthMask(true)
    }

    private fun drawSolids(palette: MotionPalette, pixel: Float) {
        solids.use(palette, pixel)
        val mesh = scene.mesh
        if (corners.capacity() < mesh.size) corners = floats(mesh.corners.size)
        corners.clear()
        corners.put(mesh.corners, 0, mesh.size)
        GLES30.glBindVertexArray(shapes[SOLIDS])
        fill(GLES30.GL_ARRAY_BUFFER, buffers[2], corners, GLES30.GL_STREAM_DRAW)
        if (orderSent != mesh.version) {
            if (order.capacity() < mesh.written) order = ints(mesh.order.size)
            order.clear()
            order.put(mesh.order, 0, mesh.written)
            fill(GLES30.GL_ELEMENT_ARRAY_BUFFER, buffers[3], order, GLES30.GL_DYNAMIC_DRAW)
            orderSent = mesh.version
        }
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, mesh.count, GLES30.GL_UNSIGNED_INT, 0)
    }

    private fun drawMuscles(palette: MotionPalette, pixel: Float) {
        muscles.use(palette, pixel)
        nets.clear()
        nets.put(scene.nets)
        broadNets.clear()
        for (row in broad) {
            broadNets.put(scene.nets, row * Lifter.NET, Lifter.NET)
            nets.position(row * Lifter.NET)
            nets.put(empty)
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glUniform1i(muscles["net"], 0)
        drawNets(nets, textures[0], shapes[MUSCLES], ACROSS, Lifter.MUSCLE_COUNT)
        drawNets(broadNets, textures[1], shapes[BROAD], ACROSS_BROAD, broad.size)
    }

    private fun drawNets(data: FloatBuffer, texture: Int, shape: Int, across: Int, count: Int) {
        data.rewind()
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, Lifter.WIDE, count, GLES30.GL_RGBA, GLES30.GL_FLOAT, data)
        GLES30.glBindVertexArray(shape)
        GLES30.glDrawElementsInstanced(GLES30.GL_TRIANGLES, ALONG * across * 6, GLES30.GL_UNSIGNED_INT, 0, count)
    }

    private fun Program.use(palette: MotionPalette, pixel: Float) {
        use()
        GLES30.glUniform1f(this["pixel"], pixel)
        GLES30.glUniformMatrix4fv(this["view"], 1, false, scene.view, 0)
        GLES30.glUniformMatrix3fv(this["turn"], 1, false, scene.turn, 0)
        GLES30.glUniform3fv(this["tone"], palette.tone.size / 3, palette.tone, 0)
        GLES30.glUniform3fv(this["deep"], palette.deep.size / 3, palette.deep, 0)
        GLES30.glUniform3fv(this["high"], palette.high.size / 3, palette.high, 0)
    }

    private fun attribute(place: Int, numbers: Int, stride: Int, offset: Int) {
        GLES30.glEnableVertexAttribArray(place)
        GLES30.glVertexAttribPointer(place, numbers, GLES30.GL_FLOAT, false, stride * 4, offset * 4)
    }

    private fun fill(target: Int, buffer: Int, data: FloatBuffer, usage: Int) {
        data.flip()
        GLES30.glBindBuffer(target, buffer)
        GLES30.glBufferData(target, data.limit() * 4, data, usage)
    }

    private fun fill(target: Int, buffer: Int, data: IntBuffer, usage: Int) {
        data.flip()
        GLES30.glBindBuffer(target, buffer)
        GLES30.glBufferData(target, data.limit() * 4, data, usage)
    }

    private companion object {
        const val MUSCLES = 0
        const val SOLIDS = 1
        const val FLOOR = 2
        const val BROAD = 3
        const val ALONG = 24
        const val ACROSS = 12
        const val ACROSS_BROAD = 24

        fun floats(size: Int): FloatBuffer = ByteBuffer.allocateDirect(size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fun ints(size: Int): IntBuffer = ByteBuffer.allocateDirect(size * 4).order(ByteOrder.nativeOrder()).asIntBuffer()
    }
}

private class Program(points: String, colors: String) {
    private val id = GLES30.glCreateProgram()
    private val places = HashMap<String, Int>()

    init {
        for ((kind, text) in listOf(GLES30.GL_VERTEX_SHADER to points, GLES30.GL_FRAGMENT_SHADER to colors)) {
            val shader = GLES30.glCreateShader(kind)
            GLES30.glShaderSource(shader, text)
            GLES30.glCompileShader(shader)
            val done = IntArray(1)
            GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, done, 0)
            check(done[0] != 0) { "The 3D figure cannot be drawn: ${GLES30.glGetShaderInfoLog(shader)}" }
            GLES30.glAttachShader(id, shader)
            GLES30.glDeleteShader(shader)
        }
        GLES30.glLinkProgram(id)
        val done = IntArray(1)
        GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, done, 0)
        check(done[0] != 0) { "The 3D figure cannot be drawn: ${GLES30.glGetProgramInfoLog(id)}" }
    }

    fun use() = GLES30.glUseProgram(id)
    operator fun get(name: String) = places.getOrPut(name) { GLES30.glGetUniformLocation(id, name) }
}
