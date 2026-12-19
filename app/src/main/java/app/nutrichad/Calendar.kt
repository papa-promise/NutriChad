package app.nutrichad

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.semantics.Role as UiRole
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import java.time.LocalDate

private val dayShape = RoundedCornerShape(12.dp)
private val dayGap = 6.dp

@Composable private fun NavKey(symbol: String, description: String, click: () -> Unit) {
    Box(Modifier.size(48.dp).clip(rounded).background(colors[Role.card])
        .semantics { contentDescription = description }
        .clickable(role = UiRole.Button, onClick = click), contentAlignment = Alignment.Center) {
        Text(symbol, color = colors[Role.headerText], fontSize = with(LocalDensity.current) {
            minOf(26f, 32.dp.toSp().value).sp
        }, fontWeight = FontWeight.Bold)
    }
}

@Composable fun WeekHeader(day: LocalDate, settings: () -> Unit, calendar: () -> Unit, pick: (LocalDate) -> Unit) {
    Row(Modifier.fillMaxWidth().background(colors[Role.headerBg]), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NavKey("⋯", tr(R.string.settings), settings)
        BoxWithConstraints(Modifier.weight(1f).clip(rounded)
            .clickable(onClickLabel = tr(R.string.open_calendar), role = UiRole.Button, onClick = calendar)
            .heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
            val short = maxWidth < 136.dp * LocalDensity.current.fontScale
            val month = day.label(if (short) "LLL yyyy" else "LLLL yyyy")
            Label(month.replaceFirstChar { it.titlecase() } + " ▾", Role.headerText, 16, true)
        }
        NavKey("‹", tr(R.string.previous_week)) { pick(day.minusWeeks(1)) }
        NavKey("›", tr(R.string.next_week)) { pick(day.plusWeeks(1)) }
    }
}

@Composable private fun weekday(date: LocalDate) = date.label("EE").take(2).replaceFirstChar { it.titlecase() }

@Composable private fun DayDot(role: Role) {
    Spacer(Modifier.size(5.dp).background(colors[role], CircleShape))
}

@Composable private fun DateRow(first: LocalDate, day: LocalDate, today: LocalDate, days: Set<String>,
                                month: LocalDate?, pick: (LocalDate) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(dayGap)) {
        repeat(7) { i ->
            val date = first.plusDays(i.toLong())
            val chosen = date == day
            val marked = date.toString() in days
            val current = date == today
            val inMonth = month == null || date.month == month.month
            val background = when {
                chosen -> Role.daySelected
                month == null -> Role.headerBg
                inMonth -> Role.card
                else -> Role.bg
            }
            val foreground = when {
                chosen -> Role.dayText
                current -> Role.today
                inMonth -> Role.day
                else -> Role.dim
            }
            val description = date.label("EEEE, d MMMM yyyy") +
                (if (current) ", " + tr(R.string.today) else "") +
                (if (marked) ", " + tr(R.string.has_entries) else "")
            Column(Modifier.weight(1f).clip(dayShape).background(colors[background])
                .then(if (current && !chosen) Modifier.border(1.dp, colors[Role.today], dayShape) else Modifier)
                .semantics { selected = chosen; contentDescription = description }
                .clickable(role = UiRole.Button) { pick(date) }
                .heightIn(min = 48.dp).padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
                if (month == null) Label(weekday(date), if (chosen) Role.dayText else Role.dim, 11)
                else Spacer(Modifier.height(5.dp))
                Text(date.dayOfMonth.toString(), color = colors[foreground], fontSize = 15.sp,
                    lineHeight = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                if (marked) DayDot(if (chosen) Role.selectedDot else Role.dot)
                else Spacer(Modifier.size(5.dp))
            }
        }
    }
}

@Composable fun Week(day: LocalDate, days: List<String>, pick: (LocalDate) -> Unit) {
    DateRow(day.minusDays(day.dayOfWeek.value - 1L), day, LocalDate.now(), remember(days) { days.toSet() }, null, pick)
}

@Composable fun Calendar(day: LocalDate, days: List<String>, pick: (LocalDate) -> Unit, back: () -> Unit) {
    var month by rememberSaveable(day) { mutableStateOf(day.withDayOfMonth(1).toString()) }
    val start = LocalDate.parse(month)
    val monday = start.minusDays(start.dayOfWeek.value - 1L)
    val today = LocalDate.now()
    val marked = remember(days) { days.toSet() }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                NavKey("‹", tr(R.string.previous_month)) { month = start.minusMonths(1).toString() }
                Text(start.label("LLLL yyyy").replaceFirstChar { it.titlecase() },
                    Modifier.weight(1f).clip(rounded)
                        .clickable(onClickLabel = tr(R.string.today), role = UiRole.Button) { pick(LocalDate.now()) }
                        .padding(vertical = 10.dp), color = colors[Role.headerText], fontSize = 19.sp,
                    lineHeight = 23.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                NavKey("›", tr(R.string.next_month)) { month = start.plusMonths(1).toString() }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(dayGap)) {
                    repeat(7) { i ->
                        Text(weekday(monday.plusDays(i.toLong())), Modifier.weight(1f), color = colors[Role.dim],
                            fontSize = 12.sp, textAlign = TextAlign.Center)
                    }
                }
                val weeks = (start.dayOfWeek.value - 1 + start.lengthOfMonth() + 6) / 7
                repeat(weeks) { index ->
                    DateRow(monday.plusWeeks(index.toLong()), day, today, marked, start, pick)
                }
            }
            HorizontalDivider(color = colors[Role.divider])
            Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DayDot(Role.dot)
                Label(tr(R.string.has_entries), Role.dim, 13)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Action(tr(R.string.back), Modifier.weight(1f), click = back)
                Action(tr(R.string.today), Modifier.weight(1f), true) { pick(LocalDate.now()) }
            }
        }
    }
}
