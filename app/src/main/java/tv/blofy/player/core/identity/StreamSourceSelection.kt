package tv.blofy.player.core.identity

import android.content.Context

/** A startup hint, never an authorization token. Home must verify the active Room row. */
object StreamSourceSelection {
    private const val PREFS = "blofy_stream_source_selection"
    private const val EXTERNAL = "external_provider_id"

    internal fun externalId(id: String?, codeId: String): String? =
        id?.takeIf { it.isNotBlank() && it != codeId }

    fun selectedExternal(context: Context): String? =
        externalId(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(EXTERNAL, null), StreamCodeSession.providerId)

    fun rememberCommitted(context: Context, providerId: String) {
        val edit = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        val external = externalId(providerId, StreamCodeSession.providerId)
        if (external == null) edit.remove(EXTERNAL) else edit.putString(EXTERNAL, external)
        check(edit.commit()) { "Could not save source selection" }
    }

    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(EXTERNAL).commit()
    }
}
