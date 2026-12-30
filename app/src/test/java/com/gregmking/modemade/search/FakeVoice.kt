package com.gregmking.modemade.search

import java.util.Locale

/** A voice that a test speaks with. */
internal class FakeVoice : Reader {
    var pieces: List<String>? = null
    lateinit var hearer: Hearer
    override fun read(pieces: List<String>, language: Locale?, hearer: Hearer): AutoCloseable {
        this.pieces = pieces
        this.hearer = hearer
        return AutoCloseable { this.pieces = null }
    }
}
