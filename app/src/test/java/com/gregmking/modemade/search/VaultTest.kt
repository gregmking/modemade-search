package com.gregmking.modemade.search

import java.security.UnrecoverableKeyException
import javax.crypto.KeyGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VaultTest {
    private fun key() = KeyGenerator.getInstance("AES").generateKey()

    @Test fun whatWasKeptIsReadBackOnlyForItsPurpose() {
        val vault = Vault { key() }
        val kept = vault.encrypt("secret".toByteArray(), "a")
        assertEquals("secret", vault.decrypt(kept, "a").decodeToString())
        assertThrows(java.io.IOException::class.java) { vault.decrypt(kept, "b") }
        assertThrows(java.io.IOException::class.java) { vault.decrypt(kept.copyOf(20), "a") }
    }

    @Test fun aDamagedKeyIsReplacedWhenThereIsSomethingNewToKeep() {
        val vault = Vault { fresh -> if (fresh) key() else throw UnrecoverableKeyException() }
        assertThrows(java.io.IOException::class.java) { vault.decrypt(ByteArray(40), "a") }
        assertEquals("secret", vault.decrypt(vault.encrypt("secret".toByteArray(), "a"), "a").decodeToString())
    }
}
