package tv.blofy.player.ui.guide

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tv.blofy.player.core.profile.ProfileStore
import tv.blofy.player.data.metadata.UniversalMetadataClient
import tv.blofy.player.data.local.BlofyDatabase
import tv.blofy.player.data.local.InfinitySportsProgram
import tv.blofy.player.ui.common.BlofyTvDesign
import tv.blofy.player.ui.common.StreamAppearance
import java.text.DateFormat
import java.util.Date

/** Local subscription guide and separately attributed external football results. */
class InfinitySportsActivity : AppCompatActivity() {
    private lateinit var rows: LinearLayout
    private var refresh: Job? = null
    private var resultsJob: Job? = null
    private var navigation: Job? = null
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun t(ar:String,en:String) = if (resources.configuration.layoutDirection==View.LAYOUT_DIRECTION_RTL) ar else en
    private fun label(value:String,size:Float,bold:Boolean=false) = TextView(this).apply {
        text=value; textSize=size; typeface=BlofyTvDesign.preferredTypeface(this,bold)
        setTextColor(if(bold) BlofyTvDesign.TextPrimary else BlofyTvDesign.TextSecondary)
        gravity=Gravity.START; setPadding(dp(10),dp(7),dp(10),dp(7))
    }
    private fun button(value:String,action:()->Unit)=Button(this).apply {
        text=value; isAllCaps=false; textSize=16f
        setTextColor(BlofyTvDesign.TextPrimary)
        BlofyTvDesign.installTvFocus(this,16f,1.02f,false)
        setOnClickListener { action() }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; layoutDirection=resources.configuration.layoutDirection
            setPadding(dp(28),dp(20),dp(28),dp(20)); background=StreamAppearance.background()
        }
        val header=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        header.addView(button(t("رجوع","Back")){finish()},LinearLayout.LayoutParams(-2,dp(52)))
        header.addView(label(t("مركز الرياضة","Sports center"),28f,true),LinearLayout.LayoutParams(0,-2,1f))
        header.addView(button(t("تحديث","Refresh")){load()},LinearLayout.LayoutParams(-2,dp(52)))
        page.addView(header)
        page.addView(label(t("جدول اشتراكك ونتائج كرة القدم من مصدر خارجي عند توفره.",
            "Subscription programming and external football scores when available."),15f))
        rows=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        page.addView(ScrollView(this).apply { addView(rows);isFillViewport=true },LinearLayout.LayoutParams(-1,0,1f))
        setContentView(page)
    }
    override fun onResume(){ super.onResume(); load() }
    override fun onPause(){ refresh?.cancel(); resultsJob?.cancel(); navigation?.cancel(); super.onPause() }

    private fun load(){
        refresh?.cancel()
        resultsJob?.cancel()
        rows.removeAllViews()
        rows.addView(label(t("جاري قراءة دليل البرامج…","Reading programme guide…"),16f))
        refresh=lifecycleScope.launch {
            val result=try {
                withTimeoutOrNull(6_000L){withContext(Dispatchers.IO){
                    val dao=BlofyDatabase.get(applicationContext).dao()
                    val owner=dao.activeProviderId() ?: return@withContext null
                    val profile=ProfileStore.active(applicationContext)
                    if(profile.kids) return@withContext null
                    val categories=dao.categorySnapshot(owner,"live")
                        .filter { !it.hidden && isSportsCategory(it.name) }.sortedBy { it.orderIndex }.take(32)
                    val now=System.currentTimeMillis()
                    val programs=if(categories.isEmpty()) emptyList() else dao.infinitySportsPrograms(owner,categories.map{it.remoteId},now,now+24*60*60_000L)
                    Triple(owner,profile.id,categories to programs)
                }}
            } catch(c:CancellationException){throw c}catch(_:Exception){null}
            rows.removeAllViews()
            if(result==null){rows.addView(label(t("تعذر قراءة دليل الاشتراك","Subscription guide unavailable"),16f));return@launch}
            val (owner,profile,data)=result
            val (categories,programs)=data
            val resultPanel=LinearLayout(this@InfinitySportsActivity).apply { orientation=LinearLayout.VERTICAL }
            rows.addView(resultPanel,LinearLayout.LayoutParams(-1,-2))
            loadResults(resultPanel,owner,profile)
            if(categories.isEmpty()) {
                rows.addView(label(t("لا توجد تصنيفات رياضية معروفة في هذا الاشتراك.","No recognized sports categories in this subscription."),17f))
                return@launch
            }
            rows.addView(label(t("القنوات الرياضية","Sports channels"),20f,true))
            categories.forEach{ category ->
                rows.addView(button(category.name){openGuide(owner,profile,category.remoteId,null)},LinearLayout.LayoutParams(-1,dp(54)).apply{topMargin=dp(5)})
            }
            rows.addView(label(t("البرامج القادمة خلال 24 ساعة","Programmes over the next 24 hours"),20f,true))
            if(programs.isEmpty()) rows.addView(label(t("لا يوجد جدول مخزن. افتح دليل إحدى القنوات لتحديث بياناتها.","No cached schedule. Open a channel guide to refresh its data."),16f))
            programs.forEach { program ->
                val time=DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(program.startMs))
                val card=LinearLayout(this@InfinitySportsActivity).apply{
                    orientation=LinearLayout.VERTICAL; setPadding(dp(6),dp(6),dp(6),dp(6))
                    background=BlofyTvDesign.elevatedSurface(dp(18).toFloat())
                }
                card.addView(button(program.title){showProgram(owner,profile,program)},LinearLayout.LayoutParams(-1,dp(60)))
                card.addView(label(program.channel+" • "+time,15f))
                rows.addView(card,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(10)})
            }
        }
    }
    private fun loadResults(panel:LinearLayout,owner:String,profile:String){
        panel.addView(label(t("نتائج كرة القدم","Football results"),20f,true))
        panel.addView(label(t("جاري جلب النتائج…","Fetching results…"),15f))
        resultsJob=lifecycleScope.launch {
            val result=withTimeoutOrNull(8_000L){UniversalMetadataClient.fetchFootballResults()}
            val allowed=try{withTimeoutOrNull(3_000L){withContext(Dispatchers.IO){
                val current=ProfileStore.active(applicationContext)
                !current.kids && current.id==profile && BlofyDatabase.get(applicationContext).dao().activeProviderId()==owner
            }}==true}catch(c:CancellationException){throw c}catch(_:Exception){false}
            if(!allowed||isFinishing||isDestroyed||panel.parent!=rows)return@launch
            panel.removeAllViews()
            panel.addView(label(t("نتائج كرة القدم","Football results"),20f,true))
            if(result==null){
                panel.addView(label(t("المصدر الخارجي غير متاح حاليًا.","External results are currently unavailable."),15f))
                return@launch
            }
            panel.addView(label("Football-Data.org • "+t("قد تكون النتائج متأخرة","Results may be delayed")+
                if(result.stale) t(" • بيانات مخزنة"," • Cached data") else "",14f))
            result.fetchedAt?.let{panel.addView(label(t("آخر جلب UTC: ","Last fetched UTC: ")+it,13f))}
            if(result.matches.isEmpty())panel.addView(label(t("لا توجد مباريات متاحة من المصدر اليوم.","No matches available from the source today."),15f))
            result.matches.forEach{match->
                val score=if(match.homeScore!=null&&match.awayScore!=null) "${match.homeScore} – ${match.awayScore}" else "—"
                val state=when(match.status){
                    "FINISHED","AWARDED"->t("انتهت","Finished")
                    "IN_PLAY"->t("جارية","In progress")
                    "PAUSED"->t("استراحة","Half-time")
                    "POSTPONED"->t("مؤجلة","Postponed")
                    "CANCELLED"->t("ملغاة","Cancelled")
                    "SUSPENDED"->t("متوقفة","Suspended")
                    else->t("قادمة","Upcoming")
                }
                val localTime=runCatching{DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date.from(java.time.Instant.parse(match.startUtc)))}.getOrDefault(match.startUtc)
                val card=LinearLayout(this@InfinitySportsActivity).apply{
                    orientation=LinearLayout.VERTICAL; background=BlofyTvDesign.elevatedSurface(dp(18).toFloat())
                    setPadding(dp(8),dp(4),dp(8),dp(4))
                }
                card.addView(label(match.home+"  "+score+"  "+match.away,18f,true))
                card.addView(label(listOfNotNull(match.competition,state,localTime).joinToString(" • "),14f))
                panel.addView(card,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(6)})
            }
        }
    }
    private fun showProgram(owner:String,profile:String,program:InfinitySportsProgram){
        val fmt=DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT)
        val details=listOf(program.channel,fmt.format(Date(program.startMs))+" – "+fmt.format(Date(program.endMs)),
            program.description.orEmpty()).filter{it.isNotBlank()}.joinToString("\n\n")
        AlertDialog.Builder(this).setTitle(program.title).setMessage(details)
            .setNegativeButton(t("إغلاق","Close"),null)
            .setPositiveButton(t("دليل القناة","Channel guide")){_,_->openGuide(owner,profile,program.categoryId,program.streamId)}.show()
    }
    private fun openGuide(owner:String,profile:String,category:String?,stream:String?){
        if(navigation?.isActive==true)return
        navigation=lifecycleScope.launch{
            val allowed=try{withTimeoutOrNull(3_000L){withContext(Dispatchers.IO){
                val dao=BlofyDatabase.get(applicationContext).dao()
                val active=ProfileStore.active(applicationContext)
                val categoryOk=category==null || dao.categorySnapshot(owner,"live").any{it.remoteId==category&&!it.hidden}
                val channelOk=stream==null || dao.streamByIdentity(owner,"live",stream)?.let{!it.locked&&it.categoryId==category}==true
                dao.activeProviderId()==owner && active.id==profile && !active.kids && categoryOk && channelOk
            }}==true}catch(c:CancellationException){throw c}catch(_:Exception){false}
            if(allowed&&!isFinishing&&!isDestroyed)startActivity(Intent(this@InfinitySportsActivity,LiveGuideActivity::class.java).apply{
                category?.let{putExtra(LiveGuideActivity.EXTRA_CATEGORY_ID,it)}
                stream?.let{putExtra(LiveGuideActivity.EXTRA_STREAM_ID,it)}
            }) else load()
        }
    }
    companion object {
        internal fun isSportsCategory(name:String):Boolean {
            val normalized=name.lowercase(java.util.Locale.ROOT)
            return Regex("(^|[^a-z])sports?([^a-z]|$)|رياض[ةي]|رياضي|مباريات|be\\s*in\\s*sports?").containsMatchIn(normalized)
        }
    }
}
