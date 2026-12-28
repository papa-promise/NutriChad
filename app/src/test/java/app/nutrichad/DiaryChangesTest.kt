package app.nutrichad

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class DiaryChangesTest {
    @Test fun foodEditorAcceptsWholeHoursWithoutBroadeningOtherParsers() {
        assertEquals(0,parseFoodEditorMinute("0"))
        assertEquals(420,parseFoodEditorMinute("7"))
        assertEquals(420,parseFoodEditorMinute("07"))
        assertEquals(1020,parseFoodEditorMinute("17"))
        assertEquals(1380,parseFoodEditorMinute("23"))
        assertEquals(1439,parseFoodEditorMinute("23:59"))
        for (invalid in listOf("", "24", "-1", "17:60", " 7 ", "７", "007")) {
            assertNull(parseFoodEditorMinute(invalid))
        }
        assertNull(parseMinute("17"))
    }

    @Test fun portraitReflectsAtWallsAndCorners() {
        assertEquals(0f,reflectedPosition(12f,0f),0f)
        assertEquals(60f,reflectedPosition(60f,60f),0f)
        assertEquals(58f,reflectedPosition(62f,60f),0f)
        assertEquals(2f,reflectedPosition(242f,60f),0f)
        for(t in 0..600) {
            assertTrue(reflectedPosition(t*40f,123f) in 0f..123f)
            assertTrue(reflectedPosition(t*31f,197f) in 0f..197f)
        }
    }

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
        assertEquals(350,ride.suggested(40))
        assertEquals(350,ride.suggested(0))
        assertEquals(0,rows.last().suggested(100))
        val s=Settings(goal=1800,workouts=listOf(ride.copy(extra=140,confirmed=true))).merge(rows).merge(rows)
        assertEquals(1940L,s.target(ride.date))
        assertEquals(1800L,s.target(end.toString()))
        assertEquals(1800,s.goal)
        assertEquals(1850L,s.copy(workouts=listOf(ride.copy(extra=50))).target(ride.date))
        assertEquals(1800L,s.copy(workouts=emptyList()).target(ride.date))
    }
}
