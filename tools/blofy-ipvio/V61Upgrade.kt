package com.ipvio.stream

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import java.io.File
import java.security.MessageDigest

/** CI-only activity in the disposable, offline debug package. No launch inputs. */
class V61Upgrade : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LaunchedEffect(Unit) {
                check(BuildConfig.DEBUG && packageName == "tv.blofy.player.v2.stream.test")
                val status = runCatching { exerciseStores() }.getOrDefault("FAILED")
                // Only the fixed test result leaves the app. Never print preferences or exceptions.
                File(filesDir, "qa_status").writeText(status)
            }
        }
    }

    private fun exerciseStores(): String {
        val old = BuildConfig.VERSION_CODE == 2000181
        check(old || BuildConfig.VERSION_CODE == 2000182)
        val proof = getSharedPreferences("qa_upgrade_proof", Context.MODE_PRIVATE)
        val seed = old && !proof.contains("fingerprint")
        Profiles.init(this)
        PrivateCats.init(this)
        Library.init(this)
        History.init(this)
        WatchStore.init(this)
        check(!BlofyDeviceIdentity.hasAccountState(this))
        val identity = MessageDigest.getInstance("SHA-256")
            .digest(BlofyDeviceIdentity.installation(this).toByteArray(Charsets.US_ASCII))
        val fingerprint = android.util.Base64.encodeToString(identity, android.util.Base64.NO_WRAP)

        if (seed) {
            check(Profiles.active == 0 && Profiles.list.size == 1)
            check(Profiles.add(this))
            Profiles.rename(this, 0, "اختبار")
            Profiles.rename(this, 1, "QA")
            Profiles.setAsk(this, false)
        } else {
            check(proof.getString("fingerprint", null) == fingerprint)
            check(Profiles.active == 1)
        }
        check(Profiles.list.map { it.name } == listOf("اختبار", "QA") && !Profiles.askAtStart)
        for (slot in 0..1) {
            Profiles.select(this, slot)
            check(Profiles.active == slot)
            Library.reload(this)
            History.reload(this)
            WatchStore.reload(this)
            EpProgress.reload()
            val movie = Entry("movie-$slot", "Movie", "file:///offline/movie", 65_000L + slot * 1000L,
                900_000L, 123456789L)
            val episode = Entry("series-$slot", "Series", "file:///offline/episode", 87_000L + slot * 1000L,
                960_000L, 123456790L, season = 2, ep = 3)
            if (seed) {
                check(Library.favs.isEmpty() && Library.watch.isEmpty() &&
                    History.ids.isEmpty() && WatchStore.entries.isEmpty())
                Library.toggleFav(this, movie.itemId)
                Library.toggleWatch(this, episode.itemId)
                History.add(this, movie.itemId)
                History.add(this, episode.itemId)
                WatchStore.save(this, movie)
                WatchStore.save(this, episode)
                EpProgress.put(this, episode.itemId, 2, 3, episode.pos, episode.dur)
                // Flush earlier asynchronous edits to each store before the process is killed.
                for (file in listOf("ipvio_lib", "ipvio_hist", "ipvio_watch", "ipvio_eprog")) {
                    check(Profiles.sp(this, file).edit().commit())
                }
            }
            check(Library.favs.toList() == listOf(movie.itemId))
            check(Library.watch.toList() == listOf(episode.itemId))
            check(History.ids.toList() == listOf(episode.itemId, movie.itemId))
            check(WatchStore.entries.toList() == listOf(episode, movie))
            check(EpProgress.of(this, episode.itemId) ==
                mapOf(ResumeLogic.key(2, 3) to ResumeLogic.EpPos(87 + slot, 960)))
            check(EpProgress.count(this) == 1)
        }
        if (seed) check(proof.edit().putString("fingerprint", fingerprint).commit())
        return when {
            seed -> "SEEDED"
            old -> "BASELINE"
            else -> "PRESERVED"
        }
    }
}
