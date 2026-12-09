package tv.blofy.player.ui.common

import android.content.Context
import android.graphics.drawable.GradientDrawable
import tv.blofy.player.BlofyApp
import tv.blofy.player.BuildConfig

/** One appearance preference. No changes to accounts, catalog, codecs or playback. */
object StreamAppearance {
    enum class Mode { CINEMA, STREAM, LITE }
    private const val KEY = "stream_appearance_mode"
    private const val PREFS = "blofy_player_settings"
    @Volatile private var selected: Mode = Mode.CINEMA
    fun parse(value: String?): Mode = when(value) {
        "stream" -> Mode.STREAM
        "lite" -> Mode.LITE
        else -> Mode.CINEMA
    }
    fun initialize(context: Context) {
        selected = parse(context.applicationContext.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getString(KEY,null))
    }
    fun mode(): Mode = selected
    val ocean: Boolean get() = BuildConfig.CODE_ONLY_LOGIN && selected == Mode.STREAM
    val lite: Boolean get() = BuildConfig.CODE_ONLY_LOGIN && selected == Mode.LITE
    val cinema: Boolean get() = BuildConfig.CODE_ONLY_LOGIN && selected == Mode.CINEMA

    // BLOFY INFINITY approved cinematic palette. STREAM/OCEAN and LITE modes remain independent.
    val cinemaBackgroundPrimary: Int get() = 0xFF08080D.toInt()
    val cinemaBackgroundRaised: Int get() = 0xFF15101E.toInt()
    val cinemaSurface: Int get() = 0xFF17121F.toInt()
    val cinemaSurfaceRaised: Int get() = 0xFF251B36.toInt()
    val cinemaSurfaceFocused: Int get() = 0xFF3D2A5C.toInt()
    val cinemaPurple: Int get() = 0xFF8B5CF6.toInt()
    val cinemaPurpleBright: Int get() = 0xFFB985FF.toInt()
    val cinemaPurpleDeep: Int get() = 0xFF5A3A91.toInt()
    val cinemaPurpleSoft: Int get() = 0xFFE6D8FF.toInt()

    fun select(context: Context,mode: Mode): Boolean {
        if (!BuildConfig.CODE_ONLY_LOGIN) return false
        if (!context.applicationContext.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit()
                .putString(KEY,mode.name.lowercase(java.util.Locale.ROOT)).commit()) return false
        selected=mode
        return true
    }
    fun background(): GradientDrawable = GradientDrawable(GradientDrawable.Orientation.TL_BR,when {
        ocean -> intArrayOf(0xFF123745.toInt(),0xFF0A222D.toInt(),0xFF06161D.toInt())
        lite -> intArrayOf(0xFF101116.toInt(),0xFF101116.toInt())
        cinema -> intArrayOf(cinemaBackgroundRaised,cinemaBackgroundPrimary,0xFF05040A.toInt())
        else -> intArrayOf(0xFF171021.toInt(),0xFF0B0B13.toInt(),0xFF07080D.toInt())
    })
    val detailBase: Int get() = if(ocean) 0xFF06161D.toInt() else if(cinema) cinemaBackgroundPrimary else 0xFF080A10.toInt()
    val focusStroke: Int get() = if(cinema) cinemaPurpleBright else if(ocean) 0xFFE8FFFC.toInt() else 0xFFE6C8FF.toInt()
}
