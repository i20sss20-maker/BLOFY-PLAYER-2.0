package com.ipvio.stream

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Native secure identity store. The persisted field names and cipher format
 * are compatibility contracts, not a dependency on the previous application.
 * Existing state is readable only under the original Android application ID,
 * signing identity and Android user. Never copy private data across packages. */
internal object BlofyDeviceIdentity {
    private const val PREFS="blofy_stream_code_session"
    private const val INSTALL="code_installation_key"
    private const val ACTIVE="encrypted_bearer"
    private const val ALIAS="blofy-stream-app-access-v1"
    private val format=Regex("v1\\.[0-9a-f-]{36}\\.[A-Za-z0-9_-]{43}")
    private val provider=UUID.nameUUIDFromBytes("blofy-stream-code-provider-v1".toByteArray(Charsets.UTF_8)).toString()
    private fun prefs(c:Context)=c.applicationContext.getSharedPreferences(PREFS,Context.MODE_PRIVATE)
    sealed interface Local {
        object Missing:Local
        object Locked:Local
        class Saved(val bearer:String):Local
    }
    @Synchronized fun installation(c:Context):String {
        val p=prefs(c)
        if(p.contains(INSTALL)){
            val k=p.getString(INSTALL,null)
            check(k!=null&&k.matches(Regex("[a-f0-9]{64}"))){"Existing identity unavailable"}
            return k
        }
        // A saved or parked account without its identity must not generate
        // a different binding and silently consume a customer's code.
        check(!p.contains(ACTIVE)&&!p.contains("parked_bearer_v1")&&!p.contains("provider_id"))
        val bytes=ByteArray(32).also{SecureRandom().nextBytes(it)}
        val key=bytes.joinToString(""){"%02x".format(java.util.Locale.ROOT,it.toInt() and 255)}
        check(p.edit().putString(INSTALL,key).commit())
        return key
    }
    private fun key(create:Boolean):SecretKey {
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        val old=ks.getKey(ALIAS,null)
        if(old!=null)return old as SecretKey
        check(create){"Existing encryption key unavailable"}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{
            init(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }
    @Synchronized fun read(c:Context):Local {
        val p=prefs(c)
        if(!p.contains(ACTIVE))return if(p.contains("provider_id"))Local.Locked else Local.Missing
        return try{
            val encoded=checkNotNull(p.getString(ACTIVE,null))
            require(encoded.length<=1024)
            val bytes=Base64.decode(encoded,Base64.NO_WRAP)
            require(bytes.size in 29..512)
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE,key(false),GCMParameterSpec(128,bytes.copyOfRange(0,12)))
            val token=String(cipher.doFinal(bytes.copyOfRange(12,bytes.size)),Charsets.UTF_8)
            require(format.matches(token))
            Local.Saved(token)
        }catch(_:Exception){Local.Locked}
    }
    /** Accept the persisted epoch from the original contract. No grace period
     * for locally expired sessions; the server remains authoritative online. */
    fun isWithinLocalValidity(c:Context):Boolean = try {
        val p=prefs(c)
        val start=p.getLong("activated_at",0L)
        val end=p.getLong("expires_at",0L)
        val now=System.currentTimeMillis()
        // Original server uses epoch timestamps; refuse mixed units or invalid values.
        when {
            start in 1_500_000_000L..4_102_444_800L && end in 1_500_000_000L..4_102_444_800L ->
                start<end && now/1000L in start until end
            start>=1_500_000_000_000L && end>=1_500_000_000_000L ->
                start<end && now in start until end
            else -> false
        }
    } catch (_:Exception){false}
    /** Save only after confirmed activation. Do not overwrite an existing
     * different account; switching/parking is a separate owner action. */
    @Synchronized fun save(c:Context,session:BlofyActivationTransport.Redeemed.Paid) {
        require(format.matches(session.bearer)&&session.activated>0&&session.expires>session.activated)
        when(val existing=read(c)){
            Local.Locked -> error("Existing session cannot be opened")
            is Local.Saved -> check(existing.bearer==session.bearer){"Existing account must be retained"}
            Local.Missing -> check(!prefs(c).contains("parked_bearer_v1")){"Parked account must be retained"}
        }
        installation(c)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key(true))
        require(cipher.iv.size==12)
        val sealed=Base64.encodeToString(cipher.iv+cipher.doFinal(session.bearer.toByteArray(Charsets.UTF_8)),Base64.NO_WRAP)
        check(prefs(c).edit().putString(ACTIVE,sealed).putString("provider_id",provider)
            .putLong("activated_at",session.activated).putLong("expires_at",session.expires).commit())
    }
}
