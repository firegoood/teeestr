package ir.sectstream.test

import ir.sectstream.core.model.TextNormalizer

internal val textNormalizerTests = suite("Persian text normalisation") {

    test("unifies arabic yeh and persian yeh") {
        // The live source lists «چين» (arabic yeh) and «چین» (persian yeh) as separate countries.
        val arabicYeh = "\u0686\u064A\u0646"
        val persianYeh = "\u0686\u06CC\u0646"
        assertNotEquals(arabicYeh, persianYeh, "inputs really are different codepoints")
        assertEquals(
            TextNormalizer.normalizeTitle(arabicYeh),
            TextNormalizer.normalizeTitle(persianYeh),
            "must match after normalisation",
        )
    }

    test("unifies arabic kaf and persian keheh") {
        val arabicKaf = "\u0643\u062A\u0627\u0628"
        val persianKeheh = "\u06A9\u062A\u0627\u0628"
        assertEquals(
            TextNormalizer.normalizeTitle(arabicKaf),
            TextNormalizer.normalizeTitle(persianKeheh),
        )
    }

    test("strips zero-width non-joiner so spacing variants match") {
        val withZwnj = "\u0645\u06CC\u200C\u0634\u0648\u062F"
        val withoutZwnj = "\u0645\u06CC\u0634\u0648\u062F"
        assertEquals(
            TextNormalizer.normalizeTitle(withZwnj),
            TextNormalizer.normalizeTitle(withoutZwnj),
        )
    }

    test("strips diacritics and tatweel") {
        val withDiacritics = "\u0645\u064F\u0631\u062A\u062F"
        val plain = "\u0645\u0631\u062A\u062F"
        assertEquals(TextNormalizer.normalizeTitle(withDiacritics), TextNormalizer.normalizeTitle(plain))
        assertEquals(TextNormalizer.normalizeTitle("\u0645\u0640\u0640\u0631"), TextNormalizer.normalizeTitle("\u0645\u0631"))
    }

    test("folds persian and arabic-indic digits to ascii") {
        assertEquals("151", TextNormalizer.foldDigits("\u06F1\u06F5\u06F1"))
        assertEquals("2023", TextNormalizer.foldDigits("\u0662\u0660\u0662\u0663"))
        assertEquals("abc123", TextNormalizer.foldDigits("abc\u06F1\u06F2\u06F3"))
    }

    test("extracts episode numbers from persian labels") {
        // Real label form observed on the source: «قسمت 151».
        assertEquals(151, TextNormalizer.firstIntOrNull("\u0642\u0633\u0645\u062A 151"))
        assertEquals(151, TextNormalizer.firstIntOrNull("\u0642\u0633\u0645\u062A \u06F1\u06F5\u06F1"))
        assertEquals(2, TextNormalizer.firstIntOrNull("Season 2"))
    }

    test("returns null rather than zero when no number exists") {
        // Distinguishing "no episode number" from "episode 0" matters for correctness.
        assertNull(TextNormalizer.firstIntOrNull("\u0642\u0633\u0645\u062A"))
        assertNull(TextNormalizer.firstIntOrNull(null))
        assertNull(TextNormalizer.firstIntOrNull(""))
    }

    test("collapses whitespace and lowercases latin") {
        assertEquals("renegade immortal", TextNormalizer.normalizeTitle("  Renegade   IMMORTAL  "))
    }

    test("handles the real mixed persian and latin title") {
        val real = "\u0645\u0631\u062A\u062F \u062C\u0627\u0648\u062F\u0627\u0646\u0647 Renegade Immortal"
        val normalized = TextNormalizer.normalizeTitle(real)
        assertContains(normalized, "renegade immortal")
        assertContains(normalized, "\u062C\u0627\u0648\u062F\u0627\u0646\u0647")
    }

    test("removes punctuation that users omit when searching") {
        assertEquals(
            TextNormalizer.normalizeTitle("Ne Zha 2"),
            TextNormalizer.normalizeTitle("Ne-Zha: 2!"),
        )
    }

    test("blank and null input normalise to empty, never to a crash") {
        assertEquals("", TextNormalizer.normalizeTitle(null))
        assertEquals("", TextNormalizer.normalizeTitle("   "))
    }

    test("detects rtl content for bidi handling") {
        assertTrue(TextNormalizer.containsRtl("\u0645\u0631\u062A\u062F"))
        assertFalse(TextNormalizer.containsRtl("Renegade"))
        assertTrue(TextNormalizer.containsRtl("\u0645\u0631\u062A\u062F Renegade"))
    }

    test("bidi isolation wraps mixed text") {
        val isolated = TextNormalizer.isolateBidi("file-1080p.mkv")
        assertTrue(isolated.startsWith('\u2068'))
        assertTrue(isolated.endsWith('\u2069'))
        assertEquals("", TextNormalizer.isolateBidi(""), "empty stays empty")
    }
}
