package com.ibnkabed.revisal

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Makes a review from its source, the same steps as ios/Revisal/Review/ReviewMaker.swift: a curriculum unit is
 * written by the linked AI providers (text -> skills -> least-asked skills -> questions -> checks -> a second
 * provider's review -> balanced letters); a bank review is drawn on the phone with no provider.
 */
object ReviewMaker {
    private const val WEAK_TITLE = " · مهاراتي الضعيفة"
    @Volatile private var running = false

    suspend fun make(source: ReviewSource, store: Store, ai: Ai, banks: BankStore, progress: (String) -> Unit): ReviewSet {
        val src = source.copy(count = source.count.coerceIn(ReviewRules.MIN_COUNT, ReviewRules.MAX_COUNT))
        return when (src.track) {
            Track.CURRICULUM -> {
                if (running) throw ReviewError("مراجعة أخرى تُكتب الآن، انتظرها")
                running = true
                try { curriculum(src, store, ai, progress) }
                catch (e: ReviewError) { throw e } catch (e: AIError) { throw e }
                catch (e: Exception) { throw ReviewError("خطأ غير متوقع أثناء كتابة الأسئلة") }
                finally { running = false }
            }
            else -> bank(src, store, banks)
        }
    }

    private suspend fun bank(src: ReviewSource, store: Store, banks: BankStore): ReviewSet {
        val file = banks.bank(src.track) ?: throw ReviewError("بنك أسئلة ${src.track.title} يُجهَّز، ويصل في تحديث قادم للتطبيق")
        val pool = Bank.pool(file, src.section)
        if (pool.isEmpty()) throw ReviewError("لا أسئلة في هذا القسم بعد")
        val weak = if (src.weak) SkillStats.of(store.history(src.track)).filter { it.weak }.map { it.id }.toSet() else emptySet()
        if (src.weak && weak.isEmpty()) throw ReviewError("لا مهارة عندك دون ${SkillStats.PASS_PERCENT}٪ الآن")
        val (drawn, seen) = Bank.draw(pool, src.count, store.bankSeen(src.track), weak)
        store.setBankSeen(src.track, seen)
        val name = file.sections.firstOrNull { it.id == src.section }?.name
        val set = ReviewSet(title = src.track.title + (if (src.weak) WEAK_TITLE else name?.let { " · $it" } ?: ""), source = src, questions = ReviewRules.balanceKeepingFixed(drawn))
        store.add(set)
        return set
    }

    private suspend fun curriculum(src: ReviewSource, store: Store, ai: Ai, progress: (String) -> Unit): ReviewSet {
        val book = store.book(src.bookId) ?: throw ReviewError("الكتاب غير موجود")
        if (book.units.isEmpty()) throw ReviewError("أضف وحدة واحدة على الأقل بصفحاتها")
        if (ai.linked.isEmpty()) throw ReviewError("اربط مزوّد ذكاء اصطناعي من «الإعدادات» أولًا: Gemini مجاني ويكفي")
        var unit = (src.unitId?.let { id -> book.units.firstOrNull { it.id == id } } ?: book.units.random())
        if (src.unitId == null) progress("الوحدة المختارة: ${unit.name}")

        val text = unitText(book, unit, store, ai, progress)
        val language = ReviewRules.language(text)

        if (unit.skills.isEmpty()) {
            progress("أستخرج أقسام الوحدة ومهاراتها…")
            val reply = ai.chat(ReviewRules.skillsMessages(book.subject, text, language), true, emptySet(), 0.2)
            unit = unit.copy(skills = ReviewRules.parseSkills(reply.first).ifEmpty { listOf(if (language == "ar") "فهم المحتوى" else "Understanding the content") })
            store.recordUnit(book.id, unit)
        }

        val targets = if (src.weak) SkillStats.targets(SkillStats.of(store.history(Track.CURRICULUM, book.id)), unit, src.count)
            else ReviewRules.targets(unit.skills, unit.asked, src.count)
        if (targets.isEmpty()) throw ReviewError("لا مهارة دون ${SkillStats.PASS_PERCENT}٪ في هذه الوحدة الآن")
        val used = mutableListOf<String>()
        var items = listOf<ReviewQuestion>()
        for (round in 0 until 3) {
            val need = targets.drop(items.size)
            if (need.isEmpty()) break
            progress(if (round == 0) "أكتب ${questionsWord(need.size)}…" else "أكمل الأسئلة الناقصة…")
            items = items + writeRound(book, unit, need, text, items, ai, used)
        }

        val writer = used.firstOrNull()
        if (ai.linked.any { it.id != writer } && items.isNotEmpty()) {
            progress("مزوّد ثانٍ يراجع الإجابات…")
            try {
                val reply = ai.chat(ReviewRules.reviewMessages(text, items), true, setOfNotNull(writer), 0.1)
                val bad = ReviewRules.parseJSON(reply.first).optJSONArray("bad")?.let { a ->
                    (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { d -> ReviewRules.reviewNumber(d.opt("n")) } }
                        .filter { it in 1..items.size }.map { it - 1 }.toSet()
                } ?: emptySet()
                if (bad.isNotEmpty()) {
                    progress("أعيد كتابة ${questionsWord(bad.size)} لم تجتز المراجعة…")
                    val again = bad.sorted().map { items[it].skill }
                    val kept = items.filterIndexed { i, _ -> i !in bad }
                    val rejected = bad.sorted().map { items[it] }
                    items = kept + writeRound(book, unit, again, text, kept + rejected, ai, used)
                }
            } catch (e: AIError) { progress("تعذّرت المراجعة الثانية، فبقيت الأسئلة كما كُتبت") }
        }

        if (items.isEmpty()) throw ReviewError("لم يُكتب أي سؤال صالح. جرّب مرة أخرى أو مزوّدًا آخر.")
        items = ReviewRules.balance(items)
        store.recordUnit(book.id, ReviewRules.record(items, unit))
        val set = ReviewSet(title = book.name + " · " + unit.name, source = src, questions = items, unitId = unit.id)
        store.add(set)
        return set
    }

    /** The unit's text, read once and kept: the PDF's own text, or Gemini's transcription of scanned pages. */
    private suspend fun unitText(book: Book, unit: BookUnit, store: Store, ai: Ai, progress: (String) -> Unit): String {
        store.unitText(unit.id)?.takeIf { it.isNotEmpty() }?.let { return it }
        progress("أقرأ صفحات الوحدة…")
        val file = store.bookFile(book.id)
        val (read, readable) = withContext(Dispatchers.IO) { BookText.text(file, unit.pageFrom, unit.pageTo) }
        var text = read
        if (!readable) {
            progress("صفحات الوحدة صور: يقرؤها Gemini…")
            val pdf = withContext(Dispatchers.IO) { BookText.subset(file, unit.pageFrom, unit.pageTo) }
            text = ai.gemini(pdf, "application/pdf", ReviewRules.TRANSCRIBE_PROMPT,
                "هذا الكتاب صور لا نص فيها، ويقرؤه Gemini وحده: اربط Gemini من «الإعدادات».")
            if (text.trim().length < 200) throw ReviewError("لم يُستخرج نص كافٍ من صفحات هذه الوحدة")
        }
        text = text.take(ReviewRules.MAX_TEXT)
        store.saveUnitText(unit.id, text)
        return text
    }

    private suspend fun writeRound(book: Book, unit: BookUnit, targets: List<String>, text: String, have: List<ReviewQuestion>,
                                   ai: Ai, used: MutableList<String>): List<ReviewQuestion> {
        val avoid = unit.stems + have.map { ReviewRules.norm(it.text) }
        val messages = listOf("system" to ReviewRules.systemPrompt(ReviewRules.language(text)),
            "user" to ReviewRules.userPrompt(book.subject, targets, text, avoid))
        val reply = ai.chat(messages, true, emptySet(), 0.7)
        used += reply.second
        val seen = avoid.toMutableSet()
        val out = mutableListOf<ReviewQuestion>()
        val raws = ReviewRules.parseJSON(reply.first).optJSONArray("questions") ?: return out
        for (i in 0 until raws.length()) {
            if (out.size >= targets.size) break
            val q = ReviewRules.clean(raws.opt(i), unit.skills, targets[minOf(i, targets.size - 1)]) ?: continue
            val key = ReviewRules.norm(q.text)
            if (seen.add(key)) out += q
        }
        return out
    }
}

/** The bundled banks (assets/bank/tahsili.json, qudurat.json, the repository's bank/ folder), read once. */
class BankStore(private val context: Context) {
    private val cache = HashMap<Track, BankFile?>()

    @Synchronized fun bank(track: Track): BankFile? = cache.getOrPut(track) {
        runCatching { context.assets.open("bank/${track.id}.json").use { Bank.load(it.readBytes().toString(Charsets.UTF_8)) } }
            .getOrNull()?.takeIf { it.questions.isNotEmpty() }
    }

    fun image(name: String): ByteArray? = runCatching { context.assets.open("bank/images/$name").use { it.readBytes() } }.getOrNull()
}
