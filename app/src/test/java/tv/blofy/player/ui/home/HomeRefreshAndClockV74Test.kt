package tv.blofy.player.ui.home

import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import androidx.work.WorkInfo
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.blofy.player.R
import tv.blofy.player.BuildConfig
import tv.blofy.player.core.device.DeviceClass

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, qualifiers = "ar-rSA-w960dp-h540dp-land-xhdpi")
class HomeRefreshAndClockV74Test {
    @Test fun tvHeaderHasFocusableRefreshButNoFourWorldClocks() {
        val activity = home(DeviceClass.Kind.TV)
        val root = build(activity, "buildTvHome")
        val button = root.findViewWithTag<View>("blofy_home_refresh_button")
        if (BuildConfig.CODE_ONLY_LOGIN) {
            assertNull("STREAM retires the old Home refresh control", button)
            val retired = root.findViewWithTag<View>("blofy_stream_retired_home_refresh")
            assertNotNull(retired)
            assertEquals(View.GONE, retired.visibility)
        } else {
            assertNotNull(button)
            assertTrue(button.isFocusable)
            assertEquals(activity.getString(R.string.home_catalog_refresh_v74), button.contentDescription.toString())
        }
        assertTrue(allText(root).none { text ->
            text.contains("الرياض") || text.contains("لندن") ||
                text.contains("دبي") || text.contains("نيويورك")
        })
    }

    @Test fun progressSpinnerOnlyShowsWhenWorkerRuns() {
        val activity = home(DeviceClass.Kind.TV)
        build(activity, "buildTvHome")
        val spinner = HomeActivity::class.java.getDeclaredField("refreshSpinner").apply {
            isAccessible = true
        }.get(activity) as? ProgressBar
        val setter = HomeActivity::class.java.getDeclaredMethod(
            "renderManualRefreshStatus", WorkInfo.State::class.java
        ).apply { isAccessible = true }
        if (BuildConfig.CODE_ONLY_LOGIN) {
            assertNull(spinner)
            setter.invoke(activity, WorkInfo.State.RUNNING)
            assertNull(HomeActivity::class.java.getDeclaredField("refreshSpinner").apply {
                isAccessible = true
            }.get(activity))
            return
        }
        checkNotNull(spinner)
        assertEquals(View.GONE, spinner.visibility)
        setter.invoke(activity, WorkInfo.State.ENQUEUED)
        assertEquals(View.VISIBLE, spinner.visibility)
        setter.invoke(activity, WorkInfo.State.RUNNING)
        assertEquals(View.VISIBLE, spinner.visibility)
        setter.invoke(activity, WorkInfo.State.FAILED)
        assertEquals(View.GONE, spinner.visibility)
    }

    private fun home(kind: DeviceClass.Kind): HomeActivity =
        Robolectric.buildActivity(HomeActivity::class.java).get().also { activity ->
            activity.setTheme(R.style.Theme_Blofy)
            HomeActivity::class.java.getDeclaredField("deviceKind").apply {
                isAccessible = true
            }.set(activity, kind)
        }

    private fun build(activity: HomeActivity, name: String): ViewGroup =
        HomeActivity::class.java.getDeclaredMethod(name).apply {
            isAccessible = true
        }.invoke(activity) as ViewGroup

    private fun allText(view: View): List<String> = when (view) {
        is TextView -> listOf(view.text.toString())
        is ViewGroup -> (0 until view.childCount).flatMap { allText(view.getChildAt(it)) }
        else -> emptyList()
    }
}
