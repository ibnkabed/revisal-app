package com.ibnkabed.revisal

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File

/**
 * Walks the app in the emulator: the two banks (drawn on the phone, no AI), a curriculum book written by a stand-in
 * for the student's AI provider (`FakeAi`: no key and no network in CI), «اشرح لي», the result and «أعد أخطائي»,
 * and the settings, keeping a screenshot of each step (`.github/workflows/android.yml` pulls them).
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class AppUiTest {
    @get:Rule val rule = createEmptyComposeRule()
    private lateinit var fake: FakeAi
    private lateinit var scenario: ActivityScenario<MainActivity>
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext

    /** Answers like a provider would, from the prompt it gets. */
    class FakeAi : Ai {
        var lastExplain = ""
        private var written = 0
        override val linked = listOf(LinkedProvider("gemini", "test-model", stamp()))
        override suspend fun chat(messages: List<Pair<String, String>>, jsonMode: Boolean, exclude: Set<String>, temperature: Double): Pair<String, String> {
            val system = messages.first().second
            val user = messages.last().second
            val reply = when {
                "تستخرج أقسامه" in system -> JSONObject().put("skills", JSONArray(listOf("Photosynthesis", "Plant cells", "Water cycle"))).toString()
                "مراجع أسئلة" in system -> "{\"bad\":[]}"
                "اشرح للطالب" in system -> { lastExplain = system + user; "**Because** the text says so: plants make food from light, water and carbon dioxide." }
                else -> {
                    val targets = Regex("(?m)^\\d+\\. (.+)$").findAll(user).map { it.groupValues[1] }.toList()
                    JSONObject().put("questions", JSONArray(targets.map { s ->
                        val i = written++     // a running number: no question is written twice
                        JSONObject().put("skill", s).put("text", "Question ${i + 1} about $s: what do plants need to make food?")
                            .put("options", JSONArray(listOf("Light ${i + 1}", "Sand ${i + 1}", "Salt ${i + 1}", "Iron ${i + 1}"))).put("answer", 0)
                    })).toString()
                }
            }
            return reply to "gemini"
        }
        /** The pages Gemini was asked to read, and what they weighed. */
        var pagesRead = 0
        var biggestCall = 0
        /** Holds the reply until the test opens it. */
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun gemini(files: List<ByteArray>, mime: String, prompt: String, missing: String): String {
            if (prompt != ReviewRules.TRANSCRIBE_PROMPT) return "The figure shows the answer."
            pagesRead += files.size
            gate?.await()
            biggestCall = maxOf(biggestCall, files.sumOf { it.size })
            return files.joinToString("\n") { ReviewRules.PAGE_MARK + "\nA page read from its image: plants make their food by photosynthesis, using light, water and the air around them, and store it as sugar and starch." }
        }
    }

    @Before fun open() {
        val app = ctx.applicationContext as RevisalApp
        app.state = AppState(Store(ctx), FakeAi(), BankStore(ctx))
        fake = app.state.ai as FakeAi
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After fun close() = scenario.close()

    private fun shot(name: String) {
        rule.waitForIdle()
        Thread.sleep(600)
        val inst = InstrumentationRegistry.getInstrumentation()
        val bmp = inst.uiAutomation.takeScreenshot() ?: return
        val dir = File(inst.targetContext.getExternalFilesDir(null), "uitest").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun waitFor(text: String, timeout: Long = 15_000) = rule.waitUntil(timeout) {
        rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun tap(text: String, substring: Boolean = false) {
        val m = hasText(text, substring = substring) and hasClickAction()
        val seen = runCatching { rule.waitUntil(3_000) { rule.onAllNodes(m).fetchSemanticsNodes().isNotEmpty() } }.isSuccess
        if (!seen) runCatching { rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(m) }
        rule.waitUntil(15_000) { rule.onAllNodes(m).fetchSemanticsNodes().isNotEmpty() }
        val node = rule.onAllNodes(m).onFirst()
        runCatching { node.performScrollTo() }
        node.performClick()
        rule.waitForIdle()
    }

    private fun tapOption(k: Int) = rule.onAllNodes(hasTestTag("option-" + optionLetters[k])).onFirst().performScrollTo().performClick()

    /** Answers every question of the open review: the first option each time, then «التالي» or «النتيجة». */
    private fun answerAll(prefix: String) {
        var n = 0
        // the result has no options; its text is no sign of it, since a question of the bank may hold «من» and «٪» too
        while (rule.onAllNodes(hasTestTag("option-أ")).fetchSemanticsNodes().isNotEmpty() && n < 12) {
            rule.onAllNodes(hasTestTag("option-أ")).onFirst().performScrollTo().performClick()
            rule.waitForIdle()
            if (n == 0) shot("$prefix-question-answered")
            val next = if (rule.onAllNodes(hasText("التالي") and hasClickAction()).fetchSemanticsNodes().isNotEmpty()) "التالي" else "النتيجة"
            tap(next)
            n++
        }
    }

    @Test fun test1_Tahsili() {
        waitFor("المنهج"); shot("01-curriculum-empty")
        tap("التحصيلي")
        waitFor("تقدّمك في البنك"); shot("02-tahsili")
        tap("ابدأ المراجعة")
        rule.waitUntil(15_000) { rule.onAllNodes(hasTestTag("option-أ")).fetchSemanticsNodes().isNotEmpty() }
        shot("03-tahsili-question")
        answerAll("04-tahsili")
        waitFor("٪"); shot("05-tahsili-result")
        val set = (ctx.applicationContext as RevisalApp).state.store.history(Track.TAHSILI).first()
        assertEquals(10, set.questions.size)
        assertTrue("finished", set.finishedAt != null)
        if (set.missed.isNotEmpty()) {
            tap("أعد أخطائي", substring = true)
            rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("option-أ")).fetchSemanticsNodes().isNotEmpty() }
            shot("06-retry-missed")
            tap("إغلاق")
        } else tap("إغلاق")
    }

    @Test fun test2_Qudurat() {
        tap("القدرات")
        waitFor("تقدّمك في البنك"); shot("07-qudurat")
        tap("ابدأ المراجعة")
        rule.waitUntil(15_000) { rule.onAllNodes(hasTestTag("option-أ")).fetchSemanticsNodes().isNotEmpty() }
        shot("08-qudurat-question")
        answerAll("09-qudurat")
        waitFor("٪"); shot("10-qudurat-result")
        tap("إغلاق")
        val store = (ctx.applicationContext as RevisalApp).state.store
        val weak = SkillStats.of(store.history(Track.QUDURAT)).filter { it.weak }.map { it.id }.toSet()
        val seen = store.bankSeen(Track.QUDURAT)
        tap("مهاراتي"); waitFor("مبني على"); shot("11-qudurat-skills")
        if (weak.isNotEmpty()) {
            tap("راجع مهاراتي الضعيفة")
            rule.waitUntil(15_000) { rule.onAllNodes(hasTestTag("option-أ")).fetchSemanticsNodes().isNotEmpty() }
            val set = store.history(Track.QUDURAT).first { it.source.weak }
            assertTrue("weak skills only", set.questions.all { SkillStats.key(it.section ?: "", it.skill) in weak })
            assertTrue("no question repeats", set.questions.none { it.id in seen })
            tap("إغلاق")
        }
        rule.onNode(hasContentDescription("رجوع")).performClick()
        waitFor("تقدّمك في البنك")
        rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("المراجعات السابقة")); shot("11b-qudurat-history")
    }

    @Test fun test3_Curriculum() {
        // a two-page science book, written as a real PDF
        val pdf = File(ctx.cacheDir, "Science.pdf")
        PdfDocument().apply {
            val paint = Paint().apply { textSize = 12f }
            for (p in 1..2) {
                val page = startPage(PdfDocument.PageInfo.Builder(595, 842, p).create())
                repeat(40) { line -> page.canvas.drawText("Page $p line $line: plants make their food by photosynthesis using light, water and air.", 30f, 40f + line * 18, paint) }
                finishPage(page)
            }
            pdf.outputStream().use { writeTo(it) }
            close()
        }
        val store = (ctx.applicationContext as RevisalApp).state.store
        var added: Result<Book>? = null
        added = runCatching { onMain { store.addBook(ctx, Uri.fromFile(pdf), "Science.pdf") } }
        assertTrue("the book is added: ${added?.exceptionOrNull()}", added?.isSuccess == true)
        tap("المنهج")
        waitFor("Science", 5_000); shot("12-curriculum-book")    // shows at once, without reopening the app
        tap("Science", substring = true)
        waitFor("الملف كله"); shot("13-book")
        tap("ابدأ المراجعة")
        rule.waitUntil(30_000) { rule.onAllNodes(hasTestTag("option-أ")).fetchSemanticsNodes().isNotEmpty() }
        shot("14-curriculum-question")
        // a wrong choice: the explanation is asked about it, by the options' text and never by a letter
        val first = store.history(Track.CURRICULUM).first().questions.first()
        val wrong = (first.answer + 1) % 4
        tapOption(wrong)
        tap("اشرح لي")
        waitFor("plants make food"); shot("15-explained")
        assertTrue("اختيار الطالب، وهو خطأ: ${first.options[wrong]}" in fake.lastExplain && !ReviewRules.mentionsLetter(fake.lastExplain))
        assertTrue(store.explanation(ReviewRules.explanationKey(first, wrong)) != null && store.explanation(ReviewRules.explanationKey(first, null)) == null)
        tap("التالي")
        answerAll("16-curriculum")
        waitFor("٪"); shot("17-curriculum-result")
        val set = store.history(Track.CURRICULUM).first()
        assertEquals(10, set.questions.size)
        assertTrue("skills recorded", store.sortedBooks.first().units.first().skills.size == 3)
        tap("إغلاق")
        waitFor("الوحدات")          // back in the book, not in the list
        tap("مهاراتي"); waitFor("مبني على"); shot("17b-curriculum-skills")
        val unit = store.sortedBooks.first().units.first()
        val targets = SkillStats.targets(SkillStats.of(store.history(Track.CURRICULUM)), unit, 10).toSet()
        assertTrue("some skill is weak", targets.isNotEmpty())
        tap("راجع مهاراتي الضعيفة")
        rule.waitUntil(30_000) { rule.onAllNodes(hasTestTag("option-أ")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("only the weak skills are written", store.history(Track.CURRICULUM).first { it.source.weak }.questions.all { it.skill in targets })
        tap("إغلاق")
        rule.onNode(hasContentDescription("رجوع")).performClick()
        InstrumentationRegistry.getInstrumentation().runOnMainSync { (ctx.applicationContext as RevisalApp).state.bookId = null }
    }

    private fun <T> onMain(f: suspend () -> T): T = runBlocking(Dispatchers.Main) { f() }

    /**
     * A school book as its publisher offers it: 300 MB, far more than the app's memory. It is kept whole, only the
     * chosen unit is read, only its pages without text go to Gemini and never twice, and a backup carries it all.
     */
    @Test fun test5_LargeBook() {
        val file = File(ctx.cacheDir, "Large.pdf").also { LargePdf.write(it, pages = 200, imageBytes = 1_500_000) }
        val app = (ctx.applicationContext as RevisalApp).state
        val store = app.store
        val size = file.length()
        val times = StringBuilder("heap ${Runtime.getRuntime().maxMemory() / 1_000_000} MB, book ${size / 1_000_000} MB\n")
        fun <T> timed(what: String, f: () -> T): T { val t = System.currentTimeMillis(); return f().also { times.append("$what: ${(System.currentTimeMillis() - t) / 1000.0} s\n") } }
        assertTrue("larger than the memory", size > 290_000_000 && size > Runtime.getRuntime().maxMemory())

        tap("المنهج")
        InstrumentationRegistry.getInstrumentation().runOnMainSync { app.addBook(ctx, Uri.fromFile(file), "Large.pdf") }
        timed("add") { rule.waitUntil(180_000) { !app.writing("add").running } }
        assertNull(app.writing("add").error)
        file.delete()
        val book = store.books.first { it.name == "Large" }
        assertEquals(200, book.pages); assertEquals(size, store.bookFile(book.id).length())
        waitFor("Large"); shot("20-large-book")

        // the unit is added by typing its pages; pages divisible by 3 have text, the others are drawn
        tap("Large", substring = true)
        waitFor("الكتاب محفوظ كاملًا"); shot("21-large-book-units")
        tap("أضف وحدة")
        rule.onNode(hasText("من صفحة")).performTextReplacement("120")
        rule.onNode(hasText("إلى صفحة")).performTextReplacement("131")
        shot("22-unit-pages"); tap("احفظ")
        val unit = store.book(book.id)!!.units.single()
        assertEquals(120 to 131, unit.pageFrom to unit.pageTo)

        // the review goes on when the student leaves the book
        val gate = CompletableDeferred<Unit>().also { fake.gate = it }
        tap("ابدأ المراجعة")
        waitFor("يقرأ Gemini الصفحات المصوّرة: 121–122، 124–125"); shot("22b-reading")
        rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasContentDescription("رجوع"))
        rule.onNode(hasContentDescription("رجوع")).performClick()
        rule.waitForIdle()
        gate.complete(Unit)
        timed("first review") { rule.waitUntil(300_000) { !app.writing("book|${book.id}").running } }
        assertNull(app.writing("book|${book.id}").error)
        assertEquals("only the unit's pages without text", 8, fake.pagesRead)
        assertTrue("a small request: ${fake.biggestCall}", fake.biggestCall < 8_000_000)
        assertEquals(10, store.history(Track.CURRICULUM, book.id).single().questions.size)
        tap("Large", substring = true)
        waitFor("اكتملت المراجعة"); shot("23-finished-away")
        val text = store.checkedText(unit.id)!!
        assertTrue("page 120's own text, then page 121's image", text.indexOf("Page 120 ") in 0 until text.indexOf("A page read from its image"))

        // another unit over the same pages pays for the new ones only
        onMain { store.addUnit(book.id, "Second", 125, 134) }
        val second = store.book(book.id)!!.units.last()
        timed("second review") { onMain { ReviewMaker.make(ReviewSource(Track.CURRICULUM, book.id, second.id, null, 2), store, fake, app.banks) {} } }
        assertEquals(8 + 2, fake.pagesRead)

        val backup = timed("backup") { onMain { store.exportBackup(File(ctx.cacheDir, "backup-test")) } }
        onMain { store.deleteBook(book.id) }
        assertTrue(!store.bookFile(book.id).exists())
        timed("restore") { onMain { store.restoreBackup(ctx, Uri.fromFile(backup)) } }
        assertEquals(size, store.bookFile(book.id).length()); assertEquals(2, store.book(book.id)!!.units.size)

        // a broken backup changes nothing
        val broken = File(ctx.cacheDir, "broken.zip").apply { outputStream().use { o -> backup.inputStream().use { i -> o.write(ByteArray(5_000_000).also { i.read(it) }) } } }
        assertTrue(runCatching { onMain { store.restoreBackup(ctx, Uri.fromFile(broken)) } }.isFailure)
        assertEquals(size, store.bookFile(book.id).length()); assertNotNull(store.book(book.id))
        backup.delete(); broken.delete()

        // deleting asks first
        InstrumentationRegistry.getInstrumentation().runOnMainSync { app.bookId = book.id }
        rule.waitForIdle()
        rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasContentDescription("احذف الكتاب"))     // still open, scrolled down
        rule.onNode(hasContentDescription("احذف الكتاب")).performClick(); shot("24-delete-book")
        assertNotNull(store.book(book.id))
        tap("احذف الكتاب")
        rule.waitUntil(5_000) { store.book(book.id) == null }
        assertTrue(!store.bookFile(book.id).exists())
        File(ctx.getExternalFilesDir(null), "uitest/large-book.txt").writeText(times.toString())
    }

    @Test fun test4_Settings() {
        tap("الإعدادات")
        waitFor("Google Gemini"); shot("18-settings")
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("الدعم الفني"))
        assertTrue(Support.url, Support.url.startsWith("https://ibnkabed-support.pages.dev/?app=revisal&v=${BuildConfig.VERSION_NAME}&os=android&lang=ar"))
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Revisal على GitHub"))
        shot("19-settings-about")
    }
}
