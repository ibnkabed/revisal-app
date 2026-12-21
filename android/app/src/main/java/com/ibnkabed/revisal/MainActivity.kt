package com.ibnkabed.revisal

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Everything the screens share. */
class AppState(val store: Store, val ai: Ai, val banks: BankStore) {
    var openSet by mutableStateOf<String?>(null)
    /** «مهاراتي» of a bank (null) or of one book, over the tab it was opened from. */
    var skillsOf by mutableStateOf<Pair<Track, String?>?>(null)
    /** The open book, here so it is still open after a review or «مهاراتي». */
    var bookId by mutableStateOf<String?>(null)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = (application as? RevisalApp)?.state ?: AppState(Store(this), AIClient(this), BankStore(this))
        setContent { RevisalTheme { CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { Root(app) } } }
    }
}

/** Holds one AppState for the process, so the UI tests can put a stand-in AI in it before the screen opens. */
class RevisalApp : android.app.Application() {
    lateinit var state: AppState
    override fun onCreate() {
        super.onCreate()
        state = AppState(Store(this), AIClient(this), BankStore(this))
    }
}

val Indigo = Color(0xFF3F51B5)

@Composable
fun RevisalTheme(content: @Composable () -> Unit) {
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    MaterialTheme(colorScheme = if (dark) darkColorScheme(primary = Color(0xFF8C9EFF)) else lightColorScheme(primary = Indigo), content = content)
}

@Composable
fun Root(app: AppState) {
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    val open = app.openSet
    if (open != null) {
        BackHandler { app.openSet = null }
        RunScreen(app, open) { app.openSet = null }
        return
    }
    app.skillsOf?.let { (track, book) ->
        BackHandler { app.skillsOf = null }
        MySkillsScreen(app, track, book) { app.skillsOf = null }
        return
    }
    Scaffold(bottomBar = {
        NavigationBar {
            listOf(Triple("المنهج", Icons.Filled.MenuBook, 0), Triple("التحصيلي", Icons.Filled.School, 1),
                Triple("القدرات", Icons.Filled.Psychology, 2), Triple("الإعدادات", Icons.Filled.Settings, 3)).forEach { (label, icon, i) ->
                NavigationBarItem(tab == i, { tab = i }, { Icon(icon, null) }, label = { Text(label) })
            }
        }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> CurriculaScreen(app)
                1 -> BankScreen(app, Track.TAHSILI)
                2 -> BankScreen(app, Track.QUDURAT)
                else -> SettingsScreen(app)
            }
        }
    }
}

@Composable
fun Title(text: String) = Text(text, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 4.dp))

@Composable
fun Panel(content: @Composable ColumnScope.() -> Unit) = ElevatedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
fun Footer(text: String) = Text(text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun CountPicker(count: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("عدد الأسئلة", Modifier.weight(1f))
        IconButton({ if (count > ReviewRules.MIN_COUNT) onChange(count - 1) }) { Icon(Icons.Filled.Remove, "أقل") }
        Text("$count", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        IconButton({ if (count < ReviewRules.MAX_COUNT) onChange(count + 1) }) { Icon(Icons.Filled.Add, "أكثر") }
    }
}

@Composable
fun ProgressLines(lines: List<String>, running: Boolean, error: String?) {
    if (!running && lines.isEmpty() && error == null) return
    Panel {
        lines.forEach { Text(it, fontSize = 14.sp) }
        if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(it, color = Color(0xFFD32F2F)) }
    }
}

fun scoreColor(p: Int) = if (p >= 85) Color(0xFF2E7D32) else if (p >= 60) Color(0xFFEF6C00) else Color(0xFFD32F2F)

fun day(stamp: String): String = runCatching {
    DateTimeFormatter.ofPattern("d MMM yyyy، h:mm a", Locale("ar")).format(Instant.parse(stamp).atZone(ZoneId.systemDefault()))
}.getOrDefault("")

@Composable
fun HistoryRow(set: ReviewSet, onOpen: () -> Unit, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(set.title, maxLines = 1); Text(day(set.createdAt), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (set.finishedAt != null) Text("${set.correct}/${set.questions.size}", fontWeight = FontWeight.Bold, color = scoreColor(set.percent))
        else Text("لم تكتمل", fontSize = 12.sp, color = Color(0xFFEF6C00))
        IconButton(onDelete) { Icon(Icons.Filled.DeleteOutline, "احذف", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

fun LazyListScope.history(app: AppState, list: List<ReviewSet>) {
    if (list.isEmpty()) return
    item { Text("المراجعات السابقة", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp)) }
    items(list, key = { it.id }) { s -> HistoryRow(s, { app.openSet = s.id }) { app.store.deleteSet(s.id) } }
}

// المنهج

@Composable
fun CurriculaScreen(app: AppState) {
    val store = app.store
    val context = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }
    store.version
    app.bookId?.let { id ->
        BackHandler { app.bookId = null }
        BookScreen(app, id) { app.bookId = null }
        return
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        var name = "كتاب"
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) }
        }
        error = try { store.addBook(context, uri, name); null } catch (e: Exception) { e.message }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Title("المنهج") }
                FilledTonalButton({ pick.launch(arrayOf("application/pdf")) }) { Icon(Icons.Filled.NoteAdd, null); Spacer(Modifier.width(6.dp)); Text("أضف كتابًا أو ملخصًا") }
            }
        }
        if (app.ai.linked.isEmpty()) item {
            Panel { Row { Icon(Icons.Filled.Key, null, tint = Color(0xFFEF6C00)); Spacer(Modifier.width(8.dp)); Text("اربط مزوّد ذكاء اصطناعي من «الإعدادات» ليكتب أسئلة كتبك وملخصاتك: Gemini مجاني ويكفي.", color = Color(0xFFEF6C00)) } }
        }
        if (store.books.isEmpty()) item {
            Panel {
                Text("أضف كتاب أي مادة أو ملخصًا لها بصيغة PDF", fontWeight = FontWeight.Bold)
                Footer("ثم حدّد وحداته بصفحاتها (والملخص القصير يُراجع كله)، واختر وحدة وعدد الأسئلة. يكتب الذكاء الاصطناعي أسئلة «اختر الإجابة الصحيحة» من أربعة خيارات، موزعة على أقسام الوحدة ومهاراتها، وتحت كل سؤال زر «اشرح لي» إن أردت شرح إجابته.")
            }
        }
        items(store.sortedBooks, key = { it.id }) { b ->
            ElevatedCard(Modifier.fillMaxWidth().clickable { app.bookId = b.id }, shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text(b.name, fontWeight = FontWeight.Bold)
                    Footer((if (b.subject.isEmpty()) "" else b.subject + " · ") + pagesWord(b.pages) + " · " + unitsWord(b.units.size))
                }
            }
        }
        error?.let { item { Text(it, color = Color(0xFFD32F2F)) } }
    }
}

@Composable
fun BookScreen(app: AppState, bookId: String, back: () -> Unit) {
    val store = app.store
    store.version
    val book = store.book(bookId) ?: run { back(); return }
    val scope = rememberCoroutineScope()
    val prefs = LocalContext.current.getSharedPreferences("revisal.ui", 0)
    var count by remember { mutableIntStateOf(prefs.getInt("curriculum.count", ReviewRules.DEFAULT_COUNT)) }
    var unitId by remember { mutableStateOf("") }
    var name by remember(bookId) { mutableStateOf(book.name) }
    var subject by remember(bookId) { mutableStateOf(book.subject) }
    var editing by remember { mutableStateOf<Pair<BookUnit, Boolean>?>(null) }
    var running by remember { mutableStateOf(false) }
    var lines by remember { mutableStateOf(listOf<String>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var pickUnit by remember { mutableStateOf(false) }
    fun saveInfo() { if (name != book.name || subject != book.subject) store.updateBook(bookId, name, subject) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ saveInfo(); back() }) { Icon(Icons.Filled.ArrowForward, "رجوع") }
                Text(book.name, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
        item {
            Panel {
                Text("الملف", fontWeight = FontWeight.SemiBold)
                OutlinedTextField(name, { name = it }, label = { Text("اسم الكتاب أو الملخص") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(subject, { subject = it }, label = { Text("المادة (مثال: لغتي، العلوم، English)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row { Text("الصفحات", Modifier.weight(1f)); Text("${book.pages}") }
                if (name != book.name || subject != book.subject) TextButton(::saveInfo) { Text("احفظ") }
            }
        }
        item {
            Panel {
                Text("الوحدات", fontWeight = FontWeight.SemiBold)
                book.units.forEach { u ->
                    Row(Modifier.fillMaxWidth().clickable { editing = u to false }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(u.name)
                            Footer(u.pagesText + if (u.skills.isEmpty()) "" else " · " + skillsWord(u.skills.size))
                        }
                        IconButton({ store.deleteUnit(bookId, u.id) }) { Icon(Icons.Filled.DeleteOutline, "احذف الوحدة") }
                    }
                }
                TextButton({
                    val from = minOf((book.units.lastOrNull()?.pageTo ?: 0) + 1, book.pages)
                    editing = BookUnit(name = "", pageFrom = from, pageTo = minOf(from + 9, book.pages)) to true
                }) { Icon(Icons.Filled.Add, null); Text("أضف وحدة") }
                Footer("سمِّ كل وحدة وحدّد صفحاتها كما في الملف نفسه، ${BookRules.MAX_PAGES} صفحة على الأكثر. ويستخرج الذكاء الاصطناعي أقسام الوحدة ومهاراتها في أول مراجعة لها.")
            }
        }
        if (book.units.isNotEmpty()) item {
            Panel {
                Text("مراجعة", fontWeight = FontWeight.SemiBold)
                Box {
                    OutlinedButton({ pickUnit = true }, Modifier.fillMaxWidth()) {
                        Text("الوحدة: " + (book.units.firstOrNull { it.id == unitId }?.name ?: "عشوائية من الوحدات"))
                    }
                    DropdownMenu(pickUnit, { pickUnit = false }) {
                        DropdownMenuItem({ Text("عشوائية من الوحدات") }, { unitId = ""; pickUnit = false })
                        book.units.forEach { u -> DropdownMenuItem({ Text(u.name) }, { unitId = u.id; pickUnit = false }) }
                    }
                }
                CountPicker(count) { count = it; prefs.edit().putInt("curriculum.count", it).apply() }
                Button({
                    saveInfo(); running = true; error = null; lines = emptyList()
                    scope.launch {
                        try {
                            val set = ReviewMaker.make(ReviewSource(Track.CURRICULUM, bookId, unitId.ifEmpty { null }, null, count), store, app.ai, app.banks) { lines = lines + it }
                            lines = emptyList(); app.openSet = set.id
                        } catch (e: Exception) { error = e.message }
                        running = false
                    }
                }, Modifier.fillMaxWidth(), enabled = !running && app.ai.linked.isNotEmpty()) { Icon(Icons.Filled.PlayArrow, null); Text("ابدأ المراجعة") }
                Footer("كل سؤال يبيّن القسم أو المهارة التي يقيسها، وكلما زاد العدد تنوّعت المهارات حتى تغطي الوحدة كلها. وزر «حدّث» يأتي بأسئلة جديدة لم تُسأل من قبل.")
            }
        }
        item { ProgressLines(lines, running, error) }
        val reviews = store.history(Track.CURRICULUM, bookId)
        if (reviews.isNotEmpty()) item { SkillsLink { app.skillsOf = Track.CURRICULUM to bookId } }
        history(app, reviews)
    }

    editing?.let { (u, isNew) -> UnitDialog(app, book, u, isNew) { editing = null } }
}

@Composable
fun UnitDialog(app: AppState, book: Book, start: BookUnit, isNew: Boolean, done: () -> Unit) {
    var name by remember { mutableStateOf(start.name) }
    var from by remember { mutableIntStateOf(start.pageFrom) }
    var to by remember { mutableIntStateOf(start.pageTo) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = done, title = { Text(if (isNew) "وحدة جديدة" else "الوحدة") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("اسم الوحدة (مثال: الوحدة الأولى)") }, singleLine = true)
            Stepper("من صفحة $from", { if (from > 1) from-- }, { if (from < book.pages) from++ })
            Stepper("إلى صفحة $to", { if (to > 1) to-- }, { if (to < book.pages) to++ })
            if (start.skills.isNotEmpty()) {
                Text("أقسام الوحدة ومهاراتها", fontWeight = FontWeight.SemiBold)
                start.skills.forEach { s -> Row { Text(s, Modifier.weight(1f), fontSize = 13.sp); Text("${start.asked[s] ?: 0}", fontSize = 13.sp) } }
                Footer("بجانب كل مهارة عدد ما سُئل فيها. تغيير الصفحات يجعل الذكاء الاصطناعي يستخرجها من جديد.")
            }
            error?.let { Text(it, color = Color(0xFFD32F2F)) }
        }
    }, confirmButton = {
        TextButton({
            error = try {
                if (isNew) app.store.addUnit(book.id, name, from, to) else app.store.updateUnit(book.id, start.copy(name = name, pageFrom = from, pageTo = to))
                done(); null
            } catch (e: Exception) { e.message }
        }) { Text("احفظ") }
    }, dismissButton = { TextButton(done) { Text("إلغاء") } })
}

@Composable
fun Stepper(label: String, minus: () -> Unit, plus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        IconButton(minus) { Icon(Icons.Filled.Remove, "أقل") }
        IconButton(plus) { Icon(Icons.Filled.Add, "أكثر") }
    }
}

// التحصيلي والقدرات

@Composable
fun BankScreen(app: AppState, track: Track) {
    val store = app.store
    store.version
    val scope = rememberCoroutineScope()
    val prefs = LocalContext.current.getSharedPreferences("revisal.ui", 0)
    var count by remember(track) { mutableIntStateOf(prefs.getInt("${track.id}.count", ReviewRules.DEFAULT_COUNT)) }
    var section by remember(track) { mutableStateOf(prefs.getString("${track.id}.section", "") ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    var pick by remember { mutableStateOf(false) }
    var bank by remember(track) { mutableStateOf<BankFile?>(null) }
    var loaded by remember(track) { mutableStateOf(false) }
    LaunchedEffect(track) { bank = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.banks.bank(track) }; loaded = true }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Title(track.title) }
        val b = bank
        if (!loaded) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        else if (b == null) item {
            Panel { Text("بنك أسئلة ${track.title} يُجهَّز", fontWeight = FontWeight.Bold); Footer("تصل أسئلته في تحديث قادم للتطبيق، وتعمل بلا إنترنت ولا مفتاح.") }
        } else {
            item {
                Panel {
                    Box {
                        OutlinedButton({ pick = true }, Modifier.fillMaxWidth()) { Text("القسم: " + (b.sections.firstOrNull { it.id == section }?.name ?: "كل الأقسام")) }
                        DropdownMenu(pick, { pick = false }) {
                            DropdownMenuItem({ Text("كل الأقسام") }, { section = ""; prefs.edit().putString("${track.id}.section", "").apply(); pick = false })
                            b.sections.forEach { s -> DropdownMenuItem({ Text(s.name) }, { section = s.id; prefs.edit().putString("${track.id}.section", s.id).apply(); pick = false }) }
                        }
                    }
                    CountPicker(count) { count = it; prefs.edit().putInt("${track.id}.count", it).apply() }
                    Button({
                        scope.launch {
                            try {
                                val set = ReviewMaker.make(ReviewSource(track, section = section.ifEmpty { null }, count = count), store, app.ai, app.banks) {}
                                error = null; app.openSet = set.id
                            } catch (e: Exception) { error = e.message }
                        }
                    }, Modifier.fillMaxWidth()) { Icon(Icons.Filled.PlayArrow, null); Text("ابدأ المراجعة") }
                    error?.let { Text(it, color = Color(0xFFD32F2F)) }
                    Footer("تأتي الأسئلة من بنك ${track.title} بلا تكرار حتى تمر عليها كلها، ثم تبدأ دورة جديدة. وبعد كل اختيار تظهر الإجابة الصحيحة.")
                }
            }
            item { SkillsLink { app.skillsOf = track to null } }
            item {
                Panel {
                    Text("تقدّمك في البنك", fontWeight = FontWeight.SemiBold)
                    val seen = store.bankSeen(track)
                    (b.sections.map { it.name to Bank.pool(b, it.id) } + ("المجموع" to b.questions)).forEach { (title, pool) ->
                        val done = pool.count { it.id in seen }
                        Row { Text(title, Modifier.weight(1f)); Text("$done من ${pool.size}", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        LinearProgressIndicator({ done.toFloat() / maxOf(pool.size, 1) }, Modifier.fillMaxWidth())
                    }
                }
            }
        }
        history(app, store.history(track))
    }
}

// الإعدادات

@Composable
fun SettingsScreen(app: AppState) {
    val store = app.store
    store.version
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = app.ai as? AIClient
    val keys = remember { mutableStateMapOf<String, String>() }
    val messages = remember { mutableStateMapOf<String, String>() }
    var linking by remember { mutableStateOf<String?>(null) }
    var backupMessage by remember { mutableStateOf<String?>(null) }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { restoreUri = it }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Title("الإعدادات") }
        item { Text("الذكاء الاصطناعي", fontWeight = FontWeight.SemiBold) }
        items(AIProviders.all, key = { it.id }) { p ->
            val mine = app.ai.linked.firstOrNull { it.id == p.id }
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(p.name, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    Text(if (p.free) "مجاني" else "رخيص", fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.background((if (p.free) Color(0xFF2E7D32) else Color(0xFFEF6C00)).copy(alpha = 0.15f), CircleShape).padding(horizontal = 8.dp, vertical = 2.dp))
                    Spacer(Modifier.weight(1f))
                    if (mine != null) Icon(Icons.Filled.Verified, null, tint = Color(0xFF2E7D32))
                }
                Footer(p.note)
                if (mine != null) {
                    Footer("النموذج: ${mine.model}")
                    mine.lastError?.let { Text("آخر خطأ: $it", fontSize = 12.sp, color = Color(0xFFD32F2F)) }
                    TextButton({ client?.unlink(p.id) }) { Text("ألغِ الربط", color = Color(0xFFD32F2F)) }
                } else {
                    TextButton({ context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.keyUrl))) }) { Icon(Icons.Filled.OpenInBrowser, null); Text("افتح صفحة المفتاح") }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(keys[p.id] ?: "", { keys[p.id] = it }, label = { Text("الصق المفتاح هنا") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.weight(1f))
                        if (linking == p.id) CircularProgressIndicator(Modifier.padding(8.dp).size(24.dp))
                        else TextButton({
                            linking = p.id; messages.remove(p.id)
                            scope.launch {
                                messages[p.id] = try { val m = client!!.link(p.id, keys[p.id] ?: ""); keys.remove(p.id); "رُبط بنجاح، والنموذج المختار $m" } catch (e: Exception) { e.message ?: "" }
                                linking = null
                            }
                        }, enabled = !(keys[p.id] ?: "").isBlank() && linking == null) { Text("اربط") }
                    }
                }
                messages[p.id]?.let { Text(it, fontSize = 12.sp, color = if (it.startsWith("رُبط")) Color(0xFF2E7D32) else Color(0xFFD32F2F)) }
            }
        }
        item { Footer("يكتب أسئلة المنهج من كتابك أو ملخصك، ويكتب الشرح حين تضغط «اشرح لي» تحت أي سؤال. أما أسئلة التحصيلي والقدرات نفسها ففي التطبيق بلا مفتاح. افتح صفحة المفتاح، وأنشئ مفتاحًا مجانيًا، ثم الصقه هنا. يكفي واحد، وربط اثنين يجعل الثاني يراجع إجابات الأول. والمفاتيح تبقى في هذا الجوال.") }
        item {
            Panel {
                Text("المراجعة", fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) { Text("التصحيح بعد كل إجابة", Modifier.weight(1f)); Switch(store.explainEach, { store.setExplainEach(it) }) }
                Footer("يظهر بعد كل اختيار هل أصبت والإجابة الصحيحة، وتحتها زر «اشرح لي». وإن أطفأته ظهر ذلك كله في النتيجة.")
            }
        }
        item {
            Panel {
                Text("بياناتك", fontWeight = FontWeight.SemiBold)
                TextButton({
                    try {
                        val f = store.exportBackup(File(context.cacheDir, "backup"))
                        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/zip")
                            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "انسخ بياناتك احتياطًا"))
                    } catch (e: Exception) { backupMessage = e.message }
                }) { Icon(Icons.Filled.Backup, null); Spacer(Modifier.width(6.dp)); Text("انسخ بياناتك احتياطًا") }
                TextButton({ restore.launch(arrayOf("application/zip", "application/octet-stream")) }) { Icon(Icons.Filled.Restore, null); Spacer(Modifier.width(6.dp)); Text("استعد نسخة احتياطية") }
                backupMessage?.let { Text(it, fontSize = 14.sp) }
                Footer("كل بياناتك في هذا الجوال وحده: الكتب ووحداتها والمراجعات وتقدّمك في البنوك. احفظ نسخة في مكان آمن من حين لآخر.")
            }
        }
        item {
            Panel {
                Text("عن التطبيق", fontWeight = FontWeight.SemiBold)
                Row { Text("النسخة", Modifier.weight(1f)); Text(BuildConfig.VERSION_NAME) }
                TextButton({ context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/ibnkabed/revisal-app"))) }) { Text("Revisal على GitHub") }
                Footer("مجاني ومفتوح المصدر. يراجع معك أي منهج بأسئلة «اختر الإجابة الصحيحة» يكتبها الذكاء الاصطناعي من كتابك أو ملخصك، ومعه بنكا التحصيلي والقدرات.")
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text("Copyright (c) 2026 IbnKabed", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }

    restoreUri?.let { uri ->
        AlertDialog(onDismissRequest = { restoreUri = null }, title = { Text("تحل النسخة الاحتياطية محل كل بياناتك الحالية؟") },
            confirmButton = { TextButton({
                backupMessage = try { store.restoreBackup(context, uri); "استُعيدت النسخة الاحتياطية." } catch (e: Exception) { e.message }
                restoreUri = null
            }) { Text("استعدها", color = Color(0xFFD32F2F)) } },
            dismissButton = { TextButton({ restoreUri = null }) { Text("إلغاء") } })
    }
}
