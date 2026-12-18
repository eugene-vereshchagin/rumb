package net.osmand.core.jni;

/**
 * Картинка ядра (SkImage) из пикселей. В Android-сборке ядра это SwigUtilities.createSkImageARGB888With;
 * в сборке standalone класс-обёртки нет, а нативная функция есть — вызываем её сами.
 * Пиксели: RGBA по байту, с premultiplied alpha (как Bitmap.ARGB_8888 в Android).
 */
public final class SkImages {
    private SkImages() {}

    public static SingleSkImage fromRgbaPremul(long width, long height, byte[] pixels) {
        long ptr = OsmAndCoreJNI.SwigUtilities_createSkImageARGB888With(width, height, pixels);
        return ptr == 0 ? null : new SingleSkImage(ptr, true);
    }
}
