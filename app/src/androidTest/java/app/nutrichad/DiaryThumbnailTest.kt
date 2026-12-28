package app.nutrichad

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

class DiaryThumbnailTest {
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
        val n=Nutrients(number("1024"),number("705.6"),number("30"),number("90"))
        val width=mutableStateOf(320)
        val showPhotos=mutableStateOf(true)
        val limitTitle=mutableStateOf(false)
        val photo=Bitmap.createBitmap(8,8,Bitmap.Config.ARGB_8888)
        file.outputStream().use { photo.compress(Bitmap.CompressFormat.PNG,100,it) }
        photo.recycle()
        try {
            rule.runOnUiThread {
                rule.activity.setContent {
                    CompositionLocalProvider(LocalPalette provides Palette(Role.values().associateWith { Color.Gray })) {
                        Column(Modifier.width(width.value.dp)) {
                            Box(Modifier.fillMaxWidth().testTag("header")) {
                                DiaryCells(null,photoColumn=showPhotos.value) {}
                            }
                            names.forEachIndexed { index,name ->
                                val p=Product("row$index",name,Portion(100*SCALE,"г"),n,if(index==1 || !showPhotos.value) null else id)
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
                for((i,name) in names.withIndex()) {
                    fun bounds(m:SemanticsMatcher)=rule.onNode(inRow(i,m),useUnmergedTree=true).getUnclippedBoundsInRoot()
                    val title=bounds(hasText(name))
                    val menu=bounds(hasTestTag("diaryOverflowGlyph"))
                    val kcal=bounds(hasTestTag("diaryNutrientValue3") and hasText("1024"))
                    val calorieLabel=bounds(hasTestTag("diaryNutrientLabel3") and hasText("k"))
                    val labelAbove=calorieLabel.bottom<=kcal.top+0.5.dp
                    val labelBeside=calorieLabel.right<=kcal.left
                    check(labelAbove || labelBeside) { "Calorie label overlaps its value at ${w}dp" }
                    val protein=bounds(hasText("706"))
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
