package osmand.bridge

import org.lwjgl.BufferUtils
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.CGL.*
import org.lwjgl.opengl.GL
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil.NULL
import org.lwjgl.system.MemoryUtil.memUTF8
import org.lwjgl.system.Platform

/**
 * OpenGL-контекст без видимого окна для ядра OsmAnd, текущий в вызывающем потоке.
 * Linux — EGL на видеокарте ([EglOffscreenContext]); Windows — скрытое окно GLFW (WGL);
 * macOS — CGL без окна (GLFW там работает только в главном потоке).
 * Контекст один на процесс и живёт до выхода (см. [EglOffscreenContext.close]).
 */
object GlContext { // тексты ошибок видит человек на любом языке — они по-английски
    fun create(): AutoCloseable = LoadLock.use {
        when (Platform.get()) {
            Platform.WINDOWS -> createGlfw()
            Platform.MACOSX -> createCgl()
            else -> EglOffscreenContext.create()
        }
    }

    /**
     * Профиль Core: система даёт до OpenGL 4.1 (в старом профиле — только 2.1, ядру мало).
     * Сначала видеокарта, нет её (виртуальная машина) — программная отрисовка системы.
     */
    private fun createCgl(): AutoCloseable {
        val common = intArrayOf(
            kCGLPFAOpenGLProfile, kCGLOGLPVersion_3_2_Core,
            kCGLPFAColorSize, 24, kCGLPFADepthSize, 24, kCGLPFAStencilSize, 8,
            kCGLPFAAllowOfflineRenderers, 0,
        )
        val format = BufferUtils.createPointerBuffer(1)
        val count = IntArray(1)
        val found = listOf(intArrayOf(kCGLPFAAccelerated) + common, common).any { attrs ->
            format.put(0, NULL)
            CGLChoosePixelFormat(attrs, format, count) == 0 && format.get(0) != NULL
        }
        check(found) { "CGL: no suitable OpenGL pixel format" }
        val context = BufferUtils.createPointerBuffer(1)
        var err = CGLCreateContext(format.get(0), NULL, context)
        check(err == 0) { "CGLCreateContext: ${CGLErrorString(err)}" }
        err = CGLSetCurrentContext(context.get(0))
        check(err == 0) { "CGLSetCurrentContext: ${CGLErrorString(err)}" }
        GL.createCapabilities()
        return AutoCloseable { }
    }

    private fun createGlfw(): AutoCloseable {
        check(glfwInit()) { "GLFW: glfwInit failed" }
        glfwDefaultWindowHints()
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        glfwWindowHint(GLFW_DEPTH_BITS, 24)
        glfwWindowHint(GLFW_STENCIL_BITS, 8)
        val window = glfwCreateWindow(16, 16, "rumb-gl", NULL, NULL)
        check(window != NULL) {
            val why = MemoryStack.stackPush().use { st -> st.mallocPointer(1).let { p -> glfwGetError(p); p.get(0).takeIf { it != NULL }?.let(::memUTF8) } }
            "GLFW: no OpenGL window" + (why?.let { " ($it)" } ?: "")
        }
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        return AutoCloseable { }
    }
}
