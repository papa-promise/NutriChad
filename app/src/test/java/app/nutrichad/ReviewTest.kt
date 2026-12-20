package app.nutrichad

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ReviewTest {
    @Test fun exponentialDecayAcrossMidnightAndMultipleDrinks() {
        val h=3600000L
        val doses=listOf(Dose(9*h,100.0),Dose(14*h,80.0))
        assertEquals(130.0,estimate(doses,14*h,5.0,30.0).first,1e-8)
        assertEquals(50.0,estimate(listOf(Dose(23*h,100.0)),28*h,5.0,30.0).first,1e-8)
        assertEquals(0L,estimate(doses,8*h,5.0,30.0).second)
        assertEquals(300L,estimate(doses,9*h,5.0,50.0).second)
        assertEquals(0L,estimate(doses,40*h,5.0,30.0).second)
        assertTrue(runCatching { Settings(caffeineTarget=0.0) }.isFailure)
    }

    @Test fun caffeineFromStructuredServing() {
        fun drink(field:String) = Item(requireNotNull(foodRows(Json.parseToJsonElement(
            """{"name":"Espresso","gramsperportion":100,"calories":5$field}""")).single().product))
        val missing=drink("")
        assertNull(missing.value(18))
        assertEquals(0.0,drink(",\"caffeineperportion\":0").value(18)!!.toDouble(),0.0)
        val cup=drink(",\"caffeineperportion\":60")
        assertEquals(30.0,cup.copy(portion=Portion(50*SCALE,"г")).value(18)!!.toDouble(),0.0)
        val large=cup.copy(portion=Portion(200*SCALE,"г"))
        assertEquals(120.0,large.value(18)!!.toDouble(),0.0)
        assertEquals(25.0,large.copy(caffeineMg=25*SCALE).value(18)!!.toDouble(),0.0)
        assertFalse(listOf(missing,cup).total(18).contains("*"))
    }
}
