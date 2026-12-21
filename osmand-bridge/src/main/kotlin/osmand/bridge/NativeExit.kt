package osmand.bridge

import org.lwjgl.system.JNI
import org.lwjgl.system.Library
import org.lwjgl.system.Platform

/**
 * Немедленный выход из процесса.
 *
 * И System.exit, и Runtime.halt в HotSpot заканчиваются вызовом C-функции exit(), которая
 * запускает деструкторы библиотек. Деструкторы ядра OsmAnd и драйвера NVIDIA (EGL) при этом
 * падают (SIGSEGV), пока рабочие потоки ядра ещё живы. Поэтому на Linux вызываем _exit():
 * без деструкторов. Всё, что нужно сохранить, сохраняется до вызова.
 */
object NativeExit {
    fun now(code: Int = 0): Nothing {
        System.out.flush()
        System.err.flush()
        if (Platform.get() == Platform.LINUX) {
            try {
                val libc = Library.loadNative(NativeExit::class.java, "org.lwjgl", "libc.so.6")
                JNI.invokeV(code, libc.getFunctionAddress("_exit"))
            } catch (_: Throwable) {
            }
        }
        if (Platform.get() == Platform.WINDOWS) {
            // TerminateProcess(текущий процесс) — тоже без деструкторов DLL
            try {
                val k32 = Library.loadNative(NativeExit::class.java, "org.lwjgl", "kernel32")
                JNI.invokePI(-1L, code, k32.getFunctionAddress("TerminateProcess"))
            } catch (_: Throwable) {
            }
        }
        Runtime.getRuntime().halt(code)
        error("unreachable")
    }
}
