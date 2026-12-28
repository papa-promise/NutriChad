package app.nutrichad

import android.os.Bundle
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import kotlinx.serialization.json.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class FatSecretLiveSmokeTest {
    private data class Case(val key:String,val query:String,val match:String,val oneTablet:Boolean=false)
    private val cases=listOf(
        Case("nutrilite_tablet","Железо Плюс","nutrilite",true),
        Case("coffee","Coffee Brewed From Grounds","coffee"),
        Case("flash","Flash Energy","flash"),
        Case("wheat_chex","Wheat Chex Cereal","wheat chex")
    )
    private val tablet=Regex("""(?iu)(?:^|[\s·])1\s+(?:таблетк[аиу]|табл\.?|tablet)(?:$|[\s·(:,])""")

    @Test fun directLookupSelectedServing() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("fatsecretAudit")=="1")
        val ctx=instrumentation.targetContext
        val input=ctx.filesDir.resolve(".fatsecret-audit-input")
        val providers=Providers(ctx,namespace="fatsecret-audit-instrumented")
        val report=try {
            val credentials=try {
                require(input.length() in 1..8192)
                Json.parseToJsonElement(input.readText()).jsonObject
            } finally { input.delete() }
            providers.connectMobile(credentials.getValue("email").jsonPrimitive.content,
                credentials.getValue("password").jsonPrimitive.content,"")
            buildJsonArray {
                for(case in cases) add(runCatching { inspect(case,providers) }.getOrElse {
                    buildJsonObject { put("case",case.key);put("result","lookup_or_model_failed") }
                })
            }
        } catch (_:Exception) {
            // No exception text or chained exception can escape into instrumentation logs.
            throw AssertionError("FatSecret audit could not initialize")
        } finally {
            input.delete()
            providers.disconnect("food")
        }
        instrumentation.sendStatus(2,Bundle().apply { putString("fs_audit",report.toString()) })
    }

    private fun nutrientValues(p:Product?)=buildJsonObject {
        if(p!=null) aiNutrientKeys.forEachIndexed { index,key ->
            val n=if(index<4) p.nutrients.values()[index] else p.nutrients.extras[index]
            n?.let { put(key,JsonPrimitive(it.raw().toBigDecimal())) }
        }
    }

    private fun inspect(case:Case,providers:Providers):JsonObject {
        fun unavailable(reason:String)=buildJsonObject { put("case",case.key);put("result",reason) }
        val candidates=providers.search(case.query).filter { row ->
            val p=row.product ?: return@filter false
            row.remoteId!=null && p.name.contains(case.match,ignoreCase=true) &&
                (!case.oneTablet || p.name.contains("Железо Плюс",ignoreCase=true))
        }
        val listed=if(case.oneTablet) candidates.firstOrNull { tablet.containsMatchIn(it.label) }
            ?: candidates.singleOrNull() else candidates.firstOrNull()
        listed ?: return unavailable("matching_product_not_resolved")
        val id=requireNotNull(listed.remoteId)
        var ironSource:IronDetailEvidence?=null
        val detail=if(case.oneTablet) providers.directDetail(case.query,id) { ironSource=it }
            else providers.detail(case.query,id)
        if(case.oneTablet && ironSource?.oneTablet!=true) return unavailable("tablet_basis_not_confirmed")
        val product=listed.resolvedWith(detail).copy(id="smoke",saved=true)
        val item=Item(product)
        item.validate()
        val checked=roundTrip(item)
        return buildJsonObject {
            put("case",case.key);put("result","parsed")
            put("search_basis_amount",listed.product!!.base.amount.raw().toBigDecimal())
            put("search_basis_unit",listed.product!!.base.unit)
            put("search_fields",nutrientValues(listed.product))
            detail.product?.let {
                put("detail_basis_amount",it.base.amount.raw().toBigDecimal())
                put("detail_basis_unit",it.base.unit)
            }
            put("detail_fields",nutrientValues(detail.product))
            if(case.oneTablet) put("iron_detail_source",buildJsonObject {
                for((alias,evidence) in requireNotNull(ironSource).fields) put(alias,buildJsonObject {
                    put("kind",evidence.kind)
                    put("unit",evidence.unit)
                })
            })
            put("selected_basis_amount",product.base.amount.raw().toBigDecimal())
            put("selected_basis_unit",product.base.unit)
            put("selected_fields",nutrientValues(product))
            put("saved_and_logged_fields_match",checked.first)
            put("compact_export_fields_match",checked.second)
        }
    }

    private fun roundTrip(item:Item):Pair<Boolean,Boolean> {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(ctx,Local::class.java).build()
        try {
            val store=Store(db,ctx.cacheDir)
            val date=LocalDate.parse("2026-03-04")
            store.saveProduct(item.snapshot)
            store.confirm(store.diary.open(date).copy(items=listOf(item)))
            val view=store.load(date.toString())
            val stored=view.products.single { it.id==item.snapshot.id }
            val logged=view.rows.single().second.item
            val persisted=stored.nutrients==item.snapshot.nutrients && stored.base==item.snapshot.base &&
                logged.snapshot.nutrients==item.snapshot.nutrients && logged.portion==item.portion
            val json=Json.parseToJsonElement(encodeCompactDay(date,view.rows.iterator(),false)).jsonObject
            val cell=json.getValue("days").jsonObject.getValue(date.toString()).jsonObject
                .getValue("rows").jsonArray.single().jsonArray
            val extras=cell.getOrNull(8) as? JsonObject ?: buildJsonObject {}
            val exported=aiNutrientKeys.indices.all { i ->
                val expected=item.value(i)
                if(i<4) cell[4+i].jsonPrimitive.content==(if(expected==null) "-" else diaryWhole(expected))
                else {
                    val actual=extras[aiNutrientKeys[i]]?.jsonPrimitive?.content?.toBigDecimalOrNull()
                    if(expected==null) actual==null else actual?.compareTo(expected)==0
                }
            }
            return persisted to exported
        } finally { db.close() }
    }
}
