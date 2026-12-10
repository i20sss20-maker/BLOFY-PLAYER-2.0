package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Test

class BlofyCinemaTitleTest {
    @Test fun cleansOnlyRecognizedDelimitedCatalogueLabels() {
        val cases=listOf(
            "NF - Nobody 2 (2025)" to "Nobody 2 (2025)",
            "IS - Heavy Trip (2018)" to "Heavy Trip (2018)",
            "4K-NF - [AR] Reacher (2022)" to "Reacher (2022)",
            "SH - عنبر الموت" to "عنبر الموت",
            "John Wick - Chapter 4" to "John Wick - Chapter 4",
            "8K" to "8K",
            "IT: Welcome to Derry" to "IT: Welcome to Derry"
        )
        for((input,expected) in cases)assertEquals(input,expected,BlofyCinemaTitle.clean(input))
    }
}
