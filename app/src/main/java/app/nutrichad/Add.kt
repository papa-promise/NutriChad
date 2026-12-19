package app.nutrichad

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import java.time.LocalDate

@Composable fun Add(d: Draft, catalog: List<Product>, history: List<Entry>, store: Store,
                    change: (Draft) -> Unit, edit: (Item?,Int) -> Unit, done: () -> Unit, back: () -> Unit, api: Providers? = null) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    val products = (catalog+d.changes).associateBy { it.id }.values.toList()
    val choices = if (tab == 2) history.map { it.item }.distinct() else products.map { Item(it) }
    val found = choices.filter { item -> query.key().split(" ").all { it in item.snapshot.name.key() } }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Action("‹",click = back)
            Label(ctx.getString(R.string.add_title)+LocalDate.parse(d.day).label("dd.MM.yy"),Role.headerText,17,true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(ctx.getString(R.string.mine),ctx.getString(R.string.search),ctx.getString(R.string.history)).forEachIndexed { index,name ->
                Action(name,Modifier.weight(if (index == 2) 1.6f else 1f),tab == index) { tab = index }
            }
        }
        Field(if (tab == 1) ctx.getString(R.string.search_local) else ctx.getString(R.string.name),query,Modifier.fillMaxWidth()) { query = it }
        LazyColumn(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (found.isEmpty()) item {
                Label(if (query.isBlank()) ctx.getString(R.string.empty) else ctx.getString(R.string.no_results),Role.hint)
            }
            items(found) { item ->
                Row(Modifier.fillMaxWidth().clip(rounded).background(colors[Role.foodBg])
                    .clickable { edit(item,-1) }.padding(7.dp),
                    verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PhotoView(item.snapshot.photoId,store)
                    Column(Modifier.weight(1f)) {
                        Label(item.snapshot.name.ifBlank { ctx.getString(R.string.unknown) },Role.foodText,15,true)
                        Label(ctx.getString(R.string.energy_value, ctx.localized(listOf(item).total(0))),Role.hint,12)
                    }
                    Action("+ ${ctx.localized(item.portion.amount.raw())} ${ctx.unitName(item.portion.unit)}") {
                        change(d.copy(items = d.items+item))
                    }
                }
            }
            if (tab == 1 && api != null) item { Column { FoodSearch(api,query) } }
        }
        if (d.items.isNotEmpty()) {
            Label(ctx.getString(R.string.selected_foods, d.items.size, ctx.localized(d.items.total(0))),Role.energy,14,true)
            LazyColumn(Modifier.weight(0.9f)) {
                itemsIndexed(d.items) { i,item ->
                    FoodRow(item,"","×",{ edit(item,i) }) {
                        val left = d.items.toMutableList().apply { removeAt(i) }
                        change(d.copy(items = left, changes = d.changes.filter { p -> left.any { it.snapshot.id == p.id } }))
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Action(ctx.getString(R.string.new_food),Modifier.weight(1.3f)) { edit(null,-1) }
            Action(ctx.getString(R.string.done),Modifier.weight(1f),true,done)
        }
    }
}

@Composable fun Editor(original: Item?, id: String, store: Store, photo: String?, pick: () -> Unit,
                       back: () -> Unit, save: (Item,Boolean) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val p = original?.snapshot
    var name by rememberSaveable { mutableStateOf(p?.name.orEmpty()) }
    var unit by rememberSaveable { mutableStateOf(p?.base?.unit ?: "г") }
    var base by rememberSaveable { mutableStateOf(p?.base?.amount?.raw() ?: "100") }
    var amount by rememberSaveable { mutableStateOf(original?.portion?.amount?.raw() ?: "100") }
    var fields by rememberSaveable {
        mutableStateOf(List(4) { p?.nutrients?.values()?.get(it)?.raw().orEmpty() })
    }
    var error by rememberSaveable { mutableStateOf(false) }
    val n = runCatching {
        val v = fields.map { if (it.isBlank()) null else number(it) }
        Nutrients(v[0],v[1],v[2],v[3])
    }.getOrNull()
    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Action("‹",click = back)
            Label(if (p == null) ctx.getString(R.string.create_food) else ctx.getString(R.string.composition),Role.headerText,18,true)
        }
        Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            PhotoView(photo,store)
            Action(ctx.getString(R.string.photo),click = pick)
            Field(ctx.getString(R.string.name),name,Modifier.weight(1f)) { name = it.take(180) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            units.forEach { u -> Action(ctx.unitName(u),primary = unit == u) { unit = u } }
        }
        if (p != null && p.base.unit != unit) Label(ctx.getString(R.string.unit_warning, ctx.unitName(unit)),Role.warning)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Field(ctx.getString(R.string.base, ctx.unitName(unit)),base,Modifier.weight(1f),true) { base = it }
            Field(ctx.getString(R.string.amount, ctx.unitName(unit)),amount,Modifier.weight(1f),true) { amount = it }
        }
        Label(ctx.getString(R.string.per, base, ctx.unitName(unit)),Role.dim)
        repeat(2) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(2) { col ->
                    val i = row*2+col
                    Field(listOf(ctx.getString(R.string.kcal),ctx.getString(R.string.protein_g),ctx.getString(R.string.fat_g),ctx.getString(R.string.carbs_g))[i],fields[i],Modifier.weight(1f),true) {
                        fields = fields.toMutableList().apply { set(i,it) }
                    }
                }
            }
        }
        n?.calculate()?.let { result ->
            Action(ctx.getString(R.string.calculate)) { fields = result.values().map { it?.raw().orEmpty() } }
        }
        n?.warning()?.let { Label(ctx.getString(R.string.difference, it),Role.warning) }
        if (error) Label(ctx.getString(R.string.check_fields),Role.danger)
        Action(ctx.getString(R.string.add_item),Modifier.fillMaxWidth(),true) {
            val item = runCatching {
                val portion = Portion(number(amount),unit)
                val product = Product(id,name.trim(),Portion(number(base),unit),requireNotNull(n),photo,
                    p?.revision ?: 1,p?.last ?: portion)
                Item(product,portion).also { it.validate() }
            }.getOrNull()
            if (item == null) error = true
            else {
                val changed = item.snapshot != p
                save(if (changed && p != null) item.copy(snapshot = item.snapshot.copy(revision = p.revision+1)) else item,changed)
            }
        }
    }
}
