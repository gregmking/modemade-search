package com.gregmking.modemade.search

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.Os
import android.util.Base64
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What can go along with a question. */
enum class Kind { Photo, Pdf, Text }

/** Something that goes along with a question, as it is sent. It is only ever in memory. */
class Attachment(val name: String, val kind: Kind, val data: ByteArray, val preview: ImageBitmap? = null, val isScreen: Boolean = false) {
    /** Photos are always sent as this. */
    val type get() = when (kind) { Kind.Photo -> "image/jpeg"; Kind.Pdf -> "application/pdf"; Kind.Text -> "text/plain" }
    val text get() = data.decodeToString()
    fun base64(): String = Base64.encodeToString(data, Base64.NO_WRAP)
}

/** Why something can't go along. */
enum class Unfit { Kind, Size, Locked, Unreadable }

private class NotFit(val why: Unfit) : IOException()

/** What a PDF is like. */
internal class Pages(val count: Int, val first: Bitmap?)

/** Reads what someone picked or shared. [pages] fails with a [SecurityException] if there is a password. */
internal class AttachmentReader(private val context: Context, private val pages: (ByteArray) -> Pages = ::pagesOf) {
    private val files: ContentResolver get() = context.contentResolver

    /** Slow. [room] is how many bytes may still go along. */
    fun read(from: Uri, room: Int): Attachment = safely {
        // Another app may hand over the address of a file of ours.
        if (from.scheme != ContentResolver.SCHEME_CONTENT) throw NotFit(Unfit.Unreadable)
        val name = nameOf(from)
        val type = files.getType(from)?.lowercase().orEmpty()
        when {
            type.startsWith("image/") -> photo(name?.takeUnless(::isNumber) ?: context.getString(R.string.photo), ImageDecoder.decodeBitmap(ImageDecoder.createSource(files, from)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val long = maxOf(info.size.width, info.size.height)
                if (long > LONGEST) decoder.setTargetSize((info.size.width * LONGEST / long).coerceAtLeast(1), (info.size.height * LONGEST / long).coerceAtLeast(1))
            })
            type == "application/pdf" || name?.endsWith(".pdf", ignoreCase = true) == true -> pdf(name ?: "PDF", bytes(from, room))
            type.startsWith("text/") || type == "application/json" || type.isUnknown && name?.substringAfterLast('.')?.lowercase() in plain -> text(name ?: context.getString(R.string.file), bytes(from, minOf(room, LONGEST_TEXT)))
            else -> throw NotFit(Unfit.Kind)
        }
    }

    /** What was on the screen. Slow. */
    fun screen(picture: Bitmap): Attachment = safely {
        // It may only be on the graphics chip.
        val copy = if (picture.config == Bitmap.Config.HARDWARE) picture.copy(Bitmap.Config.ARGB_8888, false) ?: throw NotFit(Unfit.Unreadable) else picture
        photo(context.getString(R.string.your_screen), copy, isScreen = true)
    }

    private fun safely(read: () -> Attachment): Attachment = try {
        read()
    } catch (e: NotFit) {
        throw e
    } catch (_: SecurityException) {
        throw NotFit(Unfit.Unreadable)
    } catch (_: IOException) {
        throw NotFit(Unfit.Unreadable)
    } catch (_: RuntimeException) {
        // Whatever the app that has the file ran into.
        throw NotFit(Unfit.Unreadable)
    } catch (_: OutOfMemoryError) {
        throw NotFit(Unfit.Size)
    }

    /** Android's photo picker calls a photo something like 43.jpg. */
    private fun isNumber(name: String) = name.substringBeforeLast('.').all { it.isDigit() }

    private val String.isUnknown get() = isEmpty() || this == "application/octet-stream"

    private fun pdf(name: String, data: ByteArray): Attachment {
        val pages = try { pages(data) } catch (_: SecurityException) { throw NotFit(Unfit.Locked) }
        if (pages.count > MOST_PAGES) throw NotFit(Unfit.Size)
        return Attachment(name, Kind.Pdf, data, pages.first?.asImageBitmap())
    }

    private fun text(name: String, data: ByteArray): Attachment {
        val words = try { Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)) } catch (_: CharacterCodingException) { throw NotFit(Unfit.Kind) }
        if (words.isBlank()) throw NotFit(Unfit.Unreadable)
        if ('\u0000' in words) throw NotFit(Unfit.Kind)
        return Attachment(name, Kind.Text, data)
    }

    private fun nameOf(from: Uri): String? = try {
        files.query(from, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }?.trim()?.ifEmpty { null }
    } catch (_: RuntimeException) {
        // Not every app has names for its files. They can be read all the same.
        null
    }

    private fun bytes(from: Uri, room: Int): ByteArray = (files.openInputStream(from) ?: throw NotFit(Unfit.Unreadable)).use {
        val out = ByteArrayOutputStream()
        val piece = ByteArray(64 * 1024)
        while (true) {
            val count = it.read(piece)
            if (count < 0) break
            if (out.size() + count > room) throw NotFit(Unfit.Size)
            out.write(piece, 0, count)
        }
        out.toByteArray()
    }

    companion object {
        /** In pixels. Neither provider sees more of a photo, and more would cost more. */
        const val LONGEST = 1568
        const val MOST_PAGES = 50
        private const val LONGEST_TEXT = 500_000
        private val plain = setOf("txt", "md", "csv", "json", "log", "xml")

        /** A picture as it is sent. Whatever its file said about where and when it was taken stays behind. */
        fun photo(name: String, picture: Bitmap, isScreen: Boolean = false): Attachment {
            val long = maxOf(picture.width, picture.height)
            val fit = if (long <= LONGEST) picture else picture.scale((picture.width * LONGEST / long).coerceAtLeast(1), (picture.height * LONGEST / long).coerceAtLeast(1))
            val out = ByteArrayOutputStream()
            if (!fit.onWhite().compress(Bitmap.CompressFormat.JPEG, 88, out)) throw NotFit(Unfit.Unreadable)
            return Attachment(name, Kind.Photo, out.toByteArray(), fit.small().asImageBitmap(), isScreen)
        }
    }
}

/** A JPEG has no see-through parts, and would make them as black as the text on them. */
private fun Bitmap.onWhite(): Bitmap = if (!hasAlpha()) this else createBitmap(width, height).also {
    it.eraseColor(Color.WHITE)
    Canvas(it).drawBitmap(this, 0f, 0f, null)
}

/** For its chip. */
private fun Bitmap.small(): Bitmap {
    val part = 160f / minOf(width, height)
    return if (part >= 1) this else scale((width * part).toInt().coerceAtLeast(1), (height * part).toInt().coerceAtLeast(1))
}

/** Android only reads a PDF from a file, so it gets one that is only in memory. */
private fun <T> open(data: ByteArray, read: (PdfRenderer) -> T): T {
    val file = try { Os.memfd_create("pdf", 0) } catch (e: ErrnoException) { throw IOException(e) }
    try {
        val all = ByteBuffer.wrap(data)
        while (all.hasRemaining()) Os.write(file, all)
        return ParcelFileDescriptor.dup(file).use { copy -> PdfRenderer(copy).use(read) }
    } catch (e: ErrnoException) {
        throw IOException(e)
    } finally {
        Os.close(file)
    }
}

/** On paper. [width] and [height] are at least 1. */
private fun PdfRenderer.Page.draw(width: Int, height: Int) = createBitmap(width, height).also {
    it.eraseColor(Color.WHITE)
    render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
}

private fun pagesOf(data: ByteArray): Pages = open(data) { pdf ->
    if (pdf.pageCount == 0) throw IOException()
    val width = 160
    Pages(pdf.pageCount, pdf.openPage(0).use { it.draw(width, (width * it.height / it.width.coerceAtLeast(1)).coerceIn(1, 4 * width)) })
}

/** Every page of a PDF as a JPEG, for a provider that only looks at pictures. Slow. */
internal fun picturesOf(data: ByteArray): List<ByteArray> = open(data) { pdf ->
    List(pdf.pageCount) { i ->
        pdf.openPage(i).use { page ->
            val scale = AttachmentReader.LONGEST.toFloat() / maxOf(page.width, page.height, 1)
            val picture = page.draw((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1))
            ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray().also { picture.recycle() }
        }
    }
}

/** What goes along with the next question. Main thread only. */
@Stable
internal class Attachments(private val scope: CoroutineScope, private val reader: AttachmentReader, private val sent: () -> List<Attachment>) {
    private val all = mutableStateListOf<Attachment>()
    val list: List<Attachment> get() = all
    var trouble by mutableStateOf<Unfit?>(null)
        private set
    /** Something is still being read. */
    var isReading by mutableStateOf(false)
        private set
    private var job: Job? = null

    fun read(from: List<Uri>) = gather(from.map { uri -> { room -> reader.read(uri, room) } })

    fun readScreen(picture: Bitmap) = gather(listOf { reader.screen(picture) })

    /** One after another, up to the first that doesn't fit. */
    private fun gather(from: List<(Int) -> Attachment>) {
        if (from.isEmpty()) return
        val before = job
        trouble = null
        isReading = true
        job = scope.launch {
            before?.join()
            try {
                for (read in from) {
                    if (all.size >= MOST) throw NotFit(Unfit.Size)
                    // Everything goes along again with each follow-up.
                    val room = ROOM - (sent() + all).sumOf { it.data.size }
                    val next = withContext(Dispatchers.IO) { read(room) }
                    if (next.data.size > room) throw NotFit(Unfit.Size)
                    all += next
                }
            } catch (e: NotFit) {
                trouble = e.why
            }
            if (job == coroutineContext.job) isReading = false
        }
    }

    /** At once, unless something is still being read. Not at all if that doesn't fit: someone should know before it is sent without. */
    fun whenRead(then: () -> Unit) {
        if (!isReading) return then()
        val now = job
        scope.launch {
            now?.join()
            if (now == job && !isReading && trouble == null) then()
        }
    }

    fun remove(attachment: Attachment) {
        all -= attachment
        trouble = null
    }

    fun forgetTrouble() { trouble = null }

    /** Hands them over with a question. */
    fun take(): List<Attachment> = all.toList().also { all.clear() }

    /** A question came back, and these with it. */
    fun giveBack(attachments: List<Attachment>) { all.addAll(0, attachments) }

    fun clear() {
        job?.cancel(CancellationException())
        job = null
        isReading = false
        all.clear()
        trouble = null
    }

    companion object {
        /** With one question. */
        const val MOST = 5
        /** In bytes, with everything since the panel opened. Providers take a little more. */
        const val ROOM = 20_000_000
    }
}
