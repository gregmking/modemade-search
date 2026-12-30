package com.gregmking.modemade.search

import java.io.IOException
import java.io.InterruptedIOException

/** Why a question got no answer, or only part of one. */
enum class Trouble {
    Offline, Key, Credit, Busy, Service;

    companion object {
        fun of(e: IOException): Trouble = when {
            e is PerplexityError -> when {
                e.status == 402 || e.kind == Perplexity.NO_CREDIT -> Credit
                e.status == 401 || e.status == 403 -> Key
                e.status == 429 || "rate_limit" in e.kind.orEmpty() -> Busy
                else -> Service
            }
            // It was reached, and took too long.
            e is InterruptedIOException -> Service
            else -> Offline
        }
    }
}
