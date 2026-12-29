package com.ibnkabed.revisal

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.random.Random

/** The rules added in 1.3, on the same cases as ios/RevisalCheck/main.swift, and what the store keeps safe. */
@RunWith(AndroidJUnit4::class)
class RulesTest {
    private val full = "نص ".repeat(100)

    @Test fun pages() {
        // one full page among many empty ones once made a whole unit count as readable
        val pages = List(28) { if (it == 25) "نص ".repeat(700) else "$it" }
        assertEquals((0 until 28).filter { it != 25 }, BookRules.unreadPages(pages))
        assertEquals(emptyList<Int>(), BookRules.unreadPages(listOf(full, full)))
        assertEquals("20–22، 25، 27–28", BookRules.pageList(listOf(20, 21, 22, 25, 27, 28)))
        assertEquals(listOf("أ", "", "ج"), ReviewRules.splitPages("[[page]]\nأ\n[[page]]\n[[page]]\nج", 3))
        assertNull(ReviewRules.splitPages("بلا علامات", 2))
    }

    @Test fun excerpts() {
        val text = (0 until 4000).joinToString(" ") { "كلمة$it" }
        val messages = listOf("system" to "s", "user" to ReviewRules.userPrompt("العلوم", listOf("أ"), text, emptyList(), "السادس"))
        assertEquals(text.length, ReviewRules.textLength(messages))
        val short = ReviewRules.shorten(messages, 6000, Random(1))
        assertTrue(short.last().second.length < 7000 && "1. أ" in short.last().second && "مقتطفات" in short.last().second)
        assertTrue("from the start and the end", Regex("كلمة\\d{1,3} ").containsMatchIn(short.last().second) && "كلمة3" in short.last().second.takeLast(1500))
        assertEquals(messages, ReviewRules.shorten(messages, 100_000))
        assertEquals(messages.dropLast(1) + ("user" to "بلا نص"), ReviewRules.shorten(messages.dropLast(1) + ("user" to "بلا نص"), 10))
    }

    private fun clean(text: String, vararg options: String) = ReviewRules.clean(JSONObject().put("skill", "x").put("text", text)
        .put("options", JSONArray(options.toList())).put("answer", 0), listOf("x"), "x")

    @Test fun weakQuestions() {
        for (t in listOf("الشكل يوضح خلية نباتية، ما الجزء المشار إليه؟", "ما الذي يبينه الرسم التالي؟", "في الشكل، ما اسم العضية؟", "What does the figure below show?"))
            assertNull(t, clean(t, "أ1", "ب1", "ج1", "د1"))
        for (t in listOf("في الشكل الرباعي، ما مجموع قياسات الزوايا؟", "فيم تتشابه الخليتان من حيث الشكل؟", "ما موقع الهيليوم في الجدول الدوري؟", "ما صفات الصورة في المرآة المستوية؟"))
            assertNotNull(t, clean(t, "أ1", "ب1", "ج1", "د1"))
        for (t in listOf("ما هو موضوع الدرس الثاني في الفصل الثاني وفق الفهرس؟", "ما عنوان الوحدة الأولى؟", "ما اسم الوحدة الثالثة؟", "كم عدد دروس هذه الوحدة؟",
            "وفقًا للفهرس، ماذا يأتي بعد الخلية؟", "في أي درس نتعلم انقسام الخلايا؟", "What is the title of the second lesson?", "Which chapter is about cells?"))
            assertNull(t, clean(t, "أ1", "ب1", "ج1", "د1"))
        for (t in listOf("ما وحدة قياس القوة؟", "ما اسم الوحدة البنائية للبروتين؟", "في أي فصل تتساقط أوراق الأشجار؟", "ما الدرس المستفاد من القصة؟",
            "ما وظيفة الفهرس في قاعدة البيانات؟", "كم عدد فصول السنة؟", "What is the name of the unit of force?"))
            assertNotNull(t, clean(t, "أ1", "ب1", "ج1", "د1"))
        assertNull(clean("هل النبات كائن حي؟", "صحيح", "خطأ", "غير معروف", "لا يمكن التحديد"))
        assertNull(clean("ما عاصمة المملكة؟", "الرياض", "جدة", "أبها", "غير معروف"))
        assertNotNull(clean("ما ناتج جمع العددين؟", "عدد صحيح", "عدد كسري", "عدد سالب", "صفر"))
    }

    @Test fun grade() {
        assertTrue("الصف: السادس" in ReviewRules.userPrompt("", listOf("أ"), "ن", emptyList(), "السادس"))
        assertTrue("الصف:" !in ReviewRules.userPrompt("", listOf("أ"), "ن", emptyList()))
        val book = Book("b", "n", pages = 3, size = 1, addedAt = "", grade = "السادس")
        assertEquals("السادس", Book.from(book.json()).grade)
        assertEquals("", Book.from(book.copy(grade = "").json()).grade)
    }

    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun store(name: String, json: String? = null, fresh: Boolean = true): Store {
        val dir = File(ctx.cacheDir, name)
        if (fresh) dir.deleteRecursively()
        if (json != null) { dir.mkdirs(); File(dir, "store.json").writeText(json) }
        return Store(ctx, dir)
    }
    private val unit = BookUnit(id = "u", name = "قديم", pageFrom = 1, pageTo = 9, skills = listOf("س"))
    private val book = JSONObject().put("books", JSONArray().put(Book("b", "n", pages = 40, size = 1, addedAt = "", units = listOf(unit)).json()))

    @Test fun editsDuringAReviewStay() {
        val s = store("edits", book.toString())
        s.updateUnit("b", unit.copy(name = "جديد"))
        s.recordAsked("b", unit, listOf(ReviewQuestion(skill = "س", text = "سؤال", options = listOf("1", "2", "3", "4"), answer = 0)))
        val now = s.book("b")!!.units.single()
        assertEquals("جديد", now.name); assertEquals(1, now.asked["س"])
        s.updateUnit("b", now.copy(pageTo = 12))
        s.recordAsked("b", unit, listOf(ReviewQuestion(skill = "س", text = "سؤال آخر", options = listOf("1", "2", "3", "4"), answer = 0)))
        s.saveUnitText("b", unit, "نص الصفحات القديمة", true)
        assertTrue(s.book("b")!!.units.single().let { it.pageTo == 12 && it.asked.isEmpty() }); assertNull(s.unitText("u"))
    }

    @Test fun textThatMissedPagesIsReadAgain() {
        val s = store("old-text", book.toString())
        File(ctx.cacheDir, "old-text/texts/u.txt").writeText("قليل")
        assertNull(s.checkedText("u")); assertEquals("قليل", s.unitText("u"))
        s.saveUnitText("b", unit, full, true)
        assertEquals(full, s.checkedText("u")); assertTrue("skills listed again", s.book("b")!!.units.single().skills.isEmpty())
    }

    @Test fun aDamagedFileIsKept() {
        val s = store("damaged", "{\"books\": [ broken")
        assertNotNull(s.notice); assertTrue(s.books.isEmpty())
        s.setExplainEach(false)
        val kept = File(ctx.cacheDir, "damaged").listFiles { f -> f.name.startsWith("store-damaged") }!!.single()
        assertTrue("broken" in kept.readText())
        assertNull(store("damaged", fresh = false).notice)
        val part = store("part", JSONObject(book.toString()).apply { getJSONArray("books").put(JSONObject()) }.toString())
        assertNotNull(part.notice); assertEquals(1, part.books.size)
        assertNull(store("new").notice)
    }
}
