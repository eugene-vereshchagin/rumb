package osmand.bridge

import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.system.MemoryUtil.NULL
import org.lwjgl.system.Platform

/**
 * OpenGL-контекст без видимого окна для ядра OsmAnd, текущий в вызывающем потоке.
 * Linux — EGL на видеокарте ([EglOffscreenContext]); Windows — скрытое окно GLFW (WGL).
 * Контекст один на процесс и живёт до выхода (см. [EglOffscreenContext.close]).
 */
object GlContext {
    fun create(): AutoCloseable =
        if (Platform.get() == Platform.WINDOWS) createGlfw() else EglOffscreenContext.create()

    private fun createGlfw(): AutoCloseable {
        check(glfwInit()) { "GLFW: не запустился" }
        glfwDefaultWindowHints()
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        glfwWindowHint(GLFW_DEPTH_BITS, 24)
        glfwWindowHint(GLFW_STENCIL_BITS, 8)
        val window = glfwCreateWindow(16, 16, "rumb-gl", NULL, NULL)
        check(window != NULL) { "GLFW: нет окна OpenGL" }
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        return AutoCloseable { }
    }
}
