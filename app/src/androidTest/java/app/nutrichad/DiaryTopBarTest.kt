package app.nutrichad

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class DiaryTopBarTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()

    @Test fun centersDateAndControlsRegardlessOfSyncAndFontScale() {
        val ctx=rule.activity
        val day=LocalDate.of(2026,12,27)
        val full=day.format(DateTimeFormatter.ofPattern("EE, d MMMM",ctx.resources.configuration.locales[0]))
        val selected=mutableListOf<LocalDate>()
        var calendars=0
        var menus=0
        val connected=mutableStateOf(true)
        val scale=mutableFloatStateOf(1f)
        val palette=Themes(ctx.assets.open("AMOLED.json").bufferedReader().use { it.readText() },
            ctx.assets.open("Gruvbox.json").bufferedReader().use { it.readText() }).let { it.resolve(it.gruvbox) }
        val host=rule.runOnIdle { ComposeView(ctx).also { ctx.setContentView(it) } }
        rule.waitForIdle()
        rule.runOnIdle {
            host.setContent {
                val native=LocalDensity.current
                CompositionLocalProvider(LocalPalette provides palette,
                    LocalDensity provides Density(native.density,scale.floatValue)) {
                    MaterialTheme {
                        Box(Modifier.width(320.dp).testTag("header")) {
                            DiaryTopBar(day,{ selected.add(it) },{ calendars++ },leading={
                                if(connected.value) Box(Modifier.size(42.dp),contentAlignment=Alignment.Center) {
                                    Image(painterResource(R.drawable.intervals_gray),"Offline fixture",
                                        Modifier.size(24.dp))
                                }
                            },trailing={
                                HeaderButton("⋯",description=ctx.getString(R.string.day_menu)) { menus++ }
                            })
                        }
                    }
                }
            }
        }
        val prev=rule.onNodeWithContentDescription(ctx.getString(R.string.prev_day))
        val next=rule.onNodeWithContentDescription(ctx.getString(R.string.next_day))
        val menu=rule.onNodeWithContentDescription(ctx.getString(R.string.day_menu))
        val date=rule.onNodeWithText(full)
        val sync=rule.onNodeWithContentDescription("Offline fixture")
        for(font in listOf(1f,1.15f,1.6f)) {
            for(hasSync in listOf(true,false)) {
                rule.runOnIdle { scale.floatValue=font; connected.value=hasSync }
                rule.waitForIdle()
                val header=rule.onNodeWithTag("header").getUnclippedBoundsInRoot()
                val a=prev.assertIsDisplayed().getUnclippedBoundsInRoot()
                val b=date.assertIsDisplayed().getUnclippedBoundsInRoot()
                val c=next.assertIsDisplayed().getUnclippedBoundsInRoot()
                val d=menu.assertIsDisplayed().getUnclippedBoundsInRoot()
                val centerX=(header.left+header.right).value/2
                val centerY=(header.top+header.bottom).value/2
                assertEquals(centerX,(a.left+c.right).value/2,1f)
                assertEquals(centerX,(b.left+b.right).value/2,1f)
                assertTrue(a.right<=b.left && b.right<=c.left && c.right<=d.left)
                for(bounds in listOf(a,b,c,d)) {
                    assertEquals(centerY,(bounds.top+bounds.bottom).value/2,1f)
                    assertTrue((bounds.right-bounds.left).value>=41f)
                    assertTrue((bounds.bottom-bounds.top).value>=41f)
                }
                if(hasSync) {
                    val icon=sync.assertIsDisplayed().getUnclippedBoundsInRoot()
                    assertEquals(centerY,(icon.top+icon.bottom).value/2,1f)
                    assertTrue(icon.right<=a.left)
                    assertEquals(9f,(icon.left-header.left).value,1f)
                } else sync.assertDoesNotExist()
            }
        }
        prev.assertHasClickAction().performClick()
        next.assertHasClickAction().performClick()
        date.assertHasClickAction().performClick()
        menu.assertHasClickAction().performClick()
        rule.runOnIdle {
            assertEquals(listOf(day.minusDays(1),day.plusDays(1)),selected)
            assertEquals(1,calendars)
            assertEquals(1,menus)
        }
    }
}
