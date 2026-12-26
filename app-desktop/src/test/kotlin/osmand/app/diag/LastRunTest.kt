package osmand.app.diag

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LastRunTest {
    private val dir = createTempDirectory("last-run").toFile()
    private fun log(text: String) = File(dir, "rumb.log").apply { writeText(text) }

    @Test fun `обычный выход`() = assertFalse(LastRun.cutShort(log("00:52:36 I/app: запуск\n00:53:37 I/app: выход\n")))

    @Test fun `оборвался`() = assertTrue(LastRun.cutShort(log("00:54:20 I/app: запуск\n00:54:39 I/map: рельеф, не выход\n")))

    @Test fun `важен последний запуск в файле`() = assertTrue(LastRun.cutShort(log("1 I/app: запуск\n2 I/app: выход\n3 I/app: запуск\n4 I/ui: x\n")))

    @Test fun `первый запуск`() = assertFalse(LastRun.cutShort(File(dir, "нет.log")))
}
