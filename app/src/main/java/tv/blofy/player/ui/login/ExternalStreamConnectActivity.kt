package tv.blofy.player.ui.login

import android.os.Bundle
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import androidx.core.os.ConfigurationCompat
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.blofy.player.BuildConfig
import tv.blofy.player.core.identity.ExternalM3uCatalog
import okhttp3.HttpUrl
import tv.blofy.player.core.identity.ExternalStreamConnectCatalog
import tv.blofy.player.core.identity.ExternalStreamConnectClient
import tv.blofy.player.core.identity.ExternalStreamConnectOnboarding
import tv.blofy.player.core.identity.ExternalStreamConnectStore
import tv.blofy.player.core.identity.ExternalStreamConnectVerifier
import tv.blofy.player.ui.common.BlofyTvDesign

/** Private QA entry point. Separate from the production BLOFY library and session. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ExternalStreamConnectActivity : AppCompatActivity() {
    companion object { const val EXTRA_ENTRY_MODE = "external_entry_mode" }
    private val arabic: Boolean get() = ConfigurationCompat.getLocales(resources.configuration)[0]?.language == "ar"
    private fun localized(ar: String, en: String) = if (arabic) ar else en
    private lateinit var panel: LinearLayout
    private lateinit var status: TextView
    private lateinit var code: EditText
    private lateinit var pairButton: Button
    private lateinit var directButton: Button
    private lateinit var m3uButton: Button
    private lateinit var savedButton: Button
    private lateinit var clearButton: Button
    private lateinit var library: LinearLayout
    private lateinit var list: ListView
    private lateinit var search: EditText
    private lateinit var playerView: PlayerView
    private var player: ExoPlayer? = null
    private var job: Job? = null
    private var credentials: ExternalStreamConnectClient.Credentials? = null
    private var m3uEntries: List<ExternalM3uCatalog.Entry>? = null
    private var visibleM3u = emptyList<ExternalM3uCatalog.Entry>()
    private var items = emptyList<ExternalStreamConnectCatalog.Item>()
    private var displayed = emptyList<ExternalStreamConnectCatalog.Item>()
    private var currentKind = ExternalStreamConnectCatalog.Kind.LIVE

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; isFocusable = true
        textSize = 14f
        typeface = BlofyTvDesign.preferredTypeface(this@ExternalStreamConnectActivity)
        setTextColor(BlofyTvDesign.TextPrimary)
        backgroundTintList = null
        stateListAnimator = null
        background = BlofyTvDesign.secondaryButton(dp(14).toFloat())
        setOnFocusChangeListener { view, focused ->
            view.background = BlofyTvDesign.secondaryButton(dp(14).toFloat(), focused)
        }
        setOnClickListener { action() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!BuildConfig.CODE_ONLY_LOGIN) { finish(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF143E4C.toInt(), 0xFF0B2A36.toInt(), 0xFF071C26.toInt()))
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isFocusableInTouchMode = true
            descendantFocusability = android.view.ViewGroup.FOCUS_BEFORE_DESCENDANTS
            setPadding(dp(16),dp(10),dp(16),dp(10))
        }
        val width = resources.configuration.screenWidthDp
        root.addView(panel, LinearLayout.LayoutParams(
            if (width < 520) -1 else dp(minOf(900, width - 28)), -1))
        setContentView(root)
        panel.addView(TextView(this).apply {
            text = "BLOFY STREAM"
            textSize = 24f; setTextColor(Color.WHITE)
            typeface = BlofyTvDesign.preferredTypeface(this@ExternalStreamConnectActivity, bold = true)
            gravity = Gravity.CENTER
            setPadding(0,0,0,dp(6))
        })
        status = TextView(this).apply {
            text = localized("اختر طريقة إضافة اشتراكك", "Choose how to add a subscription")
            gravity = Gravity.CENTER
            typeface = BlofyTvDesign.preferredTypeface(this@ExternalStreamConnectActivity)
            setTextColor(BlofyTvDesign.TextPrimary); textSize = 15f
        }
        panel.addView(status)
        code = EditText(this).apply {
            hint = "BC-..."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSingleLine = true
            isSaveEnabled = false
            filters = arrayOf(android.text.InputFilter.LengthFilter(27))
            setTextColor(BlofyTvDesign.TextPrimary)
            setHintTextColor(0xFF8CB7BD.toInt())
            setPadding(dp(12),0,dp(12),0)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(0xFF0A2633.toInt())
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), 0xFF376671.toInt())
            }
        }
        fun addControl(view: View, height: Int = 44) {
            panel.addView(view, LinearLayout.LayoutParams(-1,dp(height)).apply { topMargin = dp(6) })
        }
        addControl(code)
        pairButton = button(localized("ربط كود CONNECT", "Link CONNECT code")) { pair() }
        addControl(pairButton)
        directButton = button("Xtream Codes") { directXtream() }
        m3uButton = button("M3U / M3U8") { directM3u() }
        savedButton = button(localized("الاشتراكات المحفوظة", "Saved subscriptions")) { chooseSaved() }
        val sources = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (item in listOf(directButton,m3uButton)) {
            sources.addView(item, LinearLayout.LayoutParams(0,-1,1f).apply {
                if (item === directButton) marginEnd = dp(6)
            })
        }
        addControl(sources)
        addControl(savedButton)
        clearButton = button(localized("إدارة حذف الحسابات الخارجية", "Remove external accounts")) {
            AlertDialog.Builder(this).setTitle("حذف الحسابات الخارجية؟")
                .setMessage("لن يتغير اشتراك بلوفي الرئيسي.").setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(android.R.string.ok) { _, _ -> clearExternal() }.show()
        }
        addControl(clearButton)
        library = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        panel.addView(library,LinearLayout.LayoutParams(-1,0,1f))
        buildLibrary()
        directButton.requestFocus()
        when (intent.getStringExtra(EXTRA_ENTRY_MODE)) {
            "xtream" -> panel.post { if (!isFinishing && !isDestroyed) directXtream() }
            "m3u" -> panel.post { if (!isFinishing && !isDestroyed) directM3u() }
            "saved" -> panel.post { if (!isFinishing && !isDestroyed) chooseSaved() }
            "connect" -> pairButton.requestFocus()
            else -> restore()
        }
    }

    private fun clearExternal() {
            stopPlayer(); job?.cancel(); credentials = null; m3uEntries = null; visibleM3u = emptyList(); items = emptyList()
            library.visibility = View.GONE; code.visibility = View.VISIBLE
            pairButton.visibility = View.VISIBLE; pairButton.isEnabled = false; directButton.isEnabled = false; m3uButton.isEnabled = false; savedButton.isEnabled = false; clearButton.isEnabled = false
            lifecycleScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching { ExternalStreamConnectStore.clear(applicationContext) }.isSuccess
                }
                status.text = if(ok) "تم حذف الحسابات الخارجية المحلية" else "تعذر حذف الحسابات المحلية"
                pairButton.isEnabled = true; directButton.isEnabled = true; m3uButton.isEnabled = true; savedButton.isEnabled = true; clearButton.isEnabled = true
            }
    }

    private fun buildLibrary() {
        val tabs = LinearLayout(this)
        for ((kind,label) in listOf(
            ExternalStreamConnectCatalog.Kind.LIVE to "مباشر",
            ExternalStreamConnectCatalog.Kind.MOVIE to "أفلام",
            ExternalStreamConnectCatalog.Kind.SERIES to "مسلسلات")) {
            tabs.addView(button(label) { load(kind) },LinearLayout.LayoutParams(0,-2,1f))
        }
        library.addView(tabs)
        search = EditText(this).apply { hint = "بحث في القسم"; isSingleLine = true }
        library.addView(search)
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?,start: Int,count: Int,after: Int) {}
            override fun onTextChanged(s: CharSequence?,start: Int,before: Int,count: Int) { renderItems() }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        playerView = PlayerView(this).apply { visibility = View.GONE; useController = true }
        library.addView(playerView,LinearLayout.LayoutParams(-1,dp(220)))
        library.addView(button("إيقاف المشاهدة") { stopPlayer() })
        list = ListView(this).apply {
            setOnItemClickListener { _,_,position,_ ->
                if (m3uEntries != null) {
                    visibleM3u.getOrNull(position)?.let { entry -> playM3u(entry) }
                    return@setOnItemClickListener
                }
                val item = displayed.getOrNull(position) ?: return@setOnItemClickListener
                if(item.kind==ExternalStreamConnectCatalog.Kind.SERIES)
                    load(ExternalStreamConnectCatalog.Kind.EPISODE,item.id)
                else play(item)
            }
        }
        library.addView(list,LinearLayout.LayoutParams(-1,0,1f))
    }

    private fun restore() {
        pairButton.isEnabled = false; directButton.isEnabled = false; m3uButton.isEnabled = false; savedButton.isEnabled = false; clearButton.isEnabled = false
        job = lifecycleScope.launch {
            try {
            val saved = withContext(Dispatchers.IO) { ExternalStreamConnectStore.load(applicationContext) }
                ?: return@launch
            pairButton.isEnabled = false
            status.text = "جارٍ التحقق من الاشتراك المحفوظ..."
            val state = ExternalStreamConnectVerifier.verify(saved)
            pairButton.isEnabled = true
            if(state.status==ExternalStreamConnectVerifier.Status.ACTIVE) openLibrary(saved)
            else status.text = "تعذر التحقق من الاشتراك المحفوظ. حاول ربطه مجددًا"
            } finally { pairButton.isEnabled = true; directButton.isEnabled = true; m3uButton.isEnabled = true; savedButton.isEnabled = true; clearButton.isEnabled = true }
        }
    }
    private fun pair() {
        val value = ExternalStreamConnectClient.normalizeCode(code.text.toString())
        if(value==null){status.text="أدخل كود CONNECT صحيحًا";return}
        job?.cancel(); stopPlayer(); pairButton.isEnabled=false; directButton.isEnabled=false; m3uButton.isEnabled=false; savedButton.isEnabled=false; clearButton.isEnabled=false; code.text?.clear()
        status.text="جارٍ الربط والتحقق لدى المزود..."
        job=lifecycleScope.launch {
            try {
                val state=ExternalStreamConnectOnboarding.pair(applicationContext,value)
                if(state.status!=ExternalStreamConnectVerifier.Status.ACTIVE){
                    status.text="لم يؤكد المزود صلاحية الاشتراك. أنشئ كود ربط جديدًا عند المحاولة"
                    return@launch
                }
                val saved=withContext(Dispatchers.IO){ExternalStreamConnectStore.load(applicationContext)}
                    ?: error("profile unavailable")
                openLibrary(saved)
            } catch(cancelled: CancellationException){throw cancelled}
            catch(_: Exception){status.text="تعذر الربط. تحقق من الكود واتصال الإنترنت"}
            finally{pairButton.isEnabled=true; directButton.isEnabled=true; m3uButton.isEnabled=true; savedButton.isEnabled=true; clearButton.isEnabled=true}
        }
    }
    // Keep direct-provider credentials in the encrypted CONNECT profile only.
    // Never redeem a BLOFY voucher or modify the primary BLOFY account.
    private fun directXtream() {
        if (!directButton.isEnabled) return
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        fun field(label: String, type: Int) = EditText(this).apply {
            hint = label; inputType = type; isSingleLine = true; isSaveEnabled = false
            fields.addView(this)
        }
        val host = field("https://provider.example", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        val user = field("Username", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        val password = field("Password", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Xtream Codes")
            .setMessage("HTTPS فقط. عند نجاح التحقق سيُحفظ الحساب ضمن الحسابات الخارجية، دون تغيير اشتراك بلوفي.")
            .setView(fields)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton("اتصال", null).create()
        dialog.setOnShowListener {
            dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val address = ExternalStreamConnectClient.parseHost(host.text.toString().trim())
                val username = user.text.toString()
                val secret = password.text.toString()
                if (address == null) { host.error = "أدخل عنوان HTTPS صالحًا"; return@setOnClickListener }
                if (username.length !in 1..256 || username.any { it.code < 32 || it.code == 127 } || username in setOf(".", "..")) {
                    user.error = "اسم المستخدم غير صالح"; return@setOnClickListener
                }
                if (secret.length !in 1..256 || secret.any { it.code < 32 || it.code == 127 } || secret in setOf(".", "..")) {
                    password.error = "كلمة المرور غير صالحة"; return@setOnClickListener
                }
                password.text?.clear()
                dialog.dismiss()
                verifyDirect(ExternalStreamConnectClient.Credentials(address, username, secret))
            }
        }
        dialog.show()
    }

    private fun verifyDirect(candidate: ExternalStreamConnectClient.Credentials) {
        job?.cancel(); stopPlayer()
        pairButton.isEnabled = false; directButton.isEnabled = false; m3uButton.isEnabled = false; savedButton.isEnabled = false; clearButton.isEnabled = false
        status.text = "جارٍ التحقق من Xtream مباشرة لدى المزود..."
        job = lifecycleScope.launch {
            try {
                val result = ExternalStreamConnectVerifier.verify(candidate)
                if (result.status != ExternalStreamConnectVerifier.Status.ACTIVE) {
                    status.text = "تعذر التحقق من الاشتراك. البيانات السابقة لم تتغير"
                    return@launch
                }
                withContext(Dispatchers.IO) {
                    ExternalStreamConnectStore.save(applicationContext, candidate)
                }
                openLibrary(candidate)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { status.text = "تعذر حفظ أو فتح الاشتراك الخارجي" }
            finally {
                pairButton.isEnabled = true; directButton.isEnabled = true; m3uButton.isEnabled = true; savedButton.isEnabled = true; clearButton.isEnabled = true
            }
        }
    }

    private fun chooseSaved() {
        if (!savedButton.isEnabled) return
        job?.cancel()
        lifecycleScope.launch {
            val saved = try {
                withContext(Dispatchers.IO) { ExternalStreamConnectStore.profiles(applicationContext) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { status.text = "تعذر قراءة الحسابات المشفرة"; return@launch }
            if (saved.isEmpty()) { status.text = "لا توجد اشتراكات محفوظة"; return@launch }
            AlertDialog.Builder(this@ExternalStreamConnectActivity).setTitle("اختر اشتراكًا")
                .setItems(saved.map { it.label() }.toTypedArray()) { _, index ->
                    val profile = saved[index]
                    if (profile.m3u) ExternalM3uCatalog.safeUrl(profile.host)?.let { loadM3u(it, false) }
                    else profile.credentials()?.let { verifyDirect(it) }
                }.setNegativeButton(android.R.string.cancel,null).show()
        }
    }

    private fun directM3u() {
        if (!m3uButton.isEnabled) return
        val input = EditText(this).apply {
            hint = "https://..."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSingleLine = true; isSaveEnabled = false
        }
        val dialog = AlertDialog.Builder(this).setTitle("M3U")
            .setMessage("رابط قائمة HTTPS من مزودك").setView(input)
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton("إضافة",null).create()
        dialog.setOnShowListener {
            dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val url = ExternalM3uCatalog.safeUrl(input.text.toString())
                if (url == null || url.toString().length > 8192) {
                    input.error = "رابط HTTPS غير صالح"; return@setOnClickListener
                }
                input.text?.clear(); dialog.dismiss(); loadM3u(url,true)
            }
        }
        dialog.show()
    }

    private fun loadM3u(url: HttpUrl, save: Boolean) {
        job?.cancel(); stopPlayer()
        pairButton.isEnabled = false; directButton.isEnabled = false; m3uButton.isEnabled = false; savedButton.isEnabled = false; clearButton.isEnabled = false
        status.text = "جارٍ تحميل قائمة M3U..."
        job = lifecycleScope.launch {
            try {
                val entries = ExternalM3uCatalog.load(url)
                if (save) withContext(Dispatchers.IO) { ExternalStreamConnectStore.saveM3u(applicationContext,url) }
                credentials = null; items = emptyList(); m3uEntries = entries
                currentKind = ExternalStreamConnectCatalog.Kind.LIVE
                code.visibility = View.GONE; pairButton.visibility = View.GONE; library.visibility = View.VISIBLE
                search.text?.clear(); renderItems()
                status.text = "تم تحميل " + entries.size + " عنصر • M3U"
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { status.text = "تعذر تحميل قائمة M3U؛ الحسابات السابقة محفوظة" }
            finally {
                pairButton.isEnabled = true; directButton.isEnabled = true; m3uButton.isEnabled = true; savedButton.isEnabled = true; clearButton.isEnabled = true
            }
        }
    }

    private fun playM3u(entry: ExternalM3uCatalog.Entry) {
        stopPlayer()
        try { playTarget(ExternalM3uCatalog.playback(entry)) }
        catch (_: Exception) { stopPlayer(); status.text = "تعذر تشغيل عنصر M3U" }
    }

    private fun openLibrary(saved: ExternalStreamConnectClient.Credentials) {
        m3uEntries=null; visibleM3u=emptyList(); credentials=saved;code.visibility=View.GONE;pairButton.visibility=View.GONE
        library.visibility=View.VISIBLE;load(ExternalStreamConnectCatalog.Kind.LIVE)
    }
    private fun load(kind: ExternalStreamConnectCatalog.Kind,seriesId: String?=null) {
        if (m3uEntries != null) {
            stopPlayer(); currentKind=kind; search.text?.clear(); renderItems()
            if (kind == ExternalStreamConnectCatalog.Kind.SERIES) status.text = "تصنيف المسلسلات غير متاح لقوائم M3U العامة"
            return
        }
        val profile=credentials ?: return
        job?.cancel();stopPlayer();currentKind=kind;items=emptyList();search.text?.clear();renderItems()
        status.text="جارٍ تحميل القائمة مباشرة من مزودك..."
        job=lifecycleScope.launch {
            try {
                items=ExternalStreamConnectCatalog.list(profile,kind,seriesId)
                renderItems()
                status.text="تم تحميل "+items.size+" عنصر • CONNECT"
            }catch(cancelled: CancellationException){throw cancelled}
            catch(_: Exception){status.text="تعذر تحميل هذا القسم أو تجاوز حد النسخة التجريبية"}
        }
    }
    private fun renderItems() {
        if(!::list.isInitialized)return
        val q=search.text.toString().trim()
        val m3u = m3uEntries
        if (m3u != null) {
            visibleM3u = m3u.filter {
                (currentKind == ExternalStreamConnectCatalog.Kind.LIVE && !it.movie ||
                    currentKind == ExternalStreamConnectCatalog.Kind.MOVIE && it.movie) &&
                    (q.isBlank() || it.title.contains(q,ignoreCase=true))
            }.take(2000)
            list.adapter = ArrayAdapter(this,android.R.layout.simple_list_item_1,visibleM3u.map { it.title })
            return
        }
        displayed=items.filter{q.isBlank()||it.title.contains(q,ignoreCase=true)}.take(2000)
        list.adapter=ArrayAdapter(this,android.R.layout.simple_list_item_1,displayed.map{it.title})
    }
    private fun play(item: ExternalStreamConnectCatalog.Item) {
        val profile=credentials ?: return
        stopPlayer()
        try{
            playTarget(ExternalStreamConnectCatalog.playback(profile,item))
        } catch (_: Exception) { stopPlayer(); status.text = "تعذر تشغيل المصدر الخارجي" }
    }

    private fun playTarget(target: ExternalStreamConnectCatalog.PlaybackTarget) {
        try {
            val factory = OkHttpDataSource.Factory(target.client)
            val item = MediaItem.fromUri(target.uri)
            val media = if (target.hls) HlsMediaSource.Factory(factory).createMediaSource(item)
                else ProgressiveMediaSource.Factory(factory).createMediaSource(item)
            val next=ExoPlayer.Builder(this)
                .setRenderersFactory(DefaultRenderersFactory(this)
                    .setEnableDecoderFallback(true)
                    .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER))
                .build()
            player=next;playerView.player=next;playerView.visibility=View.VISIBLE
            next.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    status.text="تعذر تشغيل هذا العنصر • " + error.errorCodeName
                }
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if(playbackState==Player.STATE_READY)status.text="جاهز للمشاهدة • CONNECT"
                }
            })
            next.setMediaSource(media);next.prepare();next.playWhenReady=true
        }catch(_: Exception){stopPlayer();status.text="صيغة التشغيل غير متوافقة مع النسخة التجريبية"}
    }
    private fun stopPlayer(){playerView.player=null;player?.release();player=null;playerView.visibility=View.GONE}
    override fun onStop(){if(::playerView.isInitialized)stopPlayer();super.onStop()}
    override fun onDestroy(){job?.cancel();if(::playerView.isInitialized)stopPlayer();credentials=null;m3uEntries=null;visibleM3u=emptyList();super.onDestroy()}
}
