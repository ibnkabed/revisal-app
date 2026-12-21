package com.ibnkabed.revisal

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Everything Revisal keeps, in the app's own files: store.json, books/<id>.pdf, texts/<unitId>.txt — the same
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

    /** Bumped on every change, so the screens redraw. */
    var version by mutableIntStateOf(0); private set

    init {
        PDFBoxResourceLoader.init(context.applicationContext)
        load()
    }

    private fun load() {
        listOf(folder, booksDir, textsDir).forEach { it.mkdirs() }
        val f = File(folder, "store.json")
        val o = runCatching { JSONObject(f.readText()) }.getOrNull() ?: JSONObject()
        books = o.optJSONArray("books")?.objects()?.mapNotNull { runCatching { Book.from(it) }.getOrNull() } ?: emptyList()
        sets = o.optJSONArray("sets")?.objects()?.mapNotNull { runCatching { ReviewSet.from(it) }.getOrNull() } ?: emptyList()
        bankSeen = o.optJSONObject("bankSeen")?.let { b -> b.keys().asSequence().associateWith { b.optStrings(it) }.toMutableMap() } ?: mutableMapOf()
        explainEach = o.optJSONObject("settings")?.optBoolean("explainEach", true) ?: true
        explanations = o.optJSONObject("explanations")?.let { e -> e.keys().asSequence().associateWith { e.optString(it) }.toMutableMap() } ?: mutableMapOf()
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
        tmp.writeText(o.toString())
        tmp.renameTo(File(folder, "store.json"))
        version++
    }

    fun bookFile(id: String) = File(booksDir, "$id.pdf")
    private fun textFile(unitId: String) = File(textsDir, "$unitId.txt")

    // books and units

    val sortedBooks get() = books.sortedByDescending { it.addedAt }
    fun book(id: String?) = books.firstOrNull { it.id == id }

    /** Copies the PDF in; a book of at most BookRules.MAX_PAGES pages gets one unit, the whole book. */
    fun addBook(context: Context, uri: Uri, displayName: String): Book {
        val data = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw ReviewError("تعذّر فتح الملف")
        if (data.size < 5 || String(data, 0, 5) != "%PDF-") throw ReviewError("الملف ليس PDF")
        val id = MessageDigest.getInstance("SHA-256").digest(data).take(8).joinToString("") { "%02x".format(it) }
        books.firstOrNull { it.id == id }?.let { return it }
        bookFile(id).writeBytes(data)
        val pages = runCatching { PDDocument.load(bookFile(id)).use { it.numberOfPages } }.getOrDefault(0)
        if (pages <= 0) { bookFile(id).delete(); throw ReviewError("تعذّر فتح ملف PDF") }
        val units = if (pages <= BookRules.MAX_PAGES) listOf(BookUnit(name = "الملف كله", pageFrom = 1, pageTo = pages)) else emptyList()
        val book = Book(id, displayName.removeSuffix(".pdf").removeSuffix(".PDF"), "", pages, data.size, stamp(), units)
        books = books + book
        save()
        return book
    }

    private fun replaceBook(id: String, f: (Book) -> Book) { books = books.map { if (it.id == id) f(it) else it }; save() }

    fun updateBook(id: String, name: String, subject: String) = replaceBook(id) { b ->
        b.copy(name = name.trim().take(80).ifEmpty { b.name }, subject = subject.trim().take(60))
    }

    fun deleteBook(id: String) {
        book(id)?.units?.forEach { textFile(it.id).delete() }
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

    /** A changed page range forgets the unit's text and skills. */
    fun updateUnit(bookId: String, unit: BookUnit) {
        val b = book(bookId) ?: return
        BookRules.checkRange(unit.pageFrom, unit.pageTo, b.pages)
        val old = b.units.firstOrNull { it.id == unit.id } ?: return
        var u = unit.copy(name = unit.name.trim().take(60).ifEmpty { old.name })
        if (old.pageFrom != u.pageFrom || old.pageTo != u.pageTo) { u = u.copy(skills = emptyList(), asked = emptyMap()); textFile(u.id).delete() }
        replaceBook(bookId) { it.copy(units = it.units.map { x -> if (x.id == u.id) u else x }) }
    }

    fun deleteUnit(bookId: String, unitId: String) {
        textFile(unitId).delete()
        replaceBook(bookId) { it.copy(units = it.units.filter { u -> u.id != unitId }) }
    }

    fun recordUnit(bookId: String, unit: BookUnit) = replaceBook(bookId) { it.copy(units = it.units.map { u -> if (u.id == unit.id) unit else u }) }

    fun unitText(unitId: String): String? = textFile(unitId).takeIf { it.exists() }?.readText()
    fun saveUnitText(unitId: String, text: String) = textFile(unitId).writeText(text)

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

    // backup: one zip of the folder

    fun exportBackup(dir: File): File {
        save()
        dir.mkdirs()
        val out = File(dir, "Revisal-backup-${java.time.LocalDate.now()}.zip")
        ZipOutputStream(out.outputStream()).use { zip ->
            folder.walkTopDown().filter { it.isFile && !it.name.endsWith(".tmp") }.forEach { f ->
                zip.putNextEntry(ZipEntry(f.relativeTo(folder).invariantSeparatorsPath)); f.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
            }
        }
        return out
    }

    fun restoreBackup(context: Context, uri: Uri) {
        val entries = mutableMapOf<String, ByteArray>()
        context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val name = e.name.trimStart('/')
                    if (!e.isDirectory && !name.contains("..")) entries[name.removePrefix("Revisal/")] = zip.readBytes()
                }
            }
        }
        if ("store.json" !in entries) throw ReviewError("هذا الملف ليس نسخة احتياطية من Revisal")
        folder.deleteRecursively()
        listOf(folder, booksDir, textsDir).forEach { it.mkdirs() }
        entries.forEach { (name, data) -> File(folder, name).apply { parentFile?.mkdirs() }.writeBytes(data) }
        load()
    }
}

/** A book's pages for the question writer (PDFKit on the iPhone, PdfBox here). Pages are 1-based and inclusive. */
object BookText {
    /** The text of pages a..b and whether it is real text (false: scanned images, so Gemini reads the pages). */
    fun text(file: File, a: Int, b: Int): Pair<String, Boolean> = PDDocument.load(file).use { doc ->
        BookRules.checkRange(a, b, doc.numberOfPages)
        val raw = PDFTextStripper().apply { startPage = a; endPage = b; sortByPosition = false }.getText(doc)
        val text = BookRules.tidy(raw)
        text to BookRules.isReadable(text, b - a + 1)
    }

    /** Pages a..b as a small PDF of their own (for Gemini). */
    fun subset(file: File, a: Int, b: Int): ByteArray = PDDocument.load(file).use { doc ->
        BookRules.checkRange(a, b, doc.numberOfPages)
        PDDocument().use { out ->
            for (i in (a - 1) until b) out.importPage(doc.getPage(i))
            ByteArrayOutputStream().also { out.save(it) }.toByteArray()
        }
    }
}
