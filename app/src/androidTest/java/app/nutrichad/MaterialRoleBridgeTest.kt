package app.nutrichad

import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test

class MaterialRoleBridgeTest {
    @Test fun oldThemesMatchAcrossAllMaterialFieldsAndJsonCanOverrideEveryField() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        fun file(s:String)=ctx.assets.open("$s.json").bufferedReader().use { it.readText() }
        val themes=Themes(file("AMOLED"),file("Gruvbox"))
        for(name in listOf("AMOLED","Gruvbox","Minimal","Polar")) {
            val p=themes.resolve(file(name))
            val old=darkColorScheme(primary=p[Role.a],onPrimary=p[Role.ink],background=p[Role.bg],
                surface=p[Role.dialog],onSurface=p[Role.dialogText],onSurfaceVariant=p[Role.dim],error=p[Role.danger])
            val m=p.asMaterialScheme()
            assertEquals(old.primary,m.primary)
            assertEquals(old.onPrimary,m.onPrimary)
            assertEquals(old.primaryContainer,m.primaryContainer)
            assertEquals(old.onPrimaryContainer,m.onPrimaryContainer)
            assertEquals(old.inversePrimary,m.inversePrimary)
            assertEquals(old.secondary,m.secondary)
            assertEquals(old.onSecondary,m.onSecondary)
            assertEquals(old.secondaryContainer,m.secondaryContainer)
            assertEquals(old.onSecondaryContainer,m.onSecondaryContainer)
            assertEquals(old.tertiary,m.tertiary)
            assertEquals(old.onTertiary,m.onTertiary)
            assertEquals(old.tertiaryContainer,m.tertiaryContainer)
            assertEquals(old.onTertiaryContainer,m.onTertiaryContainer)
            assertEquals(old.background,m.background)
            assertEquals(old.onBackground,m.onBackground)
            assertEquals(old.surface,m.surface)
            assertEquals(old.onSurface,m.onSurface)
            assertEquals(old.surfaceVariant,m.surfaceVariant)
            assertEquals(old.onSurfaceVariant,m.onSurfaceVariant)
            assertEquals(old.surfaceTint,m.surfaceTint)
            assertEquals(old.inverseSurface,m.inverseSurface)
            assertEquals(old.inverseOnSurface,m.inverseOnSurface)
            assertEquals(old.error,m.error)
            assertEquals(old.onError,m.onError)
            assertEquals(old.errorContainer,m.errorContainer)
            assertEquals(old.onErrorContainer,m.onErrorContainer)
            assertEquals(old.outline,m.outline)
            assertEquals(old.outlineVariant,m.outlineVariant)
            assertEquals(old.scrim,m.scrim)
            assertEquals(old.surfaceBright,m.surfaceBright)
            assertEquals(old.surfaceContainer,m.surfaceContainer)
            assertEquals(old.surfaceContainerHigh,m.surfaceContainerHigh)
            assertEquals(old.surfaceContainerHighest,m.surfaceContainerHighest)
            assertEquals(old.surfaceContainerLow,m.surfaceContainerLow)
            assertEquals(old.surfaceContainerLowest,m.surfaceContainerLowest)
            assertEquals(old.surfaceDim,m.surfaceDim)
        }
        // Two deliberately distinct swatches; use the same manual base for both.
        for((rgb,expected) in listOf("#117F99" to Color(0xff117f99), "#7D295A" to Color(0xff7d295a))) {
            val keys=Role.entries.filter { it.name.startsWith("material") }
            val overrides=keys.joinToString(",") { "\"${it.name}\":\"$rgb\"" }
            val p=themes.resolve("""{"format":"nutrichad.theme","version":1,"name":"Probe","base":"black","colors":{$overrides}}""")
            val m=p.asMaterialScheme()
            assertEquals(expected,m.primary)
            assertEquals(expected,m.onPrimary)
            assertEquals(expected,m.primaryContainer)
            assertEquals(expected,m.onPrimaryContainer)
            assertEquals(expected,m.inversePrimary)
            assertEquals(expected,m.secondary)
            assertEquals(expected,m.onSecondary)
            assertEquals(expected,m.secondaryContainer)
            assertEquals(expected,m.onSecondaryContainer)
            assertEquals(expected,m.tertiary)
            assertEquals(expected,m.onTertiary)
            assertEquals(expected,m.tertiaryContainer)
            assertEquals(expected,m.onTertiaryContainer)
            assertEquals(expected,m.background)
            assertEquals(expected,m.onBackground)
            assertEquals(expected,m.surface)
            assertEquals(expected,m.onSurface)
            assertEquals(expected,m.surfaceVariant)
            assertEquals(expected,m.onSurfaceVariant)
            assertEquals(expected,m.surfaceTint)
            assertEquals(expected,m.inverseSurface)
            assertEquals(expected,m.inverseOnSurface)
            assertEquals(expected,m.error)
            assertEquals(expected,m.onError)
            assertEquals(expected,m.errorContainer)
            assertEquals(expected,m.onErrorContainer)
            assertEquals(expected,m.outline)
            assertEquals(expected,m.outlineVariant)
            assertEquals(expected,m.scrim)
            assertEquals(expected,m.surfaceBright)
            assertEquals(expected,m.surfaceContainer)
            assertEquals(expected,m.surfaceContainerHigh)
            assertEquals(expected,m.surfaceContainerHighest)
            assertEquals(expected,m.surfaceContainerLow)
            assertEquals(expected,m.surfaceContainerLowest)
            assertEquals(expected,m.surfaceDim)
        }
    }
}
