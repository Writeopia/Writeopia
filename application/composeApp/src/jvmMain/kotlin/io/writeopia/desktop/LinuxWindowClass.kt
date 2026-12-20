package io.writeopia.desktop

import java.awt.Toolkit

/**
 * The name of the launcher the .deb installs (`writeopia-Writeopia.desktop`, made by jpackage
 * from the package name and the app name). GNOME and other Linux desktops find a window's
 * launcher, and so its icon and name in the dock, by the window's WM_CLASS. Java makes the
 * WM_CLASS from the main class (`io-writeopia-desktop-MainDesktopKt`), which matches no
 * launcher, so the dock showed a generic icon and the class name.
 */
private const val LINUX_WM_CLASS = "writeopia-Writeopia"

/**
 * Sets the WM_CLASS of the app's windows on Linux. Must run before the first window opens.
 * Needs `--add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED`; without it, nothing changes.
 */
fun setLinuxWindowClass() {
    if (!System.getProperty("os.name").orEmpty().startsWith("Linux")) return

    runCatching {
        val toolkit = Toolkit.getDefaultToolkit()
        val field = toolkit.javaClass.getDeclaredField("awtAppClassName")
        field.isAccessible = true
        field.set(toolkit, LINUX_WM_CLASS)
    }
}
