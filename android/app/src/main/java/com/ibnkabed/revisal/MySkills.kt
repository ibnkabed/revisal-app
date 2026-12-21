package com.ibnkabed.revisal

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The way into «مهاراتي» from a bank or a book. */
@Composable
fun SkillsLink(open: () -> Unit) = ElevatedCard(Modifier.fillMaxWidth().clickable(onClick = open)) {
    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.TrackChanges, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(10.dp))
        Text("مهاراتي", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
    }
}

/** «مهاراتي» of a bank or of one book, and «راجع مهاراتي الضعيفة», like ios/Revisal/Views/MySkillsView.swift. */
@Composable
fun MySkillsScreen(app: AppState, track: Track, bookId: String?, back: () -> Unit) {
    val store = app.store
    store.version
    val scope = rememberCoroutineScope()
    val prefs = LocalContext.current.getSharedPreferences("revisal.ui", 0)
    var count by remember { mutableIntStateOf(prefs.getInt("${track.id}.count", ReviewRules.DEFAULT_COUNT)) }
    var running by remember { mutableStateOf(false) }
    var lines by remember { mutableStateOf(listOf<String>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var sections by remember { mutableStateOf(listOf<Pair<String, String>>()) }
    LaunchedEffect(track) {
        if (track != Track.CURRICULUM) sections = withContext(Dispatchers.IO) { app.banks.bank(track) }?.sections?.map { it.id to it.name } ?: emptyList()
    }

    val stats = SkillStats.of(store.history(track, bookId))
    val book = store.book(bookId)
    val all = if (track == Track.CURRICULUM) book?.units?.map { it.id to it.name } ?: emptyList() else sections
    val used = stats.map { it.place }.toSet()
    val places = all.filter { it.first in used } +
        (used - all.map { it.first }.toSet()).sorted().map { it to if (track == Track.CURRICULUM) "وحدة محذوفة" else "أسئلة أخرى" }
    val anyWeak = stats.any { it.weak }

    fun start(unitId: String?) {
        running = true; error = null; lines = emptyList()
        scope.launch {
            try {
                val set = ReviewMaker.make(ReviewSource(track, bookId, unitId, null, count, weak = true), store, app.ai, app.banks) { lines = lines + it }
                lines = emptyList(); app.openSet = set.id
            } catch (e: Exception) { error = e.message }
            running = false
        }
    }
    val weakButton: @Composable (String?) -> Unit = { unitId ->
        Button({ start(unitId) }, Modifier.fillMaxWidth(), enabled = !running && (track != Track.CURRICULUM || app.ai.linked.isNotEmpty())) {
            Icon(Icons.Filled.TrackChanges, null); Spacer(Modifier.width(6.dp)); Text("راجع مهاراتي الضعيفة")
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(back, enabled = !running) { Icon(Icons.Filled.ArrowForward, "رجوع") }
            Text("مهاراتي", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (stats.isEmpty()) item { Panel { Footer("أكمل مراجعة واحدة على الأقل لتظهر مهاراتك هنا.") } }
            else {
                item {
                    Panel {
                        CountPicker(count) { count = it; prefs.edit().putInt("${track.id}.count", it).apply() }
                        if (track != Track.CURRICULUM && anyWeak) weakButton(null)
                        Footer("من مراجعاتك المكتملة، والأضعف أولًا. ولا تدخل فيها «أعد أخطائي» لأنك رأيت إجاباتها." + when {
                            !anyWeak -> " ولا مهارة عندك دون ${SkillStats.PASS_PERCENT}٪."
                            track == Track.CURRICULUM -> " و«راجع مهاراتي الضعيفة» يكتب أسئلة جديدة على ما دون ${SkillStats.PASS_PERCENT}٪ في الوحدة."
                            else -> " و«راجع مهاراتي الضعيفة» يبدأ بأسئلة لم تمر عليك مما دون ${SkillStats.PASS_PERCENT}٪، ثم يكمل من غيرها."
                        })
                    }
                }
                item { ProgressLines(lines, running, error) }
                items(places, key = { it.first }) { (id, name) ->
                    Panel {
                        Text(name, fontWeight = FontWeight.SemiBold)
                        stats.filter { it.place == id }.forEach { SkillStatRow(it) }
                        val unit = book?.units?.firstOrNull { it.id == id }
                        if (track == Track.CURRICULUM && unit != null && SkillStats.targets(stats, unit, 1).isNotEmpty()) weakButton(id)
                    }
                }
            }
        }
    }
}

@Composable
private fun SkillStatRow(s: SkillStat) {
    val color = scoreColor(s.percent)
    Column(Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row { Text(s.skill, Modifier.weight(1f), fontWeight = FontWeight.Medium); Text("${s.percent}٪", fontWeight = FontWeight.Bold, color = color) }
        LinearProgressIndicator({ s.percent / 100f }, Modifier.fillMaxWidth(), color = color)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Footer("مبني على " + questionsWord(s.questions))
            if (s.early) Text("مؤشر أولي", fontSize = 13.sp, color = Color(0xFFEF6C00))
        }
        if (s.improved) Text("تحسّنت من ${s.earlier}٪ إلى ${s.later}٪", fontSize = 13.sp, color = Color(0xFF2E7D32))
    }
}
