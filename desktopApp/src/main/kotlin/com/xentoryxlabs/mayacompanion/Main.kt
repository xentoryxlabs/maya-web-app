package com.xentoryxlabs.mayacompanion

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState

fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = "Maya", icon = androidx.compose.ui.graphics.vector.rememberVectorPainter(MayaMark), state = rememberWindowState(size = DpSize(1280.dp, 820.dp))) {
        CompanionApp(web = false)
    }
}
