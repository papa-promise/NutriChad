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
                    change: (Draft) -> Unit, edit: (Item?,Int) -> Unit, done: () -> Unit, back: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    val products = (catalog+d.changes).associateBy { it.id }.values.toList()
    val choices = if (tab == 2) history.map { it.item }.distinct() else products.map { Item(it) }
    val found = choices.filter { item -> query.key().split(" ").all { it in item.snapshot.name.key() } }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Action("‹",click = back)
            Label("   Добавить · "+LocalDate.parse(d.day).label("dd.MM.yy"),Role.headerText,17,true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("Мои","Поиск","Прошлая еда").forEachIndexed { index,name ->
                Action(name,Modifier.weight(if (index == 2) 1.6f else 1f),tab == index) { tab = index }
            }
        }
        Field(if (tab == 1) "Поиск на устройстве" else "Название",query,Modifier.fillMaxWidth()) { query = it }
        LazyColumn(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (found.isEmpty()) item {
                Label(if (query.isBlank()) "Здесь пока пусто" else "Ничего не найдено",Role.hint)
            }
            items(found) { item ->
                Row(Modifier.fillMaxWidth().clip(rounded).background(colors[Role.foodBg])
                    .clickable { edit(item,-1) }.padding(7.dp),
                    verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PhotoView(item.snapshot.photoId,store)
                    Column(Modifier.weight(1f)) {
                        Label(item.snapshot.name.ifBlank { "Неизвестен" },Role.foodText,15,true)
                        Label("${listOf(item).total(0)} ккал",Role.hint,12)
                    }
                    Action("+ ${item.portion.amount.raw()} ${item.portion.unit}") {
                        change(d.copy(items = d.items+item))
                    }
                }
            }
        }
        if (d.items.isNotEmpty()) {
            Label("Выбрано · ${d.items.size}     ${d.items.total(0)} ккал",Role.energy,14,true)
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
            Action("+ Продукт / КБЖУ",Modifier.weight(1.3f)) { edit(null,-1) }
            Action("Готово",Modifier.weight(1f),true,done)
        }
    }
}

@Composable fun Editor(original: Item?, id: String, store: Store, photo: String?, pick: () -> Unit,
                       back: () -> Unit, save: (Item,Boolean) -> Unit) {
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
            Label(if (p == null) "   Новый продукт" else "   Порция и состав",Role.headerText,18,true)
        }
        Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            PhotoView(photo,store)
            Action("Фото",click = pick)
            Field("Название",name,Modifier.weight(1f)) { name = it.take(180) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            units.forEach { u -> Action(u,primary = unit == u) { unit = u } }
        }
        if (p != null && p.base.unit != unit) Label("Новая база в $unit. Проверьте состав, автоматического перевода нет.",Role.warning)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Field("База, $unit",base,Modifier.weight(1f),true) { base = it }
            Field("Съедено, $unit",amount,Modifier.weight(1f),true) { amount = it }
        }
        Label("Состав на $base $unit",Role.dim)
        repeat(2) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(2) { col ->
                    val i = row*2+col
                    Field(listOf("Ккал","Белки, г","Жиры, г","Углеводы, г")[i],fields[i],Modifier.weight(1f),true) {
                        fields = fields.toMutableList().apply { set(i,it) }
                    }
                }
            }
        }
        n?.calculate()?.let { result ->
            Action("Рассчитать") { fields = result.values().map { it?.raw().orEmpty() } }
        }
        n?.warning()?.let { Label("Разница с расчётом по БЖУ · $it ккал",Role.warning) }
        if (error) Label("Проверьте порции и заполните хотя бы одно поле состава",Role.danger)
        Action("В набор",Modifier.fillMaxWidth(),true) {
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
