package io.github.aiexile.flykit

import io.github.aiexile.flykit.ui.togglePackage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SelectionTest {
    @Test fun reselectMovesAppToEndWithoutEditingSavedOrder() {
        val saved = listOf("c", "a", "b")
        val draft = togglePackage(saved, "a", EdgeSettings.MAX_APPS)!!
        assertEquals(listOf("c", "b"), draft)
        assertEquals(listOf("c", "b", "a"), togglePackage(draft, "a", EdgeSettings.MAX_APPS))
        assertEquals(listOf("c", "a", "b"), saved)
    }

    @Test fun onlyShortcutsHaveASixAppLimit() {
        val six = listOf("a", "b", "c", "d", "e", "f")
        assertNull(togglePackage(six, "g", EdgeSettings.MAX_APPS))
        assertEquals(six + "g", togglePackage(six, "g", null))
        assertEquals(six - "a", togglePackage(six, "a", EdgeSettings.MAX_APPS))
    }
}
