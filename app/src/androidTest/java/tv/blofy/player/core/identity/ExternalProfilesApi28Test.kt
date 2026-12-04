package tv.blofy.player.core.identity

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExternalProfilesApi28Test {
    @Test fun savesAndSwitchesMultipleEncryptedProfilesWithoutPlaintext() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // Never clear accounts in an installed customer or owner build.
        assertEquals("tv.blofy.player.v2.stream.qa", context.packageName)
        val store = ExternalStreamConnectStore
        val host = "https://provider.example.com/".toHttpUrl()
        val playlist = "https://provider.example.com/get.php?username=fixture-user&password=fixture-playlist-secret".toHttpUrl()
        store.clear(context)
        try {
            store.save(context, ExternalStreamConnectClient.Credentials(host,"fixture-first","fixture-first-secret"))
            store.save(context, ExternalStreamConnectClient.Credentials(host,"fixture-second","fixture-second-secret"))
            store.saveM3u(context,playlist)
            assertEquals(3,store.profiles(context).size)
            assertEquals("fixture-second",store.load(context)?.username)
            assertEquals("fixture-first-secret",store.profiles(context).first { it.username=="fixture-first" }.credentials()?.password)
            assertEquals(playlist.toString(),store.profiles(context).single { it.m3u }.host)
            store.save(context, ExternalStreamConnectClient.Credentials(host,"fixture-first","fixture-replaced-secret"))
            assertEquals(3,store.profiles(context).size)
            assertEquals("fixture-replaced-secret",store.load(context)?.password)
            val raw = context.getSharedPreferences("blofy_connect_profile",0).all.values.joinToString()
            assertFalse(raw.contains("fixture-first"))
            assertFalse(raw.contains("fixture-replaced-secret"))
            assertFalse(raw.contains("fixture-playlist-secret"))
            assertFalse(store.profiles(context).single { it.m3u }.label().contains("secret"))
        } finally {
            store.clear(context)
        }
        assertTrue(store.profiles(context).isEmpty())
        assertNull(store.load(context))
    }
}
