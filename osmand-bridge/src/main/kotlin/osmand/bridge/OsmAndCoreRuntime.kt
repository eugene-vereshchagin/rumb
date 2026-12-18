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

    fun defaultCoreDir(): File = File(System.getProperty("osmand.coreDir") ?: "third_party/osmand-core/linux-x64")
    fun defaultMapsDir(): File = File(System.getProperty("osmand.mapsDir") ?: "maps")

    /** Папка стилей OsmAnd: свойство `osmand.stylesDir` или `styles` рядом с ядром (в установленном приложении). */
    fun defaultStylesDir(): File? =
        (System.getProperty("osmand.stylesDir")?.let(::File) ?: File(defaultCoreDir(), "styles")).takeIf { it.isDirectory }
}
