package app.nutrichad

import java.security.SecureRandom
import java.util.Locale
import kotlinx.serialization.json.*

internal fun isGtin(text: String) = text.length in listOf(8,12,13,14) && text.all { it in '0'..'9' }

// Region hint for the Russian product range when Android uses an English UI.
internal fun russianBarcode(text:String) = text.length==13 && isGtin(text) && text.startsWith("46")

internal fun proxyQuery(text:String,locale:Locale):JsonObject = buildJsonObject {
    if(isGtin(text)) {
        put("barcode",text)
        put("region",if(russianBarcode(text)) "RU" else locale.country.ifEmpty { if(locale.language=="ru") "RU" else "US" })
    } else put("query",text)
}

data class ServingOption(val title:String,val grams:Long)
data class FoodHit(val label: String, val product: Product? = null,val remoteId:Long?=null,
    val options:List<ServingOption> = emptyList(),val image:String?=null,val detailed:Boolean=false)

// Both responses describe the requested ID, but not necessarily the same portion.
internal fun FoodHit.resolvedWith(detail:FoodHit):Product {
    val search=requireNotNull(product)
    val fetched=detail.product ?: return search
    val current=fetched.copy(name=search.name,codes=search.codes)
    if(this===detail || remoteId==null || detail.remoteId!=remoteId || !detail.detailed) return current
    if(search.base!=current.base) return current
    val measured=unitRatio(search.base.unit,"г")!=null || unitRatio(search.base.unit,"мл")!=null
    // Generic "one serving" is a fallback and is not proof of equal amounts.
    if(!measured) return current
    val a=search.nutrients
    val b=current.nutrients
    return current.copy(nutrients=Nutrients(b.kcal ?: a.kcal,b.protein ?: a.protein,
        b.fat ?: a.fat,b.carbs ?: a.carbs,a.extras+b.extras))
}

fun Product.comparison():String? {
    val unit=when {
        factor("г",base.unit)!=null -> "г"
        factor("мл",base.unit)!=null -> "мл"
        else -> return null
    }
    val sample=Item(this,Portion(100*SCALE,unit,requireNotNull(factor(unit,base.unit))))
    return (0..3).joinToString(" / ") { listOf(sample).total(it) }
}

// Free-form labels remain product-specific. Only qualified measures carry a standard size.
private val measureAliases=mapOf(
    "г" to "г","гр" to "г","g" to "г","gram" to "г","grams" to "г",
    "kg" to "kg","кг" to "kg","mg" to "mg","мг" to "mg",
    "oz" to "oz","ounce" to "oz","ounces" to "oz","lb" to "lb","lbs" to "lb",
    "ml" to "мл","мл" to "мл","l" to "l","л" to "l","cl" to "cl","dl" to "dl",
    "сл" to "cl","дл" to "dl","us fl oz" to "flOz","fl oz us" to "flOz",
    "uk fl oz" to "impFlOz","imperial fl oz" to "impFlOz","us cup" to "usCup",
    "uk cup" to "impCup","metric cup" to "cup","us tsp" to "usTsp","us tbsp" to "usTbsp",
    "metric tsp" to "tsp","metric tbsp" to units[5],"au tbsp" to "auTbsp")
private fun measure(text:String?):Portion? {
    val match=Regex("""(\d{1,8}(?:[.,]\d{1,6})?)\s*(.+)""").matchEntire(text?.trim() ?: return null) ?: return null
    val id=measureAliases[match.groupValues[2].lowercase().removeSuffix(".")] ?: return null
    return Portion(number(match.groupValues[1]).takeIf { it>0 } ?: return null,id)
}

private fun String.servingKey() = trim().lowercase()

private fun List<ServingOption>.consistentOptions() = groupBy { it.title.servingKey() }.values
    .mapNotNull { group ->
        val option=group.first()
        option.takeIf {
            it.title.isNotBlank() && it.title.length<=100 && it.title.none(Char::isISOControl) &&
                it.grams>0 && group.all { other -> other.grams==it.grams }
        }
    }

// An explicit gram weight for the *same* named or measured serving can anchor a
// non-mass nutrition basis. An unrelated option is insufficient evidence.
internal fun Product.withOptions(options:List<ServingOption>):Product {
    val reliable=options.consistentOptions()
    val links=last.links.toMutableMap()
    val gramRatio=unitRatio("г",base.unit) ?: run {
        val ratios=reliable.mapNotNull { option ->
            val amount=measure(option.title)
            val equivalent=if(amount!=null) {
                unitRatio(amount.unit,base.unit)?.times(amount.amount.raw().toBigDecimal())
            } else {
                links.entries.singleOrNull { it.key.servingKey()=="named:"+option.title.servingKey() }?.value?.toBigDecimal()
            } ?: return@mapNotNull null
            equivalent.divide(option.grams.raw().toBigDecimal(),30,java.math.RoundingMode.HALF_UP)
        }.distinct()
        val ratio=ratios.singleOrNull() ?: return this
        links["г"]=ratio.stripTrailingZeros().toPlainString()
        ratio
    }
    val volumes=mutableMapOf<String,MutableSet<String>>()
    for(option in reliable) {
        val title=option.title.trim()
        val weight=option.grams.raw().toBigDecimal()*gramRatio
        val size=measure(title)
        if(size==null) {
            val key=links.keys.firstOrNull { it.equals("named:$title",true) } ?: "named:$title"
            val old=links[key]?.toBigDecimal()
            if(old==null) links[key]=weight.stripTrailingZeros().toPlainString()
            else if((old-weight).abs()>old.movePointLeft(18)) links.remove(key)
        } else if(unitRatio(size.unit,"мл")!=null && unitRatio(size.unit,base.unit)==null) {
            val perUnit=weight.divide(size.amount.raw().toBigDecimal(),30,java.math.RoundingMode.HALF_UP)
            volumes.getOrPut(size.unit) { mutableSetOf() }.add(perUnit.stripTrailingZeros().toPlainString())
        }
    }
    for((unit,values) in volumes) {
        links[unit]?.let { values.add(it) }
        if(values.size==1) links[unit]=values.single() else links.remove(unit)
    }
    return copy(last=last.copy(links=links.entries.take(220).associate { it.toPair() }))
}

internal class FatSecret(
    private val details: (Long,Map<String,String>) -> String = { _,_ -> error("Missing detail transport") },
    private val post: (String,Map<String,String>,JsonObject) -> JsonElement) {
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

    private fun headers(session:JsonObject,text:String,locale:Locale):Map<String,String> {
        val market = if (russianBarcode(text) || text.any { it in 'А'..'я' || it == 'ё' || it == 'Ё' }) Locale.forLanguageTag("ru-RU") else locale
        return base + session.mapValues { it.value.jsonPrimitive.content } + mapOf(
            "Authorization" to "FatSecret",
            "fs_language_locale" to market.language.ifEmpty { "en" },
            "fs_market_locale" to market.country.ifEmpty { if (market.language == "ru") "RU" else "US" })
    }
    fun detail(session:JsonObject,id:Long,query:String,locale:Locale,
               observeIron:((IronDetailEvidence)->Unit)?=null): FoodHit {
        require(id>0)
        val xml=recipeXml(details(id,headers(session,query,locale)),observeIron)
        val options=xml["options"]!!.jsonArray.mapNotNull {
            val row=it.jsonObject
            val weight=runCatching { number(row.getValue("gramWeight").jsonPrimitive.content) }.getOrNull() ?: return@mapNotNull null
            val name=row["description"]?.jsonPrimitive?.content ?: return@mapNotNull null
            if(weight>0 && name.isNotBlank() && name.length<=100) ServingOption(name.trim(),weight) else null
        }.consistentOptions()
        val food=foodRows(xml).withCode(query).first()
        check(food.remoteId==null || food.remoteId==id)
        return food.copy(remoteId=id,product=food.product?.withOptions(options),options=options,detailed=true,image=xml["photoUrl"]?.jsonPrimitive?.content)
    }
    fun search(session: JsonObject,query: String,locale: Locale,page:Int=0): List<FoodHit> {
        val text=query.trim()
        require(text.length in 1..256 && page>=0)
        val headers=headers(session,text,locale)
        val result = if (isGtin(text)) {
            post("barcode-verification/v1/scan",headers,buildJsonObject {
                put("barcode",text)
                put("deviceCanPrompt",false)
            })
        } else post("food/v1/search",headers,buildJsonObject {
            put("SearchExpression",text)
            put("PageNumber",page)
            put("PageSize",20)
        })
        if (isGtin(text) && result is JsonObject) {
            val idField=result.keys.firstOrNull { it.replace("_","").equals("foodId",ignoreCase=true) }
                ?: return foodRows(result).take(1).withCode(text)
            check("error" !in result)
            val id = result.getValue(idField).jsonPrimitive
            if (id == JsonNull || id.long == 0L) return emptyList()
            require(id.long > 0)
            return listOf(detail(session,id.long,text,locale))
        }
        return foodRows(result).take(20).withCode(text)
    }
}

internal fun List<FoodHit>.withCode(text: String) = if (!isGtin(text)) this else map {
    it.copy(product = it.product?.copy(codes = listOf(text)))
}

internal fun foodRows(node: JsonElement,depth: Int = 0): List<FoodHit> {
    check(depth < 8)
    if (node is JsonArray) return node.take(20).flatMap { foodRows(it,depth+1) }
    val fields = node.jsonObject.mapKeys { it.key.lowercase().replace("_","") }
    check("error" !in fields)
    fun field(vararg keys: String) = keys.firstNotNullOfOrNull {
        (fields[it] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty)
    }
    val name = field("foodname","recipename","name","title")
    if (name != null) {
        val metadata = field("shortdescription")?.split("S#E{P<A*R*A>T}O!R")
            ?.chunked(2)?.filter { it.size == 2 }?.associate { it.first() to it.last() }.orEmpty()
        fun value(vararg keys: String) = field(*keys)?.toBigDecimalOrNull()
            ?.takeIf { it.signum() >= 0 && it < java.math.BigDecimal("100000000") }
            ?.movePointRight(6)?.setScale(0,java.math.RoundingMode.HALF_UP)?.longValueExact()
            ?.takeIf { it < 100000000L*SCALE }
        fun display(vararg keys: String) = value(*keys)?.let {
            java.math.BigDecimal.valueOf(it,6).setScale(1,java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        }
        val grams = display("gramsperportion")?.takeUnless { it == "0" }
        val declared=field("defaultportiondescription","servingdescription","portion") ?: metadata["ssize"]
        val portion = declared ?: grams?.let { "$it g" }
        val details = listOfNotNull(name,field("brandname","brand") ?: metadata["mname"],
            field("fooddescription","description"),portion,
            display("energyperportion","calories","kcal")?.let { "$it kcal" },
            display("energykj","kilojoules")?.let { "$it kJ" },
            display("proteinperportion","protein")?.let { "P $it" },
            display("fatperportion","fat")?.let { "F $it" },
            display("carbohydrateperportion","carbohydrate","carbs")?.let { "C $it" })
        val extras=mapOf(4 to "alcohol",5 to "fiber",6 to "sugar",7 to "salt",8 to "sodium",
            9 to "saturatedfat",11 to "potassium",12 to "calcium",13 to "magnesium",14 to "iron",
            15 to "vitamind",16 to "vitaminc",17 to "vitaminb12",18 to "caffeine")
            .mapNotNull { (index,key) -> value(key+"perportion")?.let { index to it } }.toMap()
        val nutrients = Nutrients(value("energyperportion","calories","kcal"),value("proteinperportion","protein"),
            value("fatperportion","fat"),value("carbohydrateperportion","carbohydrate","carbs"),extras)
        val weight=value("gramsperportion")?.takeIf { it>0 }
        val basis=measure(declared)
        val base=weight?.let { Portion(it,"г") } ?: basis ?: Portion(SCALE,"порц.")
        val links=mutableMapOf<String,String>()
        if(weight!=null && basis!=null && unitRatio(basis.unit,"мл")!=null) {
            links[basis.unit]=weight.toBigDecimal().divide(basis.amount.toBigDecimal(),30,
                java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        }
        if(declared!=null && basis==null && declared.length<=100 && declared.none(Char::isISOControl)) {
            links["named:$declared"]=base.amount.raw()
        }
        val title = listOfNotNull(name,field("brandname","brand") ?: metadata["mname"],
            portion.takeIf { base.unit == "порц." }).joinToString(" · ").take(180)
        val product = if (nutrients.values().all { it == null } && extras.isEmpty()) null else Product("",title,base,nutrients,last=base.copy(links=links))
        return listOf(FoodHit(details.joinToString(" · ").take(500),product,field("id","foodid","recipeid")?.toLongOrNull()))
    }
    for (key in listOf("foods","food","results","items","recipes","recipe","data","result","searchresults")) {
        val child = fields[key] ?: continue
        return if (child == JsonNull) emptyList() else foodRows(child,depth+1)
    }
    check(fields["totalresults"]?.jsonPrimitive?.content == "0" || fields["found"] == JsonPrimitive(false))
    return emptyList()
}

// Accepted explicit XML units belong to the same already supported scalar fields.
// A different unit, %DV or IU is not an absolute amount in the app's unit.
private val portionUnits=buildMap {
    for((unit,names) in mapOf("kcal" to "energy calories kcal", "g" to "grams protein fat carbohydrate carbs alcohol fiber sugar salt saturatedfat",
        "mg" to "sodium potassium calcium magnesium iron vitaminc caffeine", "ug" to "vitamind vitaminb12")) {
        names.split(" ").forEach { put(it,unit) }
    }
}
private fun org.w3c.dom.Node.unambiguousScalar():Boolean {
    if (!hasAttributes()) return true
    val key=nodeName.lowercase().replace("_","").removeSuffix("perportion")
    val expected=portionUnits[key] ?: return true // names and other metadata
    if(attributes.length!=1) return false
    val unit=attributes.getNamedItem("unit")?.nodeValue?.trim()?.lowercase()
        ?.replace('µ','u')?.replace('μ','u')?.let { if(it=="mcg") "ug" else it }
    return unit==expected
}

// Deliberately closed vocabulary. Never surface node values, unexpected tag names,
// attributes, another serving's values, transport fields, or raw XML to the audit.
internal data class IronFieldEvidence(val kind:String,val unit:String)
internal data class IronDetailEvidence(val oneTablet:Boolean,val fields:Map<String,IronFieldEvidence>)
private val explicitServingFields=setOf("defaultportiondescription","servingdescription","portion")
private val oneTabletDeclaration=Regex("""(?iu)1[\s\p{Z}]+(?:tablet|таблетка|таблетку|табл\.?)""")
private fun explicitlyOneTablet(root:org.w3c.dom.Node):Boolean {
    var found=false
    val children=root.childNodes
    for(i in 0 until children.length) {
        val node=children.item(i)
        if(node.nodeName.lowercase().replace("_","") !in explicitServingFields) continue
        if(node.childNodes.length!=1 || node.firstChild.nodeType !in
            listOf(org.w3c.dom.Node.TEXT_NODE,org.w3c.dom.Node.CDATA_SECTION_NODE) ||
            !oneTabletDeclaration.matches(node.firstChild.nodeValue.orEmpty().trim())) return false
        found=true
    }
    return found
}
private val ironAuditAliases=mapOf(
    "ironperportion" to "iron_per_portion",
    "ironmgperportion" to "iron_mg_per_portion",
    "iron" to "iron_unqualified",
    "ironmg" to "iron_mg_unqualified",
    "ironpercent" to "iron_percent",
    "ironpercentdailyvalue" to "iron_percent_daily_value",
    "irondv" to "iron_dv"
)
private fun observeDetailIron(root:org.w3c.dom.Node):Map<String,IronFieldEvidence> = buildMap {
    fun scan(parent:org.w3c.dom.Node,prefix:String) {
        val children=parent.childNodes
        for(i in 0 until children.length) {
            val node=children.item(i)
            val key=node.nodeName.lowercase().replace("_","")
            if(prefix.isEmpty() && key in setOf("nutrition","nutrients","nutritionfacts")) {
                scan(node,"nutrition_")
                continue
            }
            val alias=ironAuditAliases[key] ?: continue
            val unit=when(node.attributes?.getNamedItem("unit")?.nodeValue?.trim()?.lowercase()) {
                null -> "unspecified"
                "mg" -> "mg"
                "g" -> "g"
                "ug","µg","μg","mcg" -> "ug"
                "%","%dv","percent" -> "percent"
                "iu" -> "iu"
                else -> "unrecognized"
            }
            val scalar=node.childNodes.length==1 && node.firstChild.nodeType in
                listOf(org.w3c.dom.Node.TEXT_NODE,org.w3c.dom.Node.CDATA_SECTION_NODE)
            val kind=if(!scalar) {
                if(node.hasChildNodes()) "structured" else "empty"
            } else {
                val n=node.firstChild.nodeValue.orEmpty().trim().takeIf { it.length<=48 }?.toBigDecimalOrNull()
                when(n?.signum()) {
                    -1 -> "negative"
                    0 -> "zero"
                    1 -> "positive"
                    else -> "nonnumeric"
                }
            }
            val name=prefix+alias
            val evidence=IronFieldEvidence(kind,unit)
            val old=get(name)
            put(name,if(old==null || old==evidence) evidence else IronFieldEvidence("ambiguous","ambiguous"))
        }
    }
    scan(root,"")
}

// Parse only direct children. Nested allergen names are not product names.
private fun recipeXml(xml: String,observeIron:((IronDetailEvidence)->Unit)?=null): JsonObject {
    require(!xml.contains("<!DOCTYPE",ignoreCase=true))
    val parser = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
    parser.setEntityResolver { _,_ -> error("External references are disabled") }
    val root = parser.parse(org.xml.sax.InputSource(xml.reader())).documentElement
    require(root.tagName == "recipe")
    if(observeIron!=null) {
        val oneTablet=explicitlyOneTablet(root)
        observeIron(IronDetailEvidence(oneTablet,if(oneTablet) observeDetailIron(root) else emptyMap()))
    }
    return buildJsonObject {
        val options=mutableListOf<JsonObject>()
        val children = root.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child.nodeName=="recipeportion") {
                val parts=child.childNodes
                options+=buildJsonObject {
                    for (j in 0 until parts.length) {
                        val part=parts.item(j)
                        if (part.nodeName in listOf("description","gramWeight")) put(part.nodeName,part.textContent.trim())
                    }
                }
            }
            if (child.nodeType == org.w3c.dom.Node.ELEMENT_NODE && child.childNodes.length == 1) {
                val only=child.firstChild
                val scalar=only.nodeType==org.w3c.dom.Node.TEXT_NODE || only.nodeType==org.w3c.dom.Node.CDATA_SECTION_NODE
                // The plain per-portion format has implicit units. Never flatten a nested
                // percent or discard unit annotations and silently read it as mg/g/µg.
                if (scalar && child.unambiguousScalar())
                    put(child.nodeName,child.textContent)
            }
        }
        put("options",JsonArray(options))
        val all=root.getElementsByTagName("*")
        for(i in 0 until all.length) {
            val el=all.item(i)
            if(el.nodeName.lowercase() in listOf("imageurl","thumbnailurl","image","photo","url") &&
                el.textContent.trim().startsWith("https://")) {
                put("photoUrl",el.textContent.trim())
                break
            }
        }
    }
}
