package tv.blofy.player.ui.common

import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources

/** Build-bundled source artwork. Never attributes an unknown score to a company. */
internal object OfficialRatingLogo {
    fun attach(view: TextView, source: String?, large: Boolean = false, compact: Boolean = false): Boolean {
        view.setCompoundDrawables(null, null, null, null)
        val name = when (source?.lowercase(java.util.Locale.ROOT)) {
            "imdb" -> "cinema_official_imdb"
            "tmdb" -> "cinema_official_tmdb"
            else -> return false
        }
        val context = view.context
        val id = context.resources.getIdentifier(name, "drawable", context.packageName)
        if (id == 0) return false
        val image = AppCompatResources.getDrawable(context, id)?.mutate() ?: return false
        if (image.intrinsicWidth <= 0 || image.intrinsicHeight <= 0) return false
        val density = context.resources.displayMetrics.density
        val maxW = ((if (source.equals("tmdb",true)) { if (large) 56 else if(compact) 27 else 48 } else { if (large) 24 else if(compact) 17 else 20 }) * density).toInt()
        val maxH = ((if (large) 24 else if(compact) 16 else 20) * density).toInt()
        val ratio = minOf(maxW.toFloat()/image.intrinsicWidth, maxH.toFloat()/image.intrinsicHeight)
        image.setBounds(0,0,(image.intrinsicWidth*ratio).toInt().coerceAtLeast(1),(image.intrinsicHeight*ratio).toInt().coerceAtLeast(1))
        view.compoundDrawablePadding = ((if(compact) 2 else 4)*density).toInt()
        view.setCompoundDrawables(image,null,null,null)
        return true
    }
}
