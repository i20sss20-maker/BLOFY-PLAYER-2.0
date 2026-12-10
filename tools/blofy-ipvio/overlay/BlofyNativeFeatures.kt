package com.ipvio.stream

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Native integration seam. No connection is enabled in the visual preview.
 * An activation adapter must fully support the paid bearer catalog as well as
 * external playlists before it is installed. Never redeem a paid code as M3U.
 */
internal object BlofyNativeBridge {
    interface Adapter {
        suspend fun activateAndLoad(context: Context, normalizedCode: String): Boolean
        suspend fun ask(context: Context, question: String, language: String): Answer
        /** Implement only after the account adapter has validated and loaded the selected subscription. */
        fun session(context: Context): Session? = null
    }
    sealed interface Session {
        // Not a data class: never include the bearer in generated toString().
        class Paid(val bearer: String) : Session
        class External(val localAccountId: String) : Session
    }
    /** Use only a completed, currently selected, external playlist. The hash
     * is local session identity only; never send playlist URLs or credentials
     * to AI. Paid accounts never fall back to the anonymous endpoint. */
    fun activeSession(context:Context):Session? {
        if(!BlofyCentralServices.AI_ENABLED||DemoMode.active||PlaylistStore.loading||AppNav.playing)return null
        val a=adapter
        if(a!=null)return a.session(context)
        val saved=PlaylistStore.savedUrl(context)?:return null
        if(PlaylistStore.shownUrl!=saved||PlaylistStore.channels.isEmpty())return null
        if(!(saved.startsWith("https://",true)||saved.startsWith("http://",true)||saved.startsWith("file:///")))return null
        val h=java.security.MessageDigest.getInstance("SHA-256").digest(
            ("blofy-external-v1:"+Profiles.active+":"+saved).toByteArray(Charsets.UTF_8))
        val localId=h.joinToString(""){"%02x".format(java.util.Locale.ROOT,it.toInt() and 255)}
        return Session.External(localId)
    }
    private fun same(before:Session,after:Session?):Boolean=when(before){
        is Session.Paid -> after is Session.Paid && before.bearer==after.bearer
        is Session.External -> after is Session.External && before.localAccountId==after.localAccountId
    }
    suspend fun ask(context:Context,question:String,language:String):Answer?{
        val session=activeSession(context)?:return null
        val result=when(session){
            is Session.Paid -> BlofyCentralServices.ask(question,language,session.bearer,false)
            is Session.External -> BlofyCentralServices.ask(question,language,null,true)
        }
        return result.takeIf{same(session,activeSession(context))}
    }
    private data class TranslationHit(val until:Long,val value:BlofyCentralServices.Translation)
    private val translations=object:LinkedHashMap<String,TranslationHit>(16,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,TranslationHit>?)=size>64
    }
    private fun translationKey(session:Session,title:String,overview:String):String{
        val scope=when(session){is Session.Paid->"paid:"+session.bearer;is Session.External->"external:"+session.localAccountId}
        val digest=java.security.MessageDigest.getInstance("SHA-256")
        for(part in listOf(scope,title,overview)){
            val bytes=part.toByteArray(Charsets.UTF_8)
            digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.size).array())
            digest.update(bytes)
        }
        return digest.digest().joinToString(""){"%02x".format(java.util.Locale.ROOT,it.toInt() and 255)}
    }
    fun cachedTranslation(context:Context,title:String,overview:String):BlofyCentralServices.Translation?{
        val session=activeSession(context)?:return null
        val key=translationKey(session,title,overview)
        return synchronized(translations){translations[key]?.takeIf{it.until>android.os.SystemClock.elapsedRealtime()}?.value}
    }
    suspend fun translate(context:Context,title:String,overview:String):BlofyCentralServices.Translation?{
        val session=activeSession(context)?:return null
        val key=translationKey(session,title,overview)
        synchronized(translations){translations[key]?.takeIf{it.until>android.os.SystemClock.elapsedRealtime()}?.let{return it.value}}
        val result=when(session){
            is Session.Paid -> BlofyCentralServices.translate(title,overview,session.bearer,false)
            is Session.External -> BlofyCentralServices.translate(title,overview,null,true)
        }?.takeIf{same(session,activeSession(context))}?:return null
        synchronized(translations){translations[key]=TranslationHit(android.os.SystemClock.elapsedRealtime()+300_000L,result)}
        return result
    }
    data class Answer(val reply: String, val titles: List<String>)
    @Volatile var adapter: Adapter? = null
}

internal object BlofyCodeInput {
    fun normalize(raw: String): String? {
        if (raw.length > 64) return null
        val value = raw.trim()
        if (value.startsWith("BC-"))
            return value.takeIf { it.matches(Regex("BC-[A-Za-z0-9_-]{24}")) }
        val converted = buildString {
            for (ch in value) append(when (ch) {
                in '٠'..'٩' -> ('0'.code + ch.code - '٠'.code).toChar()
                in '۰'..'۹' -> ('0'.code + ch.code - '۰'.code).toChar()
                else -> ch
            })
        }.uppercase().replace(Regex("[\\s-]+"), "")
        return converted.takeIf { it.matches(Regex("[0-9]{8,12}|[A-F0-9]{24}")) }
    }
}

private fun btext(ar: String, en: String): String = if (Lang.code() == "ar") ar else en

@Composable
private fun BlofyNativeDialog(title: String, onClose: () -> Unit, body: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.widthIn(max = 650.dp).fillMaxWidth(.90f).heightIn(max = 620.dp)
                .background(Surf, RoundedCornerShape(DS.RadiusPanel))
                .verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(title, color = Color.White, fontSize = DS.TextSection, fontWeight = FontWeight.Bold, raw = true)
            body()
        }
    }
}

@Composable
internal fun BlofyCodeDialog(onClose: () -> Unit, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    BlofyNativeDialog(btext("الدخول بكود BLOFY","BLOFY code sign-in"), { if (!busy) onClose() }) {
        Text(btext("أدخل كود اشتراكك الحالي. لن يتم إنشاء اشتراك جديد.","Enter your existing subscription code."), color = Muted, fontSize = DS.TextBody, raw = true)
        Field(code, { code = it.take(64); error = "" }, btext("كود الاشتراك","Subscription code"), password = true)
        if (BlofyNativeBridge.adapter == null) Text(btext("الربط غير مفعّل في نسخة معاينة التصميم.","Service connection is disabled in this design preview."), color = Accent2, fontSize = DS.TextHint, raw = true)
        if (error.isNotEmpty()) Text(error, color = DS.Error, fontSize = DS.TextHint, raw = true)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FocusButton(if (busy) btext("جاري التفعيل…","Activating…") else btext("دخول","Sign in"), Modifier.focusRequester(first), primary = true) {
                if (!busy) {
                    val clean = BlofyCodeInput.normalize(code)
                    val adapter = BlofyNativeBridge.adapter
                    if (clean == null) error = btext("تأكد من صحة الكود.","Check your code.")
                    else if (adapter == null) error = btext("لم يتم تفعيل الاتصال بالسيرفر بعد.","Server connection is not enabled.")
                    else {
                        busy = true
                        scope.launch {
                            try {
                                if (adapter.activateAndLoad(ctx, clean)) { code = ""; onClose(); onDone() }
                                else error = btext("تعذر تحميل الاشتراك.","Could not load subscription.")
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { error = btext("تعذر الاتصال بخدمة التفعيل.","Could not reach activation service.") }
                            finally { busy = false }
                        }
                    }
                }
            }
            FocusButton(btext("رجوع","Back")) { if (!busy) onClose() }
        }
    }
}

@Composable
internal fun BlofyAiDialog(onClose: () -> Unit, onLocalSearch: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var question by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf<BlofyNativeBridge.Answer?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    BlofyNativeDialog("BLOFY AI", onClose) {
        Text(btext("اسأل عن فيلم أو مسلسل أو ممثل.","Ask about a movie, series or actor."), color = Muted, fontSize = DS.TextBody, raw = true)
        Field(question, { question = it.take(160); error = "" }, btext("اكتب سؤالك","Your question"))
        if (BlofyNativeBridge.activeSession(ctx) == null) Text(btext("الذكاء الاصطناعي يحتاج مكتبة اشتراك جاهزة؛ البحث المحلي متاح.","AI needs a loaded subscription; local search remains available."), color = Accent2, fontSize = DS.TextHint, raw = true)
        if (error.isNotEmpty()) Text(error, color = DS.Error, fontSize = DS.TextHint, raw = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FocusButton(if (busy) btext("جاري البحث…","Searching…") else btext("إرسال","Send"), Modifier.focusRequester(first), primary = true, compact = true) {
                if (!busy) {
                    val q = question.trim()
                    if (q.length < 3) error = btext("اكتب سؤالاً أطول.","Enter a longer question.")
                    else if (BlofyNativeBridge.activeSession(ctx)==null) error = btext("حمّل مكتبة اشتراكك أولاً.","Load your subscription first.")
                    else {
                        busy = true
                        scope.launch {
                            try {
                                answer=BlofyNativeBridge.ask(ctx,q,Lang.code())
                                if(answer==null)error=btext("خدمة AI غير متاحة الآن. يمكنك البحث محليًا.","AI unavailable now; try local search.")
                            }
                            catch (e: CancellationException) { throw e }
                            catch (_: Exception) { error = btext("تعذر الاتصال بخدمة AI.","AI service unavailable.") }
                            finally { busy = false }
                        }
                    }
                }
            }
            FocusButton(btext("بحث محلي","Local search"), compact = true) {
                if (question.isNotBlank()) { onLocalSearch(question.trim().take(60)); onClose() }
            }
            FocusButton(btext("رجوع","Back"), compact = true) { onClose() }
        }
        answer?.let { result ->
            Text(result.reply, color = Color.White, fontSize = DS.TextBody, raw = true)
            result.titles.take(12).forEach { title ->
                ListButton(title, Modifier.fillMaxWidth()) { onLocalSearch(title.take(60)); onClose() }
            }
        }
    }
}
