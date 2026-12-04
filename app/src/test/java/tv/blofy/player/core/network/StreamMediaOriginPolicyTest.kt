package tv.blofy.player.core.network

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamMediaOriginPolicyTest {
    @Test fun onlyExactMediaOriginMayReceiveBearer() {
        assertTrue(StreamMediaOriginPolicy.trusted("https://blofyplayer.com/api/v1/stream/media/movie/123.mp4".toHttpUrl()))
        for (url in listOf(
            "http://blofyplayer.com/api/v1/stream/media/live/1.ts",
            "https://blofyplayer.com:444/api/v1/stream/media/live/1.ts",
            "https://other.example/api/v1/stream/media/live/1.ts",
            "https://blofyplayer.com/player_api.php",
            "https://user:pass@blofyplayer.com/api/v1/stream/media/live/1.ts"
        )) assertFalse(StreamMediaOriginPolicy.trusted(url.toHttpUrl()))
    }
}
