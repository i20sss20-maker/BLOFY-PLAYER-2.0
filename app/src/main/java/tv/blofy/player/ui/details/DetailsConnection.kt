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
                    PortalPlaylistClient.ensureSubscriberConnection(activity.applicationContext,
                        BuildConfig.ACTIVATION_BASE_URL,BlofyDatabase.get(activity.applicationContext).dao(),providerId)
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
