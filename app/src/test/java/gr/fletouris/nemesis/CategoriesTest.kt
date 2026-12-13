package gr.fletouris.nemesis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class CategoriesTest {
    @Test
    fun seedsBecomeOwnCategoriesOnceAndCanBeDeleted() {
        val dir = Files.createTempDirectory("nemesis-seeds").toFile()
        Categories.init(dir)
        assertTrue(Categories.all().none { it.builtIn })
        assertTrue(Categories.forTitle("tt2128828", "Baggage Battles", listOf("Reality-TV")).containsAll(listOf("c_reality", "c_auctions")))
        Categories.all().forEach { assertTrue(Categories.delete(it.id)) }
        Categories.init(dir)
        assertEquals(emptyList<CategoryDef>(), Categories.all())   // deleted seeds never come back
    }

    @Test
    fun customCategoryCanBePopulatedAndRemoved() {
        val dir = Files.createTempDirectory("nemesis-categories").toFile()
        Categories.init(dir)
        val category = Categories.save(null, "Motor TV", "Cars and bikes.", listOf("car"))
        assertTrue(Categories.addTitle(category.id, "tt0395891"))
        assertTrue(Categories.forTitle("tt0395891", "Pimp My Ride", listOf("Reality-TV")).contains(category.id))
        assertTrue(Categories.removeTitle(category.id, "tt0395891"))
        assertTrue(Categories.forTitle("tt0395891", "Pimp My Ride", listOf("Reality-TV")).none { it == category.id })
        assertTrue(Categories.delete(category.id))
    }
}
