package tv.blofy.player.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@LargeTest
class BaselineProfileGenerator {
    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun generate() = baselineProfileRule.collect(
        packageName = packageName(),
        includeInStartupProfile = true
    ) {
        pressHome()
        startActivityAndWait()
        device.waitForIdle()

        // Exercise the first focusable TV actions without depending on account data.
        repeat(3) {
            device.pressDPadDown()
            device.waitForIdle(120)
        }
        repeat(2) {
            device.pressDPadRight()
            device.waitForIdle(120)
        }
        device.pressBack()
    }

    private companion object {
        fun packageName(): String {
            val value = InstrumentationRegistry.getArguments().getString("blofyTargetPackage")
                ?: "tv.blofy.player.v2.stream"
            require(value in setOf("tv.blofy.player.v2", "tv.blofy.player.v2.stream", "tv.blofy.player.v2.stream.qa"))
            return value
        }
    }
}
