package org.accesspath.prototype

import androidx.compose.material.MaterialTheme
import androidx.compose.material.lightColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object AccessPathColors {
    val primary = Color(0xFF0E7490)
    val secondary = Color(0xFF0891B2)
    val highlight = Color(0xFF38BDF8)
    val background = Color(0xFFECFEFF)
    val soft = Color(0xFFCFFAFE)
    val card = Color.White
    val text = Color(0xFF164E63)
    val muted = Color(0xFF475569)
    val warning = Color(0xFFB45309)
}

@Composable fun AccessPathTheme(content: @Composable () -> Unit) {
    MaterialTheme(colors = lightColors(
        primary = AccessPathColors.primary,
        secondary = AccessPathColors.secondary,
        background = AccessPathColors.background,
        surface = AccessPathColors.card,
        onPrimary = Color.White,
        onSurface = AccessPathColors.text
    ), content = content)
}
