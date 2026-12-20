package app.nutrichad

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class DiaryChangesTest {
    @Test fun goalsByEnergyAndMass() {
        assertEquals(2000L,macroCalories(listOf(150*SCALE,80*SCALE,170*SCALE)))
        assertEquals("36",macroDisplay(80*SCALE,1,2,2000))
        assertEquals(80*SCALE,macroGrams("36",1,2,2000))
        assertEquals(number("453.59237"),macroGrams("1",0,1,null))
        assertEquals("1",macroDisplay(number("453.59237"),0,1,null))
        assertEquals(number("55.555556"),macroGrams("25",1,2,2000))
        assertNull(macroGrams("25",0,2,0))
        assertNull(macroGrams("101",1,2,1500))
        assertNull(macroGrams("-1",0,0,null))
    }

    @Test fun localWeekWithFractionalEnergy() {
        val end=LocalDate.parse("2026-03-07")
        val rows=activities("""[
            {"id":"ride","start_date_local":"2026-03-01T23:59:00","moving_time":123,"calories":350.0},
            {"id":"run","start_date_local":"2026-03-07","moving_time":45},
            {"id":"old","start_date_local":"2026-02-28","moving_time":200,"calories":50}
        ]""",end,end.minusDays(6))
        assertEquals(2,rows.size)
        val ride=rows.first()
        assertEquals(350,ride.suggested(100))
        assertEquals(140,ride.suggested(40))
        assertEquals(0,ride.suggested(0))
        assertEquals(0,rows.last().suggested(100))
        val s=Settings(goal=1800,workouts=listOf(ride.copy(extra=140,confirmed=true))).merge(rows).merge(rows)
        assertEquals(1940L,s.target(ride.date))
        assertEquals(1800L,s.target(end.toString()))
        assertEquals(1800,s.goal)
        assertEquals(1850L,s.copy(workouts=listOf(ride.copy(extra=50))).target(ride.date))
        assertEquals(1800L,s.copy(workouts=emptyList()).target(ride.date))
    }
}
