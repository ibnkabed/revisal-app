package com.ibnkabed.revisal

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Every formula inside an Arabic sentence is one piece read from the left (the cases of ios/RevisalCheck/main.swift). */
@RunWith(AndroidJUnit4::class)
class FormulaTest {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun marked(text: String) = Formula.isolate(text).replace('\u2066', '⟦').replace('\u2069', '⟧')

    @Test fun cases() {
        mapOf("التفاعل N₂ + 3H₂ → 2NH₃ هو" to "التفاعل ⟦N₂ + 3H₂ → 2NH₃⟧ هو",
            "النقطة A(3, 5) تقع" to "النقطة ⟦A(3, 5)⟧ تقع",
            "المتجه ⟨5، 3⟩ هو" to "المتجه ⟦⟨5، 3⟩⟧ هو",
            "نهاية lim x→∞ (8x² + x)/(4x³) تساوي" to "نهاية ⟦lim x→∞ (8x² + x)/(4x³)⟧ تساوي",
            "المصفوفة |2 −3; 0 1| هي" to "المصفوفة ⟦|2 −3; 0 1|⟧ هي",
            "من 10–30 سنة" to "من 10–30 سنة",
            "5(2م + 2) = 10 + 2م" to "5(2م + 2) = 10 + 2م",
            "إذا كانت س³ = 343" to "إذا كانت س³ = 343",
            "العنصر و₈Y → ₉X هو" to "العنصر و⟦₈Y → ₉X⟧ هو",
            "(m∠A = 40° و m∠B = 50°)" to "(⟦m∠A = 40°⟧ و ⟦m∠B = 50°⟧)",
            "ما شحنة أيون الأمونيوم NH₄⁺؟" to "ما شحنة أيون الأمونيوم ⟦NH₄⁺⟧؟",
            "احسب 1¼ من العدد" to "احسب ⟦1¼⟧ من العدد",
            "إذا كانت س⁻³ + 5 = 6" to "إذا كانت س⟦⁻³⟧ + 5 = 6",
            "القيمة الثانية: ١٠⁻⁶" to "القيمة الثانية: ١٠⟦⁻⁶⟧",
            "عند درجة 50°C تمامًا" to "عند درجة ⟦50°C⟧ تمامًا",
            "إذا كان 2س + 6 = 12، أوجد س" to "إذا كان 2س + 6 = 12، أوجد س",
            "القيمة 10 × 10 × س = 5" to "القيمة 10 × 10 × س = 5",
            "س × −3 = 6" to "س × ⟦−3⟧ = 6",
            "س = 12 − 5" to "س = ⟦12 − 5⟧",
            "8(2√3 + ط)" to "8(⟦2√3⟧ + ط)",
            "س²/س³ + سⁿ⁻¹/سⁿ" to "س²/س³ + سⁿ⟦⁻¹⟧/سⁿ").forEach { (text, want) -> assertEquals(want, marked(text)) }
        assertEquals("\u2066−5\u2069", Formula.shown("−5"))
    }

    @Test fun everyQuestionOfTheBanks() {
        val split = Regex("""[A-Za-z0-9₀-₉⁺⁻)⟧]\s*[→⇌]\s*[A-Za-z0-9⟦]|∠\s*[A-Z0-9]|[(⟨]\s*[\-−]?[0-9]+\s*[,،]\s*[\-−]?[0-9]+\s*[)⟩]""")
        for (track in listOf(Track.QUDURAT, Track.TAHSILI)) {
            val texts = BankStore(ctx).bank(track)!!.questions.flatMap { listOf(it.text) + it.options }.filter { t -> t.any { it in '\u0600'..'\u06ff' } }
            assertEquals(emptyList<String>(), texts.filter { split.containsMatchIn(marked(it).replace(Regex("⟦.*?⟧"), "⟦⟧")) })
        }
    }

    /** A picture of real questions with a reaction, a limit and points. */
    @Test fun picture() {
        val bank = BankStore(ctx).bank(Track.TAHSILI)!!.questions
        val picked = listOf("→ 2LiOH", "lim (x→∞) (kx⁵", "بالنقطتين (4, 1)").mapNotNull { part -> bank.firstOrNull { part in it.text } }
        assertEquals(3, picked.size)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                a.setContent {
                    RevisalTheme { CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { Surface {
                        Column(Modifier.padding(16.dp, 48.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            picked.forEach { q -> QuestionBody(q, SectionTheme.of(q.section, Track.TAHSILI)); q.options.take(2).forEachIndexed { k, o -> OptionButton(optionLetters[k], o, Color.Blue, Look.IDLE, true) {} } }
                        }
                    } } }
                }
            }
            Thread.sleep(1500)
            val inst = InstrumentationRegistry.getInstrumentation()
            val dir = File(inst.targetContext.getExternalFilesDir(null), "uitest").apply { mkdirs() }
            File(dir, "20-formulas.png").outputStream().use { inst.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
