package com.ibnkabed.revisal

import android.graphics.BitmapFactory
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** A section's colour and symbol (ios/Revisal/Views/QuestionCard.swift). */
data class SectionTheme(val name: String, val color: Color, val icon: ImageVector) {
    companion object {
        fun of(section: String?, track: Track) = when (section) {
            "verbal" -> SectionTheme("اللفظي", Color(0xFF6B45BF), Icons.Filled.MenuBook)
            "quant" -> SectionTheme("الكمي", Color(0xFF1C73D9), Icons.Filled.Functions)
            "math" -> SectionTheme("الرياضيات", Color(0xFF0D859E), Icons.Filled.Calculate)
            "physics" -> SectionTheme("الفيزياء", Color(0xFFD96B14), Icons.Filled.Bolt)
            "chemistry" -> SectionTheme("الكيمياء", Color(0xFFCC3366), Icons.Filled.Science)
            "biology" -> SectionTheme("الأحياء", Color(0xFF29944D), Icons.Filled.Eco)
            else -> SectionTheme(track.title, Indigo, Icons.Filled.Book)
        }
    }
}

/** Answering a review one question at a time, then its result; «حدّث» and «أعد أخطائي». */
@Composable
fun RunScreen(app: AppState, setId: String, close: () -> Unit) {
    val store = app.store
    store.version
    var index by remember(setId) { mutableIntStateOf(0) }
    val place = "run|$setId"
    val writing = app.writing(place)
    val refreshing = writing.running
    val error = writing.error
    OnScreen(app, place)
    val set = store.reviewSet(setId)

    fun refresh() {
        app.write(place, set?.source ?: return)
    }

    fun retry() {
        val s = set ?: return
        if (s.missed.isEmpty()) return
        val next = ReviewSet(title = s.title + if (s.isRetry) "" else ReviewSet.RETRY_SUFFIX, source = s.source, questions = ReviewRules.balanceKeepingFixed(s.missed), unitId = s.unitId)
        store.add(next); app.openSet = next.id
    }

    Scaffold(topBar = {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(close, enabled = !refreshing) { Text("إغلاق") }
            Text(set?.title ?: "", Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, textAlign = TextAlign.Center)
            TextButton(::refresh, enabled = !refreshing && set != null) { Icon(Icons.Filled.Refresh, null); Text("حدّث") }
        }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when {
                refreshing || error != null -> Column(Modifier.padding(16.dp)) { ProgressLines(writing.lines, refreshing, error) }
                set == null -> Text("المراجعة غير موجودة", Modifier.align(Alignment.Center))
                set.finishedAt != null -> ResultView(app, set, ::retry, ::refresh)
                else -> QuestionPage(app, set, index, store.explainEach, { index = it }) { store.finish(set.id) }
            }
        }
    }
}

@Composable
fun QuestionPage(app: AppState, set: ReviewSet, index: Int, explain: Boolean, go: (Int) -> Unit, finish: () -> Unit) {
    val i = index.coerceIn(0, maxOf(set.questions.size - 1, 0))
    val q = set.questions[i]
    val chosen = set.choices[i]
    val theme = SectionTheme.of(q.section, set.source.track)
    val scope = rememberCoroutineScope()
    fun next() { if (i + 1 < set.questions.size) go(i + 1) else finish() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (i == 0) set.note?.let { Note(it) }
        LinearProgressIndicator({ (i + if (chosen == null) 0 else 1).toFloat() / set.questions.size }, Modifier.fillMaxWidth(), color = theme.color)
        ElevatedCard(shape = RoundedCornerShape(20.dp)) {
            Box(Modifier.fillMaxWidth().height(5.dp).background(theme.color))
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                QuestionHeader(theme, q.skill, i + 1, set.questions.size)
                q.image?.let { name -> app.banks.image(name)?.let { bytes -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }?.let { bmp ->
                    Image(bmp.asImageBitmap(), null, Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(12.dp))
                        .border(1.dp, theme.color.copy(alpha = 0.25f), RoundedCornerShape(12.dp)).padding(8.dp), contentScale = ContentScale.FillWidth)
                } }
                QuestionBody(q, theme)
            }
        }
        q.options.forEachIndexed { k, o ->
            OptionButton(optionLetters[k], o, theme.color, optionState(k, chosen, q.answer, explain), enabled = chosen == null) {
                app.store.choose(set.id, i, k)
                if (!explain) scope.launch { kotlinx.coroutines.delay(350); next() }
            }
        }
        if (explain && chosen != null) {
            Feedback(chosen == q.answer, q.options[q.answer], optionLetters[q.answer], q.explanation)
            ExplainBox(app, q, chosen, set.source.track, set.unitId)
            Button(::next, Modifier.fillMaxWidth().height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = theme.color)) {
                Text(if (i + 1 < set.questions.size) "التالي" else "النتيجة")
            }
        }
    }
}

@Composable
fun QuestionHeader(theme: SectionTheme, skill: String, number: Int, total: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.background(theme.color, CircleShape).padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(theme.icon, null, tint = Color.White, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(4.dp))
            Text(theme.name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        if (skill.isNotEmpty() && skill != theme.name) Text(skill, color = theme.color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            modifier = Modifier.weight(1f, fill = false).background(theme.color.copy(alpha = 0.13f), CircleShape).padding(horizontal = 10.dp, vertical = 5.dp))
        Spacer(Modifier.weight(1f))
        Text("$number/$total", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The body of the question, by its template: plain, a passage, a comparison, an analogy, or the odd word out. */
@Composable
fun QuestionBody(q: ReviewQuestion, theme: SectionTheme) {
    val text = q.text
    val split = text.indexOf("\n\n")
    val first = text.indexOf("القيمة الأولى:")
    val second = text.indexOf("القيمة الثانية:")
    val parts = text.split(" : ")
    when {
        split > 120 -> {
            var open by remember(q.id) { mutableStateOf(true) }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.fillMaxWidth().background(theme.color.copy(alpha = 0.07f), RoundedCornerShape(14.dp)).padding(12.dp).animateContentSize()) {
                    Row(Modifier.clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Description, null, tint = theme.color); Spacer(Modifier.width(6.dp))
                        Text("النص", color = theme.color, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = theme.color)
                    }
                    if (open) Text(Formula.shown(text.substring(0, split)), fontSize = 15.sp, lineHeight = 24.sp, modifier = Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()))
                }
                Stem(text.substring(split + 2))
            }
        }
        first >= 0 && second > first -> {
            val intro = text.substring(0, first).replace("قارن بين:", "").trim(' ', '،', ',', ':')
            val a = text.substring(first + "القيمة الأولى:".length, second).trim(' ', '،', ',')
            val b = text.substring(second + "القيمة الثانية:".length).trim(' ', '،', ',')
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("قارن بين", color = theme.color, fontWeight = FontWeight.Bold)
                if (intro.isNotEmpty()) Text(Formula.shown(intro))
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).background(theme.color.copy(alpha = 0.07f), RoundedCornerShape(14.dp))
                    .border(1.dp, theme.color.copy(alpha = 0.35f), RoundedCornerShape(14.dp))) {
                    ValueCell("القيمة الأولى", a, theme, Modifier.weight(1f))
                    Box(Modifier.width(1.dp).fillMaxHeight().background(theme.color.copy(alpha = 0.3f)))
                    ValueCell("القيمة الثانية", b, theme, Modifier.weight(1f))
                }
            }
        }
        q.skill == "المفردة الشاذة" -> Text("أي الكلمات لا تنتمي إلى المجموعة؟", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        parts.size == 2 && text.length <= 40 && !text.contains("؟") -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Text("اختر العلاقة المشابهة", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
            Row(Modifier.fillMaxWidth().background(theme.color.copy(alpha = 0.08f), RoundedCornerShape(14.dp)).padding(vertical = 14.dp),
                horizontalArrangement = Arrangement.Center) {
                Text(Formula.shown(parts[0]), fontSize = 22.sp, fontWeight = FontWeight.Bold); Text("  :  ", fontSize = 22.sp, color = theme.color); Text(Formula.shown(parts[1]), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
        }
        else -> Stem(text)
    }
}

@Composable private fun Stem(text: String) = Text(Formula.shown(text), fontSize = 19.sp, fontWeight = FontWeight.SemiBold, lineHeight = 28.sp)

@Composable
private fun ValueCell(title: String, value: String, theme: SectionTheme, modifier: Modifier) {
    Column(modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = theme.color, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(Formula.shown(value), fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

enum class Look { IDLE, PICKED, RIGHT, WRONG, DIM }

fun optionState(k: Int, chosen: Int?, answer: Int, reveal: Boolean): Look = when {
    chosen == null -> Look.IDLE
    !reveal -> if (k == chosen) Look.PICKED else Look.DIM
    k == answer -> Look.RIGHT
    k == chosen -> Look.WRONG
    else -> Look.DIM
}

@Composable
fun OptionButton(letter: String, text: String, tint: Color, state: Look, enabled: Boolean, onClick: () -> Unit) {
    val color = when (state) { Look.RIGHT -> Color(0xFF2E7D32); Look.WRONG -> Color(0xFFD32F2F); else -> tint }
    val strong = state != Look.IDLE && state != Look.DIM
    Row(Modifier.fillMaxWidth().alpha(if (state == Look.DIM) 0.5f else 1f).background(color.copy(alpha = if (state == Look.IDLE) 0.05f else 0.14f), RoundedCornerShape(14.dp))
        .border(BorderStroke(if (state == Look.IDLE) 1.dp else 2.dp, color.copy(alpha = if (state == Look.IDLE) 0.3f else 0.9f)), RoundedCornerShape(14.dp))
        .clickable(enabled = enabled, onClick = onClick).padding(14.dp).testTag("option-$letter"), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(30.dp).background(if (strong) color else color.copy(alpha = 0.15f), CircleShape), contentAlignment = Alignment.Center) {
            Text(letter, fontWeight = FontWeight.Bold, color = if (strong) Color.White else color)
        }
        Spacer(Modifier.width(12.dp))
        Text(Formula.shown(text), Modifier.weight(1f))
        if (state == Look.RIGHT) Icon(Icons.Filled.CheckCircle, null, tint = Color(0xFF2E7D32))
        if (state == Look.WRONG) Icon(Icons.Filled.Cancel, null, tint = Color(0xFFD32F2F))
    }
}

@Composable
fun Feedback(right: Boolean, answer: String, letter: String, explanation: String) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (right) Icons.Filled.Verified else Icons.Filled.Lightbulb, null, tint = if (right) Color(0xFF2E7D32) else Color(0xFFEF6C00))
            Spacer(Modifier.width(6.dp))
            Text(if (right) "إجابة صحيحة" else "الإجابة الصحيحة: $letter) ${Formula.shown(answer)}", fontWeight = FontWeight.Bold, color = if (right) Color(0xFF2E7D32) else Color(0xFFEF6C00))
        }
        if (explanation.isNotEmpty()) Text(Formula.shown(explanation))
    }
}

/** What the student should know about these questions. */
@Composable
fun Note(text: String) = Row(Modifier.fillMaxWidth().background(Color(0xFFEF6C00).copy(alpha = 0.12f), RoundedCornerShape(12.dp)).padding(12.dp)) {
    Icon(Icons.Filled.Info, null, tint = Color(0xFFEF6C00)); Spacer(Modifier.width(8.dp)); Text(text, fontSize = 14.sp)
}

/** The score, then every question with the student's choice and the right answer. */
@Composable
fun ResultView(app: AppState, set: ReviewSet, retry: () -> Unit, refresh: () -> Unit) {
    val verdict = when { set.percent == 100 -> "ممتاز، فهمك للمحتوى كامل"; set.percent >= 85 -> "ممتاز، راجع ما أخطأت فيه"; set.percent >= 60 -> "جيد، وتحتاج مراجعة بعض النقاط"; else -> "راجع هذا الجزء ثم أعد المحاولة" }
    val skills = set.questions.indices.filter { set.questions[it].skill.isNotEmpty() }.groupBy { set.questions[it].skill }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Panel {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${set.correct} من ${set.questions.size}", fontSize = 44.sp, fontWeight = FontWeight.Bold, color = scoreColor(set.percent))
                    Text(verdict, fontWeight = FontWeight.SemiBold)
                    Text("${set.percent}٪", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (set.missed.isNotEmpty()) TextButton(retry) { Icon(Icons.Filled.Undo, null); Text("أعد أخطائي (${set.missed.size})") }
                TextButton(refresh) { Icon(Icons.Filled.Refresh, null); Text(if (set.source.track == Track.CURRICULUM) "حدّث: أسئلة جديدة" else "حدّث: أسئلة أخرى من البنك") }
            }
        }
        set.note?.let { item { Note(it) } }
        if (skills.size > 1) item {
            Panel {
                Text("حسب المهارة", fontWeight = FontWeight.SemiBold)
                skills.forEach { (skill, idx) ->
                    val right = idx.count { set.choices[it] == set.questions[it].answer }
                    Row { Text(skill, Modifier.weight(1f), maxLines = 2); Text("$right/${idx.size}", color = if (right == idx.size) Color(0xFF2E7D32) else Color(0xFFEF6C00)) }
                }
            }
        }
        item { Text("الأسئلة", fontWeight = FontWeight.SemiBold) }
        itemsIndexed(set.questions, key = { _, q -> q.id }) { i, q -> AnswerRow(app, i + 1, q, set.choices[i], set.source.track, set.unitId) }
    }
}

@Composable
fun AnswerRow(app: AppState, n: Int, q: ReviewQuestion, chosen: Int?, track: Track, unitId: String?) {
    val right = chosen == q.answer
    Panel {
        Row(verticalAlignment = Alignment.Top) {
            Icon(if (right) Icons.Filled.CheckCircle else Icons.Filled.Cancel, null, tint = if (right) Color(0xFF2E7D32) else Color(0xFFD32F2F))
            Spacer(Modifier.width(6.dp)); Text("\u200F$n. ${Formula.shown(q.text)}", fontWeight = FontWeight.Medium)
        }
        if (q.skill.isNotEmpty()) Text(q.skill, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
        if (chosen != null && !right) Text("إجابتك: ${optionLetters[chosen]}) ${Formula.shown(q.options[chosen])}", color = Color(0xFFD32F2F), fontSize = 14.sp)
        else if (chosen == null) Text("لم تُجب", color = Color(0xFFD32F2F), fontSize = 14.sp)
        Text("الصحيحة: ${optionLetters[q.answer]}) ${Formula.shown(q.options[q.answer])}", color = Color(0xFF2E7D32), fontSize = 14.sp)
        if (q.explanation.isNotEmpty()) Footer(q.explanation)
        ExplainBox(app, q, chosen, track, unitId)
    }
}

/** «اشرح لي»: the student's own linked provider explains why the answer is right, starting from the student's
 *  own choice when it was wrong, once for each choice; kept on the phone. One from before 1.2 stays readable. */
@Composable
fun ExplainBox(app: AppState, q: ReviewQuestion, chosen: Int?, track: Track, unitId: String?) {
    if (q.explanation.isNotEmpty()) return
    val scope = rememberCoroutineScope()
    var asking by remember(q.id) { mutableStateOf(false) }
    var error by remember(q.id) { mutableStateOf<String?>(null) }
    app.store.version
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val key = ReviewRules.explanationKey(q, chosen)
        val saved = app.store.explanation(key)
        val old = if (saved == null) app.store.explanation(q.id) else null
        (saved ?: old)?.let {
            Text(if (saved == null) "شرح محفوظ من قبل" else "الشرح", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(Formula.shown(it), fontSize = 15.sp)
            if (old != null && ReviewRules.mentionsLetter(old)) Text("قد تشير الحروف في هذا الشرح إلى ترتيب سابق للخيارات.", fontSize = 12.sp, color = Color(0xFFEF6C00))
        }
        when {
            saved != null -> {}
            asking -> Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("أطلب الشرح…") }
            else -> OutlinedButton({
                if (app.ai.linked.isEmpty()) { error = "الشرح يكتبه الذكاء الاصطناعي بمفتاحك المجاني: اربط مزوّدًا من «الإعدادات»، وGemini يكفي."; return@OutlinedButton }
                asking = true; error = null
                scope.launch {
                    try {
                        val image = q.image?.let { name -> app.banks.image(name)?.let { it to name.substringAfterLast('.').lowercase() } }
                        val messages = ReviewRules.explainMessages(q, chosen, track, image != null, unitId?.let { app.store.unitText(it) })
                        val reply = if (image != null) {
                            app.ai.gemini(listOf(image.first), mapOf("png" to "image/png", "webp" to "image/webp")[image.second] ?: "image/jpeg",
                                messages.joinToString("\n\n") { it.second }, "في هذا السؤال شكل يراه Gemini وحده: اربط Gemini من «الإعدادات» ليشرحه.")
                        } else app.ai.chat(messages, false, emptySet(), 0.3).first
                        val text = ReviewRules.cleanExplanation(reply)
                        if (text == null) error = "لم يصل شرح. جرّب مرة أخرى." else app.store.saveExplanation(key, text)
                    } catch (e: Exception) { error = e.message }
                    asking = false
                }
            }) { Icon(Icons.Filled.ChatBubbleOutline, null); Spacer(Modifier.width(6.dp)); Text(if (old == null) "اشرح لي" else "اشرح لي من جديد") }
        }
        error?.let { Text(it, color = Color(0xFFD32F2F), fontSize = 14.sp) }
    }
}
