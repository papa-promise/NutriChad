package app.nutrichad

import java.util.Locale
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.*
import org.junit.Test

class FatSecretIronEvidenceTest {
    private val session=buildJsonObject {}
    private fun api(body:String,serving:String="<defaultPortionDescription>1 tablet</defaultPortionDescription>")=FatSecret(details={_,_ ->
        "<recipe><id>19</id><title>Fixture</title>$serving"+
            "<energyPerPortion>5</energyPerPortion>$body</recipe>"
    }) {_,_,_ -> error("Unexpected transport") }

    @Test fun oneTabletReportsPositiveAndZeroWithoutChangingParserOutput() {
        for((raw,kind) in listOf("0.12" to "positive","0" to "zero")) {
            val client=api("<ironPerPortion unit='mg'>$raw</ironPerPortion>")
            val baseline=client.detail(session,19,"fixture",Locale.US)
            var seen=emptyMap<String,IronFieldEvidence>()
            assertEquals(baseline,client.detail(session,19,"fixture",Locale.US) { seen=it.fields })
            assertEquals(mapOf("iron_per_portion" to IronFieldEvidence(kind,"mg")),seen)
            assertEquals(number(raw),baseline.product!!.nutrients.extras[14])
        }
    }

    @Test fun rejectsPercentAndMisalignedUnitsWhileShowingPresence() {
        val percent=api("<ironPerPortion unit='%'>19</ironPerPortion><ironPercent>19</ironPercent>")
        var seen=emptyMap<String,IronFieldEvidence>()
        val detail=percent.detail(session,19,"fixture",Locale.US) { seen=it.fields }
        assertNull(detail.product!!.nutrients.extras[14])
        assertEquals(mapOf("iron_per_portion" to IronFieldEvidence("positive","percent"),
            "iron_percent" to IronFieldEvidence("positive","unspecified")),seen)
        val alternate=api("<ironMgPerPortion unit='mcg'>5</ironMgPerPortion>")
        assertNull(alternate.detail(session,19,"fixture",Locale.US) { seen=it.fields }.product!!.nutrients.extras[14])
        assertEquals(mapOf("iron_mg_per_portion" to IronFieldEvidence("positive","ug")),seen)
    }

    @Test fun structuredAndUnknownValuesNeverEscapeAndOtherPortionsAreOutOfScope() {
        val client=api("<ironPerPortion><value>22</value></ironPerPortion>"+
            "<nutrition><iron unit='invalid_private_text'>secret_like_value</iron></nutrition>"+
            "<recipeportion><description>2 tablets</description><gramWeight>2</gramWeight>"+
            "<ironPerPortion>55</ironPerPortion></recipeportion><unknownIronAlias>111</unknownIronAlias>")
        var seen=emptyMap<String,IronFieldEvidence>()
        val detail=client.detail(session,19,"fixture",Locale.US) { seen=it.fields }
        assertNull(detail.product!!.nutrients.extras[14])
        assertEquals(mapOf("iron_per_portion" to IronFieldEvidence("structured","unspecified"),
            "nutrition_iron_unqualified" to IronFieldEvidence("nonnumeric","unrecognized")),seen)
        api("<recipeportion><ironPerPortion>12</ironPerPortion></recipeportion>")
            .detail(session,19,"fixture",Locale.US) { seen=it.fields }
        assertTrue(seen.isEmpty())
    }

    @Test fun freeTextAndConflictingDefaultsCannotProveOneTablet() {
        val instructions="<description>Take 1 tablet nightly.</description><ironPerPortion unit='mg'>7</ironPerPortion>"
        for(serving in listOf(
            "<defaultPortionDescription>2 tablets</defaultPortionDescription>",
            "<defaultPortionDescription>1 tablet + 1 capsule</defaultPortionDescription>",
            "<defaultPortionDescription>1/2 tablet</defaultPortionDescription>",
            "<defaultPortionDescription>1 tablet</defaultPortionDescription><servingDescription>2 tablets</servingDescription>",
            ""
        )) {
            var evidence:IronDetailEvidence?=null
            val result=api(instructions,serving).detail(session,19,"fixture",Locale.US) { evidence=it }
            assertTrue(result.label.contains("1 tablet"))
            assertEquals(number("7"),result.product!!.nutrients.extras[14])
            assertEquals(IronDetailEvidence(false,emptyMap()),evidence)
        }
        api(instructions,"<defaultPortionDescription>1 таблетка</defaultPortionDescription>")
            .detail(session,19,"fixture",Locale.US) {
                assertTrue(it.oneTablet)
                assertEquals(mapOf("iron_per_portion" to IronFieldEvidence("positive","mg")),it.fields)
            }
    }
}
