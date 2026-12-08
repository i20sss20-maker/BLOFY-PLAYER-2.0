package tv.blofy.player.ui.series

import tv.blofy.player.ui.common.ContentPresentation

import tv.blofy.player.ui.common.CinemaStyle

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import tv.blofy.player.R
import tv.blofy.player.data.local.EpisodeEntity
import tv.blofy.player.ui.catalog.ArtworkLoader
import tv.blofy.player.ui.common.BlofyTvDesign
import tv.blofy.player.ui.common.ContentScreenStyle
import tv.blofy.player.ui.common.TvUiTuning

internal class EpisodeCardAdapter(
    private val seriesName: String?,
    private val seriesArt: String?,
    private val onClick: (EpisodeEntity) -> Unit,
    private val onFocus: (EpisodeEntity) -> Unit,
    private val onDownload: ((EpisodeEntity) -> Unit)? = null
) : RecyclerView.Adapter<EpisodeCardAdapter.Holder>() {
    private val items = mutableListOf<EpisodeEntity>()
    private var progress = emptyMap<String, Int>()
    private var providerArtwork:Map<String,List<String>> = emptyMap()
    fun setProviderArtwork(value:Map<String,List<String>>) {
        if(providerArtwork==value)return
        providerArtwork=value
        notifyDataSetChanged()
    }
    private var seasonMetadata: tv.blofy.player.data.metadata.UniversalMetadataClient.SeasonInfo? = null

    fun setSeasonMetadata(value: tv.blofy.player.data.metadata.UniversalMetadataClient.SeasonInfo?) {
        if (seasonMetadata == value) return
        seasonMetadata = value
        if (itemCount > 0) notifyItemRangeChanged(0,itemCount)
    }
    private var focusedKey: String? = null
    private var attached: RecyclerView? = null

    init { setHasStableIds(true) }

    fun submit(newItems: List<EpisodeEntity>) {
        val old = items.toList()
        val previousKey = focusedKey
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = newItems.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int) = old[oldItemPosition].key == newItems[newItemPosition].key
            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int) = old[oldItemPosition] == newItems[newItemPosition]
        }, false)
        items.clear()
        items.addAll(newItems)
        diff.dispatchUpdatesTo(this)
        if (!previousKey.isNullOrBlank() && attached?.hasFocus() == true) {
            val index = items.indexOfFirst { it.key == previousKey }
            if (index >= 0) attached?.post { requestFocusAt(index) }
        }
    }

    fun setProgress(values: Map<String, Int>) {
        progress = values.toMap()
        if (itemCount > 0) notifyItemRangeChanged(0, itemCount, "progress")
    }

    fun indexOfKey(key: String?): Int = if (key.isNullOrBlank()) -1 else items.indexOfFirst { it.key == key }

    fun requestFocusAt(position: Int): Boolean {
        if (position !in items.indices) return false
        val recycler = attached ?: return false
        focusedKey = items[position].key
        val existing = recycler.findViewHolderForAdapterPosition(position)?.itemView
        if (existing != null) return existing.requestFocus()
        recycler.scrollToPosition(position)
        recycler.post { recycler.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus() }
        return true
    }

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        super.onAttachedToRecyclerView(recyclerView)
        attached = recyclerView
        recyclerView.preserveFocusAfterLayout = true
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        if (attached === recyclerView) attached = null
        super.onDetachedFromRecyclerView(recyclerView)
    }

    override fun getItemId(position: Int) = items[position].key.hashCode().toLong()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val context = parent.context
        fun dp(v: Int) = TvUiTuning.dp(context, v)
        val compact = context.resources.configuration.screenWidthDp < 600
        val imageWidth = if (compact) 92 else 158
        val imageHeight = if (compact) 72 else 98
        val rowHeight = if (compact) 118 else 142
        val actionWidth = if (compact) 46 else 68
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = context.resources.configuration.layoutDirection
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(7), dp(10), dp(7))
            isFocusable = true
            isFocusableInTouchMode = false
            descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
            isClickable = true
            background = ContentScreenStyle.softSurface(context, false, 18)
        }
        row.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(rowHeight)).apply {
            bottomMargin = dp(10)
            marginStart = dp(2)
            marginEnd = dp(2)
        }
        val frame = FrameLayout(context)
        val image = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = ContentScreenStyle.softSurface(context, false, 12)
            clipToOutline = true
        }
        frame.addView(image, FrameLayout.LayoutParams(dp(imageWidth), dp(imageHeight)))
        val number = TextView(context).apply {
            textSize = TvUiTuning.sp(context, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = ContentScreenStyle.chip(context)
        }
        frame.addView(number, FrameLayout.LayoutParams(dp(40), dp(24), Gravity.BOTTOM or Gravity.END).apply { marginEnd = dp(5); bottomMargin = dp(5) })
        row.addView(frame, LinearLayout.LayoutParams(dp(imageWidth), dp(imageHeight)).apply { marginEnd = dp(13) })
        val textBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
        }
        val title = TextView(context).apply {
            textSize = TvUiTuning.sp(context, if(compact) 13.5f else 16f)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(BlofyTvDesign.TextPrimary)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.START
        }
        val meta = TextView(context).apply {
            textSize = TvUiTuning.sp(context, 12f)
            typeface = BlofyTvDesign.BodyTypeface
            setTextColor(BlofyTvDesign.TextMuted)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.START
        }
        val synopsis = TextView(context).apply {
            textSize = TvUiTuning.sp(context,if(compact) 10.5f else 12f)
            setTextColor(BlofyTvDesign.TextMuted)
            maxLines = if(compact) 1 else 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.START
            visibility = View.GONE
        }
        val progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
            progressTintList = ColorStateList.valueOf(BlofyTvDesign.PurpleBright)
            progressBackgroundTintList = ColorStateList.valueOf(0xFF3A294A.toInt())
        }
        textBox.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        textBox.addView(meta, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2))
        textBox.addView(synopsis,LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(3)})
        textBox.addView(progressBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)).apply { topMargin = dp(4) })
        row.addView(textBox, LinearLayout.LayoutParams(0, dp(rowHeight-20), 1f))
        val state = TextView(context).apply {
            textSize = TvUiTuning.sp(context, 12f)
            typeface = BlofyTvDesign.BodyTypeface
            setTextColor(CinemaStyle.White)
            background = ContentScreenStyle.chip(context)
            maxLines = 1
            gravity = Gravity.CENTER
        }
        row.addView(state, LinearLayout.LayoutParams(dp(if(compact) 60 else 100), dp(32)))
        val downloadButton = onDownload?.let {
            Button(context).apply {
                text = ""
                setCompoundDrawablesWithIntrinsicBounds(0,R.drawable.cinema_download_arrow,0,0)
                gravity = Gravity.CENTER
                setPadding(0,dp(10),0,0)
                textSize = TvUiTuning.sp(context, 12f)
                isAllCaps = false
                minWidth = 0
                minimumWidth = 0
                background = ContentScreenStyle.chip(context)
                setTextColor(Color.WHITE)
                contentDescription = context.getString(R.string.stream_download_episode)
                isFocusable = true
                isFocusableInTouchMode = false
                isClickable = true
                elevation = dp(3).toFloat()
            }.also {
                row.addView(it, LinearLayout.LayoutParams(dp(actionWidth),dp(50)).apply {marginStart=dp(6)})
            }
        }
        return Holder(row, image, number, title, meta, synopsis, progressBar, state,downloadButton)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val episode = items[position]
        val context = holder.itemView.context
        holder.number.text = context.getString(R.string.cinema_episode_badge, episode.episode)
        val extra = seasonMetadata?.takeIf { it.number == episode.season }?.episodes?.get(episode.episode)
        holder.title.text = extra?.title?.takeIf(String::isNotBlank) ?: cleanEpisodeTitle(context, episode)
        val duration = episode.durationSecs?.takeIf { it > 0 }?.let { secs -> context.getString(R.string.details_minutes, secs / 60) }
            ?: extra?.runtimeMinutes?.let { context.getString(R.string.details_minutes,it) }
        val sourceRating = extra?.rating?.let { String.format(java.util.Locale.US,"TMDB %.1f/10",it) }
        holder.meta.text = listOfNotNull(duration,sourceRating,extra?.airDate).joinToString("  •  ")
            .ifBlank { context.getString(R.string.episodes_season,episode.season) }
        holder.synopsis.text = extra?.overview.orEmpty()
        holder.synopsis.visibility = if(holder.synopsis.text.isBlank()) View.GONE else View.VISIBLE
        val pct = progress[episode.key] ?: 0
        holder.state.text = when {
            pct >= 100 -> context.getString(R.string.cinema_episode_completed)
            pct > 0 -> context.getString(R.string.cinema_episode_resume, pct)
            else -> context.getString(R.string.cinema_episode_play)
        }
        holder.progressBar.visibility = if (pct in 1..99) View.VISIBLE else View.GONE
        holder.progressBar.progress = pct.coerceIn(0, 100)
        val artwork = (listOfNotNull(extra?.stillUrl)+providerArtwork[episode.key].orEmpty()+listOfNotNull(seasonMetadata?.takeIf { it.number == episode.season }?.posterUrl,seriesArt)).distinct()
        if (artwork.isNotEmpty()) ArtworkLoader.load(holder.image, artwork) {
            if(holder.image.isAttachedToWindow)holder.image.setImageResource(R.drawable.blofy_logo)
        } else {
            ArtworkLoader.cancel(holder.image)
            holder.image.setImageResource(R.drawable.blofy_logo)
        }
        renderFocus(holder, holder.itemView.hasFocus())
        holder.itemView.contentDescription = listOf(holder.title.text, holder.meta.text, holder.state.text).joinToString(". ")
        holder.itemView.setOnClickListener { onClick(episode) }
        // On some TV remotes RecyclerView keeps the row as the only focus
        // target and the child Download button cannot be reached. Route the
        // correct physical direction explicitly for both LTR and RTL layouts.
        holder.itemView.setOnKeyListener { view, keyCode, event ->
            event.action == KeyEvent.ACTION_DOWN &&
                EpisodeDownloadFocusPolicy.towardsDownload(
                    keyCode, view.layoutDirection == View.LAYOUT_DIRECTION_RTL
                ) &&
                holder.downloadButton?.requestFocus() == true
        }
        holder.itemView.setOnLongClickListener {
            onDownload?.invoke(episode)
            onDownload != null
        }
        holder.downloadButton?.apply {
            // Make the separate download action independently operable by
            // both touch and D-pad; row selection must never swallow its click.
            isEnabled = onDownload != null
            setOnClickListener { onDownload?.invoke(episode) }
            setOnKeyListener { _, keyCode, event ->
                event.action == KeyEvent.ACTION_DOWN &&
                    EpisodeDownloadFocusPolicy.towardsEpisode(
                        keyCode, holder.itemView.layoutDirection == View.LAYOUT_DIRECTION_RTL
                    ) && holder.itemView.requestFocus()
            }
            setOnFocusChangeListener { _, focused ->
                background = if (focused)
                    ContentScreenStyle.actionBackground(context, true, true)
                else ContentScreenStyle.chip(context)
                setTextColor(if (focused) 0xFF130B1D.toInt() else Color.WHITE)
            }
        }
        holder.itemView.setOnFocusChangeListener { view, focused ->
            if (focused) focusedKey = episode.key
            renderFocus(holder, focused)
            view.animate().cancel()
            val targetScale = if (focused) TvUiTuning.focusScale(view.context, 1.005f) else 1f
            view.animate()
                .scaleX(targetScale)
                .scaleY(targetScale)
                .translationZ(if (focused) TvUiTuning.focusElevation(view.context, 10f) else 0f)
                .setDuration(TvUiTuning.focusDuration(view.context, focused))
                .start()
            if (focused) onFocus(episode)
        }
    }

    private fun cleanEpisodeTitle(context: android.content.Context, episode: EpisodeEntity): String {
        var title = ContentPresentation.title(episode.title, "episode").trim()
        val normalizedSeries = seriesName?.let { ContentPresentation.title(it, "series") }?.trim().orEmpty()
        if (normalizedSeries.isNotBlank() && title.startsWith(normalizedSeries, ignoreCase = true)) {
            title = title.substring(normalizedSeries.length).trim()
        }
        title = title
            .replace(Regex("(?i)\\bS\\d{1,2}E\\d{1,3}\\b"), "")
            .replace(Regex("^[\\s\\-–—•:]+"), "")
            .replace(Regex("[\\s\\-–—•:]+$"), "")
            .trim()
        val genericEpisode = Regex("(?i)^(episode|ep\\.?|الحلقة)\\s*0*\\d+$")
        return if (title.isBlank() || genericEpisode.matches(title)) {
            context.getString(R.string.cinema_episode_title, episode.episode)
        } else title
    }

    override fun getItemCount() = items.size

    internal class Holder(
        item: View,
        val image: ImageView,
        val number: TextView,
        val title: TextView,
        val meta: TextView,
        val synopsis: TextView,
        val progressBar: ProgressBar,
        val state: TextView,
        val downloadButton: Button?
    ) : RecyclerView.ViewHolder(item)

    private fun renderFocus(holder: Holder, focused: Boolean) {
        holder.itemView.background = ContentScreenStyle.softSurface(holder.itemView.context, focused, 18)
        holder.title.setTextColor(CinemaStyle.White)
        holder.meta.setTextColor(if (focused) BlofyTvDesign.Lavender else CinemaStyle.Muted)
        holder.state.background = if (focused) ContentScreenStyle.actionBackground(holder.itemView.context, true, true) else ContentScreenStyle.chip(holder.itemView.context)
        holder.state.setTextColor(if (focused) 0xFF130B1D.toInt() else CinemaStyle.White)
        holder.progressBar.progressTintList = ColorStateList.valueOf(if (focused) BlofyTvDesign.FocusGlow else BlofyTvDesign.PurpleBright)
    }

    override fun onViewRecycled(holder: Holder) {
        ArtworkLoader.cancel(holder.image)
        holder.image.setImageDrawable(null)
        holder.itemView.animate().cancel()
        holder.itemView.scaleX = 1f
        holder.itemView.scaleY = 1f
        super.onViewRecycled(holder)
    }
}
