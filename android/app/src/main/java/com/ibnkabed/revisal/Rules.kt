package com.ibnkabed.revisal

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import kotlin.random.Random

/** A message for the student, in Arabic. */
class ReviewError(message: String) : Exception(message)

/**
 * The review writer's pure rules, the same as ios/Revisal/Review/ReviewRules.swift: the prompts, the JSON parsing,
 * the local checks on each question, which skills a review aims at, and the answer-letter balance.
 */
object ReviewRules {
    const val MIN_COUNT = 1
    const val MAX_COUNT = 10
    const val DEFAULT_COUNT = 10
    const val MAX_TEXT = 60000
    const val KEPT_STEMS = 400
    const val LISTED_STEMS = 80
    const val MAX_SKILLS = 24
    const val MAX_SKILL_LENGTH = 60
    const val MAX_EXPLANATION = 900
    const val MAX_REFERENCE = 20000

    const val PAGE_MARK = "[[page]]"
    const val TRANSCRIBE_PROMPT = "Each image is one page of a book. Transcribe all the text of every page faithfully, in its original language " +
        "and reading order, in the order of the images. Before each page write a line holding only $PAGE_MARK, even when the page has no text. " +
        "Plain text only, no commentary."

    /** The transcription of `count` page images, one text each; null when the marks do not match the pages. */
    fun splitPages(reply: String, count: Int): List<String>? =
        reply.split(PAGE_MARK).drop(1).map { it.trim() }.takeIf { it.size == count }

    private val banned = Regex("(all of the above|none of the above|both a and b|جميع ما سبق|كل ما سبق|لا شيء مما سبق|جميع الإجابات|(أ|أ\\.) و ?(ب|ب\\.) معًا)", RegexOption.IGNORE_CASE)

    /** "ar" when Arabic letters outnumber Latin ones, else "en". */
    fun language(text: String): String {
        var arabic = 0; var latin = 0
        text.codePoints().forEach { c -> if (c in 0x0600..0x06FF) arabic++ else if (c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code) latin++ }
        return if (arabic >= latin) "ar" else "en"
    }

    /** The book's subject and class, at the head of a prompt. */
    fun about(subject: String, grade: String) = (if (subject.isEmpty()) "" else "المادة: $subject.\n") +
        (if (grade.isEmpty()) "" else "الصف: $grade. اجعل مستوى الأسئلة ومصطلحاتها مناسبًا لطالب هذا الصف.\n")

    fun skillsMessages(subject: String, text: String, language: String, grade: String = ""): List<Pair<String, String>> {
        val labels = if (language == "ar") "بالعربية" else "in the language of the content (English for an English book)"
        val system = "أنت خبير مناهج سعودي. تقرأ جزءًا من كتاب مدرسي أو ملخص له وتستخرج أقسامه ومهاراته وأساليب الأسئلة التي تقيس فهمه، " +
            "بحسب طبيعة المادة نفسها: في اللغة مثلًا القواعد والمفردات والفهم القرائي والإملاء، وفي العلوم المفاهيم والتطبيق " +
            "وتفسير الظواهر، وفي الرياضيات أنواع المسائل، وهكذا. اكتب كل عنوان قصيرًا محددًا (لا يتجاوز 50 حرفًا) $labels، " +
            "من 4 إلى 20 عنوانًا تغطي الجزء كله بلا تكرار. خذها من المادة العلمية وحدها، لا من الفهرس أو الغلاف أو المقدمة أو قائمة الأهداف. " + "أعد JSON فقط: {\"skills\":[\"...\",\"...\"]}"
        return listOf("system" to system, "user" to about(subject, grade) + "نص الصفحات:\n" + text)
    }

    fun parseSkills(reply: String): List<String> {
        val list = parseJSON(reply).optJSONArray("skills") ?: return emptyList()
        val seen = HashSet<String>(); val out = mutableListOf<String>()
        for (i in 0 until list.length()) {
            val s = squash(pyString(list.opt(i)))
            if (s.isEmpty() || s.codePointCount(0, s.length) > MAX_SKILL_LENGTH || norm(s) in seen) continue
            seen += norm(s); out += s
            if (out.size == MAX_SKILLS) break
        }
        return out
    }

    /** The least asked skills first (ties in a random order), one question per skill, round again when needed. */
    fun targets(skills: List<String>, asked: Map<String, Int>, count: Int, rng: Random = Random.Default): List<String> {
        if (skills.isEmpty() || count <= 0) return emptyList()
        val order = skills.shuffled(rng).sortedBy { asked[it] ?: 0 }
        return (0 until count).map { order[it % order.size] }
    }

    fun systemPrompt(language: String): String {
        val lang = if (language == "ar") "السؤال والبدائل بالعربية الفصحى السليمة" else "the question and its options in clear correct English, as in the book"
        return "أنت معلم سعودي خبير يكتب أسئلة مراجعة لطالب يريد التأكد من فهمه للمنهج، من الصفحات المعطاة فقط، من كتاب أو ملخص. " +
            "كل سؤال من نوع «اختر الإجابة الصحيحة»: $lang، وأربعة بدائل مختلفة ومعقولة وقصيرة، واحد منها فقط صحيح يقينًا، " +
            "ولا «جميع ما سبق» ولا «لا شيء مما سبق». يقيس السؤال الفهم لا الحفظ الحرفي متى أمكن، ويُجاب من النص وحده، " +
            "ولا تستعمل مصطلحًا لم يرد فيه. اسأل عن المادة العلمية نفسها لا عن الكتاب: لا تسأل عن الفهرس ولا عن أسماء الوحدات والفصول والدروس أو موضوعاتها أو ترتيبها أو عددها، ولا عن الغلاف أو المؤلفين أو قائمة الأهداف، وتجاهل هذه الأجزاء إن وردت في النص. لا يرى الطالب إلا السؤال وبدائله، فلا تشر إلى شكل أو صورة أو رسم أو جدول أو رقم صفحة، " +
            "ولا تكتب بدائل مثل «صحيح» و«خطأ» و«غير معروف» و«لا يمكن التحديد». " +
            "اكتب لكل سؤال المهارة التي يقيسها كما أُعطيت لك حرفيًا، ولا تكتب شرحًا: الطالب يطلبه بنفسه إن أراد. " +
            "أعد JSON فقط بهذا الشكل: " + "{\"questions\":[{\"skill\":\"...\",\"text\":\"...\",\"options\":[\"...\",\"...\",\"...\",\"...\"],\"answer\":0}]}" +
            " حيث answer رقم البديل الصحيح من 0 إلى 3."
    }

    fun userPrompt(subject: String, targets: List<String>, text: String, avoid: List<String>, grade: String = ""): String {
        var head = about(subject, grade)
        head += "اكتب ${if (targets.size == 1) "سؤالًا واحدًا" else "${targets.size} أسئلة"}، سؤالًا لكل سطر من هذه المهارات بالترتيب:\n"
        head += targets.mapIndexed { i, t -> "${i + 1}. $t" }.joinToString("\n")
        if (avoid.isNotEmpty()) {
            head += "\nلا تكرر هذه الأسئلة التي سُئلها الطالب من قبل، ولا تسأل عن النقطة نفسها بصياغة أخرى:\n" +
                avoid.takeLast(LISTED_STEMS).joinToString("\n") { "- $it" }
        }
        return head + "\n\nنص الصفحات:\n" + text
    }

    fun reviewMessages(text: String, items: List<ReviewQuestion>): List<Pair<String, String>> {
        val system = "أنت مراجع أسئلة دقيق. افحص كل سؤال على النص: هل الإجابة المعلّمة صحيحة يقينًا؟ هل يوجد بديل آخر صحيح أيضًا؟ " +
            "هل اللغة سليمة والسؤال واضح؟ هل يسأل عن المادة العلمية نفسها لا عن فهرس الكتاب أو أسماء وحداته ودروسه؟ " + "أعد JSON فقط: {\"bad\":[{\"n\":رقم,\"why\":\"السبب\"}]} ولا تذكر السليم."
        val shown = JSONArray(items.mapIndexed { i, q -> JSONObject().put("n", i + 1).put("text", q.text).put("options", JSONArray(q.options)).put("answer", q.answer) })
        return listOf("system" to system, "user" to "الأسئلة:\n$shown\n\nالنص:\n$text")
    }

    /** The provider's reply as a JSON object: ``` fences removed; else the outermost {...}; else empty. */
    fun parseJSON(reply: String): JSONObject {
        val t = reply.trim().replace(Regex("^```(?:json)?\\s*|\\s*```$"), "")
        runCatching { return JSONObject(t) }
        Regex("\\{.*\\}", RegexOption.DOT_MATCHES_ALL).find(t)?.let { m -> runCatching { return JSONObject(m.value) } }
        return JSONObject()
    }

    /** Lower-cased, every run of non-word characters made one space. */
    fun norm(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}_]+"), " ").trim()

    private val figure = Regex("(الشكل|الصورة|الرسم|الرسم البياني|المخطط|الجدول|الخريطة)\\s+(التالي|التالية|الآتي|الآتية|المجاور|المجاورة|المقابل|المقابلة|أدناه|أعلاه|السابق|السابقة|المرفق|المرفقة|الموضح|الموضحة|يوضح|توضح|يبين|تبين|يمثل|تمثل)" +
        "|^(في|من)\\s+(الشكل|الصورة|الرسم)\\s*[،,:]|^(من خلال|حسب|وفق)\\s+(الشكل|الصورة|الرسم)(?!\\p{L})|\\b(figure|diagram|picture|image|chart|table)\\s+(below|above|shows|shown)\\b|\\b(in|from) the (figure|diagram|picture|image)\\b", RegexOption.IGNORE_CASE)
    /** Whether a stem points at a figure or a table: the student sees none. */
    fun needsFigure(text: String) = figure.containsMatchIn(text)

    private val outline = Regex("(وفق|حسب)[ًا]*\\s+ل?(ل|ال)?(فهرس|جدول\\s+المحتويات|محتويات\\s+(الكتاب|الوحدة|الفصل))|(ورد|جاء|ذكر|يظهر|المذكور|الوارد)\\S*\\s+في\\s+(ال)?فهرس" +
        "|(عنوان|موضوع)\\s+(هذا\\s+|هذه\\s+)?(الدرس|الوحدة|الفصل|الباب)(?!\\w|\\s+(الوطنية|العربية|الإسلامية))" +
        "|(الدرس|الوحدة|الفصل|الباب)\\s+(الأولى?|الاولى?|الثانية?|الثالثة?|الرابعة?|الخامسة?|السادسة?|السابعة?|الثامنة?|التاسعة?|العاشرة?|\\d+)(?!\\w)\\s+((في|من)\\s+(الدرس|الوحدة|الفصل|الباب|الكتاب|المقرر|المنهج|الجزء)|[يت]تناول|عنوان|بعنوان)" +
        "|(اسم|[يت]تناول(ه|ها)?|[يت]تحدث\\s+(عنه|عنها))\\s+(الدرس|الوحدة|الفصل|الباب)\\s+(الأولى?|الاولى?|الثانية?|الثالثة?|الرابعة?|الخامسة?|السادسة?|السابعة?|الثامنة?|التاسعة?|العاشرة?|\\d+)(?!\\w)" +
        "|عدد\\s+(دروس|وحدات|فصول|أبواب)\\s+(هذا\\s+|هذه\\s+)?(الكتاب|الوحدة|الفصل|الباب|المقرر|المنهج)(?!\\w)|كم\\s+درس[ًا]*\\s|في\\s+أي\\s+(درس|صفحة)(?!\\w)" +
        "|\\b(according\\s+to|per|listed\\s+in|shown\\s+in)\\s+the\\s+table\\s+of\\s+contents\\b|\\b(title|topic)\\s+of\\s+(the\\s+|this\\s+)?((first|second|third|fourth|fifth|sixth|seventh|eighth|ninth|tenth)\\s+)?(unit|lesson|chapter)\\b" +
        "|\\bname\\s+of\\s+(the\\s+)?((first|second|third|fourth|fifth|sixth|seventh|eighth|ninth|tenth)\\s+(unit|lesson|chapter)|(unit|lesson|chapter)\\s+\\d+)\\b|\\bwhich\\s+(lesson|chapter|page)\\b|\\bhow\\s+many\\s+(lessons|chapters)\\b", RegexOption.IGNORE_CASE)
    /** Whether a stem asks about the book's outline (its contents page, the names or order of its units), not its subject. */
    fun asksOutline(text: String) = outline.containsMatchIn(text)

    private val noAnswer = setOf("غير معروف", "لا أعرف", "لا يمكن التحديد", "لا يمكن تحديد ذلك", "لا يمكن تحديده", "unknown", "not sure", "cannot be determined")
    /** Options that ask for no understanding: «غير معروف», or «صحيح» beside «خطأ». */
    fun weakOptions(options: List<String>): Boolean {
        val n = options.map(::norm)
        return n.any { it in noAnswer } || ("خطأ" in n && ("صحيح" in n || "صح" in n)) || ("true" in n && "false" in n)
    }

    /** What comes before the pages' text in every prompt that carries it. */
    private val textMarks = listOf("نص الصفحات:\n", "\n\nالنص:\n", "في حدود مستوى الطالب:\n")
    const val SMALLEST_TEXT = 2500
    private const val EXCERPT = 1500

    private fun textStart(messages: List<Pair<String, String>>): Int? {
        val user = messages.lastOrNull()?.second ?: return null
        return textMarks.firstNotNullOfOrNull { m -> user.indexOf(m).takeIf { it >= 0 }?.let { it + m.length } }
    }

    /** The length of the pages' text in a prompt; 0 when it carries none. */
    fun textLength(messages: List<Pair<String, String>>) = textStart(messages)?.let { messages.last().second.length - it } ?: 0

    /** The prompt with excerpts from the whole text, at most `limit` characters, for a provider that takes no more. */
    fun shorten(messages: List<Pair<String, String>>, limit: Int, rng: Random = Random.Default): List<Pair<String, String>> {
        val start = textStart(messages) ?: return messages
        val (role, user) = messages.last()
        val text = user.substring(start)
        if (text.length <= limit) return messages
        return messages.dropLast(1) + (role to user.substring(0, start) +
            "(هذه مقتطفات من النص كله لطوله، فلا تعدّ غياب معلومة عنها خطأ)\n" + excerpts(text, limit, rng))
    }

    /** Pieces taken evenly from the whole text, each at a random place of its share, so another review sees others. */
    fun excerpts(text: String, limit: Int, rng: Random = Random.Default): String {
        if (text.length <= limit) return text
        val n = maxOf(limit / EXCERPT, 1)
        val size = limit / n
        val share = text.length / n
        return (0 until n).joinToString("\n…\n") { i -> (i * share + rng.nextInt(share - size + 1)).let { text.substring(it, it + size) } }
    }

    /** One question from the provider's JSON, or null when it fails the local checks (the same as on the iPhone). */
    fun clean(raw: Any?, skills: List<String>, fallback: String): ReviewQuestion? {
        val d = raw as? JSONObject ?: return null
        val text = squash(pyString(d.opt("text")))
        if (text.codePointCount(0, text.length) !in 5..300 || needsFigure(text) || asksOutline(text)) return null
        val list = d.optJSONArray("options") ?: return null
        val options = (0 until list.length()).map { squash(pyString(list.opt(it))) }
        if (options.size != 4 || options.any { it.isEmpty() || it.codePointCount(0, it.length) > 120 } ||
            options.map(::norm).toSet().size != 4 || options.any { banned.containsMatchIn(it) } || weakOptions(options)) return null
        val answer = answerIndex(d.opt("answer")) ?: return null
        val asked = squash(pyString(d.opt("skill")))
        val skill = skills.firstOrNull { norm(it) == norm(asked) } ?: fallback
        return ReviewQuestion(skill = skill, text = text, options = options, answer = answer)
    }

    fun answerIndex(v: Any?): Int? {
        val answer: Int? = when (v) {
            is String -> {
                val t = v.trim()
                decimalValue(t) ?: if (t.length == 1) listOf("A", "B", "C", "D").indexOf(t.uppercase()).takeIf { it >= 0 }
                    ?: optionLetters.indexOf(t).takeIf { it >= 0 } else null
            }
            is Int -> v
            is Long -> v.toInt()
            else -> null
        }
        return answer?.takeIf { it in 0..3 }
    }

    /** Shuffles the options so the right letters are spread evenly and never three equal letters in a row. */
    fun balance(questions: List<ReviewQuestion>, rng: Random = Random.Default): List<ReviewQuestion> {
        var pool = questions.indices.map { it % 4 }
        for (i in 0 until 200) { pool = pool.shuffled(rng); if (!hasTripleRun(pool)) break }
        return questions.mapIndexed { i, q ->
            if (q.options.size != 4 || q.answer !in 0..3) q else {
                val right = q.options[q.answer]
                val others = q.options.filterIndexed { k, _ -> k != q.answer }.shuffled(rng).toMutableList()
                others.add(pool[i], right)
                q.copy(options = others, answer = pool[i])
            }
        }
    }

    val comparisonOptions = listOf("القيمة الأولى أكبر", "القيمة الثانية أكبر", "القيمتان متساويتان", "المعطيات غير كافية")
    fun fixedOrder(q: ReviewQuestion) = q.options == comparisonOptions || q.options.any { it.startsWith("القيمة الأولى أكبر") }

    /** Like `balance`, but a question whose options have a fixed order keeps them. */
    fun balanceKeepingFixed(questions: List<ReviewQuestion>): List<ReviewQuestion> {
        val movable = questions.indices.filter { !fixedOrder(questions[it]) }
        val balanced = balance(movable.map { questions[it] })
        val out = questions.toMutableList()
        movable.forEachIndexed { i, index -> out[index] = balanced[i] }
        return out
    }

    fun hasTripleRun(l: List<Int>) = (2 until l.size).any { l[it] == l[it - 1] && l[it - 1] == l[it - 2] }

    fun record(questions: List<ReviewQuestion>, unit: BookUnit): BookUnit {
        val asked = unit.asked.toMutableMap()
        val stems = unit.stems.toMutableList()
        for (q in questions) { asked[q.skill] = (asked[q.skill] ?: 0) + 1; stems += norm(q.text) }
        return unit.copy(asked = asked, stems = stems.takeLast(KEPT_STEMS))
    }

    /** The value as text: null, false and 0 give "". */
    fun pyString(v: Any?): String = when (v) {
        null, JSONObject.NULL -> ""
        is String -> v
        is Boolean -> if (v) "True" else ""
        is Number -> if (v.toDouble() == 0.0) "" else if (v is Double || v is Float) v.toDouble().toString() else v.toString()
        else -> v.toString()
    }

    fun decimalValue(s: String): Int? {
        if (s.isEmpty() || s.length > 18) return null
        var n = 0
        for (c in s) { val d = Character.digit(c, 10); if (d < 0) return null; n = n * 10 + d }
        return n
    }

    fun reviewNumber(v: Any?): Int? = when (v) { is String -> decimalValue(v); is Int -> v.takeIf { it >= 0 }; is Long -> v.toInt().takeIf { it >= 0 }; else -> null }

    fun squash(s: String) = s.replace(Regex("\\s+"), " ").trim()

    // explain on request

    /** Where the explanation of this choice is kept: the question's id and the option's text, which «أعد أخطائي» reorders. */
    fun explanationKey(q: ReviewQuestion, chosen: Int?) = q.id + "|" + (q.options.getOrNull(chosen ?: q.answer) ?: "")

    private val letterNamed = Regex("(?:الخيار|البديل|الإجابة|الاختيار)\\s*[(«\"]?\\s*[أابجد](?![\\p{L}\\p{M}\\p{N}])|(?<![\\p{L}\\p{M}\\p{N}])[أبجد]\\s?\\)")
    /** Whether an explanation names an option by its letter: one from before 1.2 may then point to another option. */
    fun mentionsLetter(text: String) = letterNamed.containsMatchIn(text)

    fun explainMessages(q: ReviewQuestion, chosen: Int?, track: Track, hasImage: Boolean, reference: String? = null): List<Pair<String, String>> {
        val exam = when (track) { Track.QUDURAT -> "اختبار القدرات العامة"; Track.TAHSILI -> "الاختبار التحصيلي"; else -> "مراجعة المنهج" }
        val wrong = chosen?.takeIf { it != q.answer }?.let { q.options.getOrNull(it) }
        val start = if (wrong == null) "لماذا هذه الإجابة صحيحة: " else
            "خطأه، ابدأ باختياره: لماذا يبدو صحيحًا، وأين يخطئ بالضبط. ثم بيّن لماذا الإجابة المعتمدة صحيحة: "
        val end = if (wrong == null) "، ثم لماذا أقرب بديل خاطئ خطأ. " else ". "
        val system = "أنت معلم سعودي خبير في $exam. يُعطى لك سؤال «اختر الإجابة الصحيحة» وبدائله الأربعة والإجابة الصحيحة " +
            "المعتمدة. اشرح للطالب بالعربية الفصحى المبسطة ${start}خطوات الحل باختصار في المسائل، " +
            "والمعنى أو العلاقة في الأسئلة اللفظية${end}لا تغيّر الإجابة المعتمدة ولا تشكك فيها. " +
            "اذكر أي بديل بنصه، ولا تشر إليه بحرف أو رقم أو ترتيب، لأن ترتيب البدائل يتغير. " +
            "نص عادي بلا عناوين ولا رموز Markdown، في ${MAX_EXPLANATION / 2} حرف تقريبًا ولا يتجاوز $MAX_EXPLANATION."
        var user = (if (q.skill.isEmpty()) "" else "المهارة: ${q.skill}\n") + "السؤال: ${q.text}\n"
        if (hasImage) user += "(مع السؤال شكل في الصورة المرفقة)\n"
        user += "البدائل:\n" + q.options.joinToString("") { "- $it\n" }
        q.options.getOrNull(q.answer)?.let { user += "الإجابة الصحيحة: $it" }
        if (wrong != null) user += "\nاختيار الطالب، وهو خطأ: $wrong"
        if (!reference.isNullOrEmpty()) {
            user += "\n\nالسؤال مكتوب من هذا النص، وقد يكون ملخصًا مختصرًا بلا شرح. اعتمد عليه أولًا ولا تخالفه، " +
                "وإن لم يكفِ لبيان السبب فاشرح من معرفتك بالمادة في حدود مستوى الطالب:\n" + reference.take(MAX_REFERENCE)
        }
        return listOf("system" to system, "user" to user)
    }

    fun cleanExplanation(reply: String): String? {
        var s = reply.replace(Regex("```[a-zA-Z]*"), "").replace(Regex("(\\*\\*|__)"), "")
            .replace(Regex("(?m)^#+ ?"), "").replace(Regex("\\n{3,}"), "\n\n").trim()
        if (s.isEmpty()) return null
        if (s.length > MAX_EXPLANATION) s = s.take(MAX_EXPLANATION).trim() + "…"
        return s
    }
}

/** One skill of «مهاراتي». `place` is the bank section, or the المنهج unit's id; `earlier` and `later` are the
 *  percents of the older and newer halves of its questions, null when they are too few. */
data class SkillStat(val place: String, val skill: String, val right: Int, val questions: Int, val earlier: Int?, val later: Int?) {
    val id get() = SkillStats.key(place, skill)
    val percent get() = SkillStats.percent(right, questions)
    val early get() = questions < SkillStats.ENOUGH_QUESTIONS
    val weak get() = percent < SkillStats.PASS_PERCENT
    val improved get() = earlier != null && later != null && later >= earlier + SkillStats.CLEAR_CHANGE
}

/** «مهاراتي», the same rules as ios/Revisal/Review/SkillStats.swift: fixed code on the phone, no AI. */
object SkillStats {
    const val PASS_PERCENT = 60
    const val ENOUGH_QUESTIONS = 3
    const val CLEAR_CHANGE = 10

    fun key(place: String, skill: String) = "$place|$skill"
    fun percent(right: Int, total: Int) = if (total == 0) 0 else Math.round(right * 100.0 / total).toInt()

    /** Each skill of the finished reviews, the weakest first. «أعد أخطائي» does not count: its answers were just seen. */
    fun of(sets: List<ReviewSet>): List<SkillStat> {
        val answers = LinkedHashMap<Pair<String, String>, MutableList<Boolean>>()
        for (s in sets.filter { it.finishedAt != null && !it.isRetry }.sortedWith(compareBy({ it.finishedAt }, { it.id })))
            s.questions.forEachIndexed { i, q ->
                if (q.skill.isEmpty()) return@forEachIndexed
                val place = if (s.source.track == Track.CURRICULUM) s.unitId ?: s.source.unitId ?: "" else q.section ?: ""
                answers.getOrPut(place to q.skill) { mutableListOf() } += s.choices[i] == q.answer
            }
        return answers.map { (k, list) ->
            val half = list.size / 2
            val enough = half >= ENOUGH_QUESTIONS
            SkillStat(k.first, k.second, list.count { it }, list.size,
                if (enough) percent(list.take(half).count { it }, half) else null, if (enough) percent(list.takeLast(half).count { it }, half) else null)
        }.sortedWith(compareBy({ it.percent }, { -it.questions }, { it.id }))
    }

    /** «راجع مهاراتي الضعيفة» in a unit: the weak skills it still has, the weakest first, going round until `count`. */
    fun targets(stats: List<SkillStat>, unit: BookUnit, count: Int): List<String> {
        val weak = stats.filter { it.weak && it.place == unit.id && it.skill in unit.skills }.map { it.skill }
        return if (weak.isEmpty() || count <= 0) emptyList() else (0 until count).map { weak[it % weak.size] }
    }
}

/** A book's pages: the same text rules as ios/Revisal/Book/BookRules.swift. */
object BookRules {
    const val MAX_PAGES = 30
    const val MIN_CHARS_PER_PAGE = 120
    private val commonArabic = setOf("في", "من", "على", "إلى", "الى", "عن", "أن", "ان", "التي", "الذي", "هذا", "هذه", "مع", "كان", "لا", "ما", "هو", "هي")

    fun checkRange(a: Int, b: Int, pages: Int) {
        if (!(1 <= a && a <= b && b <= pages)) throw ReviewError("الصفحات من 1 إلى $pages، والأولى قبل الأخيرة")
        if (b - a + 1 > MAX_PAGES) throw ReviewError("الوحدة $MAX_PAGES صفحة على الأكثر")
    }

    private fun isArabic(c: Int) = c in 0x0600..0x06FF
    private fun reversed(s: String) = String(s.codePoints().toArray().reversedArray(), 0, s.codePointCount(0, s.length))

    fun fixArabic(raw: String): String {
        var text = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        val words = Regex("[\\u0600-\\u06FF]+").findAll(text).map { it.value }.toList()
        val forward = words.count { it in commonArabic }
        val backward = words.count { reversed(it) in commonArabic }
        if (backward > forward * 2 && backward >= 3) text = text.split("\n").joinToString("\n") { reversed(it) }
        return text
    }

    fun tidy(raw: String): String {
        var text = raw
        if (text.codePoints().anyMatch(::isArabic)) text = fixArabic(text)
        return text.replace(Regex("\\n{3,}"), "\n\n").replace(Regex("[ \\t]+"), " ").trim()
    }

    /** Under this a page holds nothing to ask about: a page number, a running title. */
    const val EMPTY_PAGE = 40
    /** Page images sent to Gemini in one call. */
    const val IMAGES_PER_CALL = 10

    /** Which of the pages (by index) have almost no text of their own: scanned, or drawn as shapes. Judged page by
     *  page, because one full page would hide many empty ones in a unit's total. */
    fun unreadPages(pages: List<String>) = pages.indices.filter { tidy(pages[it]).length < MIN_CHARS_PER_PAGE }

    /** Page numbers as the student reads them: «20–23، 27». */
    fun pageList(pages: List<Int>): String {
        val runs = mutableListOf<IntArray>()
        for (p in pages.sorted()) if (runs.isNotEmpty() && runs.last()[1] == p - 1) runs.last()[1] = p else runs += intArrayOf(p, p)
        return runs.joinToString("، ") { if (it[0] == it[1]) "${it[0]}" else "${it[0]}–${it[1]}" }
    }
}

/** The question banks: every question once before any comes again, skills taking turns (ios/Revisal/Bank/Bank.swift). */
data class BankSection(val id: String, val name: String)
class BankFile(val track: Track, val sections: List<BankSection>, val questions: List<ReviewQuestion>, val section: Map<String, String>)

object Bank {
    fun load(json: String): BankFile {
        val o = JSONObject(json)
        val sections = o.getJSONArray("sections").objects().map { BankSection(it.getString("id"), it.getString("name")) }
        val known = sections.map { it.id }.toSet()
        val ids = HashSet<String>(); val qs = mutableListOf<ReviewQuestion>(); val sec = HashMap<String, String>()
        for (s in o.getJSONArray("questions").objects()) {
            val q = ReviewQuestion.from(s)
            val section = s.getString("section")
            require(section in known) { "${q.id}: قسم غير معروف $section" }
            require(ids.add(q.id)) { "${q.id}: رقم مكرر" }
            require(q.options.size == 4 && q.options.map { it.filterNot(Char::isWhitespace) }.toSet().size == 4 && q.options.none { it.isBlank() }) { "${q.id}: البدائل ليست أربعة مختلفة" }
            require(q.answer in 0..3) { "${q.id}: رقم الإجابة خارج 0-3" }
            qs += q.copy(section = q.section ?: section); sec[q.id] = section
        }
        return BankFile(Track.of(o.optString("track")), sections, qs, sec)
    }

    fun pool(bank: BankFile, section: String?) = if (section == null) bank.questions else bank.questions.filter { bank.section[it.id] == section }

    /** `count` questions of the pool and the ids seen afterwards; unseen first, then a new round. `weak`
     *  (SkillStats.key of section and skill) come first among the unseen: they change the order only, never the round. */
    fun draw(pool: List<ReviewQuestion>, count: Int, seen: Set<String>, weak: Set<String> = emptySet(), rng: Random = Random.Default): Pair<List<ReviewQuestion>, Set<String>> {
        fun take(list: List<ReviewQuestion>, n: Int): List<ReviewQuestion> {
            if (weak.isEmpty()) return spread(list, n, rng)
            val (first, others) = list.partition { SkillStats.key(it.section ?: "", it.skill) in weak }
            val picked = spread(first, n, rng)
            return picked + spread(others, n - picked.size, rng)
        }
        if (pool.isEmpty() || count <= 0) return emptyList<ReviewQuestion>() to seen
        val s = seen.toMutableSet()
        var picked = listOf<ReviewQuestion>()
        var fresh = pool.filter { it.id !in s }
        if (fresh.size < count) {
            picked = take(fresh, fresh.size)
            pool.forEach { s.remove(it.id) }
            val taken = picked.map { it.id }.toSet()
            fresh = pool.filter { it.id !in taken }
        }
        picked = picked + take(fresh, minOf(count - picked.size, fresh.size))
        picked.forEach { s.add(it.id) }
        return picked to s
    }

    fun spread(questions: List<ReviewQuestion>, count: Int, rng: Random): List<ReviewQuestion> {
        val groups = questions.groupBy { it.skill }.mapValues { it.value.shuffled(rng).toMutableList() }
        val keys = groups.keys.sorted().shuffled(rng)
        val out = mutableListOf<ReviewQuestion>()
        while (out.size < count) {
            var moved = false
            for (k in keys) { if (out.size >= count) break; val l = groups.getValue(k); if (l.isNotEmpty()) { out += l.removeAt(0); moved = true } }
            if (!moved) break
        }
        return out
    }
}
