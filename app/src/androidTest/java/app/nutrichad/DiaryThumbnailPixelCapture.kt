package app.nutrichad

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

class DiaryThumbnailPixelCapture {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()

    @Test fun wholeDisplayRoundsOnlyTheText() {
        for((raw,expected) in listOf("0.49" to "0","0.50" to "1","0.51" to "1","1.49" to "1","1.50" to "2","1.51" to "2")) {
            val p=Product("boundary",raw,Portion(100*SCALE,"г"),Nutrients(number(raw),null,null,null))
            val item=Item(p)
            check(diaryWhole(item.value(0))==expected)
            check(item.value(0)?.compareTo(raw.toBigDecimal())==0 && p.nutrients.values()[0]==number(raw))
            check(diaryWhole(item.value(1))=="—")
        }
        check(diaryWhole(java.math.BigDecimal.ZERO)=="0")
    }

    @Test fun mixedRowsKeepNamesNumbersAndPhotosAligned() {
        val app=rule.activity.application as NutriApp
        val id="layout-test-photo".toByteArray().digest()
        val file=app.store.temp(id)
        val names=listOf("Rice","Rice\nwith beans","Rice\nwith beans\nand egg")
        val nutrients=listOf(
            Nutrients(number("1024"),number("705.6"),number("30"),number("90")),
            Nutrients(number("932"),number("13"),number("8"),number("188")),
            Nutrients(number("1234"),null,number("21"),number("183"))
        )
        val expectedMetrics=listOf(listOf("706","30","90","1024"),listOf("13","8","188","932"),
            listOf("—","21","183","1234"))
        val fontScale=mutableFloatStateOf(1f)
        fun checkInline(at:String) {
            val namesOfColumns=listOf("P","F","C","k")
            val anchors=namesOfColumns.map { title ->
                val h=rule.onNode(hasText(title) and hasAnyAncestor(hasTestTag("header")),
                    useUnmergedTree=true).getUnclippedBoundsInRoot()
                (h.left+h.right)/2
            }
            var numberFont:androidx.compose.ui.unit.TextUnit?=null
            for(i in names.indices) {
                val row=hasAnyAncestor(hasTestTag("row$i"))
                val amount=if(i==1) "1000" else "100"
                val metadata=rule.onNode(hasText("12:34 · $amount g") and row,useUnmergedTree=true)
                val details=mutableListOf<TextLayoutResult>()
                metadata.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(details) }
                val painted=details.single()
                check(painted.layoutInput.style.fontSize==12.sp) { "Time or amount font changed: $at row $i" }
                var previousRight:androidx.compose.ui.unit.Dp?=null
                var footerBottom=metadata.getUnclippedBoundsInRoot().bottom
                for(k in namesOfColumns.indices) {
                    val label=rule.onNode(hasTestTag("diaryNutrientLabel$k") and row,useUnmergedTree=true)
                    val value=rule.onNode(hasTestTag("diaryNutrientValue$k") and row,useUnmergedTree=true)
                    label.assertTextEquals(namesOfColumns[k]); value.assertTextEquals(expectedMetrics[i][k])
                    val l=label.getUnclippedBoundsInRoot()
                    val v=value.getUnclippedBoundsInRoot()
                    check(l.right<=v.left+0.5.dp && l.bottom>v.top && l.top<v.bottom) {
                        "Label is not beside its value: $at $i/$k: $l vs $v"
                    }
                    if(k==0) {
                        val d=metadata.getUnclippedBoundsInRoot()
                        // Only the last painted line can meet the baseline-aligned P label.
                        val paintedEnd=painted.getLineRight(painted.lineCount-1)/painted.size.width.coerceAtLeast(1)
                        check(d.left+(d.right-d.left)*paintedEnd<=l.left+0.5.dp) { "Time or amount overlaps P: $at row $i" }
                    }
                    check(previousRight?.let { it<=l.left+0.5.dp } != false) {
                        "Previous value overlaps this label: $at $i/$k"
                    }
                    check(abs((((v.left+v.right)/2)-anchors[k]).value)<1.5f) { "Moved column: $at $i/$k" }
                    val layouts=mutableListOf<TextLayoutResult>()
                    value.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                    val numberLayout=layouts.single()
                    val expectedLength=expectedMetrics[i][k].length
                    val lastGlyph=numberLayout.getBoundingBox(expectedLength-1)
                    if(at=="320dp with photos" && i==0 && k==0) {
                        rule.waitForIdle()
                        val view=value.fetchSemanticsNode().boundsInWindow
                        val labelView=label.fetchSemanticsNode().boundsInWindow
                        val run=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
                        app.openFileOutput("stock-320.png",0).use { run.uiAutomation.takeScreenshot()
                            .compress(Bitmap.CompressFormat.PNG,100,it) }
                        app.openFileOutput("stock-320.txt",0).bufferedWriter().use {
                            it.write("value=$view label=$labelView size=${numberLayout.size} constraints=${numberLayout.layoutInput.constraints}" +
                                " font=${numberLayout.layoutInput.style.fontSize} widthOverflow=${numberLayout.didOverflowWidth}" +
                                " last=$lastGlyph display=${app.resources.displayMetrics}")
                        }
                    }
                    check(numberLayout.lineCount==1 && numberLayout.getLineEnd(0)==expectedLength &&
                        lastGlyph.right<=numberLayout.size.width+1f) {
                        "Clipped value: $at $i/$k (last glyph right=${lastGlyph.right}, " +
                            "box width=${numberLayout.size.width}, end=${numberLayout.getLineEnd(0)})"
                    }
                    val font=numberLayout.layoutInput.style.fontSize
                    check(numberFont==null || numberFont==font) { "Number density varied with value: $at $i/$k" }
                    numberFont=font
                    previousRight=v.right
                    footerBottom=maxOf(footerBottom,v.bottom)
                }
                val card=rule.onNodeWithTag("row$i",useUnmergedTree=true).getUnclippedBoundsInRoot()
                check(abs((card.bottom-diaryGap-footerBottom-diaryContentInset).value)<1.5f) {
                    "Footer is not aligned to the bottom content inset: $at row $i"
                }
            }
        }
        val width=mutableStateOf(320)
        val showPhotos=mutableStateOf(true)
        val limitTitle=mutableStateOf(false)
        val photo=Bitmap.createBitmap(8,8,Bitmap.Config.ARGB_8888)
        file.outputStream().use { photo.compress(Bitmap.CompressFormat.PNG,100,it) }
        photo.recycle()
        try {
            rule.runOnUiThread {
                rule.activity.setContent {
                    val density=LocalDensity.current.density
                    CompositionLocalProvider(LocalPalette provides Palette(Role.values().associateWith { Color.Gray }),
                        LocalDensity provides Density(density,fontScale.floatValue)) {
                        Column(Modifier.width(width.value.dp)) {
                            Box(Modifier.fillMaxWidth().testTag("header")) {
                                DiaryCells(null,photoColumn=showPhotos.value) {}
                            }
                            names.forEachIndexed { index,name ->
                                val p=Product("row$index",name,Portion((if(index==1) 1000 else 100)*SCALE,"г"),nutrients[index],if(index==1 || !showPhotos.value) null else id)
                                Box(Modifier.fillMaxWidth().testTag("row$index")) {
                                    DiaryLine(Item(p),"12:34",{},{},{},photoColumn=showPhotos.value,limitTitle=limitTitle.value)
                                }
                            }
                        }
                    }
                }
            }
            val expected=if(rule.activity.resources.configuration.screenHeightDp>=700) 48 else 40
            for(w in listOf(320,360)) {
                rule.runOnIdle { width.value=w }
                fun inRow(index:Int,m:SemanticsMatcher)=m and hasAnyAncestor(hasTestTag("row$index"))
                val photoMatcher=hasContentDescription(app.getString(R.string.photo))
                rule.waitUntil(10000) { rule.onAllNodes(photoMatcher,useUnmergedTree=true).fetchSemanticsNodes().size==2 }
                var start:Float?=null
                var kcalCenterX:Float?=null
                val headerK=rule.onNode(hasText("k") and hasAnyAncestor(hasTestTag("header")),
                    useUnmergedTree=true).getUnclippedBoundsInRoot()
                val headerCenter=(headerK.left+headerK.right)/2
                checkInline("${w}dp with photos")
                for((i,name) in names.withIndex()) {
                    fun bounds(m:SemanticsMatcher)=rule.onNode(inRow(i,m),useUnmergedTree=true).getUnclippedBoundsInRoot()
                    val title=bounds(hasText(name))
                    val menu=bounds(hasTestTag("diaryOverflowGlyph"))
                    val kcal=bounds(hasTestTag("diaryNutrientValue3"))
                    val protein=bounds(hasTestTag("diaryNutrientValue0"))
                    check(protein.right<=kcal.left) { "Protein overlaps kcal at ${w}dp: $protein / $kcal" }
                    val proteinCenter=(protein.top+protein.bottom)/2
                    val kcalCenter=(kcal.top+kcal.bottom)/2
                    check(abs((proteinCenter-kcalCenter).value)<1.5f) {
                        "Nutrition values are not vertically centered together at ${w}dp: $protein / $kcal"
                    }
                    check((protein.bottom-protein.top).value<24f && (kcal.bottom-kcal.top).value<24f) {
                        "Nutrition values occupy more than one line at ${w}dp"
                    }
                    val row=rule.onNodeWithTag("row$i",useUnmergedTree=true).getUnclippedBoundsInRoot()
                    check(abs((start ?: title.left.value)-title.left.value)<1)
                    check(abs((kcalCenterX ?: ((kcal.left+kcal.right)/2).value)-((kcal.left+kcal.right)/2).value)<1)
                    check(abs((headerCenter-((kcal.left+kcal.right)/2)).value)<1.5f)
                    check(abs((row.right-menu.right-diaryContentInset).value)<1)
                    check(abs((row.top+diaryContentInset-menu.top).value)<1)
                    check(abs((title.top-menu.top).value)<1)
                    start=title.left.value
                    kcalCenterX=((kcal.left+kcal.right)/2).value
                    check(title.right<=menu.left && kcal.right<=menu.left && kcal.bottom<=row.bottom)
                    if(i==1) {
                        rule.onNode(inRow(i,photoMatcher),useUnmergedTree=true).assertDoesNotExist()
                        rule.onNode(inRow(i,hasTestTag("diaryPhotoPlaceholder")),useUnmergedTree=true).assertIsDisplayed()
                    } else {
                        rule.onNode(inRow(i,hasTestTag("diaryPhotoPlaceholder")),useUnmergedTree=true).assertDoesNotExist()
                        val pic=bounds(photoMatcher)
                        check(abs((pic.right-pic.left).value-expected)<1 && abs((pic.bottom-pic.top).value-expected)<1)
                        check(abs((pic.left-row.left-diaryContentInset).value)<1)
                        check(abs((pic.top-row.top-diaryContentInset).value)<1 && pic.right<=title.left)
                        check(row.bottom-diaryGap-pic.bottom>=diaryContentInset-0.5.dp)
                    }
                }
            }
            val name=rule.onNodeWithText(names.first(),useUnmergedTree=true)
            val withGutter=name.getUnclippedBoundsInRoot().left.value
            rule.runOnIdle { showPhotos.value=false }
            rule.onAllNodesWithContentDescription(app.getString(R.string.photo),useUnmergedTree=true).assertCountEquals(0)
            rule.onAllNodesWithTag("diaryPhotoPlaceholder",useUnmergedTree=true).assertCountEquals(0)
            checkInline("360dp without photos")
            rule.runOnIdle { width.value=320; fontScale.floatValue=1.15f }
            checkInline("320dp, scaled font, without photos")
            rule.runOnIdle { showPhotos.value=true }
            checkInline("320dp, scaled font, with photos")
            rule.runOnIdle { showPhotos.value=false; width.value=360; fontScale.floatValue=1f }
            val withoutGutter=name.getUnclippedBoundsInRoot().left.value
            check(abs(withGutter-withoutGutter-(expected-4))<1)
            rule.runOnIdle { showPhotos.value=true }
            check(abs(name.getUnclippedBoundsInRoot().left.value-withGutter)<1)
            fun lineCount(title:String):Int {
                val layouts=mutableListOf<TextLayoutResult>()
                rule.onNodeWithText(title,useUnmergedTree=true)
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                return layouts.single().lineCount
            }
            check(lineCount(names.last())==3)
            rule.runOnIdle { limitTitle.value=true }
            check(lineCount(names.last())==2)
            check(lineCount(names.first())==1)
            rule.runOnIdle { limitTitle.value=false }
            check(lineCount(names.last())==3)
        } finally { file.delete() }
    }
}
