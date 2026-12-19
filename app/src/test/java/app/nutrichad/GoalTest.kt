package app.nutrichad

import org.junit.Assert.*
import org.junit.Test
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

class GoalTest {
    private val date = "2026-12-20"
    private val goals = Settings(goal = 900,proteinGoal = number("50"),fatGoal = number("12.5"),
        carbsGoal = number("100"),workouts = listOf(Workout("ride",date,"Ride",600,200,100)))
    private val food = Item(Product("1","Food",Portion(SCALE,"шт"),
        Nutrients(number("500"),number("60"),number("6.25"),null)))

    @Test fun progressUsesEachTargetAndPreservesUnknowns() {
        val stats = listOf(food).progress(goals,date)
        assertEquals(listOf("50,0%","120,0%","50,0%","—"),stats.map { it.value(true) })
        assertEquals("55,6%",listOf(food).progress(goals,"2026-12-19")[0].value(true))
        val partial = listOf(food,Item(food.snapshot.copy(nutrients = Nutrients(SCALE,null,null,null))))
        assertEquals("120,0%*",partial.progress(goals,date)[1].value(true))
        assertEquals("—",listOf(food).progress(Settings(),date)[1].value(true))
        assertEquals("0,0%",emptyList<Item>().progress(goals,date)[1].value(true))
    }
    @Test fun restoreOldAndNewSettings() {
        assertNull(Json.decodeFromString<Settings>("""{"goal":2250}""").proteinGoal)
        val saved = goals.copy(showPercent = true)
        assertEquals(saved,Json.decodeFromString<Settings>(Json.encodeToString(saved)))
        assertThrows(IllegalArgumentException::class.java) { goals.copy(fatGoal = 0) }
    }
}
