package tv.blofy.player.ui.login

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.appcompat.app.AlertDialog
import kotlinx.coroutines.NonCancellable
import tv.blofy.player.BuildConfig
import tv.blofy.player.core.url.PlaylistUrlPolicy
import tv.blofy.player.data.ExternalM3uCatalog
import tv.blofy.player.data.PlaylistManager
import tv.blofy.player.data.PlaylistSyncPolicy
import tv.blofy.player.data.remote.XtreamClient
import java.util.UUID
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.core.os.ConfigurationCompat
import tv.blofy.player.ui.settings.RuntimeSettings
import androidx.appcompat.content.res.AppCompatResources
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.blofy.player.R
import tv.blofy.player.core.device.DeviceClass
import tv.blofy.player.core.diagnostics.StreamConnectionDiagnostics
import tv.blofy.player.core.identity.StreamCodeClient
import tv.blofy.player.core.identity.StreamCodeSession
import tv.blofy.player.data.CatalogSyncState
import tv.blofy.player.data.local.BlofyDatabase
import tv.blofy.player.data.local.ProviderEntity
import tv.blofy.player.ui.common.BlofyTvDesign
import tv.blofy.player.ui.home.HomeActivity

/**
 * Dedicated BLOFY STREAM ocean/cyan identity with readable mobile layout,
 * bundled Arabic font and TV D-pad access; no PLAYER sign-in options.
 * BLOFY codes stay on their dedicated activation path. External Xtream opens the existing local provider form.
 */
class CodeOnlyLoginActivity : AppCompatActivity() {
    private lateinit var codeInput: EditText
    private lateinit var submitButton: Button
    private lateinit var statusText: TextView
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        buildPremiumScreen()
        val external = tv.blofy.player.core.identity.StreamSourceSelection.selectedExternal(this)
        if (external != null && !intent.getBooleanExtra("choose_source", false)) {
            lifecycleScope.launch {
                val active = withContext(Dispatchers.IO) {
                    BlofyDatabase.get(applicationContext).dao().activeProviderId()
                }
                if (active == external && !isFinishing && !isDestroyed) {
                    startActivity(Intent(this@CodeOnlyLoginActivity, CatalogLoadingActivity::class.java)
                        .putExtra(CatalogLoadingActivity.EXTRA_PROVIDER_ID, external))
                    finish()
                } else {
                    tv.blofy.player.core.identity.StreamSourceSelection.clear(applicationContext)
                    focusFirst()
                }
            }
        } else if (StreamCodeSession.isClaimed(this) && !intent.getBooleanExtra("choose_source", false)) restoreSession() else focusFirst()
    }

    private var loginMode = "code"
    private lateinit var hostInput: EditText
    private lateinit var userInput: EditText
    private lateinit var passwordInput: EditText
    private lateinit var m3uInput: EditText
    private val modeButtons = mutableListOf<Button>()
    private val controls = mutableListOf<View>()
    private fun copy(ar: String, en: String) =
        if (ConfigurationCompat.getLocales(resources.configuration)[0]?.language == "ar") ar else en

    /** Native rendering of the tv.blofyplayer.com single-panel sign-in.
     * Code/Xtream/M3U share the same screen, encrypted local provider storage,
     * and the existing production catalog loader. No alternate player UI.
     */
    private fun buildPremiumScreen() {
        val config = resources.configuration
        val isTv = DeviceClass.isTv(this)
        val compact = config.screenHeightDp < 650
        val narrow = config.screenWidthDp < 510
        val gap = if (compact) 5 else 8
        val fieldHeight = if (compact) 42 else 48
        val buttonHeight = if (compact) 36 else 44
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(12),dp(8),dp(12),dp(8))
            isFocusableInTouchMode = true
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF102E39.toInt(),0xFF081820.toInt()))
            addView(container)
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutDirection = config.layoutDirection
            setPadding(dp(if(narrow) 16 else 27),dp(if(compact) 10 else 16),
                dp(if(narrow) 16 else 27),dp(if(compact) 10 else 16))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF143E4C.toInt(),0xFF0B2833.toInt(),0xFF0A202A.toInt())).apply {
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1),0xFF327F89.toInt())
            }
        }
        container.addView(panel, LinearLayout.LayoutParams(
            if(narrow) -1 else dp(minOf(620,config.screenWidthDp-24)), -2))
        fun add(parent: LinearLayout, child: View, height: Int = -2, margin: Int = gap) {
            parent.addView(child,LinearLayout.LayoutParams(-1,if(height<0) height else dp(height)).apply {
                topMargin = dp(margin)
            })
        }
        fun label(value: String, size: Float, bold: Boolean=false) = TextView(this).apply {
            text=value; textSize=size; gravity=Gravity.CENTER
            setTextColor(if(bold) BlofyTvDesign.TextPrimary else 0xFFACCFD3.toInt())
            typeface=BlofyTvDesign.preferredTypeface(this,bold)
            includeFontPadding=false
        }
        fun action(value: String, primary: Boolean=false, click: ()->Unit) = Button(this).apply {
            id=View.generateViewId()
            text=value; isAllCaps=false; textSize=if(compact) 14f else 16f
            typeface=BlofyTvDesign.preferredTypeface(this,primary)
            setPadding(dp(6),0,dp(6),0)
            minHeight=0; minimumHeight=0; minWidth=0; minimumWidth=0
            backgroundTintList=null; stateListAnimator=null
            setTextColor(if(primary) 0xFF052933.toInt() else BlofyTvDesign.TextPrimary)
            fun paint(focused:Boolean) {
                background=if(primary) BlofyTvDesign.primaryButton(dp(14).toFloat(),focused)
                    else BlofyTvDesign.secondaryButton(dp(14).toFloat(),focused)
            }
            paint(false)
            setOnFocusChangeListener { _,focused -> paint(focused) }
            setOnClickListener { if(!busy) click() }
            controls.add(this)
        }
        fun field(hintText: String,type:Int) = EditText(this).apply {
            id=View.generateViewId()
            hint=hintText; inputType=type; isSingleLine=true; isSaveEnabled=false
            imeOptions=EditorInfo.IME_ACTION_NEXT
            textSize=if(compact) 14f else 16f
            typeface=BlofyTvDesign.preferredTypeface(this)
            gravity=Gravity.CENTER; textDirection=View.TEXT_DIRECTION_LTR
            setPadding(dp(12),0,dp(12),0)
            setTextColor(BlofyTvDesign.TextPrimary); setHintTextColor(0xFFACCFD3.toInt())
            background=inputBackground(false)
            setOnFocusChangeListener { view,focused -> view.background=inputBackground(focused) }
            controls.add(this)
        }
        panel.addView(ImageView(this).apply {
            setImageResource(R.drawable.stream_logo)
            scaleType=ImageView.ScaleType.FIT_CENTER
            contentDescription=getString(R.string.stream_ui_brand_description)
        },LinearLayout.LayoutParams(dp(54),dp(if(compact) 44 else 54)))
        add(panel,label("BLOFY STREAM",if(compact) 24f else 28f,true),margin=gap)
        add(panel,label(copy("تجربة مشاهدة سينمائية","A cinematic viewing experience"),13f),margin=gap)
        val tabs=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            layoutDirection=config.layoutDirection
            setPadding(dp(3),dp(3),dp(3),dp(3))
            background=GradientDrawable().apply {
                setColor(0xFF081D26.toInt()); cornerRadius=dp(16).toFloat()
            }
        }
        add(panel,tabs,if(compact) 38 else 44)
        val fieldPanel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        val title=label("",14f,true)
        add(panel,title,margin=gap)
        add(panel,fieldPanel,margin=0)
        codeInput=field(copy("أدخل كود الاشتراك","Enter subscription code"),InputType.TYPE_CLASS_NUMBER).apply {
            filters=arrayOf(InputFilter.LengthFilter(12)); imeOptions=EditorInfo.IME_ACTION_DONE
            contentDescription=getString(R.string.stream_ui_code_description)
        }
        hostInput=field(copy("رابط السيرفر","Server URL"),InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        userInput=field(copy("اسم المستخدم","Username"),InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        passwordInput=field(copy("كلمة المرور","Password"),InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        m3uInput=field(copy("رابط قائمة M3U / M3U8","M3U / M3U8 URL"),InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        passwordInput.imeOptions=EditorInfo.IME_ACTION_DONE
        m3uInput.imeOptions=EditorInfo.IME_ACTION_DONE
        val codeForm=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        val xtreamForm=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        val m3uForm=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        add(codeForm,codeInput,fieldHeight,0)
        // Server name is optional. Keep the required three Xtream fields in
        // the visible card, just like the website; no duplicate login screen.
        listOf(hostInput,userInput,passwordInput).forEachIndexed { index,view ->
            add(xtreamForm,view,fieldHeight,if(index==0) 0 else gap)
        }
        add(m3uForm,m3uInput,fieldHeight,0)
        listOf(codeForm,xtreamForm,m3uForm).forEach { add(fieldPanel,it,margin=0) }
        submitButton=action(getString(R.string.stream_ui_start),true) {
            if(loginMode=="code") activate() else lifecycleScope.launch { saveExternal(loginMode=="m3u") }
        }
        add(panel,submitButton,if(compact) 42 else 48)
        statusText=label("",12.5f)
        add(panel,statusText,margin=gap)
        add(panel,label(copy("اتصال آمن • BLOFY STREAM","Secure connection • BLOFY STREAM"),12f),margin=gap)
        val language=action(copy("اللغة • العربية / English","Language • English / العربية")) { chooseStreamLanguage() }
        add(panel,language,buttonHeight)
        val saved=action(copy("الاشتراكات المحفوظة","Saved subscriptions")) { chooseSavedProviders() }
        val connect=action(copy("ربط CONNECT","Link CONNECT")) {
            startActivity(Intent(this,ExternalStreamConnectActivity::class.java)
                .putExtra(ExternalStreamConnectActivity.EXTRA_ENTRY_MODE,"connect"))
        }
        val options=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        listOf(saved,connect).forEachIndexed { index,view ->
            options.addView(view,LinearLayout.LayoutParams(0,-1,1f).apply { if(index==0) marginEnd=dp(gap) })
        }
        add(panel,options,buttonHeight)
        if(StreamCodeSession.isClaimed(this) ||
            tv.blofy.player.core.identity.StreamSourceSelection.selectedExternal(this)!=null) {
            add(panel,action(copy("العودة للاشتراك الحالي","Return to current subscription")) {
                returnToCurrent()
            },buttonHeight)
        }
        fun showMode(mode:String) {
            if(busy) return
            loginMode=mode
            codeForm.visibility=if(mode=="code") View.VISIBLE else View.GONE
            xtreamForm.visibility=if(mode=="xtream") View.VISIBLE else View.GONE
            m3uForm.visibility=if(mode=="m3u") View.VISIBLE else View.GONE
            title.text=when(mode) {
                "xtream" -> copy("أدخل بيانات Xtream","Enter Xtream credentials")
                "m3u" -> copy("أدخل رابط القائمة","Enter playlist URL")
                else -> copy("أدخل كود الاشتراك","Enter subscription code")
            }
            statusText.text=when(mode) {
                "xtream" -> copy("أدخل بيانات مزودك للبدء","Enter your provider details to start")
                "m3u" -> copy("أدخل رابط القائمة للبدء","Enter your playlist URL to start")
                else -> copy("أدخل كود اشتراكك للبدء","Enter your subscription code to start")
            }
            modeButtons.forEachIndexed { i,button ->
                val selected=listOf("code","xtream","m3u")[i]==mode
                button.isSelected=selected
                fun draw(focused:Boolean) {
                    button.background=if(selected) BlofyTvDesign.primaryButton(dp(13).toFloat(),focused)
                        else BlofyTvDesign.secondaryButton(dp(13).toFloat(),focused)
                }
                button.setTextColor(if(selected) 0xFF052933.toInt() else BlofyTvDesign.TextPrimary)
                draw(button.hasFocus())
                button.setOnFocusChangeListener { _,focused -> draw(focused) }
            }
            val first=when(mode) { "xtream"->hostInput; "m3u"->m3uInput; else->codeInput }
            val last=if(mode=="xtream") passwordInput else first
            modeButtons.forEach { it.nextFocusDownId=first.id }
            first.nextFocusUpId=modeButtons[listOf("code","xtream","m3u").indexOf(mode)].id
            last.nextFocusDownId=submitButton.id
            submitButton.nextFocusUpId=last.id
        }
        listOf("code" to copy("الكود","Code"),"xtream" to "Xtream","m3u" to "M3U").forEach { (mode,text) ->
            val button=action(text) { showMode(mode) }
            modeButtons.add(button)
            tabs.addView(button,LinearLayout.LayoutParams(0,-1,1f))
        }
        hostInput.nextFocusDownId=userInput.id; userInput.nextFocusUpId=hostInput.id
        userInput.nextFocusDownId=passwordInput.id; passwordInput.nextFocusUpId=userInput.id
        submitButton.nextFocusDownId=language.id; language.nextFocusUpId=submitButton.id
        language.nextFocusDownId=saved.id; saved.nextFocusUpId=language.id; connect.nextFocusUpId=language.id
        for(edit in listOf(codeInput,passwordInput,m3uInput)) edit.setOnEditorActionListener { _,id,_ ->
            if(id==EditorInfo.IME_ACTION_DONE) { submitButton.performClick(); true } else false
        }
        setContentView(scroll)
        showMode("code")
        if(isTv) modeButtons.first().requestFocus() else container.requestFocus()
    }

    private fun returnToCurrent() {
        val external=tv.blofy.player.core.identity.StreamSourceSelection.selectedExternal(this)
        if(external==null) { restoreSession(); return }
        startActivity(Intent(this,CatalogLoadingActivity::class.java)
            .putExtra(CatalogLoadingActivity.EXTRA_PROVIDER_ID,external))
        finish()
    }

    private fun chooseSavedProviders() {
        if(busy) return
        lifecycleScope.launch {
            try {
                val providers=withContext(Dispatchers.IO) {
                    BlofyDatabase.get(applicationContext).dao().providerSnapshotStored()
                        .filter { it.id!=StreamCodeSession.providerId && it.providerType in setOf("xtream","m3u") }
                }
                val labels=providers.map { it.name.ifBlank { "BLOFY Server" } }.toMutableList()
                if(StreamCodeSession.isClaimed(applicationContext)) labels.add(0,"BLOFY STREAM")
                labels.add(copy("حسابات CONNECT المحفوظة","Saved CONNECT accounts"))
                val hasCode=StreamCodeSession.isClaimed(applicationContext)
                AlertDialog.Builder(this@CodeOnlyLoginActivity)
                    .setTitle(copy("الاشتراكات المحفوظة","Saved subscriptions"))
                    .setItems(labels.toTypedArray()) { _,index ->
                        if(index==labels.lastIndex) {
                            startActivity(Intent(this@CodeOnlyLoginActivity,ExternalStreamConnectActivity::class.java)
                                .putExtra(ExternalStreamConnectActivity.EXTRA_ENTRY_MODE,"saved"))
                        } else if(hasCode && index==0) restoreSession()
                        else providers.getOrNull(index - (if(hasCode) 1 else 0))?.let {
                            startActivity(Intent(this@CodeOnlyLoginActivity,CatalogLoadingActivity::class.java)
                                .putExtra(CatalogLoadingActivity.EXTRA_PROVIDER_ID,it.id))
                            finish()
                        }
                    }.setNegativeButton(android.R.string.cancel,null).show()
            } catch(cancelled: CancellationException) { throw cancelled }
            catch(_: Exception) { statusText.text=copy("تعذر قراءة الاشتراكات","Unable to read saved subscriptions") }
        }
    }

    private var confirmedHttpUrl: String? = null
    private suspend fun saveExternal(m3u: Boolean) {
        if(busy) return
        val baseUrl=(if(m3u) m3uInput else hostInput).text.toString().trim()
        val user=if(m3u) "" else userInput.text.toString().trim()
        val pass=if(m3u) "" else passwordInput.text.toString()
        val playlistName=if(m3u) "M3U" else "Xtream"
        val validation=PlaylistUrlPolicy.validate(baseUrl)
        if(validation==PlaylistUrlPolicy.Result.EMPTY) { statusText.setText(R.string.playlist_form_url_required); return }
        if(validation==PlaylistUrlPolicy.Result.INVALID) { statusText.setText(R.string.playlist_form_url_invalid); return }
        if(validation==PlaylistUrlPolicy.Result.USER_INFO_NOT_ALLOWED) { statusText.setText(R.string.playlist_form_userinfo_not_allowed); return }
        if(validation==PlaylistUrlPolicy.Result.UNSAFE_HOST) { statusText.setText(R.string.playlist_form_host_unsafe); return }
        if(!m3u && (user.isBlank() || pass.isBlank())) { statusText.setText(R.string.playlist_form_credentials_required); return }
        if(validation==PlaylistUrlPolicy.Result.HTTP_CLEAR_TEXT && confirmedHttpUrl!=baseUrl) {
            AlertDialog.Builder(this).setTitle(R.string.playlist_form_http_dialog_title)
                .setMessage(R.string.playlist_form_http_dialog_message)
                .setNegativeButton(R.string.playlist_form_back,null)
                .setPositiveButton(R.string.playlist_form_continue) { _,_ ->
                    confirmedHttpUrl=baseUrl
                    lifecycleScope.launch { saveExternal(m3u) }
                }.show()
            return
        }
        setBusy(true)
        statusText.setText(R.string.playlist_form_saving)
        try {
                val provider = withContext(Dispatchers.IO) {
                    val dao = BlofyDatabase.get(applicationContext).dao()
                    val type = if (m3u) "m3u" else "xtream"
                    val normalizedBaseUrl = if (m3u) ExternalM3uCatalog.origin(baseUrl) else baseUrl.trimEnd('/')
                    val identity = if (m3u) baseUrl else "$normalizedBaseUrl|$user"
                    val id = UUID.nameUUIDFromBytes("$type|$identity".toByteArray()).toString()
                    val existing = dao.provider(id)
                    val next = ProviderEntity(id, playlistName, normalizedBaseUrl, if (m3u) "" else user, if (m3u) baseUrl else pass, type,
                        existing?.liveFormat ?: "ts", existing?.preferredTransport ?: "cronet", existing?.preferredEngine ?: "media3", existing?.allowCrossProtocolRedirects ?: true, true, System.currentTimeMillis())
                    val hasCatalog = dao.hasCatalog(id)
                    val cacheReady = hasCatalog && CatalogSyncState.isReady(applicationContext, id)
                    val sourceChanged = existing != null && (existing.baseUrl != next.baseUrl || existing.username != next.username || existing.password != next.password || existing.providerType != next.providerType)

                    if (BuildConfig.CODE_ONLY_LOGIN && !cacheReady) {
                        // Do not replace the active BLOFY account before the external import commits.
                        CatalogSyncState.markPending(applicationContext, id)
                        dao.upsertProvider(next.copy(enabled = existing?.enabled == true))
                    } else if (!cacheReady) {
                        // Do not perform a huge first import inside this form. Persist the provider and
                        // let CatalogLoadingActivity own progress, cancellation and section checkpoints.
                        CatalogSyncState.markPending(applicationContext, id)
                        dao.saveAndActivateProvider(next)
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
                        if (BuildConfig.CODE_ONLY_LOGIN) dao.upsertProvider(next.copy(enabled = existing?.enabled == true))
                        else dao.saveAndActivateProvider(next)
                        CatalogSyncState.markReady(applicationContext, id)
                    }
                    // STREAM external sources remain device-local; do not send Xtream credentials to BLOFY activation.
                    val endpoint = BuildConfig.ACTIVATION_BASE_URL.trim()
                    if (!BuildConfig.CODE_ONLY_LOGIN && endpoint.isNotBlank()) runCatching { PortalPlaylistClient.pushProvider(applicationContext, endpoint, next) }
                    next
                }

            passwordInput.text?.clear(); m3uInput.text?.clear()
            startActivity(Intent(this,CatalogLoadingActivity::class.java)
                .putExtra(CatalogLoadingActivity.EXTRA_PROVIDER_ID,provider.id))
            finish()
        } catch(cancelled: CancellationException) { throw cancelled }
        catch(_: Exception) { statusText.setText(R.string.playlist_form_setup_failed) }
        finally { setBusy(false) }
    }

    // Some TV boxes use a numpad Enter or gamepad A instead of DPAD_CENTER.
    // Handle only submit focus; retain normal EditText cursor/IME behavior.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && !busy && ::submitButton.isInitialized &&
            submitButton.hasFocus() && event.keyCode in listOf(
                KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A
            )
        ) {
            submitButton.performClick()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun chooseStreamLanguage() {
        val languages = arrayOf(getString(R.string.stream_ui_arabic),
            getString(R.string.stream_ui_english))
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(getString(R.string.stream_ui_language))
            .setSingleChoiceItems(languages,
                if (ConfigurationCompat.getLocales(resources.configuration)[0]?.language == "ar") 0 else 1) { dialog, which ->
                val tag = if (which == 0) "ar" else "en"
                dialog.dismiss()
                // A second locale recreation during pairing can leave a black
                // Activity surface on some Android TV firmware versions.
                tv.blofy.player.ui.settings.StreamLanguageSwitcher.change(this, tag)
            }
            .setNegativeButton(getString(R.string.stream_ui_cancel), null)
            .show()
    }

    private fun inputBackground(focused: Boolean) = GradientDrawable().apply {
        setColor(0xFF0A2633.toInt())
        cornerRadius = dp(16).toFloat()
        setStroke(dp(if (focused) 2 else 1),
            if (focused) BlofyTvDesign.FocusStroke else 0xFF376671.toInt())
    }

    private fun focusFirst() {
        // A TV remote should land directly on the primary action; the user
        // can move up to enter the code without cycling through decoration.
        if (DeviceClass.isTv(this)) modeButtons.firstOrNull()?.requestFocus() else codeInput.clearFocus()
    }

    private fun setBusy(working: Boolean) {
        busy = working
        controls.forEach { it.isEnabled = !working }
    }

    private fun activate() {
        if (busy) return
        val code = StreamCodeClient.normalizeCode(codeInput.text.toString())
        if (code.isEmpty()) {
            statusText.text = getString(R.string.stream_ui_code_length)
            codeInput.requestFocus()
            return
        }
        setBusy(true)
        statusText.text = getString(R.string.stream_ui_activating)
        lifecycleScope.launch {
            try {
                // Generate the installation binding BEFORE redeeming, allowing
                // the exact same code to retry if its first response was lost.
                val binding = StreamCodeSession.installationKey(applicationContext)
                val result = StreamCodeClient.redeem(code, binding)
                withContext(Dispatchers.IO) {
                    val dao = BlofyDatabase.get(applicationContext).dao()
                    dao.upsertProvider(ProviderEntity(
                        id = StreamCodeSession.providerId,
                        name = "BLOFY STREAM",
                        baseUrl = StreamCodeSession.HOST,
                        username = "",
                        password = "",
                        providerType = "xtream",
                        liveFormat = "ts",
                        preferredTransport = "http",
                        preferredEngine = "media3",
                        allowCrossProtocolRedirects = false,
                        enabled = true
                    ))
                    dao.disableAllProviders()
                    dao.activateProvider(StreamCodeSession.providerId)
                    tv.blofy.player.core.identity.StreamSourceSelection.clear(applicationContext)
                    StreamCodeSession.save(applicationContext,result.accessToken,
                        result.activatedAt,result.expiresAt)
                    CatalogSyncState.markPending(applicationContext,StreamCodeSession.providerId)
                }
                codeInput.text?.clear()
                statusText.text = getString(R.string.stream_ui_activated)
                startActivity(Intent(this@CodeOnlyLoginActivity,
                    CatalogLoadingActivity::class.java)
                    .putExtra(CatalogLoadingActivity.EXTRA_PROVIDER_ID, StreamCodeSession.providerId))
                finish()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                // Preserve explicit redemption errors but never print raw TLS/URL or Java messages.
                val classified = StreamConnectionDiagnostics.classify(error)
                val message = error.message.orEmpty()
                statusText.text = when {
                    classified != StreamConnectionDiagnostics.Cause.OTHER ->
                        StreamConnectionDiagnostics.guidance(this@CodeOnlyLoginActivity, classified)
                    message == "الكود مستخدم أو غير متاح. تواصل مع المسؤول" ->
                        getString(R.string.stream_ui_code_used)
                    message == "محاولات كثيرة، أعد المحاولة لاحقًا" ->
                        getString(R.string.stream_ui_too_many_attempts)
                    message == "كود غير صحيح" ->
                        getString(R.string.stream_ui_invalid_code)
                    message == "تعذر تفعيل الكود. تحقق من الاتصال" ->
                        getString(R.string.stream_ui_activation_connection)
                    else -> getString(R.string.stream_ui_activation_failed)
                }
                setBusy(false)
                codeInput.requestFocus()
            }
        }
    }

    private fun restoreSession() {
        if (busy) return
        setBusy(true)
        statusText.text = getString(R.string.stream_ui_restoring)
        lifecycleScope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    BlofyDatabase.get(applicationContext).dao()
                        .provider(StreamCodeSession.providerId)
                }
                val token=StreamCodeSession.token(applicationContext)
                if (saved == null || token == null) {
                    StreamCodeSession.clearClaim(applicationContext)
                    statusText.text = getString(R.string.stream_ui_restore_failed)
                } else when (StreamCodeClient.verifySession(token)) {
                    true -> {
                        val dao=BlofyDatabase.get(applicationContext).dao()
                        withContext(Dispatchers.IO) {
                            dao.disableAllProviders()
                            dao.activateProvider(StreamCodeSession.providerId)
                            tv.blofy.player.core.identity.StreamSourceSelection.clear(applicationContext)
                        }
                        val ready=withContext(Dispatchers.IO) {
                            CatalogSyncState.isReady(applicationContext,StreamCodeSession.providerId) &&
                                dao.hasCatalog(StreamCodeSession.providerId)
                        }
                        startActivity(Intent(this@CodeOnlyLoginActivity,
                            if (ready) HomeActivity::class.java else CatalogLoadingActivity::class.java)
                            .apply {
                                if(!ready) putExtra(CatalogLoadingActivity.EXTRA_PROVIDER_ID,
                                    StreamCodeSession.providerId)
                            })
                        finish()
                        return@launch
                    }
                    false -> {
                        StreamCodeSession.clearClaim(applicationContext)
                        statusText.text = getString(R.string.stream_ui_subscription_inactive)
                    }
                    null -> {
                        val check = StreamConnectionDiagnostics.probe()
                        statusText.text = if (check.reachable)
                            getString(R.string.stream_ui_check_retry)
                        else getString(R.string.stream_ui_saved_offline,
                            StreamConnectionDiagnostics.guidance(this@CodeOnlyLoginActivity,
                                check.cause ?: StreamConnectionDiagnostics.Cause.OTHER))
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                statusText.text = getString(R.string.stream_ui_verify_failed)
            } finally {
                setBusy(false)
                if (!isFinishing) focusFirst()
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
