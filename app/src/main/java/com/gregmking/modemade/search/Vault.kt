package com.gregmking.modemade.search

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.InvalidKeyException
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Authenticated storage. Each record has an independent provider-generated IV and purpose. */
internal class Vault(private val source: (fresh: Boolean) -> SecretKey) {
    private var known: SecretKey? = null

    @Synchronized
    private fun key(fresh: Boolean = false) = known.takeUnless { fresh } ?: source(fresh).also { known = it }

    /** With a new key if the old one is damaged. What that one kept can't be read either way. */
    fun encrypt(value: ByteArray, purpose: String): ByteArray = protect {
        try {
            encrypt(value, purpose, key())
        } catch (_: UnrecoverableKeyException) {
            encrypt(value, purpose, key(fresh = true))
        } catch (_: InvalidKeyException) {
            encrypt(value, purpose, key(fresh = true))
        }
    }

    private fun encrypt(value: ByteArray, purpose: String, key: SecretKey): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        if (cipher.iv.size != 12) throw IOException("Invalid storage IV")
        cipher.updateAAD(purpose.toByteArray())
        return cipher.iv + cipher.doFinal(value)
    }

    fun decrypt(value: ByteArray, purpose: String): ByteArray = protect {
        if (value.size < 28) throw IOException("Truncated record")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, value, 0, 12))
        cipher.updateAAD(purpose.toByteArray())
        cipher.doFinal(value, 12, value.size - 12)
    }

    private inline fun protect(operation: () -> ByteArray): ByteArray = try {
        operation()
    } catch (e: GeneralSecurityException) {
        throw IOException("Private storage unavailable", e)
    } catch (e: java.security.ProviderException) {
        throw IOException("Private storage unavailable", e)
    }

    companion object {
        private const val ALIAS = "ModemadeSearch.private.v1"
        /** With a key that never leaves this phone's hardware. */
        val device = Vault { fresh ->
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (fresh) store.deleteEntry(ALIAS)
            store.getKey(ALIAS, null) as? SecretKey ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).build())
                generateKey()
            }
        }
    }
}
