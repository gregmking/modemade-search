package com.gregmking.modemade.search

import javax.crypto.KeyGenerator
import mockwebserver3.MockWebServer
import org.junit.Assert.assertTrue

/** Asks a server on this machine, whoever is chosen. Robolectric has no Android Keystore, so the same record is made with a key of the test's own. */
internal class TestApp : SearchApp() {
    val server = MockWebServer()
    override val vault = Vault { KeyGenerator.getInstance("AES").generateKey() }
    private val base by lazy { server.url("").toString().trimEnd('/') }
    val claude by lazy { Claude(base) }
    val grok by lazy { Grok(base) }
    val openai by lazy { OpenAI(base) }
    val perplexity by lazy { Perplexity(base) }
    override val providers by lazy { listOf(claude, grok, openai, perplexity) }

    /** Robolectric can't read a PDF. */
    var pages: (ByteArray) -> Pages = { Pages(1, null) }
    override val reader by lazy { AttachmentReader(this) { pages(it) } }
    override val ears = FakeEars()
    override var hasVoiceApp = false
    override val voice = FakeVoice()

    fun connect(provider: Provider = perplexity) = assertTrue(settings.saveKey(provider, "key") && settings.choose(provider))
}
