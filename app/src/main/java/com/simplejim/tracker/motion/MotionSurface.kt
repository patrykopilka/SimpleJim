package com.simplejim.tracker.motion

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.TextureView
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.min

/**
 * Shows the 3D figure. It draws on its own thread, and when a phone cannot keep up it leaves pictures out instead of
 * holding up the screen. [onFailure] is called on the main thread when the phone cannot draw it at all.
 */
internal class MotionSurface(context: Context, private val onFailure: () -> Unit) :
    TextureView(context), TextureView.SurfaceTextureListener {
    private val thread = HandlerThread("ExerciseMotion").apply { start() }
    private val worker = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val waiting = AtomicReference<MotionShot?>()

    // Only used on the drawing thread.
    private var stage: MotionStage? = null
    private var window: SurfaceTexture? = null
    private var size = 0
    private var last: MotionShot? = null
    private var failed = false

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    /** Draws [shot] as soon as the last picture is done. A newer one takes its place if that comes first. */
    fun show(shot: MotionShot) {
        if (waiting.getAndSet(shot) == null) worker.post { waiting.getAndSet(null)?.let(::draw) }
    }

    /** Stops for good. */
    fun release() {
        worker.post {
            window = null
            stage?.release()
            stage = null
        }
        thread.quitSafely()
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) = resize(texture, width, height)
    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = resize(texture, width, height)

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        // TextureView can restore the layer at full view size without a size callback.
        // Reapply the drawing limit after that traversal, including when paused.
        if (visibility == VISIBLE && isAvailable && min(width, height) > MAX_PIXELS) {
            post {
                if (windowVisibility == VISIBLE) surfaceTexture?.let { resize(it, width, height) }
            }
        }
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        // The texture must stay until the drawing thread has let go of it. If that thread has stopped, it already has.
        return !worker.post {
            window = null
            stage?.close()
            texture.release()
        }
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

    private fun resize(texture: SurfaceTexture, width: Int, height: Int) {
        val pixels = min(MAX_PIXELS, min(width, height))
        if (pixels <= 0) return
        texture.setDefaultBufferSize(pixels, pixels)
        worker.post {
            size = pixels
            window = texture
            start()
            last?.let(::draw)
        }
    }

    private fun start() = attempt {
        val ready = stage ?: MotionStage().also { stage = it }
        window?.let(ready::open)
    }

    private fun draw(shot: MotionShot) {
        last = shot
        if (window == null) return
        attempt {
            if (stage?.draw(shot, size) == false) {
                stage?.release()
                stage = null
                start()
                stage?.draw(shot, size)
            }
        }
    }

    private fun attempt(work: () -> Unit) {
        if (failed) return
        try {
            work()
        } catch (e: RuntimeException) {
            Log.w("ExerciseMotion", "Could not draw the 3D figure", e)
            failed = true
            main.post(onFailure)
        }
    }

    private companion object {
        /** Larger pictures are drawn this wide and scaled up, to keep them quick. */
        const val MAX_PIXELS = 1080
    }
}
