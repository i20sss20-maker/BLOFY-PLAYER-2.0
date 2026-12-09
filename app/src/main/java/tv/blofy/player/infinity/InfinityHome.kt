package tv.blofy.player.infinity

import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.tv.material3.darkColorScheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import tv.blofy.player.R
import tv.blofy.player.data.local.StreamEntity
import tv.blofy.player.data.metadata.UniversalMetadataClient
import tv.blofy.player.data.metadata.ProviderMetadata
import tv.blofy.player.data.metadata.RatingDisplay
import tv.blofy.player.ui.common.ContentPresentation
import tv.blofy.player.ui.common.TvUiTuning
import tv.blofy.player.ui.details.CinemaBackgroundPreview
import tv.blofy.player.ui.details.CinemaPreviewSettings

internal data class InfinityHomeShelf(val key: String, val title: String, val items: List<StreamEntity>)
internal data class InfinityHomeSnapshot(val providerId: String, val hero: StreamEntity?, val shelves: List<InfinityHomeShelf>, val artwork: Map<String,List<String>> = emptyMap())
internal data class InfinityHomeAction(val key: String, val icon: Int, val label: String)

@Composable
internal fun rememberInfinityForeground(activity: AppCompatActivity): Boolean {
    var active by remember(activity) { mutableStateOf(false) }
    DisposableEffect(activity) {
        val decor = activity.window.decorView
        fun update() {
            active = activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) &&
                activity.hasWindowFocus() && !activity.isFinishing && !activity.isDestroyed
        }
        val observer = androidx.lifecycle.LifecycleEventObserver { _, _ -> update() }
        val tree = decor.viewTreeObserver
        val focus = android.view.ViewTreeObserver.OnWindowFocusChangeListener { update() }
        activity.lifecycle.addObserver(observer)
        tree.addOnWindowFocusChangeListener(focus)
        update()
        onDispose {
            activity.lifecycle.removeObserver(observer)
            if (tree.isAlive) tree.removeOnWindowFocusChangeListener(focus)
        }
    }
    return active
}

@Composable
internal fun InfinityHome(
    activity: AppCompatActivity,
    snapshot: InfinityHomeSnapshot?,
    loading: Boolean,
    refreshLabel: String,
    actions: List<InfinityHomeAction>,
    onAction: (String) -> Unit,
    onOpen: (StreamEntity) -> Unit
) {
    val canvas = Color(0xFF08070D)
    val purple = Color(0xFF9333EA)
    val secondary = Color(0xFFABA5B8)
    val reducedMotion = remember { TvUiTuning.reducedMotion(activity) }
    val arabic = activity.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
    fun t(ar: String, en: String) = if (arabic) ar else en
    var focused by remember(snapshot?.providerId) { mutableStateOf<StreamEntity?>(null) }
    var settled by remember(snapshot?.providerId) { mutableStateOf<StreamEntity?>(null) }
    var preview by remember { mutableStateOf<CinemaBackgroundPreview?>(null) }
    val hero = settled ?: snapshot?.hero?.takeUnless { it.locked || it.kind == "live" }
    LaunchedEffect(focused?.key, snapshot?.providerId) {
        val item = focused?.takeUnless { it.locked || it.kind == "live" }
        if (item == null) { settled = null; return@LaunchedEffect }
        delay(350)
        settled = item
    }
    var details by remember(hero?.key) { mutableStateOf<ProviderMetadata.Metadata?>(null) }
    val foreground = rememberInfinityForeground(activity)
    val compact = remember(foreground) { tv.blofy.player.ui.settings.RuntimeSettings.catalogDensity(activity) == tv.blofy.player.ui.settings.RuntimeSettings.CatalogDensity.COMPACT }
    DisposableEffect(preview) {
        val owned = preview
        onDispose { owned?.dispose() }
    }
    LaunchedEffect(hero?.key, preview, foreground) {
        preview?.focusOn("", null)
        val item = hero ?: return@LaunchedEffect
        val cached = withContext(Dispatchers.IO) { UniversalMetadataClient.cachedDetails(item) }
        details = cached
        if (!foreground) return@LaunchedEffect
        delay(450)
        if (cached == null && !tv.blofy.player.data.CatalogPlaybackGate.isPlaying) {
            val enriched = kotlinx.coroutines.withTimeoutOrNull(10_000L) {
                UniversalMetadataClient.fetch(item)
            }
            if (enriched != null) details = enriched
        }
        if (!reducedMotion && CinemaPreviewSettings.enabled(activity) &&
            activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) &&
            activity.hasWindowFocus()) {
            preview?.focusOn(item.kind, details?.takeIf { it.tmdbMatched }?.tmdbId ?: item.catalogTmdbId)
        }
    }
    MaterialTheme(colorScheme = darkColorScheme(primary = purple, background = canvas)) {
        Box(Modifier.fillMaxSize().background(canvas)) {
            InfinityArtwork(listOf(details?.backdropUrl, hero?.backdrop, hero?.icon),
                modifier = Modifier.fillMaxSize(), landscape = true)
            AndroidView(factory = { context -> FrameLayout(context).also {
                it.isFocusable = false
                it.isClickable = false
                it.descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                preview = CinemaBackgroundPreview(activity, it, lookupOfficialLink = false) { }
            } }, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                colorStops = arrayOf(0f to canvas.copy(alpha = .12f), .38f to canvas.copy(alpha = .18f), .70f to canvas.copy(alpha = .86f), 1f to canvas))))
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                colors = if (arabic) listOf(Color.Transparent, canvas.copy(alpha = .76f)) else listOf(canvas.copy(alpha = .76f), Color.Transparent))))
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                LazyColumn(Modifier.width(76.dp).fillMaxHeight().background(Color(0xEE14111E)).padding(vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Image(painterResource(R.drawable.stream_logo), "BLOFY", Modifier.size(62.dp, 48.dp)) }
                    items(actions, key = { it.key }) { action ->
                        Button(onClick = { preview?.stopForPlayback(); onAction(action.key) },
                            modifier = Modifier.size(54.dp), contentPadding = PaddingValues(12.dp)) {
                            Image(painterResource(action.icon), action.label, Modifier.size(26.dp))
                        }
                    }
                }
                CompositionLocalProvider(LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                LazyColumn(Modifier.weight(1f).fillMaxHeight().padding(start = 22.dp, end = 22.dp, top = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)) {
                    item("hero") {
                        Column(Modifier.fillMaxWidth().heightIn(min = 300.dp).padding(horizontal = 10.dp, vertical = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom)) {
                            Text(hero?.let { ContentPresentation.title(it.name, it.kind) } ?: t("عالم من المشاهدة", "Your world of streaming"),
                                color = Color.White, fontSize = 42.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            hero?.let { item ->
                                Text(listOfNotNull(item.year, item.genre, item.duration).filter { it.isNotBlank() }.joinToString(" • "),
                                    color = secondary, maxLines = 1)
                                val imdb = RatingDisplay.badge(details?.imdbRating, "imdb")
                                val tmdb = RatingDisplay.badge(details?.tmdbRating, "tmdb")
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    if (imdb != null) Text(imdb + (details?.imdbVotes?.takeIf { it > 0 }?.let { " ($it)" } ?: ""), color = Color(0xFFFFD36B))
                                    if (tmdb != null) Text(tmdb + (details?.tmdbVotes?.takeIf { it > 0 }?.let { " ($it)" } ?: ""), color = Color(0xFF5EEAD4))
                                    if (imdb == null && tmdb == null) RatingDisplay.badge(item.rating, item.ratingOrigin)?.let { Text(it, color = secondary) }
                                }
                                (details?.overview ?: item.plot)?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.fillMaxWidth(.62f))
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(onClick = {
                                    preview?.stopForPlayback()
                                    if (hero != null) onOpen(hero) else onAction("movies")
                                }) { Text(if (hero?.kind == "series") t("المسلسل", "Series") else t("مشاهدة", "Watch")) }
                                Button(onClick = { preview?.stopForPlayback(); onAction("live") }) { Text(t("البث المباشر", "Live TV")) }
                                Button(onClick = { onAction("refresh") }) { Text(refreshLabel) }
                            }
                            if (snapshot == null) Text(
                                if (loading) t("جاري قراءة المكتبة المحفوظة…", "Loading saved library…")
                                else t("المكتبة غير جاهزة. اختر التحديث أو افتح أحد الأقسام.", "Library unavailable. Refresh or open a section."),
                                color = secondary
                            )
                        }
                    }
                    items(snapshot?.shelves.orEmpty(), key = { it.key }) { shelf ->
                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(shelf.title, fontSize = 19.sp, color = Color.White)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(4.dp)) {
                                items(shelf.items, key = { it.key }) { item ->
                                    var hasFocus by remember { mutableStateOf(false) }
                                    val scale by animateFloatAsState(if (hasFocus && !reducedMotion) 1.035f else 1f, label = "homeFocus")
                                    Button(onClick = { preview?.stopForPlayback(); onOpen(item) },
                                        modifier = Modifier.width(if (compact) 102.dp else 124.dp).height(if (compact) 166.dp else 198.dp).onFocusChanged {
                                            hasFocus = it.hasFocus
                                            if (it.hasFocus) focused = item else if (focused?.key == item.key) focused = null
                                        }.graphicsLayer { scaleX = scale; scaleY = scale },
                                        contentPadding = PaddingValues(4.dp)) {
                                        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            InfinityArtwork(if (item.locked) emptyList() else listOf(item.icon) + snapshot?.artwork?.get(item.key).orEmpty(),
                                                modifier = Modifier.weight(1f).fillMaxWidth())
                                            Text(ContentPresentation.title(item.name, item.kind), color = Color.White,
                                                fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            RatingDisplay.badge(item.rating, item.ratingOrigin)?.takeUnless { item.locked }?.let {
                                                Text(it, color = Color(0xFFFFD36B), fontSize = 11.sp, maxLines = 1)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }
            }
        }
    }
}
