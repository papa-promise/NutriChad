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
        assertEquals(listOf("Рис · 100 g"),client.search(session," рис ",Locale.forLanguageTag("ru-RU")))
        assertEquals(listOf("Rice · 123 kcal"),client.search(session,"00123456",Locale.US))
        assertEquals(3,calls.size)
    }

    @Test fun rejectPartialCredentialsAndErrors() {
        for (response in listOf("""{"serverId":12}""","""{"error":"invalid"}""","""{"unexpected":1}""")) {
            val client = FatSecret { _,_,_ -> Json.parseToJsonElement(response) }
            assertTrue(runCatching { client.login("user","pass") }.isFailure)
            assertTrue(runCatching { client.search(buildJsonObject {},"rice",Locale.US) }.isFailure)
        }
    }
}
