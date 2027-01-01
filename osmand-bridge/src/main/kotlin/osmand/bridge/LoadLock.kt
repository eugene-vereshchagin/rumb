package osmand.bridge

import java.io.File
import java.io.RandomAccessFile

/**
 * LWJGL при первом запуске распаковывает свои библиотеки в общую временную папку и может заменить файл, который
 * другая копия программы как раз загружает, — та падает (SIGBUS в загрузчике системы). Поэтому копии загружают
 * их по очереди. Замок снимается и сам — с концом процесса; не вышло взять — загружаем без него.
 */
object LoadLock {
    private const val WAIT_MS = 15_000L

    fun <T> use(dir: File = File(System.getProperty("java.io.tmpdir")), block: () -> T): T {
        val file = File(dir, "rumb-gl-${System.getProperty("user.name").replace(Regex("[^\\p{L}\\p{N}_-]"), "_")}.lock")
        val f = runCatching { RandomAccessFile(file, "rw") }.getOrNull() ?: return block()
        return f.use {
            val end = System.nanoTime() + WAIT_MS * 1_000_000
            while (runCatching { f.channel.tryLock() }.getOrNull() == null && System.nanoTime() < end) Thread.sleep(20)
            block()
        }
    }
}
