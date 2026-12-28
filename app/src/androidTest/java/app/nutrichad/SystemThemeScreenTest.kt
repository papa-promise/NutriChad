package app.nutrichad

import android.os.Build
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SystemThemeScreenTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun previewOptInRecreationFallbackAndStaticTheme() {
        val ctx=rule.activity
        val store=(ctx.application as NutriApp).store
        val pref=SystemThemePreference(ctx)
        val before=store.snapshot().settings
        val originalPref=pref.enabled
        fun file(s:String)=ctx.assets.open("$s.json").bufferedReader().use { it.readText() }
        val gruvbox=file("Gruvbox")
        val themes=Themes(file("AMOLED"),gruvbox)
        val base=themes.resolve(gruvbox)
        val system=readSystemTheme(ctx,base.prefersDarkColors())
        fun tr(id:Int)=ctx.getString(id)
        fun tap(id:Int)=rule.onNodeWithText(tr(id)).performScrollTo().performClick()
        fun checkRowColor(label: String,color: Color) {
            val control=rule.onNodeWithText(label)
            control.performScrollTo()
            fun actual():Int {
                val pixels=control.captureToImage().toPixelMap()
                return pixels[pixels.width/10,pixels.height/2].toArgb()
            }
            rule.waitUntil(5000) { actual()==color.toArgb() }
            assertEquals(label,color.toArgb(),actual())
        }
        try {
            pref.enabled=Build.VERSION.SDK_INT<31
            store.apply(before.copy(themes=listOf(gruvbox),active=gruvbox))
            rule.activityRule.scenario.recreate()
            rule.onNodeWithContentDescription(tr(R.string.day_menu)).performClick()
            rule.onNodeWithText(tr(R.string.settings)).performClick()
            tap(R.string.style_menu)
            tap(R.string.theme)
            rule.waitUntil(5000) { rule.onAllNodesWithText("Gruvbox").fetchSemanticsNodes().isNotEmpty() }
            checkRowColor("Gruvbox",base[Role.button])
            if (system==null) {
                rule.onNodeWithText(tr(R.string.material_you)).assertDoesNotExist()
                return
            }
            assertNotEquals(system.getValue(Role.energy).toArgb(),system.getValue(Role.carbs).toArgb())
            checkRowColor(tr(R.string.material_you),base[Role.card])
            tap(R.string.material_you)
            rule.onNodeWithText(tr(R.string.apply_theme)).assertExists()
            rule.onNodeWithText(tr(R.string.cancel)).performClick()
            assertFalse(pref.enabled)
            tap(R.string.material_you)
            rule.onNodeWithText(tr(R.string.apply_theme)).performClick()
            assertTrue(pref.enabled)
            checkRowColor(tr(R.string.material_you),system.getValue(Role.button))
            assertEquals(gruvbox,store.snapshot().settings.active)
            rule.activityRule.scenario.recreate()
            checkRowColor(tr(R.string.material_you),system.getValue(Role.button))
            // A regular preset restores its original color and persists the opt-out.
            rule.onNodeWithText("Gruvbox").performScrollTo().performClick()
            rule.onNodeWithText(tr(R.string.apply_theme)).performClick()
            rule.waitUntil(5000) { !pref.enabled }
            checkRowColor("Gruvbox",base[Role.button])
        } finally {
            store.apply(before)
            pref.enabled=originalPref
        }
    }

    @Test fun paletteMappingStaysInJsonAndKeepsThemeOwnedArtwork() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        fun file(s:String)=ctx.assets.open("$s.json").bufferedReader().use { it.readText() }
        val themes=Themes(file("AMOLED"),file("Gruvbox"))
        val source=file("Polar")
        val before=themes.resolve(source)
        assertTrue(before.prefersDarkColors())
        val light="""{"format":"nutrichad.theme","version":1,"name":"Light fixture","base":"black","colors":{"bg":"#F9F9F9","text":"#171717"}}"""
        assertFalse(themes.resolve(light).prefersDarkColors())
        assertEquals(source,themes.withSystemRoles(source,null))
        for (primary in listOf(Color(0xff8ad4c4),Color(0xffecbee8))) {
            val scheme=darkColorScheme(primary=primary)
            val roles=systemRoles(scheme,Color(0xffaed5f6))
            val resolved=themes.resolve(themes.withSystemRoles(source,roles))
            for ((role,color) in roles) assertEquals(role.name,color.toArgb(),resolved[role].toArgb())
            assertEquals(primary.toArgb(),resolved[Role.button].toArgb())
            assertEquals(scheme.onPrimary.toArgb(),resolved[Role.buttonText].toArgb())
            assertEquals(scheme.secondary.toArgb(),resolved[Role.protein].toArgb())
            assertEquals(scheme.tertiary.toArgb(),resolved[Role.fat].toArgb())
            assertEquals(Color(0xffaed5f6).toArgb(),resolved[Role.carbs].toArgb())
            assertEquals(scheme.onSurfaceVariant.toArgb(),resolved[Role.portion].toArgb())
            assertEquals(scheme.primary.toArgb(),resolved.asMaterialScheme().primary.toArgb())
            assertEquals(scheme.surfaceContainerHigh.toArgb(),resolved.asMaterialScheme().surfaceContainerHigh.toArgb())
            assertEquals(before[Role.shadow],resolved[Role.shadow])
            for(role in Role.entries.filter { it.name.startsWith("illustration") }) assertEquals(before[role],resolved[role])
        }
    }
}
