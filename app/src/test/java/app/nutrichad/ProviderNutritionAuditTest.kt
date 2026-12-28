package app.nutrichad

import java.time.LocalDate
import java.util.Locale
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ProviderNutritionAuditTest {
    private val session=buildJsonObject {}
    private val date=LocalDate.parse("2026-03-04")
    private fun search(row:String)=foodRows(Json.parseToJsonElement(row)).single()
    private fun api(body:String)=FatSecret(details={_,_ -> "<recipe><id>19</id><title>Fixture</title>$body</recipe>" }) {_,_,_ ->
        buildJsonObject { put("foodId",19) }
    }
    private fun detail(body:String)=api(body).detail(session,19,"fixture",Locale.US)
    @Test fun allSupportedImplicitFieldsSurviveLookupSerializationAndExportAtHalfPortion() {
        // Synthetic examples of the adapter contract, not a provider capture.
        val keys=listOf("energy","protein","fat","carbohydrate","alcohol","fiber","sugar","salt","sodium",
            "saturatedFat",null,"potassium","calcium","magnesium","iron","vitaminD","vitaminC","vitaminB12","caffeine")
        val fields=keys.mapIndexedNotNull { i,k -> k?.let { "<${it}PerPortion>${i*2}</${it}PerPortion>" } }.joinToString("")
        val remote=api("<gramsPerPortion>100</gramsPerPortion>"+fields)
            .search(session,"01234567",Locale.US).single()
        val p=requireNotNull(remote.product).copy(id="fixture")
        assertEquals(listOf("01234567"),p.codes)
        val item=Item(p,Portion(50*SCALE,"г"))
        item.validate()
        val restored=Json.decodeFromString(Item.serializer(),Json.encodeToString(Item.serializer(),item))
        val row=Batch("b",date.toString(),0,"UTC",0,"${date}T12:00:00Z") to Entry("e","b",0,restored)
        val payload=Json.parseToJsonElement(encodeCompactDay(date,listOf(row).iterator(),false)).jsonObject
        val cells=payload.getValue("days").jsonObject.getValue(date.toString()).jsonObject
            .getValue("rows").jsonArray.single().jsonArray
        val extras=cells.last().jsonObject
        keys.forEachIndexed { index,k ->
            val amount=restored.value(index)
            if(k==null) {
                assertNull(amount)
                assertFalse(extras.containsKey(aiNutrientKeys[index]))
            } else {
                assertEquals(index.toDouble(),requireNotNull(amount).toDouble(),0.0)
                val cell=if(index<4) cells[4+index] else extras.getValue(aiNutrientKeys[index])
                assertEquals(index.toDouble(),cell.jsonPrimitive.double,0.0)
            }
        }
    }

    @Test fun extrasOnlyAndZeroAreNotDiscardedOrInferredFromNames() {
        val zero=search("""{"title":"Tablet","ironPerPortion":0}""")
        assertEquals(0L,zero.product!!.nutrients.extras[14])
        assertTrue(zero.product!!.nutrients.values().all { it==null })
        assertNull(search("""{"title":"Iron 10 mg","ironPercent":20}""").product)
        val qualified=detail("<ironPerPortion unit='mg'>7.4</ironPerPortion><vitaminB12PerPortion unit='µg'>0.6</vitaminB12PerPortion>")
        assertEquals(mapOf(14 to number("7.4"),17 to number("0.6")),qualified.product!!.nutrients.extras)
        val uncertain=detail("<energyPerPortion>10</energyPerPortion><ironPerPortion unit='%'>50</ironPerPortion>"+
            "<vitaminDPerPortion unit='IU'>80</vitaminDPerPortion><calciumPerPortion><percent>5</percent></calciumPerPortion>")
        assertTrue(uncertain.product!!.nutrients.extras.isEmpty())
    }

    @Test fun enrichOnlyForMatchingIdentityAndExplicitBasisAndDetailZeroWins() {
        val hit=search("""{"id":19,"title":"Fixture","gramsPerPortion":100,"sugarPerPortion":5,"ironPerPortion":4}""")
        val same=detail("<gramsPerPortion>100</gramsPerPortion><ironPerPortion>0</ironPerPortion><vitaminCPerPortion>1</vitaminCPerPortion>")
        assertEquals(mapOf(6 to 5*SCALE,14 to 0L,16 to SCALE),hit.resolvedWith(same).nutrients.extras)
        assertFalse(hit.resolvedWith(same.copy(remoteId=20)).nutrients.extras.containsKey(6))
        val changed=detail("<gramsPerPortion>80</gramsPerPortion><vitaminCPerPortion>1</vitaminCPerPortion>")
        assertFalse(hit.resolvedWith(changed).nutrients.extras.containsKey(6))
        val noBasis=search("""{"id":19,"title":"Fixture","ironPerPortion":4}""")
        assertFalse(noBasis.resolvedWith(detail("<vitaminCPerPortion>1</vitaminCPerPortion>")).nutrients.extras.containsKey(14))
    }
}
