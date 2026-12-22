package app.nutrichad

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class PortionUnitsTest {
    private val food=Product("test","Snack",Portion(SCALE,"порц."),
        Nutrients(160*SCALE,SCALE,7*SCALE,25*SCALE,mapOf(18 to 6*SCALE)),
        last=Portion(40*SCALE,"г",number("0.025")))
    private fun AmountDraft.item(p:Product=food)=Item(p,requireNotNull(portion())).also { it.validate() }

    @Test fun namedPortionManualChangeAndRoundTripAcrossRestart() {
        val initial=AmountDraft.open(food,food.last,true)
        assertEquals("40",initial.text)
        val one=initial.select("порц.")
        assertEquals("1",one.text)
        assertEquals(160.0,one.item().value(0)!!.toDouble(),0.0)
        val two=one.typed("2")
        val oz=two.select("oz")
        assertEquals("2.821917",oz.text)
        val saved=Json.decodeFromString<Item>(Json.encodeToString(oz.item()))
        var draft=AmountDraft.open(saved.snapshot,saved.portion,false)
        assertEquals("oz",draft.unit)
        repeat(100) { draft=draft.select("г").select("lb").select("mg").select("kg").select("oz") }
        assertEquals("80",draft.select("г").text)
        assertEquals("2",draft.select("порц.").text)
        assertEquals(listOf(320.0,2.0,14.0,50.0,12.0),listOf(0,1,2,3,18).map { draft.item().value(it)!!.toDouble() })
        assertEquals(40*SCALE,food.last.amount)
        assertEquals(SCALE,food.base.amount)
    }

    @Test fun noGuessAndExplicitEquivalent() {
        val unlinked=food.copy(last=food.base)
        val initial=AmountDraft.open(unlinked,unlinked.last,true)
        val request=initial.select("мл")
        assertNull(request.resolved())
        assertEquals("порц.",request.unit)
        assertEquals("1",request.text)
        val ml=request.copy(equivalent="0.004").resolved()!!
        assertEquals("250",ml.text)
        assertEquals("1",ml.select("порц.").text)
        assertNull(ml.switchTo("oz"))
        assertNull(ml.switchTo("шт"))
        assertEquals("250",ml.select("flOz").select("мл").text)
    }

    @Test fun volumeDensityAndDistinctStandards() {
        val liquid=food.copy(base=Portion(number("0.25"),"l"),last=Portion(number("0.25"),"l"))
        val d=AmountDraft.open(liquid,liquid.last,true)
        assertEquals("250",d.text)
        assertEquals("мл",d.unit)
        assertEquals("8.453506",d.select("flOz").text)
        assertEquals("8.79877",d.select("impFlOz").text)
        assertEquals("1",d.select("cup").text)
        assertNotEquals("1",d.select("usCup").text)
        assertEquals("12.5",d.select("auTbsp").text)
        assertNull(d.switchTo("oz"))
        val grams=d.select("г").copy(density="1.04").resolved()!!
        assertEquals("260",grams.text)
        assertEquals("250",grams.select("oz").select("мл").text)
        assertEquals(160.0,grams.item(liquid).value(0)!!.toDouble(),0.0)
    }

    @Test fun weightMustMatchTheDeclaredServing() {
        fun parse(description:String)=foodRows(Json.parseToJsonElement(
            """{"title":"Snack","defaultPortionDescription":"$description","energyPerPortion":160}"""
        )).single().product!!.copy(id="snack")
        val snack=parse("1 snack")
        val options=listOf(ServingOption("1 snack",40*SCALE),ServingOption("one bag",120*SCALE))
        val unrelated=snack.withOptions(options.drop(1))
        assertNull(AmountDraft.open(unrelated,unrelated.last,true).switchTo("г"))
        val linked=snack.withOptions(options)
        val draft=AmountDraft.open(linked,linked.last,true)
        assertEquals("40",draft.text)
        assertEquals("г",draft.unit)
        assertEquals("1",draft.select("named:1 snack").text)
        val bag=draft.select("named:one bag").typed("1")
        assertEquals("120",bag.select("г").text)
        assertEquals(480.0,bag.item(linked).value(0)!!.toDouble(),0.0)
        val conflict=snack.withOptions(options+ServingOption("1 Snack",50*SCALE))
        assertNull(AmountDraft.open(conflict,conflict.last,true).switchTo("г"))
        assertEquals("порц.",parse("1 fl oz").base.unit)
        assertEquals("flOz",parse("1 US fl oz").base.unit)
        assertEquals("impFlOz",parse("1 UK fl oz").base.unit)
    }

    @Test fun legacyLocalWeightAndAllStandardUnits() {
        val p=food.copy(base=Portion(100*SCALE,"г"),last=Portion(2*SCALE,"шт",40*SCALE))
        val d=AmountDraft.open(p,p.last,true)
        assertEquals("80",d.text)
        assertEquals("2",d.select("шт").text)
        val next=d.typed("150")
        assertEquals(listOf(240.0,1.5,10.5,37.5), (0..3).map { next.item(p).value(it)!!.toDouble() })
        for(id in units) {
            val base=when {
                unitRatio(id,"г")!=null -> "г"
                unitRatio(id,"мл")!=null -> "мл"
                else -> continue
            }
            val initial=AmountDraft(base,base,"20")
            val switched=requireNotNull(initial.switchTo(id))
            assertEquals("20",switched.select(base).text)
            assertEquals(20.0,switched.portion()!!.baseQuantity().toDouble(),0.0)
        }
    }

    @Test fun providerOptionsAndConflict() {
        val client=FatSecret(details={ _,_ ->
            """<recipe><title>Bar</title><gramsPerPortion>100</gramsPerPortion>
            <energyPerPortion>400</energyPerPortion><proteinPerPortion>10</proteinPerPortion>
            <recipeportion><description>small bar</description><gramWeight>40</gramWeight></recipeportion>
            <recipeportion><description>pack</description><gramWeight>80</gramWeight></recipeportion>
            <recipeportion><description>pack</description><gramWeight>90</gramWeight></recipeportion></recipe>"""
        }) { _,_,_ -> error("offline fixture") }
        val p=client.detail(buildJsonObject {},1,"bar",Locale.US)
            .product!!.copy(id="provider")
        val d=AmountDraft.open(p,p.last,true)
        assertEquals("100",d.text)
        assertNull(d.switchTo("named:pack"))
        val bar=d.select("named:small bar")
        assertEquals("2.5",bar.text)
        assertEquals("100",bar.select("г").text)
        val changed=bar.typed("2")
        assertEquals("80",changed.select("г").text)
        assertEquals(320.0,changed.item(p).value(0)!!.toDouble(),0.0)
        assertEquals(15.0,d.typed("150").item(p).value(1)!!.toDouble(),0.0)
        assertEquals(600.0,d.typed("150").item(p).value(0)!!.toDouble(),0.0)
    }
}
