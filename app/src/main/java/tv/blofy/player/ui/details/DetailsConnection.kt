package tv.blofy.player.ui.details

import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tv.blofy.player.BuildConfig
import tv.blofy.player.core.identity.PortalPlaylistClient
import tv.blofy.player.data.local.BlofyDatabase
import tv.blofy.player.data.local.ProviderEntity

/** Read-only details can render local data after ContentAccessGate authorizes the title.
 * Network actions still require the original subscriber connection validation. */
internal object DetailsConnection {
    suspend fun resolve(activity: AppCompatActivity, providerId: String, notify: Boolean = false): ProviderEntity? {
        val result = try {
            withTimeoutOrNull(12000L) {
                withContext(Dispatchers.IO) {
                    val app=activity.applicationContext
                    val dao=BlofyDatabase.get(app).dao()
                    val local=dao.provider(providerId)
                    // Native STREAM routes authenticate on the actual media request.
                    // Do not wait for legacy portal migration or unrelated catalog refresh.
                    if(BuildConfig.CODE_ONLY_LOGIN && local!=null && dao.activeProviderId()==providerId) {
                        when {
                            providerId==tv.blofy.player.core.identity.StreamCodeSession.providerId &&
                                local.baseUrl.trimEnd('/')==tv.blofy.player.core.identity.StreamCodeSession.HOST &&
                                tv.blofy.player.core.identity.StreamCodeSession.isClaimed(app) &&
                                tv.blofy.player.core.identity.StreamCodeSession.token(app)!=null -> local
                            tv.blofy.player.core.identity.NativeExternalCatalogSession.activeId(app)==providerId -> local
                            tv.blofy.player.core.identity.LocalM3uSession.matches(local) &&
                                tv.blofy.player.core.identity.LocalM3uSession.canSelect(app) -> local
                            else -> PortalPlaylistClient.ensureSubscriberConnection(app,BuildConfig.ACTIVATION_BASE_URL,dao,providerId)
                        }
                    } else PortalPlaylistClient.ensureSubscriberConnection(app,BuildConfig.ACTIVATION_BASE_URL,dao,providerId)
                }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
        if (result == null && notify && !activity.isFinishing && !activity.isDestroyed) {
            val ar = androidx.core.os.ConfigurationCompat.getLocales(activity.resources.configuration).get(0)?.language=="ar"
            Toast.makeText(activity,if(ar) "تعذر الاتصال بالاشتراك. حاول مرة أخرى دون الخروج من التفاصيل."
                else "Could not connect to the subscription. Retry without leaving details.",Toast.LENGTH_LONG).show()
        }
        return result?.takeUnless { activity.isFinishing || activity.isDestroyed }
    }
}
