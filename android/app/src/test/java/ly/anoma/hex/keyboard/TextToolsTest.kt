package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextToolsTest {
    @Test fun registryUsesUniqueVisibleNamesAndLimitsInput() {
        val names = TextTools.groups.values.flatten()
        assertEquals(names.size, names.toSet().size)
        assertNull(TextTools.apply("Other tool", "text"))
        assertNull(TextTools.apply("Uppercase", "x".repeat(16_385)))
        assertEquals("", TextTools.apply("Trim selection", " "))
    }

    @Test fun identifiersAndLineEditsKeepMeaningfulContent() {
        assertEquals("parse_http_value", TextTools.apply("snake_case", "parseHTTPValue"))
        assertEquals("_2Fast", TextTools.apply("camelCase", "2 fast"))
        assertEquals("alpha\r\nbeta\r\n", TextTools.apply("Remove duplicate lines", "alpha\r\nbeta\r\nalpha\r\n"))
        assertEquals("if (x) {\n    run()\n}", TextTools.apply("Dedent", "    if (x) {\n        run()\n    }"))
        assertEquals("- [ ] apple\n- [ ] orange", TextTools.apply("Checklist from lines", "- apple\n2. orange"))
    }

    @Test fun markdownUsesSafeDelimiterAndLinkLabel() {
        assertEquals("`` a`b` ``", TextTools.apply("Inline code", "a`b`"))
        assertEquals("[a\\]b](<https://example.com/a(b)>)", TextTools.apply("Markdown link", "a]b\nhttps://example.com/a(b)"))
        assertNull(TextTools.apply("Markdown link", "label\njavascript:alert(1)"))
    }

    @Test fun jsonPreservesExactNumbersAndDuplicateNamesButRejectsInvalidInput() {
        val json = """{"a":[1e6,-0,9007199254740999],"a":"a\" b"}"""
        val formatted = "{\n  \"a\": [\n    1e6,\n    -0,\n    9007199254740999\n  ],\n  \"a\": \"a\\\" b\"\n}"
        assertEquals(formatted, TextTools.apply("Format JSON", json))
        assertEquals(json, TextTools.apply("Minify JSON", formatted))
        listOf("[1,]", """{"n":01}""", """{"x":"\q"}""", "{} trailing", "[".repeat(34) + "]".repeat(34))
            .forEach { assertNull(it, TextTools.apply("Format JSON", it)) }
    }

    @Test fun trackersAreRemovedWithoutReencodingOrChangingKnownSignedLinks() {
        val link = "https://example.com/a%2fb?keep=%2B&%75tm_source=mail&keep=2#anchor"
        assertEquals("https://example.com/a%2fb?keep=%2B&keep=2#anchor", TextTools.apply("Remove link trackers", link))
        val signed = "https://example.com/?utm_source=test&X-Amz-Signature=abc"
        assertEquals(signed, TextTools.apply("Remove link trackers", signed))
        assertNull(TextTools.apply("Remove link trackers", "https://example.com@another.example/"))
        assertEquals("another.example", TextTools.apply("Extract link host", "https://another.example/a?q=x"))
    }

    @Test fun calculatorHintsRequireAnExpressionAndResolveRegionalUnits() {
        assertNull(TextToolNumbers.hint("2026-12-17"))
        assertNull(TextToolNumbers.hint("123456"))
        assertNull(TextToolNumbers.hint("Call me at 5"))
        assertEquals("= 143.82", TextToolNumbers.hint("18% of 799"))
        assertEquals("Choose units", TextToolNumbers.hint("3 tbsp in ml"))
        val measures = TextToolNumbers.regions("3 tbsp in ml")
        assertEquals("45 mL", TextToolNumbers.result(measures.getValue("Metric")))
        assertEquals("60 mL", TextToolNumbers.result(measures.getValue("Australian")))
        assertEquals("44.3602943438 mL", TextToolNumbers.result(measures.getValue("US")))
        assertTrue(TextToolNumbers.regions("3 US tbsp in ml").isEmpty())
        assertEquals("Choose time zone", TextToolNumbers.hint("14:00 UTC in IST"))
        val clock = TextToolNumbers.regions("14:00 UTC in IST")
        assertEquals("19:30 +05:30", TextToolNumbers.result(clock.getValue("India")))
        assertNull(TextToolNumbers.result(clock.getValue("Ireland")))
    }

    @Test fun calculationIsBoundedAndUsesDecimalArithmetic() {
        assertEquals("143.82", TextTools.apply("Calculate", "18% of 799"))
        assertEquals("-3.8", TextTools.apply("Calculate", "-2^2 + (0.1 + 0.1)"))
        assertEquals("512", TextTools.apply("Calculate", "2^3^2"))
        assertEquals("1,001.50", TextTools.apply("Add digit grouping", "1001.50"))
        assertEquals("1001.50", TextTools.apply("Remove digit grouping", "1,001.50"))
        listOf("1/0", "3 + 4x", "2^100000", "(".repeat(40) + "1" + ")".repeat(40))
            .forEach { assertNull(it, TextTools.apply("Calculate", it)) }
    }

    @Test fun conversionsRejectAmbiguityAndSupportCalendarRollover() {
        assertEquals("44.3602943438 mL", TextTools.apply("Convert units (US measures)", "3 tbsp in ml"))
        assertEquals("60 mph", TextTools.apply("Convert units (US measures)", "96.56064 km/h to mph"))
        assertEquals("32 °F", TextTools.apply("Convert units (US measures)", "0 °C to °F"))
        assertNull(TextTools.apply("Convert units (US measures)", "1 kg to L"))
        assertEquals("01:00 +02:00 (next day)", TextTools.apply("Convert time zone", "23:00 UTC in +02:00"))
        assertEquals("2026-01-15 07:00 America/New_York", TextTools.apply("Convert time zone", "2026-01-15 12:00 UTC in America/New_York"))
        assertNull(TextTools.apply("Convert time zone", "2026-03-08 02:30 America/New_York in UTC"))
        assertNull(TextTools.apply("Convert time zone", "2026-11-01 01:30 America/New_York in UTC"))
        assertNull(TextTools.apply("Convert time zone", "14:00 UTC in IST"))
    }

    @Test fun redactionAndWritingShortcutsAreExplicit() {
        val personal = "Write to ada@example.com or call +1 202-555-0123. Card 4111 1111 1111 1111.\nhttps://example.com"
        assertEquals("Write to [email] or call [phone]. Card [card].\n[link]", TextTools.apply("Redact common personal data", personal))
        assertEquals("Order 4111 1111 1111 1112", TextTools.apply("Redact card numbers", "Order 4111 1111 1111 1112"))
        assertEquals("Rory cannot attend on 12 May.", TextTools.apply("Make concise", "I wanted to let you know that Rory cannot attend on 12 May."))
        assertEquals("About this issue, we agree.", TextTools.apply("Make clearer", "With regard to this issue,  we agree."))
        assertEquals("Thank you for the update.", TextTools.apply("Make more formal", "Thanks for the update."))
        assertEquals("One thing. Two things.", TextTools.apply("Keep first two sentences", "One thing. Two things. Three things."))
    }
}
