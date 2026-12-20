package app.nutrichad

import java.util.Locale
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class FatSecretTest {
    @Test fun loginAndSearch() {
        val calls = mutableListOf<String>()
        val client = FatSecret { path,headers,body ->
            calls += path
            when (path) {
                "authenticate/v1/fatsecret" -> {
                    assertEquals(" test ",body["password"]?.jsonPrimitive?.content)
                    assertEquals(headers["c_d"],headers["c_desc"])
                    assertFalse("Authorization" in headers)
                    Json.parseToJsonElement("""{"serverId":12,"secretKey":"abc","deviceKey":"xyz","email":"unused"}""")
                }
                "food/v1/search" -> {
                    assertEquals("RU",headers["fs_market_locale"])
                    assertEquals("ru",headers["fs_language_locale"])
                    assertEquals("xyz",headers["c_d"])
                    assertEquals("abc",headers["c_s"])
                    assertEquals("FatSecret",headers["Authorization"])
                    assertEquals("рис",body["SearchExpression"]?.jsonPrimitive?.content)
                    Json.parseToJsonElement("""{"foods":{"food":[{"food_name":"Рис","food_description":"100 g"}]}}""")
                }
                else -> {
                    assertEquals("barcode-verification/v1/scan",path)
                    assertEquals("00123456",body["barcode"]?.jsonPrimitive?.content)
                    Json.parseToJsonElement("""{"Food":{"FoodName":"Rice","Calories":123}}""")
                }
            }
        }
        val session = client.login("tester"," test ")
        assertEquals(setOf("c_id","c_desc","c_d","c_s"),session.keys)
        assertEquals(listOf("Рис · 100 g"),client.search(session," рис ",Locale.forLanguageTag("ru-RU")).map { it.label })
        assertEquals(listOf("Rice · 123 kcal"),client.search(session,"00123456",Locale.US).map { it.label })
        assertEquals(3,calls.size)
    }

    @Test fun rejectPartialCredentialsAndErrors() {
        for (response in listOf("""{"serverId":12}""","""{"error":"invalid"}""","""{"unexpected":1}""")) {
            val client = FatSecret { _,_,_ -> Json.parseToJsonElement(response) }
            assertTrue(runCatching { client.login("user","pass") }.isFailure)
            assertTrue(runCatching { client.search(buildJsonObject {},"rice",Locale.US) }.isFailure)
        }
    }

    @Test fun mobilePortionsAndMarket() {
        val client = FatSecret { _,headers,_ ->
            assertEquals("RU",headers["fs_market_locale"])
            Json.parseToJsonElement("""{"recipes":[{"title":"Рис","shortDescription":"mnameS#E{P<A*R*A>T}O!RExampleS#E{P<A*R*A>T}O!RssizeS#E{P<A*R*A>T}O!R100г",
                "energyPerPortion":150.0,"fatPerPortion":0,"proteinPerPortion":5.23,"carbohydratePerPortion":29}]}""")
        }
        assertEquals(listOf("Рис · Example · 100г · 150 kcal · P 5.2 · F 0 · C 29"),
            client.search(buildJsonObject {},"рис",Locale.US).map { it.label })
    }

    @Test fun russianBarcodeIsNotANameSearch() {
        val code="4603421355351"
        assertEquals("""{"barcode":"4603421355351","region":"RU"}""",proxyQuery(code,Locale.US).toString())
        val client=FatSecret(details={ _,_-> "<recipe><title>Fixture</title><energyPerPortion>50</energyPerPortion></recipe>" }) { path,headers,body ->
            assertEquals("barcode-verification/v1/scan",path)
            assertEquals("RU",headers["fs_market_locale"])
            assertEquals(code,body["barcode"]?.jsonPrimitive?.content)
            buildJsonObject { put("food_id",42) }
        }
        assertEquals(listOf(code),client.search(buildJsonObject {},code,Locale.US).single().product?.codes)
    }

    @Test fun barcodeResolvesOnlyKnownFoods() {
        val client = FatSecret(details = { id,_ ->
            assertEquals(42L,id)
            "<recipe><title>Test</title><energyPerPortion>50</energyPerPortion><allergens><name>Milk</name></allergens></recipe>"
        }) { _,_,body ->
            buildJsonObject { put("foodId",if (body["barcode"] == JsonPrimitive("01234567")) JsonPrimitive(42) else JsonNull) }
        }
        assertEquals(listOf("Test · 50 kcal"),client.search(buildJsonObject {},"01234567",Locale.US).map { it.label })
        assertTrue(client.search(buildJsonObject {},"98765432",Locale.US).isEmpty())
    }

    @Test fun preservesServingPrecisionAndUnknowns() {
        val client = FatSecret { _,_,_ -> Json.parseToJsonElement("""{"recipes":[
          {"title":"Rice","energyPerPortion":205.755,"gramsPerPortion":159.5,"proteinPerPortion":4.243},
          {"title":"Drink","defaultPortionDescription":"250 мл","energyPerPortion":120},
          {"title":"Bread","defaultPortionDescription":"1 slice","energyPerPortion":99}
        ]}""") }
        val products = client.search(buildJsonObject {},"food",Locale.US).map { checkNotNull(it.product) }
        val half = Item(products.first().copy(id="test"),Portion(number("79.75"),"г"))
        half.validate()
        assertEquals("102.8775",half.value(0)?.stripTrailingZeros()?.toPlainString())
        assertNull(half.value(2))
        assertEquals(Portion(number("250"),"мл"),products[1].base)
        assertEquals(Portion(SCALE,"порц."),products[2].base)
    }

    @Test fun pageAndDetailedServings() {
        val client=FatSecret(details={ id,_ ->
            assertEquals(31L,id)
            """<recipe><id>31</id><title>Fruit</title><fiberPerPortion>3.2</fiberPerPortion>
            <gramsPerPortion>100</gramsPerPortion><energyPerPortion>50</energyPerPortion>
            <recipeportion><description>slice</description><gramWeight>17.00</gramWeight></recipeportion>
            <recipeportion><description>large</description><gramWeight>175.00</gramWeight></recipeportion></recipe>"""
        }) { _,_,body ->
            assertEquals(1,body["PageNumber"]!!.jsonPrimitive.int)
            Json.parseToJsonElement("""{"recipes":[{"id":31,"title":"Fruit","energyPerPortion":50}]}""")
        }
        val session=buildJsonObject {}
        val hit=client.search(session,"fruit",Locale.US,1).single()
        val food=client.detail(session,hit.remoteId!!,"fruit",Locale.US)
        assertEquals(listOf(number("17"),number("175")),food.options.map { it.grams })
        assertEquals(number("3.2"),food.product!!.nutrients.extras[5])
    }
}
