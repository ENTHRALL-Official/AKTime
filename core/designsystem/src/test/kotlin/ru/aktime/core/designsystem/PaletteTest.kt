package ru.aktime.core.designsystem

import org.junit.Assert.*
import org.junit.Test
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

class PaletteTest {
    @Test fun onlyAccentHasHue() {
        for (dark in listOf(false,true)) for (contrast in listOf(false,true)) {
            for ((light,night) in accents.values) {
                val c = neutralScheme(dark, false, contrast, if (dark) night else light)
                val neutral = listOf(c.background,c.surface,c.onSurface,c.onSurfaceVariant,c.primaryContainer,
                    c.secondaryContainer,c.surfaceVariant,c.surfaceContainerHighest,c.surfaceContainerLowest,
                    c.surfaceContainerLow,c.surfaceContainer,c.surfaceContainerHigh,c.outline,c.outlineVariant)
                neutral.forEach { assertTrue(it.red == it.green && it.green == it.blue) }
                for ((ink,paper) in listOf(c.onPrimary to c.primary, c.primary to c.surfaceContainerHigh,
                    c.onSurfaceVariant to c.surface, c.onSurface to c.background)) {
                    val a = ink.luminance()
                    val b = paper.luminance()
                    assertTrue("contrast for $ink / $paper", (maxOf(a,b)+.05f)/(minOf(a,b)+.05f) >= 4.5f)
                }
            }
        }
        assertEquals(Color.Black,neutralScheme(true,true,false,Color.White).background)
    }
}
