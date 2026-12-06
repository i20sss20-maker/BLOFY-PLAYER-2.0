package tv.blofy.player.ui

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import tv.blofy.player.R
import tv.blofy.player.core.identity.LocalM3uSession
import tv.blofy.player.data.local.ProviderEntity
import tv.blofy.player.ui.login.CodeOnlyLoginActivity
import tv.blofy.player.ui.playlist.PlaylistActivity

@RunWith(AndroidJUnit4::class)
class LocalM3uEntryDeviceTest {
    private fun views(v: View): Sequence<View> = sequence {
        yield(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(views(v.getChildAt(i)))
    }

    @Test fun loginOffersM3uAndFormDoesNotRequireXtreamCredentials() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue(LocalM3uSession.canSelect(context))
        ActivityScenario.launch(CodeOnlyLoginActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                val button = views(a.window.decorView).filterIsInstance<Button>()
                    .first { it.text.toString() == a.getString(R.string.m3u_sign_in) }
                assertTrue(button.isFocusable)
                assertTrue(button.hasOnClickListeners())
            }
        }
        val intent = Intent(context, PlaylistActivity::class.java)
            .putExtra(PlaylistActivity.EXTRA_DIRECT_FORM, true)
            .putExtra(PlaylistActivity.EXTRA_M3U, true)
        ActivityScenario.launch<PlaylistActivity>(intent).use { scenario ->
            scenario.onActivity { a ->
                val fields = views(a.window.decorView).filterIsInstance<EditText>().toList()
                assertEquals(2, fields.size)
                assertTrue(fields.any { it.hint.toString() == a.getString(R.string.m3u_playlist_url) })
            }
        }
    }

    @Test fun localPlaylistIdentityCannotBeConfusedWithConnectOrPaidCode() {
        val url = "https://provider.example/list?token=fixture"
        val id = LocalM3uSession.idFor(url)
        assertTrue(id.startsWith("m3u-"))
        assertFalse(id.contains("fixture"))
        assertEquals(id, LocalM3uSession.idFor(url))
        assertNotEquals(id, LocalM3uSession.idFor(url + "2"))
        val row = ProviderEntity(id, "Fixture", "https://provider.example", "", url, providerType = "m3u")
        assertTrue(LocalM3uSession.matches(row))
        assertFalse(LocalM3uSession.matches(row.copy(providerType = "xtream")))
        assertFalse(LocalM3uSession.matches(row.copy(id = "external-12345678-1234-1234-1234-123456789abc")))
    }
}
