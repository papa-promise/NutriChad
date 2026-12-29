package app.nutrichad
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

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

private class Vault(context: Context,namespace:String) {
    private val prefs = context.getSharedPreferences(namespace,Context.MODE_PRIVATE)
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
    val accountVersion:Int get()=0
    fun connected(name: String): Boolean
    fun search(query: String,page:Int=0): List<FoodHit>
    fun detail(query:String,id:Long):FoodHit

}
interface WorkoutSource {
    fun connected(name: String): Boolean
    fun download(day: LocalDate,start: LocalDate = day): List<Workout>
}
class Providers(context: Context,namespace:String="connections",
    private val intervalRequest:(String,String,JsonObject?,String)->String = { url,auth,body,method ->
        request(url,auth,body,method)
    }) : FoodLookup, WorkoutSource {
    override var accountVersion by androidx.compose.runtime.mutableIntStateOf(0)
        private set
    private val vault = Vault(context,namespace)
    private val status=context.getSharedPreferences("$namespace.status",Context.MODE_PRIVATE)
    val statusChanges=kotlinx.coroutines.flow.MutableStateFlow(0)
    fun synced(day:String,revision:String) = status.getString(day,null)==revision
    private fun clearStatus() {
        check(status.edit().clear().commit())
        statusChanges.value++
    }
    private val mobile = FatSecret(details = { id,headers ->
        request("https://android.fatsecret.com/android/RecipeAndroidPage.aspx?rid=$id&images=true","",headers=headers)
    }) { path,headers,body ->
        Json.parseToJsonElement(request("https://app.ftscrt.com/api/$path","",body,"POST",headers))
    }
    @Synchronized fun connectMobile(user: String,password: String,deviceId: String) {
        vault.save("food",mobile.login(user,password,deviceId).toString())
        accountVersion++
    }
    private val root = "https://intervals.icu/api/v1/athlete/0"
    override fun connected(name: String) = vault.has(name)
    @Synchronized fun disconnect(name: String) { vault.remove(name); if(name=="food") accountVersion++; if(name=="icu") clearStatus() }
    private fun auth(key: String) = "Basic "+Base64.encodeToString("API_KEY:$key".toByteArray(),Base64.NO_WRAP)
    @Synchronized fun connect(key: String) {
        require(key.isNotBlank())
        val account = Json.parseToJsonElement(intervalRequest(root,auth(key),null,"GET")).jsonObject
        check(!account["id"]?.jsonPrimitive?.contentOrNull.isNullOrBlank())
        clearStatus()
        vault.save("icu",key)
    }
    @Synchronized override fun download(day: LocalDate,start: LocalDate): List<Workout> {
        val url = "$root/activities?oldest=$start&newest=${day.plusDays(1)}&fields=id,start_date_local,type,elapsed_time,moving_time,calories"
        return activities(intervalRequest(url,auth(checkNotNull(vault.get("icu"))),null,"GET"),day,start)
    }
    private fun readDay(day: LocalDate,key: String): JsonObject {
        val current = Json.parseToJsonElement(intervalRequest("$root/wellness/$day",auth(key),null,"GET")).jsonObject
        check(current["id"]?.jsonPrimitive?.content == day.toString())
        return current
    }
    @Synchronized fun sync(store:Store,active:()->Boolean = { true }):Update {
        val today=store.diary.today()
        return syncNutrition(store,today,store.revision(today.toString()),active,todayOnly=true)
    }

    @Synchronized fun syncDate(store:Store,date:LocalDate,expectedRevision:String,
                               active:()->Boolean = { true }):Update =
        syncNutrition(store,date,expectedRevision,active,todayOnly=false)

    internal fun nutritionAccount():String? = vault.get("icu")?.toByteArray()?.digest()

    @Synchronized internal fun syncPendingNutrition(store:Store,active:()->Boolean = { true }):Boolean {
        val account=nutritionAccount() ?: return false
        var retry=false
        store.pendingNutritionEdits().toSortedMap().forEach { (key,owner) ->
            if(!active()) return retry
            val date=LocalDate.parse(key)
            val revision=store.revision(key)
            if(owner!=account || date>store.diary.today()) {
                store.finishNutritionEdit(key,owner,revision)
                return@forEach
            }
            try {
                val last=vault.get("icu/$account/$key/snapshot")?.let { Json.parseToJsonElement(it).jsonObject }
                // Compare exact outbound values, not the UI revision or partial-field markers.
                if(last!=store.totals(date).values)
                    syncNutrition(store,date,revision,active,todayOnly=false)
                if(active() && !store.finishNutritionEdit(key,owner,revision)) retry=true
            } catch(e:Exception) {
                if(!active()) return retry
                // Keep the durable entry; only retry transient failures on JobScheduler backoff.
                retry=retry || e is java.io.IOException || e.message=="day_changed" ||
                    e.message?.matches(Regex("HTTP (429|5[0-9]{2})"))==true
            }
        }
        return retry
    }

    private fun syncNutrition(store:Store,date:LocalDate,revision:String,
                              active:()->Boolean,todayOnly:Boolean):Update {
        check(active() && connected("icu"))
        val day=date.toString()
        fun verifyDateAndRevision() {
            val today=store.diary.today()
            check(active() && date<=today && (!todayOnly || date==today) &&
                store.revision(day)==revision) { "day_changed" }
        }
        verifyDateAndRevision()
        check(status.edit().remove(day).commit())
        statusChanges.value++
        val totals=store.totals(date)
        fun current(requested:LocalDate):JsonObject {
            check(requested==date) { "day_changed" }
            verifyDateAndRevision()
            return totals.values
        }
        val result=syncToday({ date }, ::current, ::review) { plan,verify ->
            upload(plan,verify)
        }.copy(totals=totals)
        verifyDateAndRevision()
        if(result.conflicts.isEmpty()) {
            val account=checkNotNull(nutritionAccount())
            vault.save("icu/$account/$day/snapshot",totals.values.toString())
            check(status.edit().putString(day,revision).commit())
            statusChanges.value++
        }
        return result
    }
    private fun review(day: LocalDate,desired: JsonObject): Review {
        val key = checkNotNull(vault.get("icu"))
        val receipt = "icu/${key.toByteArray().digest()}/$day"
        val previous = Json.parseToJsonElement(vault.get(receipt) ?: "{}").jsonObject
        if (desired.isEmpty() && previous.isEmpty()) return Review(day,Update(buildJsonObject {},emptySet()),buildJsonObject {})
        val current = readDay(day,key)
        val plan = planNutrition(desired,current,previous)
        val retained=previous.filter { (k,v) -> sameNumber(current[k],v) }
        if(retained.size!=previous.size) vault.save(receipt,JsonObject(retained).toString())
        return Review(day,plan,JsonObject(current.filterKeys { it in nutritionFields }))
    }
    private fun upload(review: Review,verify:()->Unit): Update {
        val day = review.day
        val key = checkNotNull(vault.get("icu"))
        val url = "$root/wellness/$day"
        val receipt = "icu/${key.toByteArray().digest()}/$day"
        val previous = Json.parseToJsonElement(vault.get(receipt) ?: "{}").jsonObject
        val current = readDay(day,key)
        val plan = review.recheck(current)
        val retained = previous.filter { (k,v) -> sameNumber(current[k],v) }
        val accepted = if (plan.patch.isEmpty()) emptyMap() else {
            verify()
            val result = Json.parseToJsonElement(intervalRequest(url,auth(key),plan.patch,"PUT")).jsonObject
            val confirmed=if(plan.patch.all { (k,v) -> k in result && sameField(result[k],v) }) result
                else readDay(day,key)
            plan.patch.filter { (k,v) -> sameField(confirmed[k],v) }
        }
        vault.save(receipt,JsonObject((retained+accepted).filterValues { it!=JsonNull }).toString())
        check(accepted.size == plan.patch.size)
        return plan
    }
    @Synchronized fun connectFood(origin: String,token: String) {
        val uri = URI(origin)
        require(uri.scheme == "https" && uri.host != null && uri.userInfo == null &&
            uri.path.isNullOrEmpty() && uri.query == null && uri.fragment == null && token.isNotBlank())
        check(Json.parseToJsonElement(request("$origin/health","Bearer $token")).jsonObject["ok"] == JsonPrimitive(true))
        vault.save("food","$origin\n$token")
        accountVersion++
    }

    override fun detail(query:String,id:Long):FoodHit {
        val session=Json.parseToJsonElement(checkNotNull(vault.get("food"))).jsonObject
        return mobile.detail(session,id,query,java.util.Locale.getDefault())
    }
    override fun search(query: String,page:Int): List<FoodHit> {
        if(query.isBlank()) return emptyList()
        val saved = checkNotNull(vault.get("food"))
        if (saved.startsWith("{")) return mobile.search(Json.parseToJsonElement(saved).jsonObject,query,java.util.Locale.getDefault(),page)
        require(query.trim().length<=120 && page==0)
        val (origin,token) = saved.split('\n')
        val body = proxyQuery(query.trim(),java.util.Locale.getDefault())
        val rows=Json.parseToJsonElement(request("$origin/search","Bearer $token",body,"POST")).jsonArray
        if("barcode" in body) return foodRows(rows).take(1).withCode(query.trim()).map { it.copy(detailed=true) }
        return rows.take(15).map { FoodHit(it.jsonPrimitive.content.take(500)) }
    }
}
