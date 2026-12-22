package osmand.bridge

import net.osmand.core.jni.CoreResourcesEmbeddedBundle
import net.osmand.core.jni.OsmAndCore
import java.io.File

/** Загрузка нативного ядра OsmAnd (OpenGL) и его ресурсов. Один раз на процесс. */
object OsmAndCoreRuntime {
    @Volatile
    private var bundle: CoreResourcesEmbeddedBundle? = null

    @Synchronized
    fun init(coreDir: File) {
        if (bundle != null) return
        System.load(File(coreDir, System.mapLibraryName("OsmAndCoreWithJNI_standalone")).absolutePath)
        val b = CoreResourcesEmbeddedBundle.loadFromLibrary(
            File(coreDir, System.mapLibraryName("OsmAndCore_ResourcesBundle_shared")).absolutePath
        )
        OsmAndCore.InitializeCore(b)
        bundle = b
        // Выход по сигналу (SIGTERM и т. п.): без деструкторов, см. NativeExit
        Runtime.getRuntime().addShutdownHook(Thread({ NativeExit.now(0) }, "osmand-exit"))
    }

    /** Ресурсы установленного приложения: Compose кладёт туда ядро, стили и значки (см. app-desktop). */
    val appResources: File? get() = System.getProperty("compose.application.resources.dir")?.let(::File)?.takeIf { it.isDirectory }

    /** Папка ядра для этой системы — как в third_party/osmand-core. */
    private val platformDir: String get() {
        val os = System.getProperty("os.name")
        return when {
            os.startsWith("Mac") -> if (System.getProperty("os.arch") == "aarch64") "macos-arm64" else "macos-x64"
            os.startsWith("Windows") -> "windows-x64"
            else -> "linux-x64"
        }
    }

    /** Ядро: свойство `osmand.coreDir` (разработка), иначе — из ресурсов приложения. */
    fun defaultCoreDir(): File = System.getProperty("osmand.coreDir")?.let(::File)
        ?: appResources?.let { File(it, "osmand-core") }?.takeIf { it.isDirectory }
        ?: File("third_party/osmand-core/$platformDir")
    fun defaultMapsDir(): File = File(System.getProperty("osmand.mapsDir") ?: "maps")

    /** Папка стилей OsmAnd: свойство `osmand.stylesDir` или `styles` рядом с ядром (в установленном приложении). */
    fun defaultStylesDir(): File? =
        (System.getProperty("osmand.stylesDir")?.let(::File) ?: appResources?.let { File(it, "styles") }?.takeIf { it.isDirectory }
            ?: File(defaultCoreDir(), "styles")).takeIf { it.isDirectory }
}
