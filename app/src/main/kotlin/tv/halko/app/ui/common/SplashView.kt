// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import android.view.Choreographer
import android.view.SurfaceHolder
import android.view.SurfaceView
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * The TV launch screen's moving picture: the clouds, the logo lighting up and the fade into Home ([SplashPainter]).
 *
 * It has a surface and a thread of its own. Home is built on the main thread underneath, which on a slow box keeps that
 * thread busy for seconds at a time; anything moving there would stop with it.
 *
 * The surface sits over the window, so nothing shows until its first frame is drawn. [still]: the system's animations
 * are off, so it shows one frame and goes without a fade.
 */
@SuppressLint("ViewConstructor")
internal class SplashView(context: Context, private val still: Boolean) : SurfaceView(context), SurfaceHolder.Callback {
    private val worker = HandlerThread("LaunchScreen", Process.THREAD_PRIORITY_URGENT_DISPLAY).apply { start() }
    private val handler = Handler(worker.looper)
    private val painter = SplashPainter(context)

    /** Held while drawing, so the surface is never taken away in the middle of a frame. */
    private val drawing = Any()
    private var live = false // guarded by [drawing]
    private var drawn = false // guarded by [drawing]
    private var closed = false // guarded by [drawing]: nothing more is drawn, whatever surface comes

    /** Set once, by [leave]: the fade has been asked for. */
    @Volatile private var onGone: (() -> Unit)? = null
    private val gone = AtomicBoolean(false)

    // Only on the worker.
    private var startNanos = 0L
    private var fadeStartNanos = 0L

    init {
        setZOrderOnTop(true)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        isFocusable = false
        // A 4K window needs no 4K clouds: the display scales a smaller picture up for nothing.
        val screen = resources.displayMetrics
        if (screen.widthPixels > MAX_WIDTH) holder.setFixedSize(MAX_WIDTH, MAX_WIDTH * screen.heightPixels / screen.widthPixels)
        holder.addCallback(this)
        // Off the worker, which is already drawing the logo: the clouds fade in when they are ready.
        thread(name = "LaunchClouds", priority = Thread.NORM_PRIORITY - 1) {
            runCatching { painter.makeClouds() }.onFailure(::skipped)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        synchronized(drawing) { live = true }
        val scale = if (this.width > 0) width.toFloat() / this.width else 1f
        handler.post {
            runCatching { painter.resize(width, height, resources.displayMetrics.density * scale) }.onFailure(::skipped)
            Choreographer.getInstance().removeFrameCallback(frame)
            Choreographer.getInstance().postFrameCallback(frame)
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        synchronized(drawing) {
            live = false
            drawn = false
        }
        // Nothing can be drawn any more, so there is no fade to wait for.
        finish()
    }

    /** Whether this is what the viewer sees. If it isn't by now it never will be: Home must not show and be covered again. */
    fun coversHome(): Boolean = synchronized(drawing) {
        if (!drawn) closed = true
        live && drawn
    }

    /** Fades out, then calls [then] on the main thread, once; straight away if nothing is being drawn. */
    fun leave(then: () -> Unit) {
        onGone = then
        if (still || !coversHome()) finish()
    }

    /** Stops for good. */
    fun stop() {
        synchronized(drawing) { closed = true }
        worker.quitSafely()
    }

    /** The launch screen is decoration: what can't be drawn is left out, and never stops Halko from starting. */
    private fun skipped(e: Throwable) {
        Log.w("LaunchScreen", "left out: ${e.javaClass.simpleName}")
    }

    private fun finish() {
        val then = onGone ?: return
        if (gone.compareAndSet(false, true)) Handler(context.mainLooper).post(then)
    }

    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (startNanos == 0L) startNanos = frameTimeNanos
            if (onGone != null && fadeStartNanos == 0L) fadeStartNanos = frameTimeNanos
            val left = if (fadeStartNanos == 0L) 1f else SplashCloudMaths.fadeOut(frameTimeNanos - fadeStartNanos)
            val cloudsReady = painter.cloudsReady
            val drew = draw(frameTimeNanos - startNanos, left)
            when {
                left <= 0f -> finish()
                !drew -> finish()
                // A still picture is drawn again until its clouds are ready, then left alone.
                !still || !cloudsReady -> Choreographer.getInstance().postFrameCallback(this)
            }
        }
    }

    /** Draws one frame; false when there is no surface to draw on. */
    private fun draw(elapsedNanos: Long, left: Float): Boolean = synchronized(drawing) {
        val surface = holder.surface
        if (!live || closed || !surface.isValid) return false
        try {
            val canvas = surface.lockHardwareCanvas()
            try {
                if (left <= 0f) canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                else painter.draw(canvas, elapsedNanos, left, still)
            } finally {
                surface.unlockCanvasAndPost(canvas)
            }
            drawn = true
            true
        } catch (e: RuntimeException) {
            skipped(e)
            live = false
            false
        }
    }

    private companion object {
        const val MAX_WIDTH = 1920
    }
}
