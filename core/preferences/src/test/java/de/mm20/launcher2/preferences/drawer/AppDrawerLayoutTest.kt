package de.mm20.launcher2.preferences.drawer

import de.mm20.launcher2.preferences.drawer.AppDrawerEntry.App
import de.mm20.launcher2.preferences.drawer.AppDrawerEntry.Folder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class AppDrawerLayoutTest {
    private val renamed = mapOf("oldA" to "newA", "oldB" to "newB")

    @Test
    fun `old keys are renamed in place`() {
        val layout = AppDrawerLayout(
            listOf(App("x"), App("oldA"), Folder("1", "F", listOf("y", "oldB")))
        )
        assertEquals(
            AppDrawerLayout(listOf(App("x"), App("newA"), Folder("1", "F", listOf("y", "newB")))),
            layout.migrateKeys(renamed),
        )
    }

    @Test
    fun `position of the old key wins over the new key`() {
        val layout = AppDrawerLayout(
            listOf(Folder("1", "F", listOf("newA", "y")), App("newB"), App("x"), App("oldA"), App("oldB"))
        )
        assertEquals(
            AppDrawerLayout(listOf(Folder("1", "F", listOf("y")), App("x"), App("newA"), App("newB"))),
            layout.migrateKeys(renamed),
        )
    }

    @Test
    fun `aliases of the same activity are merged`() {
        val layout = AppDrawerLayout(listOf(App("old1"), App("x"), App("old2")))
        assertEquals(
            AppDrawerLayout(listOf(App("new"), App("x"))),
            layout.migrateKeys(mapOf("old1" to "new", "old2" to "new")),
        )
    }

    @Test
    fun `layouts without old keys are unchanged`() {
        val layout = AppDrawerLayout(listOf(App("newA"), Folder("1", "F", listOf("newB", "x"))))
        assertSame(layout, layout.migrateKeys(renamed))
        val migrated = AppDrawerLayout(listOf(App("oldA"), App("newA"))).migrateKeys(renamed)
        assertSame(migrated, migrated.migrateKeys(renamed))
    }
}
