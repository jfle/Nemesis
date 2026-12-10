package gr.fletouris.stremioffline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class CategoriesTest {
    @Test
    fun builtInCategoriesOverlap() {
        assertEquals(listOf("reality", "auctions"), Categories.forTitle("tt2128828", "Baggage Battles", listOf("Reality-TV")))
        assertTrue(Categories.forTitle("tt0395891", "Pimp My Ride", listOf("Reality-TV")).containsAll(listOf("reality", "speed")))
        assertTrue(Categories.forTitle("tt3247786", "Restoration Garage", listOf("Reality-TV")).containsAll(listOf("reality", "speed", "restoration")))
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
