package com.github.trunone.gearslipdesktop.desktop

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.github.trunone.gearslipdesktop.GearslipLog
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Draws two virtual displays side by side into one Surface (the projection input Surface).
 *
 * Each virtual display renders into its own [SurfaceTexture] here; both textures are drawn into
 * the left and right halves of the output, so the car receives one 1024x600 picture holding two
 * independent displays. Runs on its own thread with its own EGL context.
 */
class SplitDisplayCompositor {
    private val log = GearslipLog.tagged("desktop")

    private val thread = HandlerThread("gearslip-split").apply { start() }
    private val handler = Handler(thread.looper)

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private var posLoc = -1
    private var coordLoc = -1
    private var transformLoc = -1
    private var samplerLoc = -1

    private val textureIds = IntArray(2)
    private val textures = arrayOfNulls<SurfaceTexture>(2)
    private val surfaces = arrayOfNulls<Surface>(2)
    private val transforms = Array(2) { FloatArray(16) }
    private val fresh = BooleanArray(2)
    private val ready = BooleanArray(2)
    private var outWidth = 0
    private var outHeight = 0
    private var leftWidth = 0
    private var rightWidth = 0
    private var frameGapNs = 1_000_000_000L / 30
    private var lastDrawNs = 0L
    private var drawPending = false

    @Volatile private var released = false

    /** Left display's output surface; valid once [start] returns true. */
    val leftSurface: Surface? get() = surfaces[0]

    /** Right display's output surface; valid once [start] returns true. */
    val rightSurface: Surface? get() = surfaces[1]

    val leftDisplayWidth: Int get() = leftWidth
    val rightDisplayWidth: Int get() = rightWidth

    private val drawRunnable = Runnable {
        drawPending = false
        draw()
    }

    /** Sets up EGL and the two output surfaces on the GL thread. False if the GPU refuses. */
    fun start(output: Surface, width: Int, height: Int, frameRate: Int): Boolean {
        val done = CountDownLatch(1)
        var ok = false
        handler.post {
            if (!released) {
                ok = runCatching { setUp(output, width, height, frameRate) }
                    .onFailure { log.e("split: could not set up the compositor", it) }
                    .isSuccess
            }
            done.countDown()
        }
        val finished = runCatching { done.await(3, TimeUnit.SECONDS) }.getOrDefault(false)
        if (!finished || !ok) {
            release()
            return false
        }
        return true
    }

    private fun setUp(output: Surface, width: Int, height: Int, frameRate: Int) {
        check(width >= 2 && height > 0) { "bad split frame size ${width}x$height" }
        outWidth = width
        outHeight = height
        leftWidth = width / 2
        rightWidth = width - leftWidth
        frameGapNs = 1_000_000_000L / frameRate.coerceIn(1, 120)

        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize failed" }
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val attributes = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE,
        )
        check(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) && count[0] > 0) {
            "no EGL config"
        }
        context = EGL14.eglCreateContext(
            display, configs[0], EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
        )
        eglSurface = EGL14.eglCreateWindowSurface(display, configs[0], output, intArrayOf(EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) { "eglMakeCurrent failed" }

        program = link(VERTEX, FRAGMENT)
        posLoc = GLES20.glGetAttribLocation(program, "aPosition")
        coordLoc = GLES20.glGetAttribLocation(program, "aCoord")
        transformLoc = GLES20.glGetUniformLocation(program, "uTransform")
        samplerLoc = GLES20.glGetUniformLocation(program, "sTexture")

        GLES20.glGenTextures(2, textureIds, 0)
        val widths = intArrayOf(leftWidth, rightWidth)
        for (i in 0..1) {
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureIds[i])
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            val texture = SurfaceTexture(textureIds[i]).apply {
                setDefaultBufferSize(widths[i], outHeight)
                setOnFrameAvailableListener({ onFrame(i) }, handler)
            }
            textures[i] = texture
            surfaces[i] = Surface(texture)
        }
        log.i("split: compositing ${leftWidth}+${rightWidth}x$outHeight at up to $frameRate fps")
    }

    private fun onFrame(side: Int) {
        if (released) return
        fresh[side] = true
        scheduleDraw()
    }

    private fun scheduleDraw() {
        if (released || drawPending) return
        val now = System.nanoTime()
        val due = if (lastDrawNs == 0L) now else lastDrawNs + frameGapNs
        val delayMs = if (now >= due) 0L else (due - now) / 1_000_000L + 1L
        drawPending = true
        handler.postDelayed(drawRunnable, delayMs)
    }

    private fun draw() {
        if (released) return
        for (i in 0..1) {
            if (!fresh[i]) continue
            fresh[i] = false
            val texture = textures[i] ?: continue
            val updated = runCatching {
                texture.updateTexImage()
                texture.getTransformMatrix(transforms[i])
            }
            if (updated.isSuccess) {
                ready[i] = true
            } else {
                log.w("split: side $i had no picture to take: ${updated.exceptionOrNull()}")
            }
        }
        if (!ready[0] && !ready[1]) return

        val now = System.nanoTime()
        GLES20.glViewport(0, 0, outWidth, outHeight)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)
        GLES20.glEnableVertexAttribArray(posLoc)
        GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 0, QUAD)
        GLES20.glEnableVertexAttribArray(coordLoc)
        GLES20.glVertexAttribPointer(coordLoc, 2, GLES20.GL_FLOAT, false, 0, COORDS)
        GLES20.glUniform1i(samplerLoc, 0)
        if (ready[0]) drawSide(0, 0, leftWidth)
        if (ready[1]) drawSide(1, leftWidth, rightWidth)
        EGLExt.eglPresentationTimeANDROID(display, eglSurface, now)
        if (!EGL14.eglSwapBuffers(display, eglSurface)) {
            log.w("split: eglSwapBuffers failed: ${EGL14.eglGetError()}")
        }
        lastDrawNs = now
    }

    private fun drawSide(side: Int, x: Int, width: Int) {
        GLES20.glViewport(x, 0, width, outHeight)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureIds[side])
        GLES20.glUniformMatrix4fv(transformLoc, 1, false, transforms[side], 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    /** Frees the GL context and both input surfaces; safe to call more than once. */
    fun release() {
        if (released) return
        released = true
        handler.post {
            handler.removeCallbacks(drawRunnable)
            for (i in 0..1) {
                runCatching { textures[i]?.setOnFrameAvailableListener(null) }
                runCatching { textures[i]?.release() }
                runCatching { surfaces[i]?.release() }
                textures[i] = null
                surfaces[i] = null
            }
            if (program != 0) runCatching { GLES20.glDeleteProgram(program) }
            program = 0
            if (textureIds[0] != 0 || textureIds[1] != 0) {
                runCatching { GLES20.glDeleteTextures(2, textureIds, 0) }
                textureIds.fill(0)
            }
            if (display != EGL14.EGL_NO_DISPLAY) {
                runCatching { EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT) }
                if (eglSurface != EGL14.EGL_NO_SURFACE) runCatching { EGL14.eglDestroySurface(display, eglSurface) }
                if (context != EGL14.EGL_NO_CONTEXT) runCatching { EGL14.eglDestroyContext(display, context) }
                runCatching { EGL14.eglTerminate(display) }
            }
            display = EGL14.EGL_NO_DISPLAY
            context = EGL14.EGL_NO_CONTEXT
            eglSurface = EGL14.EGL_NO_SURFACE
            runCatching { thread.quitSafely() }
        }
    }

    private fun link(vertex: String, fragment: String): Int {
        fun compile(type: Int, source: String): Int = GLES20.glCreateShader(type).also {
            GLES20.glShaderSource(it, source)
            GLES20.glCompileShader(it)
            val status = IntArray(1)
            GLES20.glGetShaderiv(it, GLES20.GL_COMPILE_STATUS, status, 0)
            check(status[0] != 0) { "shader: ${GLES20.glGetShaderInfoLog(it)}" }
        }
        return GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, compile(GLES20.GL_VERTEX_SHADER, vertex))
            GLES20.glAttachShader(it, compile(GLES20.GL_FRAGMENT_SHADER, fragment))
            GLES20.glLinkProgram(it)
            val status = IntArray(1)
            GLES20.glGetProgramiv(it, GLES20.GL_LINK_STATUS, status, 0)
            check(status[0] != 0) { "program: ${GLES20.glGetProgramInfoLog(it)}" }
        }
    }

    private companion object {
        const val EGL_RECORDABLE_ANDROID = 0x3142

        val QUAD = floats(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        val COORDS = floats(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)

        fun floats(vararg values: Float) = ByteBuffer.allocateDirect(values.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(values); position(0) }

        const val VERTEX = """
            attribute vec4 aPosition;
            attribute vec4 aCoord;
            uniform mat4 uTransform;
            varying vec2 vCoord;
            void main() {
                gl_Position = aPosition;
                vCoord = (uTransform * aCoord).xy;
            }
        """

        const val FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vCoord;
            uniform samplerExternalOES sTexture;
            void main() {
                gl_FragColor = texture2D(sTexture, vCoord);
            }
        """
    }
}
