package tv.blofy.player.ui.login

import android.app.Application
import android.app.Activity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.blofy.player.BuildConfig
import tv.blofy.player.core.identity.StreamCodeSession
import tv.blofy.player.core.identity.StreamSourceSelection
import tv.blofy.player.ui.home.HomeActivity
import tv.blofy.player.ui.playlist.ProviderManagerActivity

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class StreamCodeEntryRoutingTest {
    private fun <T : Activity> assertCodeRedirect(type: Class<T>) {
        assertTrue(BuildConfig.CODE_ONLY_LOGIN)
        val controller = Robolectric.buildActivity(type).create()
        try {
            val activity = controller.get()
            assertEquals(CodeOnlyLoginActivity::class.java.name,
                shadowOf(activity).nextStartedActivity?.component?.className)
            assertTrue(activity.isFinishing)
            assertNull(shadowOf(activity).nextStartedActivity)
        } finally { controller.destroy() }
    }

    @Test fun oldLoginRedirectsExactlyOnce() = assertCodeRedirect(LoginActivity::class.java)
    @Test fun oldProviderManagerRedirectsExactlyOnce() = assertCodeRedirect(ProviderManagerActivity::class.java)
    @Test fun unclaimedHomeCannotBypassCodeEntry() {
        val context = RuntimeEnvironment.getApplication()
        StreamCodeSession.clearClaim(context)
        StreamSourceSelection.clear(context)
        assertCodeRedirect(HomeActivity::class.java)
    }
}
