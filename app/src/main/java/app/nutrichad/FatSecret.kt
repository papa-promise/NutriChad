package app.nutrichad

import java.security.SecureRandom
import java.util.Locale
import kotlinx.serialization.json.*

internal fun isGtin(text: String) = text.length in listOf(8,12,13,14) && text.all { it in '0'..'9' }

internal class FatSecret(private val post: (String,Map<String,String>,JsonObject) -> JsonElement) {
    private val base = mapOf("fs_device" to "android", "fs_device_type" to "android",
        "app_version" to "11.11.1.2", "fs_app_version" to "11.11.1.2", "device" to "6", "unit" to "kj")

    fun login(user: String,password: String,deviceId: String = ""): JsonObject {
        require(user.isNotBlank() && password.isNotEmpty())
        val random = SecureRandom()
        val alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        require(deviceId.isEmpty() || deviceId.matches(Regex("[A-Za-z0-9_-]{22}")))
        val id = deviceId.ifEmpty { buildString {
            append('f')
            repeat(21) { append(alphabet[random.nextInt(alphabet.length)]) }
        } }
        val reply = post("authenticate/v1/fatsecret",base + mapOf("c_d" to id,"c_desc" to id),buildJsonObject {
            put("deviceIdentifier","android")
            put("userName",user)
            put("password",password)
        }).jsonObject
        check("error" !in reply && reply["isLinked"] != JsonPrimitive(false))
        return buildJsonObject {
            put("c_desc",id)
            for ((header,key) in mapOf("c_id" to "serverId","c_s" to "secretKey","c_d" to "deviceKey")) {
                val value = checkNotNull(reply[key]?.jsonPrimitive?.contentOrNull)
                check(value.isNotEmpty() && value.all { it.code in 33..126 })
                if (header == "c_id") check(value.toLong() > 0)
                put(header,value)
            }
        }
    }

    fun search(session: JsonObject,query: String,locale: Locale): List<String> {
        val text = query.trim()
        require(text.length in 1..256)
        val headers = base + session.mapValues { it.value.jsonPrimitive.content } + mapOf(
            "Authorization" to "FatSecret",
            "fs_language_locale" to locale.language.ifEmpty { "en" },
            "fs_market_locale" to locale.country.ifEmpty { if (locale.language == "ru") "RU" else "US" })
        val result = if (isGtin(text)) {
            post("barcode-verification/v1/scan",headers,buildJsonObject {
                put("barcode",text)
                put("deviceCanPrompt",false)
            })
        } else post("food/v1/search",headers,buildJsonObject {
            put("SearchExpression",text)
            put("PageNumber",0)
            put("PageSize",20)
        })
        return foodRows(result).take(20)
    }
}

private fun foodRows(node: JsonElement,depth: Int = 0): List<String> {
    check(depth < 8)
    if (node is JsonArray) return node.take(20).flatMap { foodRows(it,depth+1) }
    val fields = node.jsonObject.mapKeys { it.key.lowercase().replace("_","") }
    check("error" !in fields)
    fun field(vararg keys: String) = keys.firstNotNullOfOrNull {
        (fields[it] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty)
    }
    val name = field("foodname","recipename","name","title")
    if (name != null) {
        val details = listOfNotNull(name,field("brandname","brand"),field("fooddescription","description"),
            field("servingdescription","portion"),field("calories","kcal")?.let { "$it kcal" },
            field("energykj","kilojoules")?.let { "$it kJ" },
            field("protein")?.let { "P $it" },field("fat")?.let { "F $it" },
            field("carbohydrate","carbs")?.let { "C $it" })
        return listOf(details.joinToString(" · ").take(500))
    }
    for (key in listOf("foods","food","results","items","recipes","recipe","data","result","searchresults")) {
        val child = fields[key] ?: continue
        return if (child == JsonNull) emptyList() else foodRows(child,depth+1)
    }
    check(fields["totalresults"]?.jsonPrimitive?.content == "0" || fields["found"] == JsonPrimitive(false))
    return emptyList()
}
