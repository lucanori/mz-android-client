package it.mz.client

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import it.mz.client.core.SessionStore
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Session cookie only, encrypted with a device-bound Android Keystore key.
 * No access key, username, HTML, analytics or cloud backup is persisted. */
class EncryptedSessionStore(context: Context): SessionStore {
    private val prefs = context.getSharedPreferences("mz_session", Context.MODE_PRIVATE)
    private val alias = "mz-session-v1"
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true).build())
        }.generateKey()
    }
    override fun read(): String? = synchronized(lock) { readLocked() }
    private fun readLocked(): String? {
        return try {
            val stored = prefs.getString("cookie",null) ?: return null
            val bytes = Base64.decode(stored, Base64.NO_WRAP)
            require(bytes.size > 12)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes.copyOfRange(0,12)))
            String(cipher.doFinal(bytes.copyOfRange(12,bytes.size)), Charsets.UTF_8)
        } catch (_: Exception) { prefs.edit().remove("cookie").apply(); null }
    }
    override fun write(value: String?) { synchronized(lock) { writeLocked(value) } }
    private fun writeLocked(value:String?):Boolean {
        if(value==null) return prefs.edit().remove("cookie").commit()
        return try {
            val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());require(cipher.iv.size==12)
            val encrypted=cipher.iv+cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            prefs.edit().putString("cookie",Base64.encodeToString(encrypted,Base64.NO_WRAP)).commit()
        }catch(_:Exception){false}
    }
    /** A legitimate server renewal may replace exactly the current token.
     * Never write an old worker's token after logout or another login. */
    override fun compareAndSwap(expected:String?,replacement:String?):Boolean=synchronized(lock){
        readLocked()==expected && writeLocked(replacement)
    }
    companion object {private val lock=Any()}
}
