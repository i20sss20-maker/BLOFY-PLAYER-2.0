package tv.blofy.player.ui.catalog

import tv.blofy.player.ui.common.CinemaStyle
import tv.blofy.player.ui.common.TvUiTuning

import tv.blofy.player.ui.common.ContentPresentation

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import tv.blofy.player.data.metadata.UniversalMetadataClient
import tv.blofy.player.data.metadata.RatingDisplay
import android.os.Build
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import tv.blofy.player.data.local.StreamEntity
import tv.blofy.player.data.local.CategoryEntity
import tv.blofy.player.ui.common.BlofyTvDesign
import tv.blofy.player.core.device.DeviceClass

class PosterStreamAdapter(
    private val onClick: (StreamEntity) -> Unit,
    private val onFocus: (StreamEntity, Int) -> Unit = { _, _ -> }
) : RecyclerView.Adapter<PosterStreamAdapter.Holder>() {
    private val items = ArrayList<StreamEntity>(256)
    private var attachedList:RecyclerView?=null
    private var pageRatingJob:Job?=null

    private var categoryNames: Map<String, String> = emptyMap()
    private val cachedMovieGenres: MutableMap<String, List<String>> = HashMap()
    private val cachedArtworkUrls: MutableMap<String, List<String>> = HashMap()

    /**
     * Detail metadata is persistent even when Xtream list responses lack
     * stream_icon/cover. Cache its vetted URLs separately without changing
     * catalog rows, identities, favorites or playback.
     */
    fun rememberArtworkUrls(
        artwork: Map<String, List<String>>,
        reset: Boolean = false,
        notifyExisting: Boolean = false
    ) {
        val merged = if (reset) HashMap(artwork) else HashMap(cachedArtworkUrls).apply {
            putAll(artwork)
        }
        if (cachedArtworkUrls == merged) return
        val changed = if (notifyExisting)
            (cachedArtworkUrls.keys + merged.keys).filterTo(HashSet()) {
                cachedArtworkUrls[it] != merged[it]
            } else emptySet()
        cachedArtworkUrls.clear()
        cachedArtworkUrls.putAll(merged)
        if (changed.isNotEmpty()) items.forEachIndexed { index, item ->
            if (item.key in changed) notifyItemChanged(index, ARTWORK_META_PAYLOAD)
        }
    }

    fun rememberArtworkUrl(key: String, urls: List<String>) {
        val valid = urls.map(String::trim)
            .filter { it.startsWith("http://", true) || it.startsWith("https://", true) }
            .distinct()
        if (valid.isEmpty() || cachedArtworkUrls[key] == valid) return
        cachedArtworkUrls[key] = valid
        val index = items.indexOfFirst { it.key == key }
        if (index >= 0) notifyItemChanged(index, ARTWORK_META_PAYLOAD)
    }

    private fun artworkCandidates(item: StreamEntity): List<String?> =
        (listOf(item.icon) + cachedArtworkUrls[item.key].orEmpty() + listOf(item.backdrop)).filterNotNull().filter(String::isNotBlank).distinct()

    /** Source categories are already in the local DB; use them as optional genre evidence. */
    fun updateCategoryNames(categories: List<CategoryEntity>) {
        val next = categories.associate { it.remoteId to it.name }
        if (categoryNames == next) return
        categoryNames = next
        if (items.isNotEmpty()) notifyItemRangeChanged(0, items.size, GENRE_META_PAYLOAD)
    }

    /**
     * Atomic metadata snapshot. A warm page, a category, and the unfiltered
     * grid must resolve identical content keys to identical genres.
     * No incremental per-item changes while a poster row is on-screen.
     */
    fun rememberMovieGenres(
        genres: Map<String, List<String>>,
        reset: Boolean = false,
        notifyExisting: Boolean = false
    ) {
        val merged = if (reset) HashMap(genres) else HashMap(cachedMovieGenres).apply { putAll(genres) }
        if (cachedMovieGenres == merged) return
        // Rebinding every card on a 1800-poster snapshot causes TV frame
        // stalls and apparent labels disappearing during small cache updates.
        // Only refresh rows whose genre line actually changed.
        val changedKeys = if (notifyExisting) {
            (cachedMovieGenres.keys + merged.keys)
                .filterTo(HashSet()) { cachedMovieGenres[it] != merged[it] }
        } else emptySet()
        cachedMovieGenres.clear()
        cachedMovieGenres.putAll(merged)
        if (changedKeys.isNotEmpty()) {
            items.forEachIndexed { index, item ->
                if (item.key in changedKeys) notifyItemChanged(index, GENRE_META_PAYLOAD)
            }
        }
    }

    private companion object {
        const val GENRE_META_PAYLOAD = "movie_genre_line_only"
        const val ARTWORK_META_PAYLOAD = "movie_artwork_only"
        const val RATING_META_PAYLOAD = "poster_scores_only"
    }

    init { setHasStableIds(true) }

    fun replace(newItems: List<StreamEntity>) {
        // Identical snapshots do not need to discard artwork or remote focus.
        if (items.size == newItems.size && items.indices.all { items[it] == newItems[it] }) return
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
        warmPageRatings(0)
    }
    fun append(newItems: List<StreamEntity>) {
        if(newItems.isEmpty())return
        val start=items.size
        items.addAll(newItems)
        notifyItemRangeInserted(start,newItems.size)
        if(pageRatingJob?.isActive!=true)warmPageRatings(start)
    }
    override fun onAttachedToRecyclerView(recyclerView:RecyclerView) {
        super.onAttachedToRecyclerView(recyclerView)
        attachedList=recyclerView
        warmPageRatings(0)
    }
    override fun onDetachedFromRecyclerView(recyclerView:RecyclerView) {
        pageRatingJob?.cancel();pageRatingJob=null
        if(attachedList===recyclerView)attachedList=null
        super.onDetachedFromRecyclerView(recyclerView)
    }
    private fun warmPageRatings(start:Int) {
        pageRatingJob?.cancel()
        val list=attachedList ?: return
        val page=items.drop(start).take(36).filter { it.kind in setOf("movie","series") }
        if(page.isEmpty())return
        pageRatingJob=CoroutineScope(Dispatchers.Main.immediate).launch {
            kotlinx.coroutines.delay(200L)
            for(group in page.chunked(12)) {
                if(attachedList!==list || !list.isShown || list.windowVisibility!=View.VISIBLE)break
                // Cache-only batch lookups, never one external provider resolve for every row.
                val found=coroutineScope {
                    group.map { item -> async {
                        item.key to UniversalMetadataClient.posterRatings(item)
                    } }.awaitAll()
                }.filter { it.second!=null }.map { it.first }.toSet()
                if(found.isNotEmpty()) list.post {
                    if(attachedList===list)items.forEachIndexed { index,item ->
                        if(item.key in found)notifyItemChanged(index,RATING_META_PAYLOAD)
                    }
                }
            }
        }
    }
    fun itemAt(position: Int): StreamEntity? = items.getOrNull(position)
    override fun getItemId(position: Int): Long = items[position].key.fold(-3750763034362895579L) { hash,c -> (hash xor c.code.toLong()) * 1099511628211L }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val density = parent.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val tv = DeviceClass.isTv(parent.context)
        val root = LinearLayout(parent.context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isFocusable = true
            isFocusableInTouchMode = DeviceClass.detect(context) == DeviceClass.Kind.TV
            isClickable = true
            setPadding(dp(4), dp(4), dp(4), dp(8))
            background = card(false, dp(14).toFloat(), dp(1))
            clipToOutline = true
            elevation = 0f
        }
        root.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(4)
            marginEnd = dp(4)
            bottomMargin = dp(10)
        }
        val frame = object : FrameLayout(parent.context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val width = View.MeasureSpec.getSize(widthMeasureSpec)
                super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(width * 3 / 2, View.MeasureSpec.EXACTLY))
            }
        }
        frame.background = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(0xFF141822.toInt())
        }
        frame.clipToOutline = true
        val image = ImageView(parent.context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.rgb(18, 13, 25))
            clipToOutline = true
        }
        frame.addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val rating = TextView(parent.context).apply {
            textSize = if(tv) 10.5f else 9f
            typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(2), dp(4), dp(2))
            visibility = View.GONE
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(0xE6191D25.toInt())
            }
        }
        val secondRating = TextView(parent.context).apply {
            textSize = if(tv) 10.5f else 9f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
            setTextColor(Color.WHITE)
            setPadding(dp(4),dp(2),dp(4),dp(2))
            background = GradientDrawable().apply { cornerRadius=dp(5).toFloat();setColor(0xE60B1019.toInt()) }
            visibility = View.GONE
        }
        val ratingsRow = LinearLayout(parent.context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            addView(rating,LinearLayout.LayoutParams(-2,-2).apply {rightMargin=dp(3)})
            addView(secondRating,LinearLayout.LayoutParams(-2,-2))
        }
        val extraRatings = List(3) {
            TextView(parent.context).apply {
                textSize = if(tv) 9f else 8f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(dp(3),dp(1),dp(3),dp(1))
                visibility = View.GONE
                background = GradientDrawable().apply { cornerRadius=dp(5).toFloat();setColor(0xE60B1019.toInt()) }
            }
        }
        val extraRow = LinearLayout(parent.context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            extraRatings.forEach { addView(it,LinearLayout.LayoutParams(-2,-2).apply {rightMargin=dp(2)}) }
        }
        val ratingStack = LinearLayout(parent.context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(ratingsRow)
            addView(extraRow)
        }
        frame.addView(ratingStack,FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {bottomMargin=dp(5)})
        val newBadge = TextView(parent.context).apply {
            text = "NEW"
            textSize = if (tv) 11.5f else 10f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.06f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(7), dp(3), dp(7), dp(3))
            visibility = View.GONE
            background = GradientDrawable().apply {
                cornerRadius = dp(6).toFloat()
                colors = intArrayOf(0xFFF45165.toInt(),0xFFAD254D.toInt())
                orientation=GradientDrawable.Orientation.TL_BR
                setStroke(dp(1),0xFFFFA4AD.toInt())
            }
        }
        // Keep the NEW ribbon on the same physical top-right corner as Home in Arabic and English.
        frame.addView(newBadge, FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.RIGHT).apply {
            topMargin = dp(7)
            rightMargin = dp(7)
        })
        val quality = TextView(parent.context).apply {
            textSize = if(tv) 10.5f else 9f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(dp(5),dp(3),dp(5),dp(3))
            visibility = View.GONE
            background = GradientDrawable().apply {
                cornerRadius = dp(5).toFloat()
                setColor(0xE6201930.toInt())
                setStroke(dp(1),0x80C8A3FF.toInt())
            }
        }
        frame.addView(quality,FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.LEFT).apply {
            topMargin=dp(7);leftMargin=dp(7)
        })
        root.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val title = TextView(parent.context).apply {
            textSize = if(tv) 13f else 11.5f
            typeface = BlofyTvDesign.preferredTypeface(this)
            setTextColor(BlofyTvDesign.TextSecondary)
            gravity = Gravity.START
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(4), dp(6), dp(4), 0)
            includeFontPadding = false
        }
        val titleHeight = maxOf(dp(36), title.lineHeight * 2 + title.paddingTop + title.paddingBottom)
        root.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, titleHeight))
        val meta = TextView(parent.context).apply {
            textSize = if(tv) 10.5f else 9.5f
            typeface = BlofyTvDesign.preferredTypeface(this)
            setTextColor(BlofyTvDesign.TextMuted)
            gravity = Gravity.START
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(4), 0, dp(4), 0)
            includeFontPadding = false
        }
        root.addView(meta, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(20)))
        return Holder(root, image, title, meta, rating, secondRating, extraRatings, newBadge, quality, dp(14).toFloat(), dp(1))
    }

    /** Refresh one metadata line without resetting images, scroll, or remote focus. */
    fun rememberMovieGenre(key: String, genres: List<String>) {
        if (genres.isEmpty() || cachedMovieGenres[key] == genres) return
        cachedMovieGenres[key] = genres
        val index = items.indexOfFirst { it.key == key }
        if (index >= 0) notifyItemChanged(index, GENRE_META_PAYLOAD)
    }

    private fun bindGenreLine(holder: Holder, item: StreamEntity, badges: List<String>) {
        val configuration = holder.itemView.resources.configuration
        val language = if (Build.VERSION.SDK_INT >= 24) configuration.locales[0].language
            else configuration.locale.language
        holder.meta.text = MovieCardMeta.subtitle(
            item = item,
            badges = badges,
            categoryName = categoryNames[item.categoryId],
            cachedDetailGenres = cachedMovieGenres[item.key].orEmpty(),
            arabic = language == "ar"
        )
    }

    override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty() && payloads.all { it == GENRE_META_PAYLOAD }) {
            val item = items[position]
            bindGenreLine(holder, item, ContentPresentation.of(item).badges)
            return
        }
        if(payloads.isNotEmpty() && payloads.all { it==RATING_META_PAYLOAD }) {
            val item=items[position]
            val ratings=UniversalMetadataClient.cachedPosterRatings(item.key)
            bindRatings(holder,item,ratings)
            repairPoster(holder,item,ratings)
            return
        }
        if (payloads.isNotEmpty() && payloads.all { it == ARTWORK_META_PAYLOAD }) {
            val item = items[position]
            loadPoster(holder,item)
            return
        }
        super.onBindViewHolder(holder, position, payloads)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        if(holder.itemView.tag != item.key) { holder.lastRatings=null;holder.verifiedArtwork=emptyList() }
        holder.itemView.tag = item.key
        val presentation = ContentPresentation.of(item)
        holder.title.text = presentation.title
        val qualityLabel = presentation.badges.firstOrNull { it in setOf("8K","4K","FHD","HD","SD","HDR","HDR10","DV") }
        holder.quality.text = qualityLabel.orEmpty()
        holder.quality.visibility = if(qualityLabel == null) View.GONE else View.VISIBLE
        val fresh = NewContentBadgePolicy.show(item.kind, item.addedAt, System.currentTimeMillis())
        holder.newBadge.visibility = if (fresh) View.VISIBLE else View.GONE
        holder.itemView.contentDescription = if (fresh) "${presentation.title} • NEW" else presentation.title
        bindGenreLine(holder, item, presentation.badges)
        holder.ratingJob?.cancel()
        holder.artworkJob?.cancel()
        holder.artworkJob=null
        bindRatings(holder,item,UniversalMetadataClient.cachedPosterRatings(item.key))
        if(holder.itemView.isAttachedToWindow) requestRatings(holder,item)
        renderFocus(holder, holder.itemView.hasFocus())
        holder.image.scaleType = if (item.kind == "live") ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
        loadPoster(holder,item)
        holder.itemView.setOnClickListener { onClick(item) }
        holder.itemView.setOnFocusChangeListener { view, focused ->
            view.animate().cancel()
            renderFocus(holder, focused)
            val targetScale = if (focused) TvUiTuning.focusScale(view.context, 1.02f) else 1f
            view.animate()
                .scaleX(targetScale)
                .scaleY(targetScale)
                .translationZ(if (focused) TvUiTuning.focusElevation(view.context, 8f) else 0f)
                .setDuration(TvUiTuning.focusDuration(view.context, focused))
                .start()
            if (focused) {
                val currentPosition = holder.bindingAdapterPosition
                if (currentPosition != RecyclerView.NO_POSITION) onFocus(item, currentPosition)
                requestMissingArtwork(holder,item)
            } else {
                holder.artworkJob?.cancel()
                holder.artworkJob=null
            }
        }
    }

    private fun bindRatings(holder: Holder,item: StreamEntity, scores: UniversalMetadataClient.PosterRatings?) {
        fun badge(view: TextView, source: String?, value: Double?) {
            view.visibility = if(value != null) View.VISIBLE else View.GONE
            if(value == null) {
                view.setCompoundDrawables(null,null,null,null)
                view.text = ""
                return
            }
            val logo = tv.blofy.player.ui.common.OfficialRatingLogo.attach(view,source,compact=true)
            val number = String.format(java.util.Locale.US,"%.1f",value)
            view.text = if(logo) number else RatingDisplay.sourceLabel(source)+" "+number
            view.contentDescription = RatingDisplay.sourceLabel(source)+" "+number+"/10"
            view.setTextColor(Color.WHITE)
        }
        // Do not discard an unexpired previously bound value on a null network result.
        val valid=UniversalMetadataClient.cachedPosterRatings(item.key) ?: scores
        holder.lastRatings=valid
        val extras = listOf("Trakt" to valid?.trakt, "RT-C" to valid?.rtCritics, "RT-A" to valid?.rtAudience)
        holder.extraRatings.zip(extras).forEach { (view, entry) ->
            val score = entry.second?.takeIf { it.isFinite() && it in 0.0..100.0 }
            view.visibility = if(score == null) View.GONE else View.VISIBLE
            view.text = score?.let { String.format(java.util.Locale.US,"%s %.0f%%",entry.first,it) }.orEmpty()
            view.contentDescription = view.text
        }
        val raw = RatingDisplay.score(item.rating)
        val imdb = valid?.imdb ?: raw?.takeIf { item.ratingOrigin == "imdb" }
        val tmdb = valid?.tmdb ?: raw?.takeIf { item.ratingOrigin == "tmdb" }
        if(imdb != null || tmdb != null) {
            badge(holder.rating,if(imdb!=null) "imdb" else "tmdb",imdb ?: tmdb)
            badge(holder.secondRating,"tmdb",tmdb?.takeIf { imdb!=null })
        } else {
            badge(holder.rating,item.ratingOrigin,raw)
            badge(holder.secondRating,null,null)
        }
    }
    private fun loadPoster(holder: Holder,item: StreamEntity) {
        holder.artworkFailed = false
        val known = UniversalMetadataClient.cachedPosterRatings(item.key)?.artwork.orEmpty()
        holder.verifiedArtwork=known
        holder.artworkCandidates = (known+artworkCandidates(item)).distinct()
        ArtworkLoader.load(holder.image,holder.artworkCandidates) {
            if(holder.itemView.tag == item.key) {
                holder.artworkFailed = true
                repairPoster(holder,item,UniversalMetadataClient.cachedPosterRatings(item.key))
                requestMissingArtwork(holder,item)
            }
        }
    }

    private fun repairPoster(holder: Holder,item: StreamEntity,scores: UniversalMetadataClient.PosterRatings?) {
        if(holder.itemView.tag != item.key) return
        val verified=scores?.artwork.orEmpty()
        if(verified.isEmpty() || verified==holder.verifiedArtwork) return
        holder.verifiedArtwork=verified
        holder.artworkCandidates=(verified+artworkCandidates(item)).distinct()
        holder.artworkFailed=false
        // No wait for every broken provider image to time out before trying the official art.
        ArtworkLoader.load(holder.image,holder.artworkCandidates) {
            if(holder.itemView.tag==item.key) { holder.artworkFailed=true; requestMissingArtwork(holder,item) }
        }
    }

    private fun requestMissingArtwork(holder:Holder,item:StreamEntity) {
        val known=UniversalMetadataClient.cachedPosterRatings(item.key)
        val needsRatings=known?.imdb==null || known.tmdb==null
        if((!holder.artworkFailed && !needsRatings) || holder.artworkJob?.isActive==true ||
            !holder.itemView.isAttachedToWindow || !holder.itemView.hasFocus() || item.kind !in setOf("movie","series"))return
        holder.artworkJob=CoroutineScope(Dispatchers.Main.immediate).launch {
            kotlinx.coroutines.delay(if(holder.artworkFailed) 250L else 850L)
            if(holder.itemView.tag!=item.key || !holder.itemView.isAttachedToWindow || !holder.itemView.hasFocus())return@launch
            val found=UniversalMetadataClient.posterArtwork(item,requireRatings=needsRatings)
            if(holder.itemView.tag==item.key && holder.itemView.isAttachedToWindow) {
                if(found!=null)bindRatings(holder,item,found)
                repairPoster(holder,item,found)
            }
        }
    }

    private fun requestRatings(holder: Holder,item: StreamEntity) {
        if(holder.ratingJob?.isActive == true || item.kind !in setOf("movie","series")) return
        holder.ratingJob = CoroutineScope(Dispatchers.Main.immediate).launch {
            // Delay until scroll settles; queued requests cancel when the card leaves the screen.
            kotlinx.coroutines.delay(180L)
            val scores = UniversalMetadataClient.posterRatings(item)
            if(holder.itemView.tag == item.key && holder.itemView.isAttachedToWindow) {
                if(scores!=null)bindRatings(holder,item,scores)
                repairPoster(holder,item,scores)
            }
            fun visible():Boolean {
                val rect=android.graphics.Rect()
                val view=holder.itemView
                return view.tag==item.key && view.isAttachedToWindow && view.isShown &&
                    view.windowVisibility==View.VISIBLE && view.hasWindowFocus() &&
                    view.getGlobalVisibleRect(rect) && rect.width()>0 && rect.height()>0
            }
            if(scores?.imdb==null || scores.tmdb==null) {
                kotlinx.coroutines.delay(1200L)
                if(visible()) UniversalMetadataClient.visiblePosterRatings(item,::visible)
            }
            if(holder.itemView.tag == item.key && holder.itemView.isAttachedToWindow) {
                val verified=UniversalMetadataClient.cachedPosterRatings(item.key) ?: scores
                if(verified!=null) bindRatings(holder,item,verified)
                repairPoster(holder,item,verified)
                requestMissingArtwork(holder,item)
            }
            // Revisit only a settled, still-visible card. The shared client enforces
            // rate limits; rows that missed admission are not abandoned until rebind.
            repeat(3) {
                val known=UniversalMetadataClient.cachedPosterRatings(item.key)
                if(!visible() || (known?.imdb!=null && known.tmdb!=null && !holder.artworkFailed)) return@launch
                kotlinx.coroutines.delay(32_000L)
                if(!visible())return@launch
                val result=UniversalMetadataClient.posterArtwork(item,requireRatings=true,visibleOnly=true,
                    stillVisible=::visible,requireArtwork=holder.artworkFailed)
                if(visible() && result!=null) {
                    bindRatings(holder,item,result)
                    repairPoster(holder,item,result)
                }
            }
        }
    }

    private fun renderFocus(holder: Holder, focused: Boolean) {
        holder.itemView.background = card(focused, holder.radius, holder.stroke)
        holder.title.typeface = BlofyTvDesign.preferredTypeface(holder.title, bold = focused)
        holder.title.setTextColor(if (focused) Color.WHITE else BlofyTvDesign.TextSecondary)
        holder.meta.setTextColor(if (focused) BlofyTvDesign.Lavender else CinemaStyle.Muted)
        holder.rating.alpha = 1f
    }

    override fun onViewRecycled(holder: Holder) {
        holder.ratingJob?.cancel()
        holder.ratingJob = null
        holder.artworkJob?.cancel();holder.artworkJob=null
        ArtworkLoader.cancel(holder.image)
        holder.artworkCandidates = emptyList()
        holder.verifiedArtwork=emptyList()
        holder.artworkFailed = false
        holder.image.setImageDrawable(null)
        holder.itemView.animate().cancel()
        holder.itemView.scaleX = 1f
        holder.itemView.scaleY = 1f
        holder.itemView.translationZ = 0f
        super.onViewRecycled(holder)
    }

    override fun onViewDetachedFromWindow(holder: Holder) {
        holder.ratingJob?.cancel()
        holder.ratingJob = null
        holder.artworkJob?.cancel();holder.artworkJob=null
        ArtworkLoader.cancel(holder.image, keepDisplayed = true)
        super.onViewDetachedFromWindow(holder)
    }

    override fun onViewAttachedToWindow(holder: Holder) {
        super.onViewAttachedToWindow(holder)
        // RecyclerView may reattach a cached holder without a fresh bind.
        // This is why some genres previously appeared only after scrolling and
        // seemed to disappear again on returning from film details.
        val position = holder.bindingAdapterPosition
        val boundKey = holder.itemView.tag as? String
        val item = items.getOrNull(position)?.takeIf { it.key == boundKey }
            ?: boundKey?.let { key -> items.firstOrNull { it.key == key } }
        if (item != null) {
            bindGenreLine(holder,item,ContentPresentation.of(item).badges)
            bindRatings(holder,item,UniversalMetadataClient.cachedPosterRatings(item.key))
            if(holder.image.tag == null) loadPoster(holder,item)
            requestRatings(holder,item)
        }
    }

    override fun getItemCount(): Int = items.size

    class Holder(
        itemView: View,
        val image: ImageView,
        val title: TextView,
        val meta: TextView,
        val rating: TextView,
        val secondRating: TextView,
        val extraRatings: List<TextView>,
        val newBadge: TextView,
        val quality: TextView,
        val radius: Float,
        val stroke: Int
    ) : RecyclerView.ViewHolder(itemView) {
        var artworkCandidates: List<String?> = emptyList()
        var verifiedArtwork:List<String> = emptyList()
        internal var lastRatings: UniversalMetadataClient.PosterRatings? = null
        var ratingJob: Job? = null
        var artworkJob: Job? = null
        var artworkFailed: Boolean = false
    }

    private fun card(focused: Boolean, radius: Float, stroke: Int) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        if(tv.blofy.player.ui.common.StreamAppearance.ocean) {
            if(focused) intArrayOf(0xFF174D5C.toInt(),0xFF10303B.toInt()) else intArrayOf(0xFF10303B.toInt(),0xFF09242E.toInt())
        } else if(tv.blofy.player.ui.common.StreamAppearance.lite) {
            intArrayOf(CinemaStyle.Surface,CinemaStyle.Surface)
        } else if (focused) {
            intArrayOf(0xFF302341.toInt(), 0xFF1C1828.toInt(), 0xFF151722.toInt())
        } else {
            intArrayOf(0xFF171C27.toInt(), 0xFF10131C.toInt())
        }
    ).apply {
        cornerRadius = radius
        setStroke(stroke * if (focused) 2 else 1, if (focused) tv.blofy.player.ui.common.StreamAppearance.focusStroke else 0x30FFFFFF)
    }
}
