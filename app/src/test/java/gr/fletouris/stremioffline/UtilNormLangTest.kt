package gr.fletouris.stremioffline

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Regression test for the normLang() fix (PR #1): addons may label a subtitle
 * track with more than a bare code, e.g. the AI-Fletouris addon's real,
 * live responses captured 2026-11-23:
 *   {"lang":"ell"}          -- verified native Greek subtitle
 *   {"lang":"Greek (AI)"}   -- AI-translated backup, relabeled once a native one was found
 * Before the fix both of these had to resolve to "ell" or they would be
 * silently dropped by Subtitles.fetchFor()'s `in wanted` filter.
 */
class UtilNormLangTest {
    @Test fun recognizesBareCode() {
        assertEquals("ell", U.normLang("ell"))
    }

    @Test fun recognizesLabeledAiBackup() {
        assertEquals("ell", U.normLang("Greek (AI)"))
    }

    @Test fun recognizesLabeledUnverifiedOriginal() {
        assertEquals("ell", U.normLang("Greek (original, unverified)"))
    }

    @Test fun recognizesLabeledVerifiedOriginal() {
        assertEquals("ell", U.normLang("Greek (original)"))
    }

    @Test fun stillFallsBackToUndForUnknownLabel() {
        assertEquals("und", U.normLang("Klingon (fan-sub)"))
    }
}
