package com.ibnkabed.revisal

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.UUID

/** Revisal's records, the same shape as the iPhone app's store.json (docs/DATA.md), so a backup moves between them. */

enum class Track(val id: String, val title: String) {
    CURRICULUM("curriculum", "المنهج"), TAHSILI("tahsili", "التحصيلي"), QUDURAT("qudurat", "القدرات");
    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } ?: CURRICULUM }
}

fun newId() = UUID.randomUUID().toString().lowercase()
fun stamp(): String = DateTimeFormatter.ISO_INSTANT.format(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS))

/** One «اختر الإجابة الصحيحة» question: four options, one right. */
data class ReviewQuestion(
    val id: String = newId(), val skill: String, val text: String, val options: List<String>, val answer: Int,
    val explanation: String = "", val image: String? = null, val source: String? = null, val section: String? = null,
) {
    fun json(): JSONObject = JSONObject().put("id", id).put("skill", skill).put("text", text).put("options", JSONArray(options))
        .put("answer", answer).put("explanation", explanation).apply {
            image?.let { put("image", it) }; source?.let { put("source", it) }; section?.let { put("section", it) }
        }
    companion object {
        fun from(o: JSONObject) = ReviewQuestion(
            id = o.optString("id").ifEmpty { newId() }, skill = o.optString("skill"), text = o.getString("text"),
            options = o.getJSONArray("options").let { a -> (0 until a.length()).map { a.getString(it) } },
            answer = o.getInt("answer"), explanation = o.optString("explanation"),
            image = o.optStringOrNull("image"), source = o.optStringOrNull("source"), section = o.optStringOrNull("section"))
    }
}

/** A part of a book the student names by its pages; the skills the AI found in it and the stems already asked. */
data class BookUnit(
    val id: String = newId(), val name: String, val pageFrom: Int, val pageTo: Int,
    val skills: List<String> = emptyList(), val asked: Map<String, Int> = emptyMap(), val stems: List<String> = emptyList(),
) {
    val pagesText get() = if (pageFrom == pageTo) "ص $pageFrom" else "ص $pageFrom–$pageTo"
    fun json(): JSONObject = JSONObject().put("id", id).put("name", name).put("pageFrom", pageFrom).put("pageTo", pageTo)
        .put("skills", JSONArray(skills)).put("asked", JSONObject(asked as Map<*, *>)).put("stems", JSONArray(stems))
    companion object {
        fun from(o: JSONObject) = BookUnit(o.getString("id"), o.optString("name"), o.optInt("pageFrom", 1), o.optInt("pageTo", 1),
            o.optStrings("skills"), o.optJSONObject("asked")?.let { a -> a.keys().asSequence().associateWith { a.optInt(it) } } ?: emptyMap(),
            o.optStrings("stems"))
    }
}

data class Book(val id: String, val name: String, val subject: String = "", val pages: Int, val size: Int, val addedAt: String,
                val units: List<BookUnit> = emptyList(), /** The student's class, so the questions suit it. */ val grade: String = "") {
    fun json(): JSONObject = JSONObject().put("id", id).put("name", name).put("subject", subject).put("pages", pages)
        .put("size", size).put("addedAt", addedAt).put("units", JSONArray(units.map { it.json() }))
        .apply { if (grade.isNotEmpty()) put("grade", grade) }
    companion object {
        fun from(o: JSONObject) = Book(o.getString("id"), o.optString("name"), o.optString("subject"), o.optInt("pages"),
            o.optInt("size"), o.optString("addedAt"), o.optJSONArray("units")?.objects()?.map { BookUnit.from(it) } ?: emptyList(),
            o.optString("grade"))
    }
}

/** Where a review's questions come from, so «حدّث» can ask the same place for new ones. */
data class ReviewSource(val track: Track, val bookId: String? = null, val unitId: String? = null, val section: String? = null, val count: Int,
                        /** «راجع مهاراتي الضعيفة»: aim at the skills under SkillStats.PASS_PERCENT. */ val weak: Boolean = false) {
    fun json(): JSONObject = JSONObject().put("track", track.id).put("count", count).apply {
        if (weak) put("weak", true)
        bookId?.let { put("bookId", it) }; unitId?.let { put("unitId", it) }; section?.let { put("section", it) }
    }
    companion object {
        fun from(o: JSONObject) = ReviewSource(Track.of(o.optString("track")), o.optStringOrNull("bookId"), o.optStringOrNull("unitId"),
            o.optStringOrNull("section"), o.optInt("count", 10), o.optBoolean("weak"))
    }
}

data class ReviewSet(
    val id: String = newId(), val title: String, val source: ReviewSource, val createdAt: String = stamp(),
    val questions: List<ReviewQuestion>, val choices: List<Int?> = List(questions.size) { null },
    val finishedAt: String? = null, val unitId: String? = null,
    /** What the student should know about these questions: pages that could not be read. */ val note: String? = null,
) {
    /** «أعد أخطائي» of another review. */
    val isRetry get() = title.endsWith(RETRY_SUFFIX)
    val correct get() = questions.indices.count { choices[it] == questions[it].answer }
    val percent get() = if (questions.isEmpty()) 0 else Math.round(correct * 100.0 / questions.size).toInt()
    val missed get() = questions.indices.filter { choices[it] != questions[it].answer }.map { questions[it] }

    fun json(): JSONObject = JSONObject().put("id", id).put("title", title).put("source", source.json()).put("createdAt", createdAt)
        .put("questions", JSONArray(questions.map { it.json() }))
        .put("choices", JSONArray(choices.map { it ?: JSONObject.NULL })).apply {
            finishedAt?.let { put("finishedAt", it) }; unitId?.let { put("unitId", it) }; note?.let { put("note", it) }
        }
    companion object {
        const val RETRY_SUFFIX = " · أخطائي"
        fun from(o: JSONObject): ReviewSet {
            val qs = o.getJSONArray("questions").objects().map { ReviewQuestion.from(it) }
            val ch = o.optJSONArray("choices")
            return ReviewSet(o.getString("id"), o.optString("title"), ReviewSource.from(o.getJSONObject("source")), o.optString("createdAt"), qs,
                qs.indices.map { i -> if (ch == null || i >= ch.length() || ch.isNull(i)) null else ch.getInt(i) },
                o.optStringOrNull("finishedAt"), o.optStringOrNull("unitId"), o.optStringOrNull("note"))
        }
    }
}

/** Arabic number agreement: "سؤال واحد"، "سؤالان"، "3 أسئلة"، "11 سؤالًا". */
fun countWord(n: Int, one: String, two: String, few: String, many: String) =
    when { n == 1 -> one; n == 2 -> two; n in 3..10 -> "$n $few"; else -> "$n $many" }

fun questionsWord(n: Int) = countWord(n, "سؤال واحد", "سؤالان", "أسئلة", "سؤالًا")
fun pagesWord(n: Int) = countWord(n, "صفحة واحدة", "صفحتان", "صفحات", "صفحة")
fun unitsWord(n: Int) = if (n == 0) "بلا وحدات" else countWord(n, "وحدة واحدة", "وحدتان", "وحدات", "وحدة")
fun skillsWord(n: Int) = countWord(n, "مهارة واحدة", "مهارتان", "مهارات", "مهارة")

val optionLetters = listOf("أ", "ب", "ج", "د")

// org.json helpers
fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
fun JSONObject.optStrings(key: String): List<String> = optJSONArray(key)?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
fun JSONObject.optStringOrNull(key: String): String? = if (has(key) && !isNull(key)) optString(key) else null
