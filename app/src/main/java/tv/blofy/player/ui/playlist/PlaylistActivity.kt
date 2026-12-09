package tv.blofy.player.ui.playlist

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.blofy.player.BuildConfig
import tv.blofy.player.R
import tv.blofy.player.core.device.DeviceClass
import tv.blofy.player.core.identity.LocalM3uSession
import tv.blofy.player.data.ExternalM3uCatalog
import tv.blofy.player.core.identity.PortalPlaylistClient
import tv.blofy.player.core.identity.BlofySubscriberClient
import tv.blofy.player.core.url.PlaylistUrlPolicy
import tv.blofy.player.data.CatalogSyncState
import tv.blofy.player.data.PlaylistManager
import tv.blofy.player.data.PlaylistSyncPolicy
import tv.blofy.player.data.local.BlofyDatabase
import tv.blofy.player.data.local.ProviderEntity
import tv.blofy.player.data.remote.XtreamClient
import tv.blofy.player.ui.login.CatalogLoadingActivity
import tv.blofy.player.ui.common.BlofyTvDesign
import tv.blofy.player.ui.common.CinemaStyle
import tv.blofy.player.ui.common.TvUiTuning
import java.util.UUID

class PlaylistActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val m3u = BuildConfig.CODE_ONLY_LOGIN && intent.getBooleanExtra(EXTRA_M3U, false) &&
            intent.getBooleanExtra(EXTRA_DIRECT_FORM, false) && !intent.hasExtra(EXTRA_PROVIDER_ID) &&
            LocalM3uSession.canSelect(this)
        if (BuildConfig.CODE_ONLY_LOGIN && !m3u) {
            startActivity(Intent(this, tv.blofy.player.ui.login.CodeOnlyLoginActivity::class.java))
            finish()
            return
        }
        val editingProviderId = intent.getStringExtra(EXTRA_PROVIDER_ID)
        if (editingProviderId == null && !intent.getBooleanExtra(EXTRA_DIRECT_FORM, false)) {
            startActivity(Intent(this, ProviderManagerActivity::class.java)); finish(); return
        }

        val phone = DeviceClass.detect(this) == DeviceClass.Kind.PHONE
        val tv = DeviceClass.isTv(this)
        val infinity = m3u && BuildConfig.INFINITY_REBUILD
        val ar = resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; layoutDirection = resources.configuration.layoutDirection
            setPadding(dp(if (phone) 22 else 54), dp(if (phone) 24 else 28), dp(if (phone) 22 else 54), dp(if (phone) 24 else 28))
            if (infinity) setBackgroundColor(0xFF08080D.toInt()) else background = AppCompatResources.getDrawable(this@PlaylistActivity, R.drawable.blofy_home_background)
        }
        root.addView(ImageView(this).apply { setImageResource(if (m3u) R.drawable.stream_logo else R.drawable.blofy_logo); scaleType = ImageView.ScaleType.CENTER_INSIDE }, LinearLayout.LayoutParams(dp(if (phone) 150 else 170), dp(if (phone) 72 else 76)))
        root.addView(TextView(this).apply {
            text = if (infinity) "BLOFY STREAM INFINITY" else getString(if (editingProviderId == null) R.string.playlist_form_add_server else R.string.playlist_form_edit_server)
            textSize = if (phone) 22f else 27f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        })
        if (!infinity) root.addView(TextView(this).apply { text = if (m3u) "M3U" else "Xtream Codes"; textSize = if (phone) 13f else 15f; setTextColor(0xFFB8ABC7.toInt()); gravity = Gravity.CENTER; setPadding(0, dp(5), 0, dp(16)) })

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; layoutDirection = resources.configuration.layoutDirection
            setPadding(dp(if (phone) 18 else 28), dp(if (phone) 18 else 22), dp(if (phone) 18 else 28), dp(if (phone) 18 else 22))
            background = if (infinity) GradientDrawable().apply {
                setColor(0xFF14111E.toInt()); cornerRadius = dp(24).toFloat(); setStroke(dp(1),0xFF30293D.toInt())
            } else panelBackground()
        }
        root.addView(panel, LinearLayout.LayoutParams(if (phone) LinearLayout.LayoutParams.MATCH_PARENT else dp(minOf(if (infinity) 560 else 760, (resources.configuration.screenWidthDp - 108).coerceAtLeast(260))), LinearLayout.LayoutParams.WRAP_CONTENT).apply { if (infinity) topMargin = dp(20) })
        var busy = false
        val navigation = mutableListOf<Button>()
        if (infinity) {
            val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; layoutDirection = resources.configuration.layoutDirection }
            fun tab(label: String, selected: Boolean, enabled: Boolean = true, action: () -> Unit) {
                val button = Button(this).apply {
                    text = label; isAllCaps = false; isEnabled = enabled; isFocusable = enabled
                    setTextColor(if (enabled) Color.WHITE else 0xFF77717E.toInt())
                    backgroundTintList = null; stateListAnimator = null
                    fun paint(focused: Boolean) = GradientDrawable().apply {
                        setColor(if (selected) 0xFF2B1744.toInt() else 0xFF0D0B14.toInt())
                        cornerRadius = dp(12).toFloat()
                        setStroke(dp(if (focused) 3 else 1), if (focused) 0xFFB985FF.toInt() else if (selected) 0xFF8B5CF6.toInt() else 0xFF30293D.toInt())
                    }
                    background = paint(false)
                    setOnFocusChangeListener { view, focused -> view.background = paint(focused) }
                    setOnClickListener { if (!busy && enabled) action() }
                    contentDescription = if (selected) label + if (ar) "، محدد" else ", selected" else label
                }
                if (enabled) navigation.add(button)
                tabs.addView(button,LinearLayout.LayoutParams(0,dp(48),1f).apply { marginEnd = dp(3) })
            }
            tab(if (ar) "الكود" else "Code",false) { finish() }
            tab("Xtream",false,tv.blofy.player.core.identity.NativeExternalCatalogSession.qaEnabled(this) &&
                !tv.blofy.player.core.identity.StreamCodeSession.isClaimed(this)) { setResult(RESULT_FIRST_USER); finish() }
            tab("M3U",true) { }
            panel.addView(tabs,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = dp(16) })
            panel.addView(TextView(this).apply {
                text = if (ar) "الدخول عبر M3U" else "Sign in with M3U"; textSize = 22f
                setTextColor(Color.WHITE); typeface = BlofyTvDesign.preferredTypeface(this,true); gravity = Gravity.CENTER
            })
            panel.addView(TextView(this).apply {
                text = if (ar) "أضف رابط قائمة التشغيل الخاصة بك لبدء المشاهدة." else "Add your playlist URL to start watching."
                textSize = 14f; setTextColor(0xFFABA5B8.toInt()); gravity = Gravity.CENTER; setPadding(0,dp(8),0,dp(8))
            })
        }

        fun field(hintText: String, passwordField: Boolean = false) = EditText(this).apply {
            hint = hintText; isSingleLine = true; gravity = Gravity.START or Gravity.CENTER_VERTICAL; setTextColor(Color.WHITE); setHintTextColor(0xFF8E829A.toInt()); setPadding(dp(22), 0, dp(22), 0)
            background = fieldBackground(false); isFocusable = true; isFocusableInTouchMode = true
            setOnFocusChangeListener { view, focused ->
                if (tv) {
                    view.background = fieldBackground(focused)
                    view.animate().cancel()
                    val targetScale = if (focused) TvUiTuning.focusScale(view.context, 1.012f) else 1f
                    view.animate()
                        .scaleX(targetScale)
                        .scaleY(targetScale)
                        .translationZ(if (focused) TvUiTuning.focusElevation(view.context, dp(6).toFloat()) else 0f)
                        .setDuration(TvUiTuning.focusDuration(view.context, focused))
                        .start()
                }
            }
            if (passwordField) inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            if (infinity) { isSaveEnabled = false; textDirection = android.view.View.TEXT_DIRECTION_LTR; gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL }
        }
        val name = field(getString(R.string.playlist_form_name_hint))
        val url = field(if (m3u) getString(R.string.m3u_playlist_url) else getString(R.string.playlist_form_url_hint), m3u)
        val username = field(getString(R.string.playlist_form_username_hint))
        val password = field(getString(R.string.playlist_form_password_hint), true)
        (if (infinity) listOf(url) else listOf(name,url)).forEach { panel.addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(if (phone) 62 else 64)).apply { topMargin = dp(9) }) }

        val transportNotice = TextView(this).apply { text = getString(R.string.playlist_form_https_preferred); textSize = if (phone) 12f else 13f; setTextColor(0xFFB78CFF.toInt()); gravity = Gravity.START; setPadding(dp(8), dp(8), dp(8), dp(1)) }
        panel.addView(transportNotice)
        url.doAfterTextChanged { value ->
            val candidate = value?.toString()?.trim().orEmpty()
            when {
                candidate.startsWith("http://", true) -> { transportNotice.setText(R.string.playlist_form_http_warning); transportNotice.setTextColor(Color.rgb(255,179,71)) }
                candidate.startsWith("https://", true) -> { transportNotice.setText(R.string.playlist_form_https_secure); transportNotice.setTextColor(Color.rgb(116,224,174)) }
                else -> { transportNotice.setText(R.string.playlist_form_https_preferred); transportNotice.setTextColor(0xFFB78CFF.toInt()) }
            }
        }
        if (!m3u) listOf(username, password).forEach { panel.addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(if (phone) 62 else 64)).apply { topMargin = dp(9) }) }
        val status = TextView(this).apply { setTextColor(0xFFB78CFF.toInt()); gravity = Gravity.START; setPadding(0, dp(12), 0, dp(2)) }
        panel.addView(status)

        var confirmedHttpUrl: String? = null
        suspend fun persist(connectAfter: Boolean) {
            val baseUrl = url.text.toString().trim(); val user = username.text.toString().trim(); val pass = password.text.toString()
            val playlistName = name.text.toString().trim().ifBlank { "BLOFY Server" }
            val validation = PlaylistUrlPolicy.validate(baseUrl)
            if (validation == PlaylistUrlPolicy.Result.EMPTY) { status.setText(R.string.playlist_form_url_required); return }
            if (validation == PlaylistUrlPolicy.Result.INVALID) { status.setText(R.string.playlist_form_url_invalid); return }
            if (validation == PlaylistUrlPolicy.Result.USER_INFO_NOT_ALLOWED) { status.setText(R.string.playlist_form_userinfo_not_allowed); return }
            if (validation == PlaylistUrlPolicy.Result.UNSAFE_HOST) { status.setText(R.string.playlist_form_host_unsafe); return }
            if (!m3u && (user.isBlank() || pass.isBlank())) { status.setText(R.string.playlist_form_credentials_required); return }
            if (validation == PlaylistUrlPolicy.Result.HTTP_CLEAR_TEXT && confirmedHttpUrl != baseUrl) {
                AlertDialog.Builder(this@PlaylistActivity).setTitle(R.string.playlist_form_http_dialog_title).setMessage(R.string.playlist_form_http_dialog_message)
                    .setNegativeButton(R.string.playlist_form_back, null).setPositiveButton(R.string.playlist_form_continue) { _, _ -> confirmedHttpUrl = baseUrl; lifecycleScope.launch { persist(connectAfter) } }.show(); return
            }
            if (busy) return
            busy = true; status.setText(R.string.playlist_form_saving)
            try {
                val provider = withContext(Dispatchers.IO) {
                    val dao = BlofyDatabase.get(applicationContext).dao(); val existing = editingProviderId?.let { dao.provider(it) }
                    val type = if (m3u) "m3u" else "xtream"
                    val normalizedBaseUrl = if (m3u) ExternalM3uCatalog.origin(baseUrl) else baseUrl.trimEnd('/')
                    val id = if (m3u) LocalM3uSession.idFor(baseUrl)
                        else existing?.id ?: UUID.nameUUIDFromBytes("$type|$normalizedBaseUrl|$user".toByteArray()).toString()
                    if (m3u) check(LocalM3uSession.canSelect(applicationContext))
                    val next = ProviderEntity(id, playlistName, normalizedBaseUrl, if (m3u) "" else user, if (m3u) baseUrl else pass, type,
                        existing?.liveFormat ?: "ts", existing?.preferredTransport ?: "cronet", existing?.preferredEngine ?: "media3", existing?.allowCrossProtocolRedirects ?: true, true, System.currentTimeMillis())
                    val hasCatalog = dao.hasCatalog(id)
                    val cacheReady = hasCatalog && CatalogSyncState.isReady(applicationContext, id)
                    val sourceChanged = existing != null && (existing.baseUrl != next.baseUrl || existing.username != next.username || existing.password != next.password || existing.providerType != next.providerType)

                    if (!cacheReady) {
                        // Do not perform a huge first import inside this form. Persist the provider and
                        // let CatalogLoadingActivity own progress, cancellation and section checkpoints.
                        CatalogSyncState.markPending(applicationContext, id)
                        if (m3u) dao.upsertProvider(next.copy(enabled = false)) else dao.saveAndActivateProvider(next)
                    } else if (sourceChanged) {
                        // Existing healthy libraries keep the staged replacement path so a failed edit
                        // cannot destroy the last known-good catalog.
                        CatalogSyncState.markPending(applicationContext, id)
                        val staging = next.copy(id = UUID.randomUUID().toString(), enabled = false); var promoted = false
                        try {
                            val result = PlaylistSyncPolicy.run { PlaylistManager(XtreamClient.api, dao).syncAll(staging) }
                            check(result.freshItemCount > 0) { getString(R.string.playlist_form_no_content) }; check(result.failedSectionCount == 0) { getString(R.string.playlist_form_section_failed) }
                            withContext(NonCancellable) {
                                dao.promoteStagedCatalog(staging.id, next); promoted = true
                                CatalogSyncState.markSourceReplaced(applicationContext, id)
                            }
                        } finally { if (!promoted) withContext(NonCancellable) { dao.discardStagedCatalog(staging.id) } }
                        CatalogSyncState.markReady(applicationContext, id)
                    } else {
                        if (m3u) dao.upsertProvider(next.copy(enabled = dao.activeProviderId() == id)) else dao.saveAndActivateProvider(next)
                        CatalogSyncState.markReady(applicationContext, id)
                    }
                    val endpoint = BuildConfig.ACTIVATION_BASE_URL.trim(); if (!m3u && endpoint.isNotBlank()) runCatching { PortalPlaylistClient.pushProvider(applicationContext, endpoint, next) }
                    next
                }
                setResult(RESULT_OK); status.text = getString(if (connectAfter) R.string.playlist_form_saved_entering else R.string.playlist_form_saved)
                if (connectAfter) {
                    startActivity(Intent(this@PlaylistActivity, CatalogLoadingActivity::class.java).putExtra(CatalogLoadingActivity.EXTRA_PROVIDER_ID, provider.id)); finish()
                } else finish()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (secure: tv.blofy.player.data.local.ProviderSecretUnavailableException) { status.text = secure.message; busy = false }
            catch (_: Exception) { status.setText(R.string.playlist_form_setup_failed); busy = false }
        }

        fun action(label: String, primary: Boolean, connectAfter: Boolean) = Button(this).apply {
            text = label; isAllCaps = false; textSize = 16f; setTextColor(Color.WHITE); isFocusable = true; isFocusableInTouchMode = true; background = buttonBackground(false, primary)
            stateListAnimator = null
            setOnFocusChangeListener { view, focused ->
                view.background = buttonBackground(focused, primary)
                view.animate().cancel()
                val targetScale = if (focused) TvUiTuning.focusScale(view.context, 1.024f) else 1f
                view.animate()
                    .scaleX(targetScale)
                    .scaleY(targetScale)
                    .translationZ(if (focused) TvUiTuning.focusElevation(view.context, dp(8).toFloat()) else 0f)
                    .setDuration(TvUiTuning.focusDuration(view.context, focused))
                    .start()
            }
            setOnClickListener { lifecycleScope.launch { persist(connectAfter) } }
        }
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = resources.configuration.layoutDirection; gravity = Gravity.CENTER }
        val saveConnect = action(if (infinity) { if (ar) "تسجيل الدخول" else "Sign in" } else getString(R.string.playlist_form_save_connect), true, true); val saveOnly = action(getString(R.string.playlist_form_save), false, false)
        actions.addView(saveConnect, LinearLayout.LayoutParams(if (phone) 0 else dp(300), dp(if (phone) 62 else 66), if (phone) 1f else 0f).apply { marginStart = dp(8) })
        if (!m3u) actions.addView(saveOnly, LinearLayout.LayoutParams(if (phone) 0 else dp(220), dp(if (phone) 62 else 66), if (phone) 1f else 0f))
        panel.addView(actions, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(if (phone) 72 else 76)).apply { topMargin = dp(12) })
        setContentView(if (m3u) android.widget.ScrollView(this).apply { isFillViewport = true; addView(root) } else root)
        if (infinity) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            url.requestFocus()
            url.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            url.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) { saveConnect.performClick(); true } else false
            }
        } else name.requestFocus()

        if (editingProviderId != null) lifecycleScope.launch {
            saveConnect.isEnabled = false
            saveOnly.isEnabled = false
            try {
                val provider = withContext(Dispatchers.IO) { BlofyDatabase.get(applicationContext).dao().provider(editingProviderId) } ?: run {
                    status.setText(R.string.playlist_form_missing)
                    return@launch
                }
                if (BlofySubscriberClient.isManaged(provider)) {
                    startActivity(Intent(this@PlaylistActivity, BlofySubscriberActivity::class.java).putExtra(EXTRA_PROVIDER_ID, provider.id))
                    finish()
                    return@launch
                }
                name.setText(provider.name); url.setText(provider.baseUrl); username.setText(provider.username); password.setText(provider.password)
                status.text = if (provider.providerType.equals("xtream", true)) "XTREAM • ${provider.name}" else getString(R.string.playlist_form_legacy_unsupported)
                saveConnect.isEnabled = true
                saveOnly.isEnabled = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                status.setText(R.string.playlist_form_read_failed)
            }
        }
    }

    private fun panelBackground() = BlofyTvDesign.glassSurface(dp(24).toFloat())
    private fun fieldBackground(focused: Boolean) = CinemaStyle.surface(this, focused = focused, radiusDp = 16)
    private fun buttonBackground(focused: Boolean, primary: Boolean) =
        if (primary) BlofyTvDesign.primaryButton(dp(18).toFloat(), focused)
        else BlofyTvDesign.secondaryButton(dp(18).toFloat(), focused)

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object { const val EXTRA_PROVIDER_ID = "provider_id"; const val EXTRA_DIRECT_FORM = "direct_form"; const val EXTRA_M3U = "local_m3u" }
}
