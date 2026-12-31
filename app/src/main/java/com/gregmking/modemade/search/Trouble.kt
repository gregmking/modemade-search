package com.gregmking.modemade.search

import java.io.IOException
import java.io.InterruptedIOException

/** Why a question got no answer, or only part of one. */
enum class Trouble {
    Offline, Key, Credit, Busy, Service,
    /** It won't answer this question. */
    Declined,
    /** It couldn't do anything with what went along. */
    Unread,
    /** The key works, but its account doesn't let it search the web. */
    NoSearch;

    companion object {
        fun of(e: IOException): Trouble = when (e) {
            is Refused -> e.trouble
            // It was reached, and took too long.
            is InterruptedIOException -> Service
            else -> Offline
        }
    }
}
