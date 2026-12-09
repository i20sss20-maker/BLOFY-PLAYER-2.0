package tv.blofy.player.infinity

import android.widget.ImageView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import tv.blofy.player.ui.catalog.ArtworkLoader

/** Reuse the established STREAM disk and memory artwork store. Compose and legacy
 * details must not download the same poster into two independent caches. */
@Composable
internal fun InfinityArtwork(
    urls: List<String?>,
    modifier: Modifier = Modifier,
    landscape: Boolean = false
) {
    AndroidView(
        factory = { context ->
            ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                isFocusable = false
                isClickable = false
                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        },
        modifier = modifier,
        onReset = { view -> ArtworkLoader.cancel(view); view.setImageDrawable(null); view.tag = null },
        onRelease = { view -> ArtworkLoader.cancel(view); view.setImageDrawable(null); view.tag = null },
        update = { view ->
            if (urls.none { !it.isNullOrBlank() }) {
                ArtworkLoader.cancel(view)
                view.setImageDrawable(null)
                view.tag = null
            } else if (landscape) ArtworkLoader.loadLandscape(view, urls)
            else ArtworkLoader.load(view, urls)
        }
    )
}
