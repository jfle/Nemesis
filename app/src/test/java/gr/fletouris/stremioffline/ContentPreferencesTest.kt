package gr.fletouris.stremioffline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentPreferencesTest {
    @Test fun readsLanguageFlagsOnlyFromTheProviderLanguageLine() {
        val label = "📄 Example with 🇺🇸 in its filename\n🌎/🇫🇷/🇬🇷/🇬🇧/🇺🇦"
        assertEquals(setOf("fra", "ell", "eng", "ukr"), AudioLanguages.streamHints(label).toSet())
        assertTrue(AudioLanguages.streamHints("Subtitles 🇬🇧 🇬🇷").isEmpty())
    }

    @Test fun prefersFiveLanguagesInOrderBeforeUnlabeledStreams() {
        val allowed = AudioLanguages.allowed("eng")
        assertEquals(listOf("eng", "ell", "deu", "spa", "fra"), allowed)
        assertEquals(listOf(5, 4, 3, 2, 1, 0, -1), listOf(
            listOf("fra", "eng"), listOf("ell"), listOf("deu"), listOf("spa"), listOf("fra"),
            emptyList(), listOf("ita")
        ).map { AudioLanguages.rank(it, allowed) })
        assertEquals(listOf("ell", "eng", "deu", "spa", "fra"), AudioLanguages.allowed("ell"))
    }
}
