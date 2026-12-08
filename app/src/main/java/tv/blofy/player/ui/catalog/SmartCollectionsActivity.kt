package tv.blofy.player.ui.catalog

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.content.res.AppCompatResources
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.blofy.player.R
import tv.blofy.player.data.local.BlofyDatabase
import tv.blofy.player.data.local.StreamEntity
import tv.blofy.player.ui.common.BlofyTvDesign
import tv.blofy.player.ui.details.MovieDetailsActivity
import tv.blofy.player.ui.details.SeriesDetailsActivity

class SmartCollectionsActivity : AppCompatActivity() {
    private lateinit var adapter: PosterStreamAdapter
    private lateinit var titleView: TextView
    private lateinit var subtitleView: TextView
    private lateinit var countView: TextView
    private var collectionJob: Job? = null
    private var ratedKind = "movie"
    private var discoveryMode:String?=null
    private val mode by lazy { intent.getStringExtra(EXTRA_MODE).orEmpty().ifBlank { MODE_TOP_RATED } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = resources.configuration.layoutDirection
            setPadding(dp(34), dp(24), dp(34), dp(28))
            background = (if(tv.blofy.player.BuildConfig.CODE_ONLY_LOGIN) tv.blofy.player.ui.common.StreamAppearance.background() else AppCompatResources.getDrawable(this@SmartCollectionsActivity, R.drawable.blofy_home_background))
            clipChildren = false
            clipToPadding = false
        }
        titleView = TextView(this).apply {
            textSize = 30f
            typeface = BlofyTvDesign.HeadingTypeface
            setTextColor(Color.WHITE)
            gravity = Gravity.START
        }
        subtitleView = TextView(this).apply {
            textSize = 13f
            typeface = BlofyTvDesign.BodyTypeface
            setTextColor(BlofyTvDesign.TextMuted)
            gravity = Gravity.START
            setPadding(0, dp(3), 0, dp(10))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = resources.configuration.layoutDirection
        }
        val copy = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        copy.addView(titleView)
        copy.addView(subtitleView)
        header.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        countView = TextView(this).apply {
            textSize = 12f
            typeface = BlofyTvDesign.LabelTypeface
            setTextColor(BlofyTvDesign.PurpleSoft)
            gravity = Gravity.CENTER
            setPadding(dp(14), 0, dp(14), 0)
            background = BlofyTvDesign.badge(dp(12).toFloat())
        }
        header.addView(countView, LinearLayout.LayoutParams(-2, dp(38)))
        root.addView(header)

        if (mode == MODE_TOP_RATED) {
            val filters = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            listOf("movie" to R.string.stream_top_movies, "series" to R.string.stream_top_series).forEach { (kind, label) ->
                filters.addView(android.widget.Button(this).apply {
                    text = getString(label)
                    isAllCaps = false
                    isFocusable = true
                    setOnClickListener {
                        ratedKind = kind
                        titleView.text = getString(label)
                        loadItems()
                    }
                }, LinearLayout.LayoutParams(0, dp(48), 1f))
            }
            root.addView(filters)
            if(tv.blofy.player.BuildConfig.CODE_ONLY_LOGIN) {
                val ar=resources.configuration.layoutDirection==View.LAYOUT_DIRECTION_RTL
                val sources=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
                listOf(null to (if(ar) "تقييمات المكتبة" else "Library ratings"),
                    "top_rated" to (if(ar) "الأعلى تقييمًا · TMDB" else "Top rated · TMDB"),
                    "weekly" to (if(ar) "الرائج أسبوعيًا · TMDB" else "Trending this week · TMDB")).forEach { (source,label) ->
                    sources.addView(android.widget.Button(this).apply {
                        text=label;isAllCaps=false
                        setOnClickListener { discoveryMode=source;loadItems() }
                    },LinearLayout.LayoutParams(0,dp(48),1f))
                }
                root.addView(sources)
            }
        }

        val grid = RecyclerView(this).apply {
            val widthDp = resources.displayMetrics.widthPixels / resources.displayMetrics.density
            val columns = when {
                widthDp < 650f -> 3
                widthDp < 960f -> 4
                else -> 5
            }
            layoutManager = GridLayoutManager(this@SmartCollectionsActivity, columns)
            setPadding(dp(4), dp(8), dp(4), dp(24))
            clipChildren = false
            clipToPadding = false
            itemAnimator = null
            setHasFixedSize(true)
            setItemViewCacheSize(8)
        }
        adapter = PosterStreamAdapter(::openItem)
        grid.adapter = adapter
        root.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        val labels = labelsFor(mode)
        titleView.text = labels.first
        subtitleView.text = labels.second

        if (mode == MODE_TOP_RATED) titleView.text = getString(R.string.stream_top_movies)
        loadItems()
    }

    private fun loadItems() {
        collectionJob?.cancel()
        val requestedKind = ratedKind
        val requestedDiscovery=discoveryMode
        val ar=resources.configuration.layoutDirection==View.LAYOUT_DIRECTION_RTL
        subtitleView.text=if(requestedDiscovery==null) labelsFor(mode).second
            else if(ar) "جاري مطابقة قائمة TMDB مع مكتبتك..." else "Matching TMDB titles to your library..."
        collectionJob = lifecycleScope.launch {
            val dao = BlofyDatabase.get(applicationContext).dao()
            val owner = withContext(Dispatchers.IO) { dao.activeProviderId() }
            if (owner.isNullOrBlank()) {
                subtitleView.text=if(ar) "لا يوجد اشتراك نشط" else "No active subscription"
                return@launch
            }
            // Local library picks must paint before any TMDB/network request.
            if(mode==MODE_TOP_RATED && requestedDiscovery==null) {
                val immediate=kotlinx.coroutines.withTimeoutOrNull(4_000L) { withContext(Dispatchers.IO) {
                    val hidden=dao.categorySnapshot(owner,requestedKind).filter { it.hidden }.map { it.remoteId }.toSet()
                    dao.catalogPageAfterAll(owner,requestedKind,0L,160).filter { !it.locked && it.categoryId !in hidden }.take(100)
                } }.orEmpty()
                if(immediate.isNotEmpty() && requestedKind==ratedKind && requestedDiscovery==discoveryMode &&
                    withContext(Dispatchers.IO) { dao.activeProviderId() }==owner) {
                    adapter.replace(immediate)
                    countView.text=getString(R.string.smart_collection_count,immediate.size)
                    subtitleView.text=if(ar) "مختارات المكتبة · جارٍ التحقق من التقييمات" else "Library picks · checking ratings"
                }
            }
            var sourceLabel=requestedDiscovery
            var recentFallback=false
            val items = try {
                kotlinx.coroutines.withTimeoutOrNull(20_000L) { withContext(Dispatchers.IO) {
                    val hidden=dao.categorySnapshot(owner,requestedKind).filter { it.hidden }.map { it.remoteId }.toSet()
                    fun visible(item:StreamEntity)=!item.locked && item.categoryId !in hidden && item.providerId==owner
                    suspend fun matchedDiscovery(source:String):List<StreamEntity> {
                        val metadata=tv.blofy.player.data.metadata.UniversalMetadataClient
                        val titles=metadata.discover(requestedKind,source)
                        val ids=titles.mapNotNull { it.tmdbId }.distinct()
                        val byId=if(ids.isEmpty()) emptyMap() else dao.catalogByTmdbIds(owner,requestedKind,ids,180)
                            .filter(::visible).groupBy { it.catalogTmdbId }
                        return titles.mapNotNull { title ->
                            val names=listOfNotNull(title.title,title.originalTitle).distinct()
                            val direct=title.tmdbId?.let { byId[it] }.orEmpty()
                            direct.firstOrNull { item ->
                                val identity=metadata.lookupIdentity(item,null)
                                identity != null && identity.tmdbId==title.tmdbId && (identity.year==null || identity.year==title.year)
                            } ?: names.flatMap { name -> dao.searchCatalog(owner,requestedKind,name,40) }
                                .distinctBy { it.key }.firstOrNull { item ->
                                    visible(item) && metadata.lookupIdentity(item,null)?.let { identity ->
                                        identity.year==title.year &&
                                            (identity.tmdbId==null || title.tmdbId==null || identity.tmdbId==title.tmdbId) &&
                                            names.any { it.trim().equals(identity.title.trim(),ignoreCase=true) }
                                    }==true
                                }
                        }.distinctBy { it.key }
                    }
                    if(mode==MODE_TOP_RATED) {
                        val ranked=if(requestedDiscovery==null) dao.highestRated(owner,requestedKind,100)
                        else matchedDiscovery(requestedDiscovery)
                        if(ranked.isNotEmpty()) ranked
                        else if(requestedDiscovery==null) {
                            val verified=if(tv.blofy.player.BuildConfig.CODE_ONLY_LOGIN) matchedDiscovery("top_rated") else emptyList()
                            if(verified.isNotEmpty()) { sourceLabel="top_rated"; verified }
                            else {
                                recentFallback=true
                                dao.catalogPageAfterAll(owner,requestedKind,0L,100).filter(::visible)
                            }
                        } else emptyList()
                    } else select(mode,dao.latestHomeStreams(owner,1600))
                } } ?: throw java.io.IOException("collection_timeout")
            } catch(cancelled:kotlinx.coroutines.CancellationException) { throw cancelled }
            catch(_:Exception) {
                subtitleView.text=if(ar) "تعذر التحميل؛ اختر المصدر لإعادة المحاولة" else "Could not load; select the source to retry"
                return@launch
            }
            if(requestedKind!=ratedKind || requestedDiscovery!=discoveryMode || withContext(Dispatchers.IO) { dao.activeProviderId() }!=owner)return@launch
            if(recentFallback) subtitleView.text=if(ar) "مختارات من المكتبة · التقييمات غير متاحة بعد" else "Library picks · ratings not available yet"
            else if(sourceLabel!=null) subtitleView.text=if(items.isEmpty()) {
                if(ar) "لا توجد مطابقات مؤكدة من TMDB في مكتبتك" else "No verified TMDB matches in your library"
            } else if(ar) "المصدر TMDB · المحتوى المتاح في اشتراكك" else "Source: TMDB · available in your subscription"
            if(items.isEmpty() && sourceLabel==null && !recentFallback) subtitleView.text=if(ar) "لا توجد نتائج في هذا القسم" else "No items in this section"
            adapter.replace(items)
            countView.text = getString(R.string.smart_collection_count, items.size)
            ArtworkLoader.prefetch(this@SmartCollectionsActivity, items.take(24).map { it.icon?.takeIf(String::isNotBlank) ?: it.backdrop })
        }
    }

    private fun select(mode: String, source: List<StreamEntity>): List<StreamEntity> = when (mode) {
        MODE_RECENT -> source.sortedWith(compareByDescending<StreamEntity> { it.addedAt ?: 0L }.thenBy { it.name }).take(180)
        MODE_TOP_RATED -> source.mapNotNull { item -> parseRating(item.rating)?.let { item to it } }
            .filter { it.second >= 6.0 }
            .sortedByDescending { it.second }
            .map { it.first }
            .take(180)
        MODE_4K -> source.filter { item ->
            val text = "${item.name} ${item.genre.orEmpty()} ${item.extension.orEmpty()} ${item.streamType.orEmpty()}".lowercase()
            listOf("4k", "uhd", "2160p", "2160").any(text::contains)
        }.sortedByDescending { it.addedAt ?: 0L }.take(180)
        MODE_ARABIC -> source.filter { item ->
            val text = "${item.name} ${item.genre.orEmpty()} ${item.plot.orEmpty()}"
            text.any { it in '\u0600'..'\u06FF' } || text.contains("arab", true)
        }.sortedByDescending { it.addedAt ?: 0L }.take(180)
        else -> source.sortedByDescending { parseRating(it.rating) ?: 0.0 }.take(180)
    }

    private fun parseRating(value: String?): Double? = value
        ?.replace(',', '.')
        ?.let { Regex("\\d+(?:\\.\\d+)?").find(it)?.value }
        ?.toDoubleOrNull()
        ?.takeIf { it in 0.0..10.0 }

    private fun openItem(stream: StreamEntity) {
        val target = if (stream.kind == "series") SeriesDetailsActivity::class.java else MovieDetailsActivity::class.java
        startActivity(Intent(this, target).apply {
            putExtra("provider_id", stream.providerId)
            putExtra("content_key", stream.key)
        })
    }

    private fun labelsFor(mode: String) = when (mode) {
        MODE_RECENT -> getString(R.string.smart_recent_title) to getString(R.string.smart_recent_subtitle)
        MODE_TOP_RATED -> getString(R.string.smart_top_rated_title) to getString(R.string.smart_top_rated_subtitle)
        MODE_4K -> getString(R.string.smart_4k_title) to getString(R.string.smart_4k_subtitle)
        MODE_ARABIC -> getString(R.string.smart_arabic_title) to getString(R.string.smart_arabic_subtitle)
        else -> getString(R.string.smart_default_title) to getString(R.string.smart_default_subtitle)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_MODE = "mode"
        const val MODE_RECENT = "recent"
        const val MODE_TOP_RATED = "top_rated"
        const val MODE_4K = "4k"
        const val MODE_ARABIC = "arabic"
    }
}
