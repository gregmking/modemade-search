package com.gregmking.modemade.search

import java.io.IOException
import kotlinx.coroutines.flow.Flow

/** Something was said, by the person or by whoever answers. */
data class Said(val byPerson: Boolean, val text: String, val attachments: List<Attachment> = emptyList())

/** How hard to look. Each provider has its own idea of what that takes. */
enum class Effort { First, Deeper }

/**
 * A company that searches the web and answers. Whatever is particular to one is in its own file, and nothing else in
 * the app knows which one it is. It holds no key and no question longer than a call takes, and logs neither.
 */
internal interface Provider {
    /** What its key and the choice are kept under. It can't change once the app is out. */
    val id: String
    val name: String
    /** Who gets the questions, and charges for them. */
    val company: String
    /** What it says about itself where someone chooses. */
    val about: Int
    /** What helps with getting a key, if anything does. */
    val hint: Int?
    /** Where to get a key. */
    val keys: String
    /** How to cite, as part of the instructions. Whatever it takes, the text that arrives has marks such as [web:1]. */
    val citing: String

    /** What comes back, as it comes. Fails with an [IOException], also when the answer breaks off. To stop looking, stop collecting. */
    fun ask(key: String, talk: List<Said>, instructions: String, effort: Effort): Flow<Found>

    /** Fails with an [IOException] unless this key works. It searches for nothing, so it costs nothing. */
    suspend fun check(key: String)
}

/** It answered, but not with an answer. */
internal class Refused(val trouble: Trouble) : IOException("Refused: $trouble")
