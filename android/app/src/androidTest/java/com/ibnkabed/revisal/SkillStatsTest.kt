package com.ibnkabed.revisal

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.Random

/** «اشرح لي», «مهاراتي» and the weak-skill draw, on the same cases as ios/RevisalCheck/main.swift. */
@RunWith(AndroidJUnit4::class)
class SkillStatsTest {
    private val bankQ = ReviewQuestion(id = "b1", skill = "التناظر", text = "قلم : كتابة", options = listOf("كتاب : مكتبة", "مقص : قص", "ورق : شجر", "معلم : طالب"), answer = 1)

    @Test fun explain() {
        val right = ReviewRules.explainMessages(bankQ, 1, Track.QUDURAT, true)
        val wrong = ReviewRules.explainMessages(bankQ, 3, Track.QUDURAT, false)
        val unit = ReviewRules.explainMessages(bankQ, null, Track.CURRICULUM, false, "نص الوحدة")
        assertTrue("الإجابة الصحيحة: مقص : قص" in right[1].second && "الصورة" in right[1].second && "اختيار الطالب" !in right[1].second)
        assertTrue("اختيار الطالب، وهو خطأ: معلم : طالب" in wrong[1].second && "ابدأ باختياره" in wrong[0].second && "لا تغيّر الإجابة المعتمدة" in wrong[0].second)
        assertTrue(unit[1].second.endsWith("نص الوحدة"))
        for (m in right + wrong + unit) assertTrue(m.second, !ReviewRules.mentionsLetter(m.second))
        val turned = bankQ.copy(options = bankQ.options.reversed(), answer = 2)
        assertEquals(ReviewRules.explanationKey(bankQ, 3), ReviewRules.explanationKey(turned, 0))
        assertNotEquals(ReviewRules.explanationKey(bankQ, 3), ReviewRules.explanationKey(bankQ, 0))
        assertEquals(ReviewRules.explanationKey(bankQ, null), ReviewRules.explanationKey(turned, 2))
        for (t in listOf("الخيار ب خطأ", "لأن (ج) أقرب، والبديل د بعيد", "ب) مقص")) assertTrue(t, ReviewRules.mentionsLetter(t))
        for (t in listOf("المقص أداة للقص", "الخيار بعيد عن المعنى", "دالة الجيب (س)")) assertTrue(t, !ReviewRules.mentionsLetter(t))
    }

    private fun set(day: Int, vararg answers: Pair<String, Boolean>, retry: Boolean = false, done: Boolean = true, track: Track = Track.QUDURAT) = ReviewSet(
        title = "القدرات" + if (retry) ReviewSet.RETRY_SUFFIX else "", source = ReviewSource(track, count = 10),
        questions = answers.map { ReviewQuestion(skill = it.first, text = "q", options = listOf("1", "2", "3", "4"), answer = 0, section = "verbal") },
        choices = answers.map { if (it.second) 0 else 1 }, finishedAt = if (done) "2026-01-0${day}T00:00:00Z" else null,
        unitId = if (track == Track.CURRICULUM) "u1" else null)

    @Test fun mySkills() {
        val old = set(1, "أ" to false, "أ" to false, "أ" to true, "ب" to true, "ج" to false, "" to false)
        val new = set(2, "أ" to true, "أ" to true, "أ" to false, "ب" to true, "ب" to false)
        val stats = SkillStats.of(listOf(new, old, set(3, "أ" to true, "ج" to true, retry = true), set(4, "ب" to false, done = false)))
        assertEquals(listOf("ج", "أ", "ب"), stats.map { it.skill }); assertEquals(listOf(0, 50, 67), stats.map { it.percent })
        assertEquals(listOf(1, 6, 3), stats.map { it.questions }); assertEquals(listOf(true, false, false), stats.map { it.early })
        assertTrue(stats[1].earlier == 33 && stats[1].later == 67 && stats[1].improved)
        assertNull(stats[2].earlier); assertTrue(!stats[2].improved)
        assertEquals(listOf("ج", "أ"), stats.filter { it.weak }.map { it.skill }); assertTrue(SkillStats.of(emptyList()).isEmpty())

        val unit = BookUnit(id = "u1", name = "u", pageFrom = 1, pageTo = 2, skills = listOf("أ", "ب"))
        val mine = SkillStats.of(listOf(set(1, "أ" to false, "ج" to false, "ب" to true, track = Track.CURRICULUM)))
        assertEquals(listOf("أ", "أ", "أ"), SkillStats.targets(mine, unit, 3))
        assertTrue(SkillStats.targets(mine, unit.copy(id = "u2"), 3).isEmpty())
    }

    @Test fun weakDrawKeepsTheRound() {
        val pool = (0 until 12).map { ReviewQuestion(id = "p$it", skill = if (it < 4) "أ" else "ب$it", text = "q", options = listOf("1", "2", "3", "4"), answer = 0, section = "verbal") }
        val weak = setOf(SkillStats.key("verbal", "أ"))
        val a = Bank.draw(pool, 5, setOf("p0"), weak, Random(5))
        assertEquals(setOf("p1", "p2", "p3"), a.first.take(3).map { it.id }.toSet()); assertEquals(5, a.first.size)
        val b = Bank.draw(pool, 5, a.second, weak, Random(6))
        val given = (a.first + b.first).map { it.id }.toSet()
        assertTrue(given.size == 10 && "p0" !in given)
        val end = Bank.draw(pool, 5, b.second, weak, Random(7))
        assertTrue(end.first.map { it.id }.toSet().size == 5 && end.first.any { it.id !in given && it.id != "p0" } && end.second.size == 5)
    }

    @Test fun oldData() {
        val source = ReviewSource.from(JSONObject("""{"track":"qudurat","count":5}"""))
        assertTrue(!source.weak && !source.json().has("weak"))
        assertTrue(ReviewSource.from(source.copy(weak = true).json()).weak)
    }
}
