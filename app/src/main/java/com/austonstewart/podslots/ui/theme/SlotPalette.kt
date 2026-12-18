package com.austonstewart.podslots.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Pastel palette for Slot card backgrounds. Index 0 = theme default surface.
 */
object SlotPalette {

    val colors: List<Color?> = listOf(
        null,                       // 0: theme default
        Color(0xFFD7F0E5),          // 1 mint
        Color(0xFFFCEFC5),          // 2 butter
        Color(0xFFFFE3D3),          // 3 peach
        Color(0xFFFBDDE6),          // 4 rose
        Color(0xFFD7E9FA),          // 5 sky
        Color(0xFFDDE1F9),          // 6 periwinkle
        Color(0xFFEBDFF5),          // 7 lilac
        Color(0xFFE5EFDC),          // 8 sage
        Color(0xFFF3E8D8),          // 9 sand
    )

    val DEFAULT = 0

    /** Card background for a slot; null = use the theme's card color. */
    fun color(index: Int): Color? = colors.getOrNull(index)

    /** Label for accessibility/content descriptions. */
    fun label(index: Int): String = when (index) {
        0 -> "Default"
        1 -> "Mint"
        2 -> "Butter"
        3 -> "Peach"
        4 -> "Rose"
        5 -> "Sky"
        6 -> "Periwinkle"
        7 -> "Lilac"
        8 -> "Sage"
        9 -> "Sand"
        else -> "Custom"
    }
}
