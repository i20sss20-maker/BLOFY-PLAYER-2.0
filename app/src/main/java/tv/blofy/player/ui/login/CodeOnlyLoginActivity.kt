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
import tv.blofy.player.core.identity.SavedStreamPlaylists
import tv.blofy.player.core.identity.UnifiedStreamCodeClient
import tv.blofy.player.core.identity.NativeExternalCatalogSession
import tv.blofy.player.data.CatalogSyncState
import tv.blofy.player.data.local.BlofyDatabase
import tv.blofy.player.data.local.ProviderEntity
import tv.blofy.player.ui.common.BlofyTvDesign
import tv.blofy.player.ui.home.HomeActivity

/**
 * Dedicated BLOFY STREAM ocean/cyan identity with readable mobile layout,
 * bundled Arabic font and TV D-pad access; no PLAYER sign-in options.
 * Only a numeric code is shown. Host, M3U, usernames and passwords are hidden.
 */
class CodeOnlyLoginActivity : AppCompatActivity() {
    private lateinit var codeInput: EditText
    private lateinit var submitButton: Button
    private lateinit var statusText: TextView
    private var busy = false
    private val auxiliaryActions = mutableListOf<View>()
    private var infinityXtreamVisible = false
    private val infinityM3uLauncher = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_FIRST_USER && !busy && !StreamCodeSession.isClaimed(this)) openXtreamForm()
    }
    private val infinityBack = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { buildPremiumScreen(); focusFirst() }
    }
    private var importPercent = 0
    private var importStage: tv.blofy.player.data.PlaylistSyncStage? = null
    private var importItems = 0

    private fun showCatalogProgress(p: tv.blofy.player.data.PlaylistSyncProgress) {
        if (importStage != p.stage) {
            importStage = p.stage
            importItems = 0
        }
        if (p.retryAttempt > 0) importItems = 0
        importPercent = maxOf(importPercent, p.percent.coerceAtMost(95))
        p.processedItems?.let { importItems = it }
        val arabic = ConfigurationCompat.getLocales(resources.configuration)[0]?.language == "ar"
        val section = when (p.stage) {
            tv.blofy.player.data.PlaylistSyncStage.LIVE -> if (arabic) "القنوات" else "Live TV"
            tv.blofy.player.data.PlaylistSyncStage.MOVIES -> if (arabic) "الأفلام" else "Movies"
            tv.blofy.player.data.PlaylistSyncStage.SERIES -> if (arabic) "المسلسلات" else "Series"
            else -> if (arabic) "المحتوى" else "Content"
        }
        val detail = if (p.retryAttempt > 0) {
            if (arabic) "إعادة الاتصال (${p.retryAttempt})" else "Retrying (${p.retryAttempt})"
        } else if (importItems > 0) {
            if (arabic) "تم قراءة $importItems عنصر" else "$importItems items read"
        } else if (arabic) "جاري انتظار بيانات المزود" else "Waiting for provider data"
        statusText.text = "$section • $importPercent%\n$detail"
    }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, infinityBack)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        buildPremiumScreen()
        if (StreamCodeSession.isClaimed(this)) restoreSession()
        else if (NativeExternalCatalogSession.hasStaged(this)) restoreNativeExternal()
        else {
            focusFirst()
            if (tv.blofy.player.core.identity.LocalM3uSession.hint(this) != null) lifecycleScope.launch {
                val id = tv.blofy.player.core.identity.LocalM3uSession.activeId(applicationContext)
                if (id != null && !busy && !isFinishing && !isDestroyed) {
                    startActivity(Intent(this@CodeOnlyLoginActivity, HomeActivity::class.java))
                    finish()
                }
            }
        }
    }

    private fun buildPremiumScreen(xtream: Boolean = false) {
        auxiliaryActions.clear()
        infinityXtreamVisible = xtream && tv.blofy.player.BuildConfig.INFINITY_REBUILD
        infinityBack.isEnabled = infinityXtreamVisible && !busy
        val isTv = DeviceClass.isTv(this)
        val infinity = tv.blofy.player.BuildConfig.INFINITY_REBUILD
        val arabic = ConfigurationCompat.getLocales(resources.configuration)[0]?.language == "ar"
        val narrow = resources.configuration.screenWidthDp < 510
        val widthDp = resources.configuration.screenWidthDp
        val horizontalPad = if (narrow) 18 else if (isTv) 45 else 25
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutDirection = resources.configuration.layoutDirection
            setPadding(dp(horizontalPad), dp(32), dp(horizontalPad), dp(32))
        }
        val baseDrawable = (if(tv.blofy.player.BuildConfig.CODE_ONLY_LOGIN) tv.blofy.player.ui.common.StreamAppearance.background() else AppCompatResources.getDrawable(this, R.drawable.blofy_home_background))
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            if (infinity) setBackgroundColor(0xFF08080D.toInt()) else this.background = baseDrawable
            addView(container)
        }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutDirection = resources.configuration.layoutDirection
            background = GradientDrawable().apply {
                if (infinity) setColor(0xFF14111E.toInt()) else colors =
                    intArrayOf(0xFF143E4C.toInt(), 0xFF0B2A36.toInt(), 0xFF071C26.toInt())
                orientation = GradientDrawable.Orientation.TL_BR
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), if (infinity) 0xFF30293D.toInt() else 0xFF327F89.toInt())
            }
            setPadding(dp(if (narrow) 22 else 38), dp(26),
                dp(if (narrow) 22 else 38), dp(30))
        }
        val maxWidth = (widthDp - 2 * horizontalPad).coerceAtLeast(260)
        container.addView(panel, LinearLayout.LayoutParams(
            if (narrow) LinearLayout.LayoutParams.MATCH_PARENT else dp(minOf(620, maxWidth)),
            LinearLayout.LayoutParams.WRAP_CONTENT))

        val branding = if (infinity) container else panel
        // The Stitch entry design keeps the logo and wordmark outside the auth card.
        if (infinity) container.removeView(panel)
        branding.addView(ImageView(this).apply {
            setImageResource(R.drawable.stream_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = getString(R.string.stream_ui_brand_description)
        }, LinearLayout.LayoutParams(dp(172), dp(108)).apply { bottomMargin = dp(6) })

        branding.addView(TextView(this).apply {
            text = if (infinity) "BLOFY STREAM INFINITY" else "BLOFY STREAM"
            textSize = if (infinity) { if (isTv) 25f else 20f } else if (isTv) 34f else 28f
            letterSpacing = 0.045f
            setTextColor(Color.WHITE)
            typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
            gravity = Gravity.CENTER
            includeFontPadding = false
        })
        branding.addView(TextView(this).apply {
            text = getString(R.string.stream_ui_tagline)
            textSize = if (isTv) 17f else 15f
            setTextColor(BlofyTvDesign.PurpleSoft)
            typeface = BlofyTvDesign.preferredTypeface(this)
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(10))
        })
        if (infinity) {
            container.addView(panel, LinearLayout.LayoutParams(
                if (narrow) LinearLayout.LayoutParams.MATCH_PARENT else dp(minOf(560, maxWidth)),
                LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
            val tabs = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = resources.configuration.layoutDirection
                gravity = Gravity.CENTER
                setPadding(dp(4),dp(4),dp(4),dp(4))
                background = GradientDrawable().apply {
                    setColor(0xFF0D0B14.toInt())
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), 0xFF30293D.toInt())
                }
            }
            fun tab(label: String, selected: Boolean, enabled: Boolean, action: () -> Unit) {
                val button = Button(this).apply {
                    id = View.generateViewId()
                    text = label
                    if (label == "M3U") tag = "infinity_login_m3u"
                    isAllCaps = false
                    isEnabled = enabled
                    isFocusable = enabled
                    setTextColor(if (enabled) Color.WHITE else 0xFF77717E.toInt())
                    textSize = 15f
                    typeface = BlofyTvDesign.preferredTypeface(this, bold = selected)
                    backgroundTintList = null
                    stateListAnimator = null
                    fun paint(focused: Boolean) = GradientDrawable().apply {
                        setColor(if (selected) 0xFF2B1744.toInt() else 0xFF0D0B14.toInt())
                        cornerRadius = dp(12).toFloat()
                        setStroke(dp(if (focused) 3 else 1),
                            if (focused) 0xFFB985FF.toInt() else if (selected) 0xFF8B5CF6.toInt() else 0xFF30293D.toInt())
                    }
                    background = paint(false)
                    setOnFocusChangeListener { view, focused -> view.background = paint(focused) }
                    setOnClickListener { if (!busy && enabled) action() }
                    contentDescription = if (selected) label + if (arabic) "، محدد" else ", selected" else label
                }
                // The other modes retain their existing account and transport admission rules.
                if (enabled) auxiliaryActions.add(button)
                tabs.addView(button, LinearLayout.LayoutParams(0,dp(48),1f).apply { marginEnd = dp(3) })
            }
            tab(if (arabic) "الكود" else "Code",!infinityXtreamVisible,true) {
                if (infinityXtreamVisible) buildPremiumScreen()
                focusFirst()
            }
            tab("Xtream",infinityXtreamVisible,NativeExternalCatalogSession.qaEnabled(this) && !StreamCodeSession.isClaimed(this)) {
                if (!infinityXtreamVisible && !StreamCodeSession.isClaimed(this)) openXtreamForm()
            }
            tab("M3U",false,tv.blofy.player.core.identity.LocalM3uSession.canSelect(this)) {
                if (tv.blofy.player.core.identity.LocalM3uSession.canSelect(this)) {
                    infinityM3uLauncher.launch(Intent(this, tv.blofy.player.ui.playlist.PlaylistActivity::class.java)
                        .putExtra(tv.blofy.player.ui.playlist.PlaylistActivity.EXTRA_DIRECT_FORM, true)
                        .putExtra(tv.blofy.player.ui.playlist.PlaylistActivity.EXTRA_M3U, true))
                }
            }
            panel.addView(tabs,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = dp(20) })
        } else panel.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0x0046E4D0, 0xFF46E4D0.toInt(), 0x0046E4D0)
            )
        }, LinearLayout.LayoutParams(dp(215), dp(1)).apply { bottomMargin = dp(23) })

        panel.addView(TextView(this).apply {
            text = if (infinityXtreamVisible) { if (arabic) "الدخول عبر Xtream" else "Sign in with Xtream" } else getString(R.string.stream_ui_code_title)
            textSize = if (isTv) 20f else 18f
            setTextColor(BlofyTvDesign.TextPrimary)
            typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(12))
        })
        codeInput = EditText(this).apply {
            id = View.generateViewId()
            hint = "•••• ••••"
            inputType = InputType.TYPE_CLASS_NUMBER
            if (NativeExternalCatalogSession.qaEnabled(context)) {
                // Keep the numeric soft keyboard for TV and mobile, but allow
                // Arabic digits and pasted case-sensitive legacy CONNECT codes.
                keyListener = android.text.method.TextKeyListener.getInstance(false,
                    android.text.method.TextKeyListener.Capitalize.NONE)
                setRawInputType(InputType.TYPE_CLASS_NUMBER)
            }
            // Leave room for pasted separators before the existing normalization.
            filters = arrayOf(InputFilter.LengthFilter(if (NativeExternalCatalogSession.qaEnabled(context)) 64 else 32))
            isSaveEnabled = false
            imeOptions = EditorInfo.IME_ACTION_DONE
            isSingleLine = true
            textSize = if (isTv) 27f else 24f
            letterSpacing = .21f
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            textDirection = View.TEXT_DIRECTION_LTR
            gravity = Gravity.CENTER
            setTextColor(BlofyTvDesign.TextPrimary)
            setHintTextColor(0xFF8CB7BD.toInt())
            background = inputBackground(false)
            setOnFocusChangeListener { v, focused -> v.background = inputBackground(focused) }
            isFocusable = true
            isFocusableInTouchMode = true
            contentDescription = getString(R.string.stream_ui_code_description)
        }
        var xtreamHost: EditText? = null
        var xtreamUser: EditText? = null
        var xtreamPassword: EditText? = null
        if (infinityXtreamVisible) {
            fun input(label: String, secret: Boolean = false, url: Boolean = false): EditText = EditText(this).apply {
                id = View.generateViewId()
                hint = label
                contentDescription = label
                isSingleLine = true
                isSaveEnabled = false
                inputType = if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                    else if (url) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                    else InputType.TYPE_CLASS_TEXT
                filters = arrayOf(InputFilter.LengthFilter(if (secret) 256 else 512))
                textDirection = View.TEXT_DIRECTION_LTR
                gravity = Gravity.CENTER_VERTICAL or Gravity.LEFT
                textSize = 17f
                setTextColor(Color.WHITE)
                setHintTextColor(0xFFABA5B8.toInt())
                setPadding(dp(16),0,dp(16),0)
                background = inputBackground(false)
                setOnFocusChangeListener { view, focused -> view.background = inputBackground(focused) }
                panel.addView(this,LinearLayout.LayoutParams(-1,dp(58)).apply { topMargin = dp(8) })
                auxiliaryActions.add(this)
            }
            xtreamHost = input(if (arabic) "عنوان السيرفر (HTTPS)" else "Server URL (HTTPS)",url = true)
            xtreamUser = input(if (arabic) "اسم المستخدم" else "Username")
            xtreamPassword = input(if (arabic) "كلمة المرور" else "Password",secret = true)
        } else panel.addView(codeInput, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(if (isTv) 75 else 68)))

        submitButton = Button(this).apply {
            id = View.generateViewId()
            text = if (infinity) { if (arabic) "تسجيل الدخول" else "Sign in" }
                else if (arabic) "تفعيل اشتراك BLOFY" else "Activate BLOFY subscription"
            isAllCaps = false
            textSize = if (isTv) 20f else 18f
            typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
            setTextColor(if (infinity) Color.WHITE else 0xFF052933.toInt())
            background = BlofyTvDesign.primaryButton(dp(16).toFloat(), false)
            stateListAnimator = null
            isFocusable = true
            setOnFocusChangeListener { v, focused ->
                v.background = BlofyTvDesign.primaryButton(dp(16).toFloat(), focused)
                v.animate().cancel()
                v.animate().scaleX(if (focused) 1.023f else 1f)
                    .scaleY(if (focused) 1.023f else 1f)
                    .setDuration(95L).start()
            }
            setOnClickListener {
                if (infinityXtreamVisible) {
                    val host = xtreamHost ?: return@setOnClickListener
                    val user = xtreamUser ?: return@setOnClickListener
                    val pass = xtreamPassword ?: return@setOnClickListener
                    connectXtream(host,user,pass)
                } else activate()
            }
        }
        panel.addView(submitButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(64)).apply { topMargin = dp(17) })

        statusText = TextView(this).apply {
            text = getString(R.string.stream_ui_subscription_notice)
            textSize = 13.5f
            setTextColor(BlofyTvDesign.TextMuted)
            typeface = BlofyTvDesign.preferredTypeface(this)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(19), dp(8), dp(7))
        }
        panel.addView(statusText)
        panel.addView(TextView(this).apply {
            text = getString(R.string.stream_ui_secure_notice)
            textSize = 11.5f
            setTextColor(BlofyTvDesign.PurpleSoft)
            typeface = BlofyTvDesign.preferredTypeface(this)
            gravity = Gravity.CENTER
        })

        // Language is reachable before entering a code, including on a TV remote.
        val languageButton = Button(this).apply {
            id = View.generateViewId()
            text = getString(R.string.stream_ui_language) + "  •  " +
                (if (ConfigurationCompat.getLocales(resources.configuration)[0]?.language == "ar") "العربية" else "English")
            isAllCaps = false
            textSize = if (isTv) 16f else 14f
            typeface = BlofyTvDesign.preferredTypeface(this)
            setTextColor(BlofyTvDesign.TextPrimary)
            backgroundTintList = null
            background = BlofyTvDesign.secondaryButton(dp(14).toFloat())
            stateListAnimator = null
            isFocusable = true
            setOnFocusChangeListener { view, focused ->
                view.background = BlofyTvDesign.secondaryButton(dp(14).toFloat(), focused)
            }
            setOnClickListener { chooseStreamLanguage() }
        }
        auxiliaryActions.add(languageButton)
        panel.addView(languageButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(if (isTv) 50 else 46)).apply {
                topMargin = dp(18)
            })
        val m3uButton = Button(this).apply {
            id = View.generateViewId()
            text = getString(R.string.m3u_sign_in)
            isAllCaps = false
            textSize = if (isTv) 16f else 14f
            typeface = BlofyTvDesign.preferredTypeface(this)
            setTextColor(BlofyTvDesign.TextPrimary)
            backgroundTintList = null
            background = BlofyTvDesign.secondaryButton(dp(14).toFloat())
            stateListAnimator = null
            isFocusable = true
            setOnFocusChangeListener { view, focused ->
                view.background = BlofyTvDesign.secondaryButton(dp(14).toFloat(), focused)
            }
            setOnClickListener {
                if (!busy && tv.blofy.player.core.identity.LocalM3uSession.canSelect(this@CodeOnlyLoginActivity)) {
                    startActivity(Intent(this@CodeOnlyLoginActivity, tv.blofy.player.ui.playlist.PlaylistActivity::class.java)
                        .putExtra(tv.blofy.player.ui.playlist.PlaylistActivity.EXTRA_DIRECT_FORM, true)
                        .putExtra(tv.blofy.player.ui.playlist.PlaylistActivity.EXTRA_M3U, true))
                }
            }
        }
        if (!infinity) {
            auxiliaryActions.add(m3uButton)
            panel.addView(m3uButton, LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(8) })
        }
        if(!infinity && NativeExternalCatalogSession.qaEnabled(this)) panel.addView(Button(this).apply {
            text="Xtream Codes"
            auxiliaryActions.add(this)
            tv.blofy.player.ui.common.ContentScreenStyle.styleAction(this,false)
            setOnClickListener { if(!busy && !StreamCodeSession.isClaimed(this@CodeOnlyLoginActivity)) openXtreamForm() }
        },LinearLayout.LayoutParams(-1,dp(46)).apply { topMargin=dp(8) })
        if(SavedStreamPlaylists.hasSaved(this)) panel.addView(Button(this).apply {
            text=if(ConfigurationCompat.getLocales(resources.configuration)[0]?.language=="ar") "قوائم الاشتراكات المحفوظة" else "Saved playlists"
            auxiliaryActions.add(this)
            tv.blofy.player.ui.common.ContentScreenStyle.styleAction(this,false)
            setOnClickListener { if(!busy) SavedPlaylistPicker.show(this@CodeOnlyLoginActivity,allowAdd=false) }
        },LinearLayout.LayoutParams(-1,dp(46)).apply { topMargin=dp(8) })
        submitButton.nextFocusDownId = languageButton.id
        languageButton.nextFocusUpId = submitButton.id
        if (!infinity) {
            languageButton.nextFocusDownId = m3uButton.id
            m3uButton.nextFocusUpId = languageButton.id
        }

        codeInput.nextFocusDownId = submitButton.id
        submitButton.nextFocusUpId = xtreamPassword?.id ?: codeInput.id
        xtreamPassword?.apply {
            nextFocusDownId = submitButton.id
            imeOptions = EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) { submitButton.performClick(); true } else false
            }
        }
        codeInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submitButton.performClick(); true
            } else false
        }
        setContentView(scroll)
        if (infinityXtreamVisible) xtreamHost?.requestFocus()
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
        if (busy || isFinishing || isDestroyed) return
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
        val infinity = tv.blofy.player.BuildConfig.INFINITY_REBUILD
        setColor(if (infinity) 0xFF0D0B14.toInt() else 0xFF0A2633.toInt())
        cornerRadius = dp(16).toFloat()
        setStroke(dp(if (focused) { if (infinity) 3 else 2 } else 1),
            if (focused) { if (infinity) 0xFFB985FF.toInt() else BlofyTvDesign.FocusStroke }
            else if (infinity) 0xFF30293D.toInt() else 0xFF376671.toInt())
    }

    private fun focusFirst() {
        // Start on the single code field on both TV and mobile.
        codeInput.requestFocus()
    }

    private fun setBusy(working: Boolean) {
        busy = working
        infinityBack.isEnabled = infinityXtreamVisible && !working
        codeInput.isEnabled = !working
        submitButton.isEnabled = !working
        auxiliaryActions.forEach { it.isEnabled = !working }
    }

    private fun openXtreamForm() {
        if (busy || isFinishing || isDestroyed) return
        if (tv.blofy.player.BuildConfig.INFINITY_REBUILD) {
            if (NativeExternalCatalogSession.qaEnabled(this) && !StreamCodeSession.isClaimed(this)) buildPremiumScreen(true)
            return
        }
        val ar=ConfigurationCompat.getLocales(resources.configuration)[0]?.language=="ar"
        val form=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(8))
        }
        fun input(label:String,secret:Boolean=false)=EditText(this).apply {
            hint=label;isSingleLine=true;isSaveEnabled=false
            filters=arrayOf(InputFilter.LengthFilter(if(secret)256 else 512))
            inputType=if(secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                else InputType.TYPE_CLASS_TEXT
            form.addView(this,LinearLayout.LayoutParams(-1,-2))
        }
        val host=input(if(ar) "رابط السيرفر (HTTPS)" else "Server URL (HTTPS)")
        val username=input(if(ar) "اسم المستخدم" else "Username")
        val password=input(if(ar) "كلمة المرور" else "Password",true)
        val dialog=androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Xtream Codes").setView(form)
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(if(ar) "اتصال" else "Connect",null).create()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            connectXtream(host, username, password) { dialog.dismiss() }
        }
    }

    private fun connectXtream(host: EditText, username: EditText, password: EditText, accepted: () -> Unit = {}) {
            if (busy || isFinishing || isDestroyed || !NativeExternalCatalogSession.qaEnabled(this) ||
                StreamCodeSession.isClaimed(this)) return
            val ar=ConfigurationCompat.getLocales(resources.configuration)[0]?.language=="ar"
            val raw=host.text.toString().trim()
            val url=tv.blofy.player.core.identity.ExternalStreamConnectClient.parseHost(raw)
            val user=username.text.toString().trim()
            val pass=password.text.toString()
            if(url==null || url.scheme!="https" || user.length !in 1..256 || pass.length !in 1..256 ||
                (user+pass).any { it.code<32 || it.code==127 }) {
                host.error=if(ar) "تحقق من الرابط الآمن وبيانات الدخول" else "Check HTTPS URL and credentials"
                return
            }
            password.text?.clear();username.text?.clear();accepted()
            setBusy(true)
            statusText.text=if(ar) "جاري الاتصال بالقائمة…" else "Connecting playlist…"
            lifecycleScope.launch {
                try {
                    if(NativeExternalCatalogSession.hasStaged(applicationContext))
                        NativeExternalCatalogSession.park(applicationContext)
                    val prepared=NativeExternalCatalogSession.prepare(applicationContext,
                        UnifiedStreamCodeClient.Result.External(tv.blofy.player.core.identity.ExternalStreamConnectClient.Credentials(url,user,pass))) { p ->
                        withContext(Dispatchers.Main.immediate) { showCatalogProgress(p) }
                    }
                    NativeExternalCatalogSession.activatePrepared(applicationContext,prepared)
                    openNativeHome()
                } catch(c:CancellationException){throw c}
                catch(_:Exception){
                    statusText.text=if(ar) "تعذر الاتصال. تحقق من البيانات أو اختر قائمة محفوظة." else "Could not connect. Check credentials or choose a saved playlist."
                } finally { setBusy(false) }
            }
    }

    private fun activate() {
        if (busy) return
        val raw = codeInput.text.toString()
        if(StreamCodeSession.isClaimed(this)) {
            restoreSession()
            return
        }
        if (raw.isBlank() && !StreamCodeSession.isClaimed(this) &&
            NativeExternalCatalogSession.hasStaged(this)) {
            restoreNativeExternal()
            return
        }
        val code = if (NativeExternalCatalogSession.qaEnabled(this))
            UnifiedStreamCodeClient.normalize(raw).orEmpty()
        else StreamCodeClient.normalizeCode(raw)
        if (SavedStreamPlaylists.hasParkedPaid(this) && !code.startsWith("BC-") && code.isNotEmpty()) {
            statusText.text=if(ConfigurationCompat.getLocales(resources.configuration)[0]?.language=="ar")
                "اشتراك BLOFY محفوظ بالفعل. اختره من القوائم المحفوظة أو أضف Xtream أو M3U."
                else "A BLOFY subscription is already saved. Select it or add Xtream or M3U."
            return
        }
        if (code.isEmpty()) {
            statusText.text = getString(R.string.stream_ui_code_length)
            codeInput.requestFocus()
            return
        }
        setBusy(true)
        importPercent = 0
        importStage = null
        importItems = 0
        statusText.text = getString(R.string.stream_ui_activating)
        lifecycleScope.launch {
            try {
                // Generate the installation binding BEFORE redeeming, allowing
                // the exact same code to retry if its first response was lost.
                val binding = withContext(Dispatchers.IO) { StreamCodeSession.installationKey(applicationContext) }
                val result = if (NativeExternalCatalogSession.qaEnabled(applicationContext)) {
                    when (val unified = UnifiedStreamCodeClient.redeem(code, binding,
                        syntheticLab = packageName == "tv.blofy.player.v2.stream.qa")) {
                        is UnifiedStreamCodeClient.Result.Paid -> unified.session
                        is UnifiedStreamCodeClient.Result.External -> {
                            // Keep the typed code until the encrypted profile is
                            // durably saved. A Keystore failure must not lose it.
                            val prepared = NativeExternalCatalogSession.prepare(applicationContext, unified,
                                onSaved = { withContext(Dispatchers.Main.immediate) { codeInput.text?.clear() } }) { p ->
                                withContext(Dispatchers.Main.immediate) {
                                    showCatalogProgress(p)
                                }
                            }
                            NativeExternalCatalogSession.activatePrepared(applicationContext,prepared)
                            openNativeHome()
                            return@launch
                        }
                    }
                } else StreamCodeClient.redeem(code, binding)
                // Keep the typed code and existing library intact until the
                // freshly issued bearer is positively verified.
                when (StreamCodeClient.verifyFreshSession(result.accessToken)) {
                    true -> Unit
                    false -> error("BLOFY_SESSION_NOT_CONFIRMED")
                    null -> error("BLOFY_SESSION_CHECK_UNAVAILABLE")
                }
                check(!SavedStreamPlaylists.hasParkedPaid(applicationContext)) { "Saved paid playlist must be restored, not overwritten" }
                if (NativeExternalCatalogSession.hasStaged(applicationContext))
                    NativeExternalCatalogSession.park(applicationContext)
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
                    message == "BLOFY_SESSION_NOT_CONFIRMED" ->
                        getString(R.string.stream_ui_subscription_inactive)
                    message == "BLOFY_SESSION_CHECK_UNAVAILABLE" ->
                        getString(R.string.stream_ui_check_retry)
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
                if (codeInput.text.isNullOrBlank() && NativeExternalCatalogSession.hasStaged(this@CodeOnlyLoginActivity)) {
                    showResumeAction()
                } else codeInput.requestFocus()
            }
        }
    }

    private fun showResumeAction() {
        val arabic = ConfigurationCompat.getLocales(resources.configuration)[0]?.language == "ar"
        statusText.text = if (arabic)
            "تم حفظ الاشتراك. اضغط استكمال لإعادة المحاولة دون كود جديد."
            else "Subscription saved. Press Continue to retry without a new code."
        submitButton.text = if (arabic) "استكمال التفعيل" else "Continue activation"
        submitButton.requestFocus()
    }

    private fun openNativeHome() {
        codeInput.text?.clear()
        statusText.text = getString(R.string.stream_ui_activated)
        startActivity(Intent(this, HomeActivity::class.java))
        finish()
    }

    private fun restoreNativeExternal() {
        if (busy) return
        setBusy(true)
        importPercent = 0
        importStage = null
        importItems = 0
        statusText.text = getString(R.string.stream_ui_restoring)
        lifecycleScope.launch {
            try {
                val prepared = NativeExternalCatalogSession.resume(applicationContext) { p ->
                    withContext(Dispatchers.Main.immediate) {
                        showCatalogProgress(p)
                    }
                }
                if (prepared != null) {
                    NativeExternalCatalogSession.activatePrepared(applicationContext,prepared)
                    openNativeHome()
                    return@launch
                }
                statusText.text = getString(R.string.stream_ui_restore_failed)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                statusText.text = getString(R.string.stream_ui_restore_failed)
            }
            setBusy(false)
            if (NativeExternalCatalogSession.hasStaged(this@CodeOnlyLoginActivity)) showResumeAction()
            else codeInput.requestFocus()
        }
    }

    private fun restoreSession() {
        if (busy) return
        setBusy(true)
        statusText.text = getString(R.string.stream_ui_restoring)
        lifecycleScope.launch {
            try {
                val (saved,token)=withContext(Dispatchers.IO) {
                    BlofyDatabase.get(applicationContext).dao().provider(StreamCodeSession.providerId) to
                        StreamCodeSession.token(applicationContext)
                }
                if (saved == null || token == null) {
                    // A temporarily unavailable database/Keystore must not erase
                    // an existing encrypted subscription. Only authoritative denial may clear it.
                    statusText.text = getString(R.string.stream_ui_restore_failed)
                } else when (StreamCodeClient.verifySession(token)) {
                    true -> {
                        val dao=BlofyDatabase.get(applicationContext).dao()
                        withContext(Dispatchers.IO) {
                            dao.activateExistingProvider(StreamCodeSession.providerId)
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
                        withContext(Dispatchers.IO) { StreamCodeSession.clearClaim(applicationContext) }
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
                if (!isFinishing) {
                    if(StreamCodeSession.isClaimed(applicationContext)) {
                        val ar=ConfigurationCompat.getLocales(resources.configuration)[0]?.language=="ar"
                        submitButton.text=if(ar) "إعادة التحقق من الاشتراك" else "Retry subscription check"
                        submitButton.requestFocus()
                    } else focusFirst()
                }
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
