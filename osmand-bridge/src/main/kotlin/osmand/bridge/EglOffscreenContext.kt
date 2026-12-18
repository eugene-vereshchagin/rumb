package osmand.bridge

import org.lwjgl.BufferUtils
import org.lwjgl.PointerBuffer
import org.lwjgl.egl.EGL
import org.lwjgl.egl.EGL10.*
import org.lwjgl.egl.EGL12.EGL_RENDERABLE_TYPE
import org.lwjgl.egl.EGL14.EGL_OPENGL_API
import org.lwjgl.egl.EGL12.eglBindAPI
import org.lwjgl.egl.EGL14.EGL_OPENGL_BIT
import org.lwjgl.egl.EXTDeviceEnumeration.eglQueryDevicesEXT
import org.lwjgl.egl.EXTPlatformBase.eglGetPlatformDisplayEXT
import org.lwjgl.egl.EXTPlatformDevice.EGL_PLATFORM_DEVICE_EXT
import org.lwjgl.opengl.GL

/**
 * OpenGL-контекст без окна (EGL на устройстве — видеокарте), как в утилите eyepiece.
 * Работает и на настоящем экране, и под Xvfb: X-сервер для него не нужен.
 * Только для Linux; для Windows/macOS понадобится другая реализация (WGL/CGL).
 */
class EglOffscreenContext private constructor(
    private val display: Long,
    private val surface: Long,
    private val context: Long,
) : AutoCloseable {

    fun makeCurrent() {
        check(eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent: ${eglGetError()}" }
    }

    /**
     * Ничего не делает. Контекст один на процесс и живёт до выхода: рабочие потоки ядра OsmAnd
     * продолжают им пользоваться, и любые eglMakeCurrent(NO_CONTEXT)/eglDestroyContext/eglTerminate
     * после releaseRendering роняют драйвер NVIDIA (SIGSEGV в libnvidia-eglcore, проверено).
     */
    override fun close() {}

    companion object {
        /** Создаёт контекст и делает его текущим в вызывающем потоке. */
        fun create(): EglOffscreenContext {
            val devices = PointerBuffer.allocateDirect(16)
            val count = BufferUtils.createIntBuffer(1)
            check(eglQueryDevicesEXT(devices, count) && count[0] > 0) { "EGL: нет устройств" }
            val display = eglGetPlatformDisplayEXT(EGL_PLATFORM_DEVICE_EXT, devices[0], null as IntArray?)
            check(display != EGL_NO_DISPLAY) { "EGL: нет дисплея" }
            val major = IntArray(1)
            val minor = IntArray(1)
            check(eglInitialize(display, major, minor)) { "eglInitialize: ${eglGetError()}" }
            EGL.createDisplayCapabilities(display, major[0], minor[0])

            val attrs = intArrayOf(
                EGL_SURFACE_TYPE, EGL_PBUFFER_BIT,
                EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
                EGL_DEPTH_SIZE, 24, EGL_STENCIL_SIZE, 8,
                EGL_RENDERABLE_TYPE, EGL_OPENGL_BIT,
                EGL_NONE,
            )
            val configs = PointerBuffer.allocateDirect(1)
            val n = IntArray(1)
            check(eglChooseConfig(display, attrs, configs, n) && n[0] > 0) { "eglChooseConfig: ${eglGetError()}" }
            val config = configs[0]
            // Рисуем в свой framebuffer, поверхность нужна только формально
            val surface = eglCreatePbufferSurface(display, config, intArrayOf(EGL_WIDTH, 16, EGL_HEIGHT, 16, EGL_NONE))
            check(surface != EGL_NO_SURFACE) { "eglCreatePbufferSurface: ${eglGetError()}" }
            check(eglBindAPI(EGL_OPENGL_API)) { "eglBindAPI" }
            val context = eglCreateContext(display, config, EGL_NO_CONTEXT, null as IntArray?)
            check(context != EGL_NO_CONTEXT) { "eglCreateContext: ${eglGetError()}" }
            val ctx = EglOffscreenContext(display, surface, context)
            ctx.makeCurrent()
            GL.createCapabilities()
            return ctx
        }
    }
}
