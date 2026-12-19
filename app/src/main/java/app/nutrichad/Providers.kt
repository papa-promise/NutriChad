package app.nutrichad

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.net.URI
import java.security.KeyStore
import java.time.LocalDate
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection
import kotlinx.serialization.json.*

private class Vault(context: Context) {
    private val prefs = context.getSharedPreferences("connections",Context.MODE_PRIVATE)
    private fun key(): SecretKey {
        val alias = "nutrichad.connections"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return store.getKey(alias,null) as? SecretKey ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
    fun has(name: String) = prefs.contains(name)
    fun remove(name: String) {
        val edit = prefs.edit().remove(name)
        prefs.all.keys.filter { it.startsWith("$name/") }.forEach { edit.remove(it) }
        check(edit.commit())
    }
    fun save(name: String,value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key())
        cipher.updateAAD(name.toByteArray())
        val bytes = cipher.iv + cipher.doFinal(value.toByteArray())
        check(prefs.edit().putString(name,Base64.encodeToString(bytes,Base64.NO_WRAP)).commit())
    }
    fun get(name: String): String? {
        val bytes = Base64.decode(prefs.getString(name,null) ?: return null,Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes,0,12))
        cipher.updateAAD(name.toByteArray())
        return cipher.doFinal(bytes,12,bytes.size-12).decodeToString()
    }
}

private fun request(url: String,auth: String,body: JsonObject? = null,method: String = "GET", headers: Map<String,String> = emptyMap()): String {
    val c = URI(url).toURL().openConnection() as HttpsURLConnection
    try {
        c.instanceFollowRedirects = false
        c.useCaches = false
        c.connectTimeout = 8000
        c.readTimeout = 12000
        c.requestMethod = method
        if (auth.isNotEmpty()) c.setRequestProperty("Authorization",auth)
        headers.forEach { (key,value) -> c.setRequestProperty(key,value) }
        c.setRequestProperty("Accept","application/json")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type","application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
        return c.inputStream.use { it.limited(4194304).decodeToString() }
    } finally { c.disconnect() }
}

interface FoodLookup {
    fun connected(name: String): Boolean
    fun search(query: String): List<FoodHit>
}
interface WorkoutSource {
    fun connected(name: String): Boolean
    fun download(day: LocalDate,start: LocalDate = day): List<Workout>
}
class Providers(context: Context) : FoodLookup, WorkoutSource {
    private val vault = Vault(context)
    private val mobile = FatSecret(details = { id,headers ->
        request("https://android.fatsecret.com/android/RecipeAndroidPage.aspx?rid=$id&images=true","",headers=headers)
    }) { path,headers,body ->
        Json.parseToJsonElement(request("https://app.ftscrt.com/api/$path","",body,"POST",headers))
    }
    @Synchronized fun connectMobile(user: String,password: String,deviceId: String) {
        vault.save("food",mobile.login(user,password,deviceId).toString())
    }
    private val root = "https://intervals.icu/api/v1/athlete/0"
    override fun connected(name: String) = vault.has(name)
    @Synchronized fun disconnect(name: String) = vault.remove(name)
    private fun auth(key: String) = "Basic "+Base64.encodeToString("API_KEY:$key".toByteArray(),Base64.NO_WRAP)
    @Synchronized fun connect(key: String) {
        require(key.isNotBlank())
        val account = Json.parseToJsonElement(request(root,auth(key))).jsonObject
        check(!account["id"]?.jsonPrimitive?.contentOrNull.isNullOrBlank())
        vault.save("icu",key)
    }
    @Synchronized override fun download(day: LocalDate,start: LocalDate): List<Workout> {
        val url = "$root/activities?oldest=$start&newest=${day.plusDays(1)}&fields=id,start_date_local,type,elapsed_time,moving_time,calories"
        return activities(request(url,auth(checkNotNull(vault.get("icu")))),day,start)
    }
    private fun readDay(day: LocalDate,key: String): JsonObject {
        val current = Json.parseToJsonElement(request("$root/wellness/$day",auth(key))).jsonObject
        check(current["id"]?.jsonPrimitive?.content == day.toString())
        return current
    }
    @Synchronized fun review(day: LocalDate,desired: JsonObject): Review {
        val key = checkNotNull(vault.get("icu"))
        val receipt = "icu/${key.toByteArray().digest()}/$day"
        val previous = Json.parseToJsonElement(vault.get(receipt) ?: "{}").jsonObject
        val current = readDay(day,key)
        val plan = planNutrition(desired,current,previous)
        return Review(day,plan,JsonObject(current.filterKeys { it in desired }))
    }
    @Synchronized fun upload(review: Review): Update {
        val day = review.day
        val key = checkNotNull(vault.get("icu"))
        val url = "$root/wellness/$day"
        val receipt = "icu/${key.toByteArray().digest()}/$day"
        val previous = Json.parseToJsonElement(vault.get(receipt) ?: "{}").jsonObject
        val current = readDay(day,key)
        val plan = review.recheck(current)
        val retained = previous.filter { (k,v) -> sameNumber(current[k],v) }
        val accepted = if (plan.patch.isEmpty()) emptyMap() else {
            val result = Json.parseToJsonElement(request(url,auth(key),plan.patch,"PUT")).jsonObject
            plan.patch.filter { (k,v) -> sameNumber(result[k],v) }
        }
        vault.save(receipt,JsonObject(retained+accepted).toString())
        check(accepted.size == plan.patch.size)
        return plan
    }
    @Synchronized fun connectFood(origin: String,token: String) {
        val uri = URI(origin)
        require(uri.scheme == "https" && uri.host != null && uri.userInfo == null &&
            uri.path.isNullOrEmpty() && uri.query == null && uri.fragment == null && token.isNotBlank())
        check(Json.parseToJsonElement(request("$origin/health","Bearer $token")).jsonObject["ok"] == JsonPrimitive(true))
        vault.save("food","$origin\n$token")
    }
    @Synchronized override fun search(query: String): List<FoodHit> {
        val saved = checkNotNull(vault.get("food"))
        if (saved.startsWith("{")) return mobile.search(Json.parseToJsonElement(saved).jsonObject,query,java.util.Locale.getDefault())
        val (origin,token) = saved.split('\n')
        val body = buildJsonObject { put("query",query) }
        return Json.parseToJsonElement(request("$origin/search","Bearer $token",body,"POST")).jsonArray
            .take(15).map { FoodHit(it.jsonPrimitive.content.take(500)) }
    }
}
