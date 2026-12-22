package osmand.app.ui

import androidx.compose.ui.awt.ComposeWindow
import org.lwjgl.PointerBuffer
import org.lwjgl.system.MemoryStack
import org.lwjgl.util.nfd.NFDFilterItem
import org.lwjgl.util.nfd.NFDOpenDialogArgs
import org.lwjgl.util.nfd.NFDPickFolderArgs
import org.lwjgl.util.nfd.NFDSaveDialogArgs
import org.lwjgl.util.nfd.NFDWindowHandle
import org.lwjgl.util.nfd.NativeFileDialog.*
import osmand.model.log.Log

/** Окна выбора файлов Windows (NFD). Вызов ждёт ответа — не из потока интерфейса; null — отмена. */
internal object WindowsDialogs {
    fun folder(): String? = show { stack, out ->
        NFD_PickFolder_With(out, NFDPickFolderArgs.calloc(stack).parentWindow(::owner))
    }

    fun openFile(filter: String): String? = show { stack, out ->
        NFD_OpenDialog_With(out, NFDOpenDialogArgs.calloc(stack).filterList(filters(stack, filter)).parentWindow(::owner))
    }

    fun saveFile(name: String, filter: String): String? = show { stack, out ->
        NFD_SaveDialog_With(out, NFDSaveDialogArgs.calloc(stack).filterList(filters(stack, filter))
            .defaultName(stack.UTF8(name)).parentWindow(::owner))
    }

    /** «*.gpx *.GPX *.plt» → «gpx,plt»: Windows регистр не различает. */
    internal fun extensions(filter: String): String =
        filter.split(' ').map { it.substringAfterLast('.').lowercase() }.filter { it.isNotEmpty() }.distinct().joinToString(",")

    private fun filters(stack: MemoryStack, filter: String): NFDFilterItem.Buffer {
        val ext = extensions(filter)
        val items = NFDFilterItem.calloc(1, stack)
        items[0].name(stack.UTF8(ext.uppercase().replace(",", ", "))).spec(stack.UTF8(ext))
        return items
    }

    /** Окно приложения — владелец: диалог поверх него, а не позади. */
    private fun owner(h: NFDWindowHandle) {
        val w = java.awt.Window.getWindows().filterIsInstance<ComposeWindow>().firstOrNull { it.isShowing } ?: return
        h.type(NFD_WINDOW_HANDLE_TYPE_WINDOWS.toLong()).handle(w.windowHandle)
    }

    private fun show(dialog: (MemoryStack, PointerBuffer) -> Int): String? {
        if (NFD_Init() != NFD_OKAY) {
            Log.e("app", "окно выбора файлов: ${NFD_GetError()}")
            return null
        }
        try {
            MemoryStack.stackPush().use { stack ->
                val out = stack.mallocPointer(1)
                return when (dialog(stack, out)) {
                    NFD_OKAY -> out.getStringUTF8(0).also { NFD_FreePath(out.get(0)) }
                    NFD_CANCEL -> null
                    else -> { Log.e("app", "окно выбора файлов: ${NFD_GetError()}"); null }
                }
            }
        } finally {
            NFD_Quit()
        }
    }
}
