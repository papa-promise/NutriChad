package app.nutrichad

import java.math.BigDecimal
import java.math.RoundingMode.HALF_UP
import kotlinx.serialization.Serializable

private val mass = mapOf("г" to "1","kg" to "1000","mg" to "0.001","oz" to "28.349523125","lb" to "453.59237")
private val volume = mapOf("мл" to "1","l" to "1000","cl" to "10","dl" to "100",
    "tsp" to "5",units[5] to "15","cup" to "250","glass" to "200","usCup" to "236.5882365","flOz" to "29.5735295625",
    "impFlOz" to "28.4130625","usTsp" to "4.92892159375","usTbsp" to "14.78676478125",
    "auTbsp" to "20","impCup" to "284.130625")

private fun BigDecimal.over(other:BigDecimal) = divide(other,30,HALF_UP)
private fun BigDecimal.plain() = setScale(36,HALF_UP).stripTrailingZeros().toPlainString()
private fun BigDecimal.fixed() = movePointRight(6).setScale(0,HALF_UP).longValueExact()
private fun String.decimal() = runCatching { number(this).raw().toBigDecimal() }.getOrNull()?.takeIf { it.signum()>0 }

// One unit of 'from' expressed in 'to'. Never assume a density of one.
internal fun unitRatio(from:String,to:String,density:String=""):BigDecimal? {
    if(from==to) return BigDecimal.ONE
    val a=(mass[from] ?: volume[from])?.toBigDecimal() ?: return null
    val b=(mass[to] ?: volume[to])?.toBigDecimal() ?: return null
    if((from in mass)==(to in mass)) return a.over(b)
    val d=density.decimal() ?: return null
    return if(from in mass) a.over(b*d) else (a*d).over(b)
}

fun factor(from:String,to:String,density:String=""):Long? =
    runCatching { unitRatio(from,to,density)?.fixed()?.takeIf { it>0 } }.getOrNull()

internal fun Portion.baseQuantity() = inBase?.toBigDecimal()
    ?: BigDecimal.valueOf(amount,6)*BigDecimal.valueOf(factor,6)

private val positiveDecimal=Regex("""[0-9]{1,18}(?:\.[0-9]{1,42})?""")
internal fun Portion.checkLinks() {
    fun valid(s:String)=positiveDecimal.matches(s) && s.toBigDecimal().signum()>0
    require(links.size<=256 && links.all { (id,value) ->
        (id in units || id.startsWith("named:") && id.length in 7..106 && id.none(Char::isISOControl)) && valid(value)
    })
    require(unit in units || unit in links)
    require(inBase==null || valid(inBase))
}

// Preserve an exact quantity independently of the six-place amount shown in the editor.
@Serializable
internal data class AmountDraft(val base:String,val unit:String,val text:String,
    val links:Map<String,String> = emptyMap(),val quantity:String?=null,
    val pending:String?=null,val equivalent:String="",val density:String="") {

    fun resolved():AmountDraft? {
        val target=pending ?: return this
        val scale=equivalent.decimal() ?: unitRatio(target,base,density) ?: return null
        return copy(links=links+(target to scale.plain()),pending=null,equivalent="",density="").switchTo(target)
    }

    fun select(target:String):AmountDraft {
        val current=resolved() ?: copy(pending=null,equivalent="",density="")
        if(current.ratio(target)==null) return current.copy(pending=target)
        return current.switchTo(target) ?: current
    }

    fun choices()=links.keys.filter { it.startsWith("named:") } + units

    fun ratio(target:String):BigDecimal? {
        unitRatio(target,base)?.let { return it }
        val paths=links.mapNotNull { (key,value) ->
            unitRatio(target,key)?.times(value.toBigDecimal())
        }
        val first=paths.firstOrNull() ?: return null
        return first.takeIf { paths.all { path -> (path-first).abs() <= first.movePointLeft(18) } }
    }

    fun typed(value:String)=copy(text=value,quantity=null,pending=null,equivalent="",density="")

    fun switchTo(target:String):AmountDraft? {
        if(target==unit) return this
        val scale=ratio(target) ?: return null
        val exact=quantity?.toBigDecimal() ?: ((text.decimal() ?: return null)*(ratio(unit) ?: return null))
        val shown=runCatching { exact.over(scale).fixed() }.getOrNull() ?: return null
        if(shown !in 1 until SCALE*100000000) return null
        return copy(unit=target,text=shown.raw(),quantity=exact.plain())
    }

    fun portion():Portion? {
        val scale=ratio(unit) ?: return null
        val amount=text.decimal() ?: return null
        val exact=quantity?.toBigDecimal() ?: amount*scale
        val rounded=runCatching { scale.fixed() }.getOrNull() ?: return null
        if(rounded !in 1 until SCALE*100000000 || !positiveDecimal.matches(exact.plain())) return null
        val result=Portion(amount.fixed(),unit,rounded,links)
        return if(result.baseQuantity().compareTo(exact)==0) result else result.copy(inBase=exact.plain())
    }

    companion object {
        fun open(product:Product,portion:Portion,newEntry:Boolean):AmountDraft {
            val base=product.base.unit
            val links=linkedMapOf<String,String>()
            val conflicts=mutableSetOf<String>()
            fun add(key:String,value:String) {
                if(links[key]?.toBigDecimal()?.compareTo(value.toBigDecimal())?.let { it!=0 }==true) conflicts+=key
                else links[key]=value
            }
            for(source in listOf(product.last,portion)) {
                source.links.forEach { (key,value) -> add(key,value) }
                if(unitRatio(source.unit,base)==null && source.unit !in source.links &&
                    source.links.none { (key,_) -> unitRatio(source.unit,key)!=null }) {
                    add(source.unit,source.factor.raw())
                }
            }
            conflicts.forEach { links.remove(it) }
            val draft=AmountDraft(base,portion.unit,portion.amount.raw(),links,portion.baseQuantity().plain())
            if(!newEntry) return draft
            val preferred=when {
                base in volume -> "мл"
                base in mass -> "г"
                draft.ratio("г")!=null -> "г"
                else -> "мл"
            }
            return draft.switchTo(preferred) ?: draft
        }
    }
}
