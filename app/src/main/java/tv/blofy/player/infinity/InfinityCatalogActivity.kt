package tv.blofy.player.infinity

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import tv.blofy.player.R
import tv.blofy.player.ui.search.SectionSearchActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import android.widget.FrameLayout
import tv.blofy.player.ui.details.CinemaBackgroundPreview
import tv.blofy.player.ui.details.CinemaPreviewSettings
import tv.blofy.player.data.metadata.UniversalMetadataClient
import tv.blofy.player.data.metadata.RatingDisplay
import tv.blofy.player.ui.common.ContentPresentation
import tv.blofy.player.ui.common.TvUiTuning
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.tv.material3.darkColorScheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tv.blofy.player.BuildConfig
import tv.blofy.player.core.profile.ProfileStore
import tv.blofy.player.data.local.BlofyDatabase
import tv.blofy.player.data.local.StreamEntity
import tv.blofy.player.ui.catalog.PosterCatalogActivity
import tv.blofy.player.ui.details.MovieDetailsActivity
import tv.blofy.player.ui.details.SeriesDetailsActivity

private val Canvas = Color(0xFF08070D)
private val Surface = Color(0xFF14111E)
private val Accent = Color(0xFF9333EA)
private val Focus = Color(0xFFB985FF)
private val Secondary = Color(0xFFABA5B8)
private const val PAGE_SIZE = 48

/** Isolated QA-only Compose catalog. Existing account and parental checks remain in the
 * established Home/details routes. No new database, network catalog fetch or playback engine. */
class InfinityCatalogActivity : AppCompatActivity() {
    private var navigationPending = false
    private val memoryPressure = mutableIntStateOf(0)

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) memoryPressure.intValue++
    }

    override fun onLowMemory() {
        super.onLowMemory()
        memoryPressure.intValue++
    }
    override fun onResume() {
        super.onResume()
        navigationPending = false
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val kind = intent.getStringExtra("kind")
        if (!BuildConfig.INFINITY_REBUILD || kind !in setOf("movie", "series")) {
            finish()
            return
        }
        val section = requireNotNull(kind)
        if (ProfileStore.isKids(this)) {
            startActivity(Intent(this, PosterCatalogActivity::class.java).putExtra("kind", section))
            finish()
            return
        }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Canvas, surface = Surface)) {
                Catalog(section)
            }
        }
    }

    @Composable
    private fun Catalog(kind: String) {
        val scope = rememberCoroutineScope()
        val arabic = resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
        fun t(ar: String, en: String) = if (arabic) ar else en
        var provider by remember { mutableStateOf<String?>(null) }
        var categories by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
        var selected by remember { mutableStateOf<String?>(null) }
        var categoryOpen by remember { mutableStateOf(false) }
        var pages by remember { mutableStateOf<Map<String?, CatalogPage>>(emptyMap()) }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf(false) }
        var focused by remember { mutableStateOf<StreamEntity?>(null) }
        var preview by remember { mutableStateOf<CinemaBackgroundPreview?>(null) }
        var backgroundItem by remember { mutableStateOf<StreamEntity?>(null) }
        var focusedDetails by remember { mutableStateOf<tv.blofy.player.data.metadata.ProviderMetadata.Metadata?>(null) }
        val foreground = rememberInfinityForeground(this@InfinityCatalogActivity)
        val compact = remember(foreground) { tv.blofy.player.ui.settings.RuntimeSettings.catalogDensity(this@InfinityCatalogActivity) == tv.blofy.player.ui.settings.RuntimeSettings.CatalogDensity.COMPACT }
        DisposableEffect(preview) {
            val owned = preview
            onDispose { owned?.dispose() }
        }
        LaunchedEffect(focused?.key, preview, foreground) {
            val item = focused?.takeUnless { it.locked }
            preview?.focusOn("", null)
            focusedDetails = null
            if (item == null) { backgroundItem = null; return@LaunchedEffect }
            delay(350)
            backgroundItem = item
            val cached = withContext(Dispatchers.IO) { UniversalMetadataClient.cachedDetails(item) }
            focusedDetails = cached
            if (!foreground) return@LaunchedEffect
            if (cached == null && !tv.blofy.player.data.CatalogPlaybackGate.isPlaying) {
                delay(450)
                val enriched = withTimeoutOrNull(10_000L) { UniversalMetadataClient.fetch(item) }
                if (enriched != null) focusedDetails = enriched
            }
            if (CinemaPreviewSettings.enabled(this@InfinityCatalogActivity) &&
                !TvUiTuning.reducedMotion(this@InfinityCatalogActivity) &&
                lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) &&
                hasWindowFocus()) {
                preview?.focusOn(item.kind, focusedDetails?.takeIf { it.tmdbMatched }?.tmdbId ?: item.catalogTmdbId)
            }
        }
        val page = pages[selected] ?: CatalogPage()
        val owner = provider
        val gridState = rememberLazyGridState()
        val reducedMotion = remember { TvUiTuning.reducedMotion(this@InfinityCatalogActivity) }
        val lowHeap = remember { Runtime.getRuntime().maxMemory() <= 256L * 1024L * 1024L }
        val maxActiveItems = if (lowHeap) 384 else 768
        LaunchedEffect(memoryPressure.intValue) {
            pages = pages.filterKeys { it == selected }
        }
        LaunchedEffect(selected) { gridState.scrollToItem(0) }

        suspend fun load(category: String?, append: Boolean = false, backwards: Boolean = false) {
            val id = provider ?: return
            if (busy) return
            val previous = pages[category]
            if (!append && !backwards && previous != null) return
            if (append && previous?.more != true) return
            if (backwards && previous?.hasPrevious != true) return
            val newWindow = append && (previous?.items?.size ?: 0) >= maxActiveItems
            val batchLimit = if (append && !newWindow) minOf(PAGE_SIZE, maxActiveItems - (previous?.items?.size ?: 0)) else PAGE_SIZE
            busy = true
            error = false
            try {
                val result = withTimeoutOrNull(8_000) {
                    withContext(Dispatchers.IO) {
                        val dao = BlofyDatabase.get(applicationContext).dao()
                        check(dao.activeProviderId() == id)
                        val cursor = if (append) previous?.cursor ?: 0L else 0L
                        val before = previous?.firstRowId ?: 0L
                        val rows = if (backwards) {
                            if (category == null) dao.infinityVisibleBefore(id, kind, before, maxActiveItems + 1)
                            else dao.catalogPageBeforeInCategory(id, kind, category, before, maxActiveItems + 1)
                        } else {
                            if (category == null) dao.infinityVisibleAfter(id, kind, cursor, batchLimit)
                            else dao.catalogPageAfterInCategory(id, kind, category, cursor, batchLimit)
                        }
                        check(dao.activeProviderId() == id)
                        if (backwards) {
                            val window = rows.take(maxActiveItems).asReversed()
                            if (window.isEmpty()) return@withContext previous!!.copy(hasPrevious = false)
                            val first = checkNotNull(dao.streamRowId(window.first().key))
                            val last = checkNotNull(dao.streamRowId(window.last().key))
                            CatalogPage(window, last, true, first, rows.size > maxActiveItems)
                        } else {
                            if (rows.isEmpty() && append) return@withContext previous!!.copy(more = false)
                            val next = rows.lastOrNull()?.let { dao.streamRowId(it.key) } ?: cursor
                            val combined = if (append && !newWindow) previous?.items.orEmpty() + rows else rows
                            val first = if (append && !newWindow) previous?.firstRowId ?: 0L
                                else rows.firstOrNull()?.let { dao.streamRowId(it.key) } ?: 0L
                            CatalogPage(combined.distinctBy { it.key }, next, rows.size == batchLimit && next > cursor,
                                first, newWindow || (append && previous?.hasPrevious == true))
                        }
                    }
                }
                if (result == null) error = true
                else {
                    // Retain the active category and up to three other visited categories.
                    val inactiveBudget = maxActiveItems
                    var retained = 0
                    val previousPages = (pages - category).entries.toList().asReversed().take(3).filter { entry ->
                        val size = entry.value.items.size
                        if (retained + size > inactiveBudget) false else { retained += size; true }
                    }.asReversed().associate { it.key to it.value }
                    pages = previousPages + (category to result)
                    if ((newWindow || backwards) && result.firstRowId != previous?.firstRowId) {
                        focused = null
                        gridState.scrollToItem(0)
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = true }
            finally { busy = false }
        }

        suspend fun start() {
            if (busy) return
            busy = true
            error = false
            try {
                val data = withTimeoutOrNull(8_000) {
                    withContext(Dispatchers.IO) {
                        val dao = BlofyDatabase.get(applicationContext).dao()
                        val id = dao.activeProviderId() ?: return@withContext null
                        id to dao.categorySnapshot(id, kind).filterNot { it.hidden }.sortedWith(compareBy({ it.orderIndex }, { it.name })).map { it.remoteId to it.name }
                    }
                }
                if (data == null) error = true
                else { provider = data.first; categories = data.second }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = true }
            finally { busy = false }
            if (provider != null) load(selected)
        }
        LaunchedEffect(Unit) { start() }
        LaunchedEffect(selected, owner) {
            if (owner != null && selected !in pages && !busy && !error) load(selected)
        }

        LaunchedEffect(selected, owner, page.cursor, busy, error) {
            if (owner != null && page.more && !busy && !error && page.items.isNotEmpty() && page.items.size < maxActiveItems) {
                snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                    .collect { last -> if (last >= page.items.size - 8) scope.launch { load(selected, true) } }
            }
        }
        Box(Modifier.fillMaxSize().background(Canvas)) {
            // One focused backdrop, no eager preload of the full catalog.
            val art = backgroundItem?.takeUnless { it.locked }?.let { it.backdrop ?: it.icon }
            InfinityArtwork(listOf(focusedDetails?.backdropUrl, art), modifier = Modifier.fillMaxSize().alpha(.28f), landscape = true)
            AndroidView(factory = { context -> FrameLayout(context).also { frame ->
                frame.isFocusable = false
                frame.isClickable = false
                frame.descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                preview = CinemaBackgroundPreview(this@InfinityCatalogActivity, frame, lookupOfficialLink = false) { }
            } }, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                listOf(Canvas.copy(alpha = 0.30f), Canvas.copy(alpha = 0.68f), Canvas.copy(alpha = 0.90f)))))
            Row(Modifier.fillMaxSize().padding(32.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                if (categoryOpen) {
                    LazyColumn(Modifier.width(210.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            Button(onClick = { if (!busy) { error = false; selected = null; focused = null; categoryOpen = false } }) {
                                Text(t("الكل", "All"))
                            }
                        }
                        items(categories, key = { it.first }) { category ->
                            Button(onClick = { if (!busy) { error = false; selected = category.first; focused = null; categoryOpen = false } },
                                modifier = Modifier.fillMaxWidth()) {
                                Text(category.second, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (kind == "movie") t("الأفلام", "Movies") else t("المسلسلات", "Series"),
                            fontSize = 28.sp, color = Color.White)
                        Button(onClick = { categoryOpen = !categoryOpen }) {
                            Image(painterResource(R.drawable.infinity_lucide_menu), null, Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(t("التصنيفات", "Categories"))
                        }
                        Button(onClick = {
                            if (!navigationPending) {
                                navigationPending = true
                                preview?.stopForPlayback()
                                startActivity(Intent(this@InfinityCatalogActivity, SectionSearchActivity::class.java).putExtra("kind", kind))
                            }
                        }) { Text(t("بحث", "Search")) }
                        if (page.hasPrevious) Button(onClick = { scope.launch { load(selected, backwards = true) } }) {
                            Text(t("الدفعة السابقة", "Previous batch"))
                        }
                        Button(onClick = { finish() }) {
                            Image(painterResource(if (arabic) R.drawable.infinity_lucide_chevron_right else R.drawable.infinity_lucide_chevron_left),
                                t("رجوع", "Back"), Modifier.size(22.dp))
                        }
                    }
                    focused?.let { item ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(ContentPresentation.title(item.name, item.kind), color = Color.White, fontSize = 19.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (!item.locked && backgroundItem?.key == item.key) {
                                RatingDisplay.badge(focusedDetails?.imdbRating, "imdb")?.let {
                                    Text(it, color = Color(0xFFFFD36B), maxLines = 1)
                                }
                                RatingDisplay.badge(focusedDetails?.tmdbRating, "tmdb")?.let {
                                    Text(it, color = Color(0xFF5EEAD4), maxLines = 1)
                                }
                            }
                        }
                    }
                    if (error) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(t("تعذر قراءة القائمة. حاول مجددًا.", "Could not load the catalog. Retry."), color = Secondary)
                            Button(onClick = { scope.launch { if (provider == null) start() else load(selected, page.items.isNotEmpty()) } }) {
                                Text(t("إعادة المحاولة", "Retry"))
                            }
                        }
                    } else if (busy) Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!reducedMotion) InfinityLoader()
                        Text(t("جاري التحميل…", "Loading…"), color = Secondary)
                    }
                    else if (page.items.isEmpty()) Text(t("لا يوجد محتوى في هذه القائمة", "No items in this catalog"), color = Secondary)
                    LazyVerticalGrid(columns = GridCells.Adaptive(if (compact) 104.dp else 126.dp), state = gridState, modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(page.items, key = { it.key }) { item ->
                            Poster(item, onFocus = { hasFocus ->
                                if (hasFocus) focused = item else if (focused?.key == item.key) focused = null
                            }, onOpen = {
                                if (item.providerId == provider && !navigationPending) {
                                    navigationPending = true
                                    preview?.stopForPlayback()
                                    val target = if (kind == "movie") MovieDetailsActivity::class.java else SeriesDetailsActivity::class.java
                                    startActivity(Intent(this@InfinityCatalogActivity, target)
                                        .putExtra("provider_id", item.providerId).putExtra("content_key", item.key))
                                }
                            })
                        }
                        if (page.more) item {
                            Button(onClick = { scope.launch { load(selected, true) } }) {
                                Text(if (page.items.size >= maxActiveItems) t("الدفعة التالية", "Next batch") else t("المزيد", "More"))
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun InfinityLoader() {
        val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(R.raw.infinity_loading))
        val progress by animateLottieCompositionAsState(composition, iterations = LottieConstants.IterateForever)
        LottieAnimation(composition, progress = { progress }, modifier = Modifier.size(52.dp, 32.dp))
    }

    @Composable
    private fun Poster(item: StreamEntity, onFocus: (Boolean) -> Unit, onOpen: () -> Unit) {
        var hasFocus by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (hasFocus && !TvUiTuning.reducedMotion(this)) 1.035f else 1f, label = "posterFocus")
        Button(onClick = onOpen, modifier = Modifier.fillMaxWidth().height(208.dp)
            .onFocusChanged { hasFocus = it.hasFocus; onFocus(it.hasFocus) }
            .graphicsLayer { scaleX = scale; scaleY = scale },
            contentPadding = PaddingValues(4.dp)) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                InfinityArtwork(listOf(item.icon.takeUnless { item.locked }), modifier = Modifier.fillMaxWidth().weight(1f))
                Text(ContentPresentation.title(item.name, item.kind), color = if (hasFocus) Focus else Color.White, fontSize = 13.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                RatingDisplay.badge(item.rating, item.ratingOrigin)?.takeUnless { item.locked }?.let {
                    Text(it, color = Color(0xFFFFD36B), fontSize = 11.sp, maxLines = 1)
                }
            }
        }
    }

    private data class CatalogPage(val items: List<StreamEntity> = emptyList(), val cursor: Long = 0, val more: Boolean = false,
        val firstRowId: Long = 0, val hasPrevious: Boolean = false)
}
