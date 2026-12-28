package app.nutrichad

import org.junit.Assert.*
import org.junit.Test

class RemoteServingSelectionTest {
    @Test fun acceptedServingSurvivesLateDismissalAndOnlyOpensEditorOnce() {
        val selection=RemoteServingSelection()
        val food=FoodHit("Rice")
        var editorCalls=0
        selection.open(food)
        assertTrue(selection.begin(food))
        selection.dismiss()
        assertSame(food,selection.hit)
        assertFalse(selection.begin(food))
        if(selection.consume(food,active=true)) editorCalls++
        if(selection.consume(food,active=true)) editorCalls++
        selection.release(food)
        assertNull(selection.hit)
        assertEquals(1,editorCalls)
    }

    @Test fun dismissalBeforeAcceptanceAndStaleResultsCannotOpenEditor() {
        val selection=RemoteServingSelection()
        val food=FoodHit("Rice")
        val replacement=FoodHit("Other food")
        selection.open(food)
        selection.dismiss()
        assertFalse(selection.begin(food))

        selection.open(food)
        assertTrue(selection.begin(food))
        assertFalse(selection.consume(food,active=false))
        selection.release(food)
        selection.dismiss()
        selection.open(replacement)
        assertFalse(selection.consume(food,active=true))
        assertTrue(selection.begin(replacement))
        assertTrue(selection.consume(replacement,active=true))
    }
}
