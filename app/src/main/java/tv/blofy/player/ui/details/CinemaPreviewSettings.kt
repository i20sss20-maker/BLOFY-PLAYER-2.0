package tv.blofy.player.ui.details

import android.content.Context

internal object CinemaPreviewSettings {
    private const val KEY = "automatic_official_preview"

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences("blofy_trailer_preferences", Context.MODE_PRIVATE)

    fun enabled(context: Context): Boolean = preferences(context).getBoolean(KEY, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean(KEY, enabled).apply()
    }
}
