package com.aistudiomobile.app

import android.view.Display
import android.view.Window
import kotlin.math.abs

internal fun preferred60Hz(current: Display.Mode, supported: Array<Display.Mode>): Float {
    // Panels reporting 59.94 Hz are also nominally 60 Hz. Never switch resolution.
    val closest = supported.filter {
        it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight
    }.minByOrNull { abs(it.refreshRate - 60f) }
    return closest?.refreshRate?.takeIf { abs(it - 60f) <= 0.1f } ?: 0f
}

@Suppress("DEPRECATION") // WindowManager.defaultDisplay also works before the decor is attached.
internal fun Window.applyRefreshPreference() {
    val screen = decorView.display ?: windowManager.defaultDisplay
    val rate = preferred60Hz(screen.mode, screen.supportedModes)
    val params = attributes
    if (params.preferredRefreshRate != rate) {
        params.preferredRefreshRate = rate
        attributes = params
    }
}
