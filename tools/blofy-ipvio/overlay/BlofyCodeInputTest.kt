package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test

class BlofyCodeInputTest {
    @Test fun digitsAndLegacyFormat() {
        assertEquals("12345678", BlofyCodeInput.normalize("١٢٣٤-٥٦٧٨"))
        assertEquals("ABCDEF123456ABCDEF123456", BlofyCodeInput.normalize("abcdef123456abcdef123456"))
        assertEquals("BC-aBcDeFgHiJkLmNoPqRsTuVwX", BlofyCodeInput.normalize("BC-aBcDeFgHiJkLmNoPqRsTuVwX"))
        assertNull(BlofyCodeInput.normalize("123"))
        assertNull(BlofyCodeInput.normalize("https://example.com"))
    }
}
