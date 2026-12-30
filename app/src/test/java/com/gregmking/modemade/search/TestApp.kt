package com.gregmking.modemade.search

import javax.crypto.KeyGenerator
import mockwebserver3.MockWebServer

/** Asks a server on this machine. Robolectric has no Android Keystore, so the same record is made with a key of the test's own. */
internal class TestApp : SearchApp() {
    val server = MockWebServer()
    override val vault = Vault { KeyGenerator.getInstance("AES").generateKey() }
    override val perplexity by lazy { Perplexity(server.url("").toString().trimEnd('/')) }
}
