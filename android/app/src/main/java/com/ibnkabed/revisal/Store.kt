package com.ibnkabed.revisal

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Everything Revisal keeps, in the app's own files: store.json, books/<id>.pdf, texts/<unitId>.pages.txt — the same
 * layout and store.json shape as the iPhone app, so a backup zip restores on either.
 */
class Store(context: Context, val folder: File = File(context.filesDir, "Revisal")) {
    private val booksDir get() = File(folder, "books")
    private val textsDir get() = File(folder, "texts")

    var books by mutableStateOf(listOf<Book>()); private set
    var sets by mutableStateOf(listOf<ReviewSet>()); private set
    private var bankSeen = mutableMapOf<String, List<String>>()
    var explainEach = true; private set
    private var explanations = mutableMapOf<String, String>()

    /** What the student must know about their data (a damaged file, a save that failed), until they close it. */
    var notice by mutableStateOf<String?>(null)

    /** Bumped on every change, so the screens redraw. */
    var version by mutableIntStateOf(0); private set

    init {
        PDFBoxResourceLoader.init(context.applicationContext)
        load()
    }

    private fun load() {
        finishRestore()
        listOf(folder, booksDir, textsDir).forEach { it.mkdirs() }
        booksDir.listFiles { f -> f.name.endsWith(".tmp") }?.forEach { it.delete() }      // a copy that was cut short
        val f = File(folder, "store.json")
        val read = if (f.exists()) runCatching { JSONObject(f.readText()) }.getOrNull() else JSONObject()
        val o = read ?: JSONObject()
        books = o.optJSONArray("books")?.objects()?.mapNotNull { runCatching { Book.from(it) }.getOrNull() } ?: emptyList()
        sets = o.optJSONArray("sets")?.objects()?.mapNotNull { runCatching { ReviewSet.from(it) }.getOrNull() } ?: emptyList()
        bankSeen = o.optJSONObject("bankSeen")?.let { b -> b.keys().asSequence().associateWith { b.optStrings(it) }.toMutableMap() } ?: mutableMapOf()
        explainEach = o.optJSONObject("settings")?.optBoolean("explainEach", true) ?: true
        explanations = o.optJSONObject("explanations")?.let { e -> e.keys().asSequence().associateWith { e.optString(it) }.toMutableMap() } ?: mutableMapOf()
        // a file that cannot be read whole is kept beside the new one, never written over
        val lost = read == null || books.size < (o.optJSONArray("books")?.length() ?: 0) || sets.size < (o.optJSONArray("sets")?.length() ?: 0)
        if (lost) {
            val kept = File(folder, "store-damaged-${System.currentTimeMillis()}.json")
            val saved = if (read == null) f.renameTo(kept) else runCatching { f.copyTo(kept) }.isSuccess
            notice = "ملف بياناتك تالف" + (if (read == null) "، فبدأ التطبيق ببيانات فارغة." else " في جزء منه، فلم يُقرأ ذلك الجزء.") +
                (if (saved) " وبقيت نسخة من الملف التالف في الجوال." else "") + " إن كانت عندك نسخة احتياطية فاستعدها من «الإعدادات»."
        }
        version++
    }

    private fun save() {
        val o = JSONObject()
            .put("books", JSONArray(books.map { it.json() }))
            .put("sets", JSONArray(sets.map { it.json() }))
            .put("bankSeen", JSONObject(bankSeen.mapValues { JSONArray(it.value) } as Map<*, *>))
            .put("settings", JSONObject().put("explainEach", explainEach))
            .put("explanations", JSONObject(explanations as Map<*, *>))
        val tmp = File(folder, "store.json.tmp")
        try {
            FileOutputStream(tmp).use { it.write(o.toString().toByteArray()); it.fd.sync() }
            Files.move(tmp.toPath(), File(folder, "store.json").toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: IOException) {
            notice = "تعذّر حفظ بياناتك في الجوال. تحقق من المساحة الفارغة، ثم أعد ما فعلته."
        }
        version++
    }

    fun bookFile(id: String) = File(booksDir, "$id.pdf")
    private fun textFile(unitId: String) = File(textsDir, "$unitId.pages.txt")
    /** A unit's text that misses pages: one from before 1.3, or one whose pages without text are still unread. */
    private fun oldTextFile(unitId: String) = File(textsDir, "$unitId.txt")
    private fun pageFile(bookId: String, page: Int) = File(textsDir, "$bookId-p$page.txt")
    private fun forgetText(unitId: String) { textFile(unitId).delete(); oldTextFile(unitId).delete() }

    // books and units

    val sortedBooks get() = books.sortedByDescending { it.addedAt }
    fun book(id: String?) = books.firstOrNull { it.id == id }

    /**
     * Copies the whole PDF in, whatever its size (a school book reaches 300 MB): piece by piece to the disk, never in
     * memory. A book of at most BookRules.MAX_PAGES pages gets one unit, the whole book. `progress` gets the percent.
     */
    suspend fun addBook(context: Context, uri: Uri, displayName: String, progress: (Int) -> Unit = {}): Book {
        val tmp = File(booksDir, "${newId()}.tmp")
        try {
            val (id, pages) = withContext(Dispatchers.IO) {
                val id = copyBook(context, uri, tmp, progress)
                id to if (books.any { it.id == id }) 0 else runCatching { BookText.pageCount(tmp) }.getOrDefault(0)
            }
            books.firstOrNull { it.id == id }?.let { return it }
            if (pages <= 0) throw ReviewError("تعذّر فتح ملف PDF: قد يكون تالفًا أو محميًا بكلمة مرور")
            val size = tmp.length()
            if (!tmp.renameTo(bookFile(id))) throw ReviewError("تعذّر حفظ الكتاب في الجوال")
            val units = if (pages <= BookRules.MAX_PAGES) listOf(BookUnit(name = "الملف كله", pageFrom = 1, pageTo = pages)) else emptyList()
            val book = Book(id, displayName.removeSuffix(".pdf").removeSuffix(".PDF"), "", pages, size.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), stamp(), units)
            books = books + book
            save()
            return book
        } finally { tmp.delete() }
    }

    /** The PDF in `out`; returns the book's id, from its SHA-256. */
    private fun copyBook(context: Context, uri: Uri, out: File, progress: (Int) -> Unit): String {
        val total = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L }
        }.getOrNull() ?: 0L
        if (total > 0 && total > folder.usableSpace) throw ReviewError(NO_SPACE)
        val sha = MessageDigest.getInstance("SHA-256")
        val input = try { context.contentResolver.openInputStream(uri) } catch (e: Exception) { null } ?: throw ReviewError("تعذّر فتح الملف")
        try {
            input.use {
                out.outputStream().use { to ->
                    val piece = ByteArray(256 * 1024)
                    var done = 0L; var shown = -1
                    while (true) {
                        val n = input.read(piece)
                        if (n < 0) break
                        if (done == 0L && (n < 5 || String(piece, 0, 5, Charsets.ISO_8859_1) != "%PDF-")) throw ReviewError("الملف ليس PDF")
                        sha.update(piece, 0, n); to.write(piece, 0, n); done += n
                        val percent = if (total > 0) (done * 100 / total).toInt().coerceAtMost(100) else 0
                        if (percent != shown) { shown = percent; progress(percent) }
                    }
                    if (done == 0L) throw ReviewError("الملف فارغ")
                }
            }
        } catch (e: IOException) { throw ReviewError(if (folder.usableSpace < 20_000_000) NO_SPACE else "انقطعت قراءة الملف. نزّله في الجوال أولًا ثم أضفه.") }
        return sha.digest().take(8).joinToString("") { "%02x".format(it) }
    }

    private fun replaceBook(id: String, f: (Book) -> Book) { books = books.map { if (it.id == id) f(it) else it }; save() }

    fun updateBook(id: String, name: String, subject: String, grade: String) = replaceBook(id) { b ->
        b.copy(name = name.trim().take(80).ifEmpty { b.name }, subject = subject.trim().take(60), grade = grade.trim().take(40))
    }

    fun deleteBook(id: String) {
        book(id)?.units?.forEach { forgetText(it.id) }
        textsDir.listFiles { f -> f.name.startsWith("$id-p") }?.forEach { it.delete() }
        books = books.filter { it.id != id }
        bookFile(id).delete()
        save()
    }

    fun addUnit(bookId: String, name: String, from: Int, to: Int) {
        val b = book(bookId) ?: return
        BookRules.checkRange(from, to, b.pages)
        val title = name.trim().take(60).ifEmpty { "الوحدة ${b.units.size + 1}" }
        replaceBook(bookId) { it.copy(units = it.units + BookUnit(name = title, pageFrom = from, pageTo = to)) }
    }

    /** The unit's new name and pages. A changed page range forgets its text and skills. */
    fun updateUnit(bookId: String, unit: BookUnit) {
        val b = book(bookId) ?: return
        BookRules.checkRange(unit.pageFrom, unit.pageTo, b.pages)
        val old = b.units.firstOrNull { it.id == unit.id } ?: return
        var u = old.copy(name = unit.name.trim().take(60).ifEmpty { old.name }, pageFrom = unit.pageFrom, pageTo = unit.pageTo)
        if (old.pageFrom != u.pageFrom || old.pageTo != u.pageTo) { u = u.copy(skills = emptyList(), asked = emptyMap()); forgetText(u.id) }
        replaceBook(bookId) { it.copy(units = it.units.map { x -> if (x.id == u.id) u else x }) }
    }

    fun deleteUnit(bookId: String, unitId: String) {
        forgetText(unitId)
        replaceBook(bookId) { it.copy(units = it.units.filter { u -> u.id != unitId }) }
    }

    /** The unit as it is now; null when it was deleted, or its pages changed, since `unit` was read. */
    fun unit(bookId: String, unit: BookUnit) =
        book(bookId)?.units?.firstOrNull { it.id == unit.id && it.pageFrom == unit.pageFrom && it.pageTo == unit.pageTo }

    /** What a review found is added to the unit as it is now, so a name changed meanwhile stays. */
    private fun record(bookId: String, unit: BookUnit, f: (BookUnit) -> BookUnit) {
        if (unit(bookId, unit) != null) replaceBook(bookId) { it.copy(units = it.units.map { u -> if (u.id == unit.id) f(u) else u }) }
    }
    fun recordSkills(bookId: String, unit: BookUnit) = record(bookId, unit) { it.copy(skills = unit.skills) }
    fun recordAsked(bookId: String, unit: BookUnit, questions: List<ReviewQuestion>) = record(bookId, unit) { ReviewRules.record(questions, it) }

    /** The unit's text, for «اشرح لي». */
    fun unitText(unitId: String): String? = checkedText(unitId) ?: oldTextFile(unitId).takeIf { it.exists() }?.readText()
    /** The unit's text with every page checked. */
    fun checkedText(unitId: String): String? = textFile(unitId).takeIf { it.exists() }?.readText()

    /** `whole` is false when pages are missing: the text then serves «اشرح لي» only, and the next review reads again. */
    fun saveUnitText(bookId: String, unit: BookUnit, text: String, whole: Boolean) {
        if (unit(bookId, unit) == null) return
        if (!whole) { oldTextFile(unit.id).writeText(text); return }
        // skills listed from a text that missed pages are listed again
        val old = oldTextFile(unit.id).takeIf { it.exists() }?.readText()
        textFile(unit.id).writeText(text)
        oldTextFile(unit.id).delete()
        if (old != null && text.length > old.length * 1.2) record(bookId, unit) { it.copy(skills = emptyList(), asked = emptyMap()) }
    }

    /** A page Gemini transcribed, kept for every unit that has it. */
    fun pageText(bookId: String, page: Int): String? = pageFile(bookId, page).takeIf { it.exists() }?.readText()
    fun savePageText(bookId: String, page: Int, text: String) { if (book(bookId) != null) pageFile(bookId, page).writeText(text) }

    // reviews

    fun reviewSet(id: String?) = sets.firstOrNull { it.id == id }
    fun history(track: Track, bookId: String? = null) =
        sets.filter { it.source.track == track && (bookId == null || it.source.bookId == bookId) }.sortedByDescending { it.createdAt }

    fun add(set: ReviewSet) {
        sets = (sets + set).sortedBy { it.createdAt }.takeLast(200)
        save()
    }

    private fun replaceSet(id: String, f: (ReviewSet) -> ReviewSet) { sets = sets.map { if (it.id == id) f(it) else it }; save() }

    fun choose(setId: String, index: Int, option: Int) = replaceSet(setId) { s ->
        if (index >= s.choices.size || s.choices[index] != null) s else s.copy(choices = s.choices.toMutableList().also { it[index] = option })
    }

    fun finish(setId: String) = replaceSet(setId) { if (it.finishedAt == null) it.copy(finishedAt = stamp()) else it }
    fun deleteSet(id: String) { sets = sets.filter { it.id != id }; save() }

    /** An explanation by its key (ReviewRules.explanationKey), or one from before 1.2 by the question's id alone. */
    fun explanation(key: String) = explanations[key]
    fun saveExplanation(key: String, text: String) { explanations[key] = text; save() }

    // banks and settings

    fun bankSeen(track: Track): Set<String> = bankSeen[track.id]?.toSet() ?: emptySet()
    fun setBankSeen(track: Track, ids: Set<String>) { bankSeen[track.id] = ids.sorted(); save() }
    fun setExplainEach(v: Boolean) { explainEach = v; save() }

    // backup: one zip of the folder, written and read piece by piece: the books in it are large

    suspend fun exportBackup(dir: File): File {
        save()
        return withContext(Dispatchers.IO) {
            dir.deleteRecursively(); dir.mkdirs()
            val out = File(dir, "Revisal-backup-${java.time.LocalDate.now()}.zip")
            try {
                ZipOutputStream(out.outputStream().buffered()).use { zip ->
                    zip.setLevel(1)       // a PDF is compressed already
                    folder.walkTopDown().filter { it.isFile && !it.name.endsWith(".tmp") }.forEach { f ->
                        zip.putNextEntry(ZipEntry(f.relativeTo(folder).invariantSeparatorsPath)); f.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
                    }
                }
            } catch (e: IOException) { out.delete(); throw ReviewError(NO_SPACE) }
            out
        }
    }

    private val staging get() = File(folder.parentFile, folder.name + "-restore")
    private val previous get() = File(folder.parentFile, folder.name + "-old")

    /** Replaces everything with a backup's content: all of it is written and checked first, and only then swapped in. */
    suspend fun restoreBackup(context: Context, uri: Uri) {
        withContext(Dispatchers.IO) {
            staging.deleteRecursively()
            try {
                unpack(context, uri)
                val o = runCatching { JSONObject(File(staging, "store.json").readText()) }.getOrNull()
                val list = o?.optJSONArray("books") ?: throw ReviewError("هذا الملف ليس نسخة احتياطية من Revisal")
                if (runCatching { list.objects().forEach { Book.from(it) } }.isFailure) throw ReviewError("النسخة الاحتياطية تالفة، وبقيت بياناتك كما كانت")
            } catch (e: ReviewError) { staging.deleteRecursively(); throw e }
            catch (e: Exception) { staging.deleteRecursively(); throw ReviewError("تعذّرت استعادة النسخة الاحتياطية، وبقيت بياناتك كما كانت") }
        }
        previous.deleteRecursively()
        if (!folder.renameTo(previous) || !staging.renameTo(folder)) {
            if (!folder.exists()) previous.renameTo(folder)
            staging.deleteRecursively()
            throw ReviewError("تعذّرت استعادة النسخة الاحتياطية، وبقيت بياناتك كما كانت")
        }
        load()
    }

    private fun unpack(context: Context, uri: Uri) {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("no input")
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val name = e.name.removePrefix("Revisal/")
                if (e.isDirectory) continue
                if (name.startsWith("/") || "\\" in name || name.split("/").any { it.isEmpty() || it == "." || it == ".." }) throw ReviewError("هذا الملف ليس نسخة احتياطية من Revisal")
                val out = File(staging, name)
                out.parentFile?.mkdirs()
                out.outputStream().use { zip.copyTo(it) }
            }
        }
    }

    /** After a restore, or one the phone cut short: the data folder is always a whole one. */
    private fun finishRestore() {
        if (!folder.exists() && previous.exists()) previous.renameTo(folder)
        previous.deleteRecursively()
        staging.deleteRecursively()
    }

    private companion object { const val NO_SPACE = "لا تكفي المساحة الفارغة في الجوال" }
}

/** A book's pages for the question writer (PDFKit on the iPhone). Pages are 1-based and inclusive. Nothing here
 *  holds the book in memory: Android's own reader works from the file, and PdfBox keeps its parts in a temporary file. */
object BookText {
    private const val IMAGE_WIDTH = 1240f
    private const val IMAGE_HEIGHT = 1754f

    private fun <T> open(file: File, f: (PdfRenderer) -> T): T = synchronized(this) {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use(f) }
    }

    fun pageCount(file: File): Int = open(file) { it.pageCount }

    /** The text of each of the pages a..b; empty for a page that has none, or a book PdfBox cannot read (then the
     *  pages are read as images). */
    fun pages(file: File, a: Int, b: Int): List<String> {
        val none = List(b - a + 1) { "" }
        return try {
            PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                (a..b).map { p -> if (p > doc.numberOfPages) "" else PDFTextStripper().apply { startPage = p; endPage = p; sortByPosition = false }.getText(doc) }
            }
        } catch (e: Exception) { none } catch (e: OutOfMemoryError) { none }
    }

    /** The pages as JPEG images, for Gemini: a known small size, however heavy the pages are in the book. */
    fun images(file: File, pages: List<Int>): List<ByteArray> = open(file) { pdf ->
        pages.map { p ->
            pdf.openPage(p - 1).use { page ->
                val scale = minOf(IMAGE_WIDTH / page.width, IMAGE_HEIGHT / page.height)
                val bmp = Bitmap.createBitmap(maxOf((page.width * scale).toInt(), 1), maxOf((page.height * scale).toInt(), 1), Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it); bmp.recycle() }.toByteArray()
            }
        }
    }
}
