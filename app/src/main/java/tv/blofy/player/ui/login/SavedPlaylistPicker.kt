package tv.blofy.player.ui.login

import android.content.Intent
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import tv.blofy.player.core.identity.SavedStreamPlaylists
import tv.blofy.player.ui.home.HomeActivity

/** Playlist-style selection. Never display usernames, passwords, tokens or playlist URLs. */
internal object SavedPlaylistPicker {
    fun show(activity:AppCompatActivity,allowAdd:Boolean=true) {
        val app=activity.applicationContext
        val ar=androidx.core.os.ConfigurationCompat.getLocales(activity.resources.configuration).get(0)?.language=="ar"
        fun tr(a:String,e:String)=if(ar)a else e
        fun go(target:Class<*>) {
            activity.startActivity(Intent(activity,target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            activity.finish()
        }
        activity.lifecycleScope.launch {
            val entries=try { SavedStreamPlaylists.list(app) } catch(c:CancellationException){throw c}
            catch(_:Exception){
                if(!activity.isFinishing && !activity.isDestroyed)
                    Toast.makeText(activity,tr("تعذر قراءة الاشتراكات المحفوظة، حاول مرة أخرى","Could not read saved subscriptions; try again"),Toast.LENGTH_LONG).show()
                return@launch
            }
            if(activity.isFinishing || activity.isDestroyed)return@launch
            val labels=entries.map { entry ->
                entry.name+"  •  "+(if(entry.active) tr("متصل الآن","Connected") else tr("محفوظ","Saved"))
            }+(if(allowAdd) listOf(tr("＋ إضافة اشتراك أو قائمة","＋ Add subscription or playlist")) else emptyList())
            AlertDialog.Builder(activity)
                .setTitle(tr("قوائم اشتراكاتي","My playlists"))
                .setItems(labels.toTypedArray()) { _,index ->
                    if(index>=entries.size) {
                        activity.lifecycleScope.launch {
                            try { SavedStreamPlaylists.beginAdd(app);go(CodeOnlyLoginActivity::class.java) }
                            catch(c:CancellationException){throw c}
                            catch(_:Exception){Toast.makeText(activity,tr("تعذر حفظ القائمة الحالية","Could not park the current playlist"),Toast.LENGTH_LONG).show()}
                        }
                    } else {
                        val selected=entries[index]
                        val checking=AlertDialog.Builder(activity).setMessage(tr("جاري التحقق من الاشتراك المحفوظ…","Checking saved subscription…")).setCancelable(false).create()
                        checking.show()
                        activity.lifecycleScope.launch {
                            try {
                                if(SavedStreamPlaylists.select(app,selected)) {
                                    val ready=SavedStreamPlaylists.readyForHome(app,selected.id)
                                    go(if(ready) HomeActivity::class.java else CodeOnlyLoginActivity::class.java)
                                }
                                else Toast.makeText(activity,tr("تعذر التحقق من القائمة. اشتراكك الحالي لم يتغير.","Could not verify the playlist. Current subscription unchanged."),Toast.LENGTH_LONG).show()
                            } catch(c:CancellationException){throw c}
                            catch(_:Exception) {
                                Toast.makeText(activity,tr("تعذر التبديل؛ القوائم المحفوظة لم تُحذف.","Switch failed; saved playlists were not deleted."),Toast.LENGTH_LONG).show()
                                go(CodeOnlyLoginActivity::class.java)
                            } finally { checking.dismiss() }
                        }
                    }
                }.setNegativeButton(tr("إلغاء","Cancel"),null).show()
        }
    }
}
