package tv.blofy.player.ui.login

import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.Assume.assumeTrue
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import tv.blofy.player.BuildConfig
import tv.blofy.player.R
import tv.blofy.player.core.identity.LocalM3uSession
import tv.blofy.player.core.identity.SavedStreamPlaylists
import tv.blofy.player.core.identity.StreamCodeSession
import tv.blofy.player.ui.home.HomeActivity
import tv.blofy.player.ui.playlist.PlaylistActivity
import tv.blofy.player.ui.playlist.ProviderManagerActivity

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],application=Application::class,qualifiers="en-w960dp-h540dp-land")
@LooperMode(LooperMode.Mode.PAUSED)
class StreamCurrentEntryContractTest {
    private fun streamOnly() = assumeTrue("STREAM entry contract",BuildConfig.CODE_ONLY_LOGIN)
    private fun views(v:View):Sequence<View> = sequence {
        yield(v)
        if(v is ViewGroup)for(i in 0 until v.childCount)yieldAll(views(v.getChildAt(i)))
    }

    @Test fun legacyEntryAndManagerRedirectToCodeScreen() {
        streamOnly()
        val login=Robolectric.buildActivity(LoginActivity::class.java).create()
        try {
            assertTrue(login.get().isFinishing)
            assertEquals(CodeOnlyLoginActivity::class.java.name,shadowOf(login.get()).nextStartedActivity?.component?.className)
        } finally { login.destroy() }
        val manager=Robolectric.buildActivity(ProviderManagerActivity::class.java).create()
        try {
            assertTrue(manager.get().isFinishing)
            assertEquals(CodeOnlyLoginActivity::class.java.name,shadowOf(manager.get()).nextStartedActivity?.component?.className)
        } finally { manager.destroy() }
    }

    @Test fun directHomeWithoutSubscriptionCannotBypassLogin() {
        streamOnly()
        val c=Robolectric.buildActivity(HomeActivity::class.java).create()
        try {
            assertTrue(c.get().isFinishing)
            assertEquals(CodeOnlyLoginActivity::class.java.name,shadowOf(c.get()).nextStartedActivity?.component?.className)
        } finally { c.destroy() }
    }

    @Test fun currentCodeEntryHasPrivateInputAndFocusableM3uAction() {
        streamOnly()
        val c=Robolectric.buildActivity(CodeOnlyLoginActivity::class.java).setup()
        try {
            val a=c.get()
            val field=views(a.window.decorView).filterIsInstance<EditText>().single()
            assertFalse(field.isSaveEnabled)
            assertTrue(field.isEnabled)
            val m3u=views(a.window.decorView).filterIsInstance<Button>().single {
                if (BuildConfig.INFINITY_REBUILD) it.tag=="infinity_login_m3u"
                else it.text.toString()==a.getString(R.string.m3u_sign_in)
            }
            assertTrue(m3u.isFocusable)
            assertTrue(m3u.isEnabled)
            m3u.performClick()
            val intent=shadowOf(a).nextStartedActivity
            assertEquals(PlaylistActivity::class.java.name,intent?.component?.className)
            assertTrue(intent!!.getBooleanExtra(PlaylistActivity.EXTRA_M3U,false))
            assertTrue(intent.getBooleanExtra(PlaylistActivity.EXTRA_DIRECT_FORM,false))
        } finally { c.pause().stop().destroy() }
    }

    @Test fun busyCodeEntryDisablesAllActionsAndRestoresThemAfterFailure() {
        streamOnly()
        val c=Robolectric.buildActivity(CodeOnlyLoginActivity::class.java).setup()
        try {
            val a=c.get()
            val busy=CodeOnlyLoginActivity::class.java.getDeclaredMethod("setBusy",Boolean::class.javaPrimitiveType).apply { isAccessible=true }
            val field=views(a.window.decorView).filterIsInstance<EditText>().single()
            val buttons=views(a.window.decorView).filterIsInstance<Button>().toList()
            assertTrue(buttons.size>=3)
            busy.invoke(a,true)
            assertFalse(field.isEnabled)
            assertTrue(buttons.none { it.isEnabled })
            busy.invoke(a,false)
            assertTrue(field.isEnabled)
            assertTrue(buttons.all { it.isEnabled })
        } finally { c.pause().stop().destroy() }
    }

    @Test fun unreadableParkedPaidClaimStillPreventsReplacement() {
        streamOnly()
        val app=org.robolectric.RuntimeEnvironment.getApplication()
        val prefs=app.getSharedPreferences("blofy_stream_code_session",0)
        try {
            prefs.edit().putString("parked_bearer_v1","unreadable-fixture").commit()
            assertTrue(SavedStreamPlaylists.hasParkedPaid(app))
            assertTrue(SavedStreamPlaylists.hasSaved(app))
            assertNull(StreamCodeSession.parkedToken(app))
            assertTrue(LocalM3uSession.canSelect(app))
        } finally { prefs.edit().remove("parked_bearer_v1").commit() }
    }
}
