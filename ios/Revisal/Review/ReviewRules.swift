import Foundation

/// The review writer's pure rules: the prompts, the JSON parsing, the local checks on each question, which
/// skills a review aims at, and the answer-letter balance. Foundation only, so it is also compiled into
/// RevisalCheck (`--review-selftest`). The steps that talk to the providers are in ReviewMaker.swift.

/// A message for the student, in Arabic.
struct ReviewError: LocalizedError, Equatable {
    let message: String
    init(_ message: String) { self.message = message }
    var errorDescription: String? { message }
}

enum ReviewRules {
    /// Questions per review (owner's decision 2026-11-01).
    static let minCount = 1
    static let maxCount = 10
    static let defaultCount = 10
    /// The unit's text sent to a provider, in characters.
    static let maxText = 60000
    /// Stems kept per unit so new reviews do not repeat them; the newest 80 are listed in the prompt.
    static let keptStems = 400
    static let listedStems = 80
    static let maxSkills = 24
    static let maxSkillLength = 60

    static let pageMark = "[[page]]"
    static let transcribePrompt = "Each image is one page of a book. Transcribe all the text of every page faithfully, in its original language "
        + "and reading order, in the order of the images. Before each page write a line holding only \(pageMark), even when the page has no text. "
        + "Plain text only, no commentary."

    /// The transcription of `count` page images, one text each; nil when the marks do not match the pages.
    static func splitPages(_ reply: String, count: Int) -> [String]? {
        let parts = reply.components(separatedBy: pageMark).dropFirst().map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
        return parts.count == count ? parts : nil
    }

    private static let banned = #"(all of the above|none of the above|both a and b|جميع ما سبق|كل ما سبق|لا شيء مما سبق|جميع الإجابات|(أ|أ\.) و ?(ب|ب\.) معًا)"#

    // MARK: language

    /// "ar" when Arabic letters outnumber Latin ones, else "en".
    static func language(of text: String) -> String {
        var arabic = 0, latin = 0
        for u in text.unicodeScalars {
            if (0x0600...0x06FF).contains(u.value) {
                arabic += 1
            } else if ("a"..."z").contains(u) || ("A"..."Z").contains(u) {
                latin += 1
            }
        }
        return arabic >= latin ? "ar" : "en"
    }

    // MARK: the unit's skills

    /// Asks for the unit's own sections, skills and question styles: every curriculum has its own way.
    static func skillsMessages(subject: String, text: String, language: String, grade: String = "") -> [[String: String]] {
        let labels = language == "ar" ? "بالعربية" : "in the language of the content (English for an English book)"
        let system = "أنت خبير مناهج سعودي. تقرأ جزءًا من كتاب مدرسي أو ملخص له وتستخرج أقسامه ومهاراته وأساليب الأسئلة التي تقيس فهمه، "
            + "بحسب طبيعة المادة نفسها: في اللغة مثلًا القواعد والمفردات والفهم القرائي والإملاء، وفي العلوم المفاهيم والتطبيق "
            + "وتفسير الظواهر، وفي الرياضيات أنواع المسائل، وهكذا. اكتب كل عنوان قصيرًا محددًا (لا يتجاوز 50 حرفًا) \(labels)، "
            + "من 4 إلى 20 عنوانًا تغطي الجزء كله بلا تكرار. خذها من المادة العلمية وحدها، لا من الفهرس أو الغلاف أو المقدمة أو قائمة الأهداف. "
            + #"أعد JSON فقط: {"skills":["...","..."]}"#
        return [["role": "system", "content": system],
                ["role": "user", "content": about(subject, grade) + "نص الصفحات:\n" + text]]
    }

    /// The book's subject and class, at the head of a prompt.
    static func about(_ subject: String, _ grade: String) -> String {
        (subject.isEmpty ? "" : "المادة: \(subject).\n")
            + (grade.isEmpty ? "" : "الصف: \(grade). اجعل مستوى الأسئلة ومصطلحاتها مناسبًا لطالب هذا الصف.\n")
    }

    /// The skills from the provider's reply: trimmed, short, no repeats, at most maxSkills.
    static func parseSkills(_ reply: String) -> [String] {
        let list = parseJSON(reply)["skills"] as? [Any] ?? []
        var seen = Set<String>()
        var out: [String] = []
        for item in list {
            let s = squash(pyString(item))
            guard !s.isEmpty, s.unicodeScalars.count <= maxSkillLength, !seen.contains(norm(s)) else { continue }
            seen.insert(norm(s))
            out.append(s)
            if out.count == maxSkills { break }
        }
        return out
    }

    /// The skills a review of `count` questions aims at: the least asked first (ties in a random order), one
    /// question per skill, going round again only when the count is larger than the skills. So more questions
    /// mean more kinds, and refreshing walks through every skill of the unit.
    static func targets<G: RandomNumberGenerator>(skills: [String], asked: [String: Int], count: Int,
                                                  using rng: inout G) -> [String] {
        guard !skills.isEmpty, count > 0 else { return [] }
        let order = skills.shuffled(using: &rng).sorted { (asked[$0] ?? 0) < (asked[$1] ?? 0) }
        return (0..<count).map { order[$0 % order.count] }
    }

    static func targets(skills: [String], asked: [String: Int], count: Int) -> [String] {
        var rng = SystemRandomNumberGenerator()
        return targets(skills: skills, asked: asked, count: count, using: &rng)
    }

    // MARK: writing

    static func systemPrompt(_ language: String) -> String {
        let lang = language == "ar"
            ? "السؤال والبدائل بالعربية الفصحى السليمة"
            : "the question and its options in clear correct English, as in the book"
        return "أنت معلم سعودي خبير يكتب أسئلة مراجعة لطالب يريد التأكد من فهمه للمنهج، من الصفحات المعطاة فقط، من كتاب أو ملخص. "
            + "كل سؤال من نوع «اختر الإجابة الصحيحة»: \(lang)، وأربعة بدائل مختلفة ومعقولة وقصيرة، واحد منها فقط صحيح يقينًا، "
            + "ولا «جميع ما سبق» ولا «لا شيء مما سبق». يقيس السؤال الفهم لا الحفظ الحرفي متى أمكن، ويُجاب من النص وحده، "
            + "ولا تستعمل مصطلحًا لم يرد فيه. اسأل عن المادة العلمية نفسها لا عن الكتاب: لا تسأل عن الفهرس ولا عن أسماء الوحدات والفصول والدروس أو موضوعاتها أو ترتيبها أو عددها، ولا عن الغلاف أو المؤلفين أو قائمة الأهداف، وتجاهل هذه الأجزاء إن وردت في النص. لا يرى الطالب إلا السؤال وبدائله، فلا تشر إلى شكل أو صورة أو رسم أو جدول أو رقم صفحة، "
            + "ولا تكتب بدائل مثل «صحيح» و«خطأ» و«غير معروف» و«لا يمكن التحديد». "
            + "اكتب لكل سؤال المهارة التي يقيسها كما أُعطيت لك حرفيًا، ولا تكتب شرحًا: الطالب يطلبه بنفسه إن أراد. "
            + "أعد JSON فقط بهذا الشكل: "
            + #"{"questions":[{"skill":"...","text":"...","options":["...","...","...","..."],"answer":0}]}"#
            + " حيث answer رقم البديل الصحيح من 0 إلى 3."
    }

    /// One question for each target skill (a skill listed twice gets two different questions).
    static func userPrompt(subject: String, targets: [String], text: String, avoid: [String], grade: String = "") -> String {
        var head = about(subject, grade)
        head += "اكتب \(targets.count == 1 ? "سؤالًا واحدًا" : "\(targets.count) أسئلة")، سؤالًا لكل سطر من هذه المهارات بالترتيب:\n"
        head += targets.enumerated().map { "\($0.offset + 1). \($0.element)" }.joined(separator: "\n")
        if !avoid.isEmpty {
            head += "\nلا تكرر هذه الأسئلة التي سُئلها الطالب من قبل، ولا تسأل عن النقطة نفسها بصياغة أخرى:\n"
                + avoid.suffix(listedStems).map { "- \($0)" }.joined(separator: "\n")
        }
        return head + "\n\nنص الصفحات:\n" + text
    }

    /// The second provider's review of the answers, listing the faulty ones by number.
    static func reviewMessages(text: String, items: [ReviewQuestion]) -> [[String: String]] {
        let system = "أنت مراجع أسئلة دقيق. افحص كل سؤال على النص: هل الإجابة المعلّمة صحيحة يقينًا؟ هل يوجد بديل آخر صحيح أيضًا؟ "
            + "هل اللغة سليمة والسؤال واضح؟ هل يسأل عن المادة العلمية نفسها لا عن فهرس الكتاب أو أسماء وحداته ودروسه؟ "
            + #"أعد JSON فقط: {"bad":[{"n":رقم,"why":"السبب"}]} ولا تذكر السليم."#
        let user = "الأسئلة:\n" + shownJSON(items) + "\n\nالنص:\n" + text
        return [["role": "system", "content": system], ["role": "user", "content": user]]
    }

    static func shownJSON(_ items: [ReviewQuestion]) -> String {
        let parts = items.enumerated().map { pair -> String in
            let q = pair.element
            return "{\"n\": \(pair.offset + 1), \"text\": \(jsonString(q.text)), \"options\": ["
                + q.options.map(jsonString).joined(separator: ", ") + "], \"answer\": \(q.answer)}"
        }
        return "[" + parts.joined(separator: ", ") + "]"
    }

    static func jsonString(_ s: String) -> String {
        var out = "\""
        for u in s.unicodeScalars {
            switch u {
            case "\"": out += "\\\""
            case "\\": out += "\\\\"
            case "\n": out += "\\n"
            case "\r": out += "\\r"
            case "\t": out += "\\t"
            default:
                if u.value < 0x20 {
                    out += String(format: "\\u%04x", u.value)
                } else {
                    out.unicodeScalars.append(u)
                }
            }
        }
        return out + "\""
    }

    // MARK: a text longer than a provider takes

    /// What comes before the pages' text in every prompt that carries it.
    private static let textMarks = ["نص الصفحات:\n", "\n\nالنص:\n", "في حدود مستوى الطالب:\n"]
    static let smallestText = 2500
    private static let excerpt = 1500

    private static func textStart(_ messages: [[String: String]]) -> String.Index? {
        guard let user = messages.last?["content"] else { return nil }
        for mark in textMarks { if let r = user.range(of: mark) { return r.upperBound } }
        return nil
    }

    /// The length of the pages' text in a prompt; 0 when it carries none.
    static func textLength(_ messages: [[String: String]]) -> Int {
        guard let user = messages.last?["content"], let start = textStart(messages) else { return 0 }
        return user[start...].unicodeScalars.count
    }

    /// The prompt with excerpts from the whole text, at most `limit` characters, for a provider that takes no more.
    static func shorten<G: RandomNumberGenerator>(_ messages: [[String: String]], to limit: Int, using rng: inout G) -> [[String: String]] {
        guard var last = messages.last, let user = last["content"], let start = textStart(messages),
              textLength(messages) > limit else { return messages }
        last["content"] = user[..<start] + "(هذه مقتطفات من النص كله لطوله، فلا تعدّ غياب معلومة عنها خطأ)\n"
            + excerpts(String(user[start...]), limit: limit, using: &rng)
        return messages.dropLast() + [last]
    }

    /// Pieces taken evenly from the whole text, each at a random place of its share, so another review sees others.
    static func excerpts<G: RandomNumberGenerator>(_ text: String, limit: Int, using rng: inout G) -> String {
        let all = Array(text.unicodeScalars)
        if all.count <= limit { return text }
        let n = max(limit / excerpt, 1)
        let size = limit / n, share = all.count / n
        return (0..<n).map { i -> String in
            let at = i * share + Int.random(in: 0...(share - size), using: &rng)
            return String(String.UnicodeScalarView(all[at..<(at + size)]))
        }.joined(separator: "\n…\n")
    }

    // MARK: parsing and checks

    private static let figure = #"(الشكل|الصورة|الرسم|الرسم البياني|المخطط|الجدول|الخريطة)\s+(التالي|التالية|الآتي|الآتية|المجاور|المجاورة|المقابل|المقابلة|أدناه|أعلاه|السابق|السابقة|المرفق|المرفقة|الموضح|الموضحة|يوضح|توضح|يبين|تبين|يمثل|تمثل)"#
        + #"|^(في|من)\s+(الشكل|الصورة|الرسم)\s*[،,:]|^(من خلال|حسب|وفق)\s+(الشكل|الصورة|الرسم)(?!\p{L})"#
        + #"|\b(figure|diagram|picture|image|chart|table)\s+(below|above|shows|shown)\b|\b(in|from) the (figure|diagram|picture|image)\b"#

    /// Whether a stem points at a figure or a table: the student sees none.
    static func needsFigure(_ text: String) -> Bool {
        Pattern.firstMatch(figure, in: text, options: [.caseInsensitive]) != nil
    }

    private static let outline = #"(وفق|حسب)[ًا]*\s+ل?(ل|ال)?(فهرس|جدول\s+المحتويات|محتويات\s+(الكتاب|الوحدة|الفصل))|(ورد|جاء|ذكر|يظهر|المذكور|الوارد)\S*\s+في\s+(ال)?فهرس"#
        + #"|(عنوان|موضوع)\s+(هذا\s+|هذه\s+)?(الدرس|الوحدة|الفصل|الباب)(?!\w|\s+(الوطنية|العربية|الإسلامية))"#
        + #"|(الدرس|الوحدة|الفصل|الباب)\s+(الأولى?|الاولى?|الثانية?|الثالثة?|الرابعة?|الخامسة?|السادسة?|السابعة?|الثامنة?|التاسعة?|العاشرة?|\d+)(?!\w)\s+((في|من)\s+(الدرس|الوحدة|الفصل|الباب|الكتاب|المقرر|المنهج|الجزء)|[يت]تناول|عنوان|بعنوان)"#
        + #"|(اسم|[يت]تناول(ه|ها)?|[يت]تحدث\s+(عنه|عنها))\s+(الدرس|الوحدة|الفصل|الباب)\s+(الأولى?|الاولى?|الثانية?|الثالثة?|الرابعة?|الخامسة?|السادسة?|السابعة?|الثامنة?|التاسعة?|العاشرة?|\d+)(?!\w)"#
        + #"|عدد\s+(دروس|وحدات|فصول|أبواب)\s+(هذا\s+|هذه\s+)?(الكتاب|الوحدة|الفصل|الباب|المقرر|المنهج)(?!\w)|كم\s+درس[ًا]*\s|في\s+أي\s+(درس|صفحة)(?!\w)"#
        + #"|\b(according\s+to|per|listed\s+in|shown\s+in)\s+the\s+table\s+of\s+contents\b|\b(title|topic)\s+of\s+(the\s+|this\s+)?((first|second|third|fourth|fifth|sixth|seventh|eighth|ninth|tenth)\s+)?(unit|lesson|chapter)\b"#
        + #"|\bname\s+of\s+(the\s+)?((first|second|third|fourth|fifth|sixth|seventh|eighth|ninth|tenth)\s+(unit|lesson|chapter)|(unit|lesson|chapter)\s+\d+)\b|\bwhich\s+(lesson|chapter|page)\b|\bhow\s+many\s+(lessons|chapters)\b"#

    /// Whether a stem asks about the book's outline (its contents page, the names or order of its units), not its subject.
    static func asksOutline(_ text: String) -> Bool {
        Pattern.firstMatch(outline, in: text, options: [.caseInsensitive]) != nil
    }

    private static let noAnswer: Set<String> = ["غير معروف", "لا أعرف", "لا يمكن التحديد", "لا يمكن تحديد ذلك", "لا يمكن تحديده",
                                                "unknown", "not sure", "cannot be determined"]

    /// Options that ask for no understanding: «غير معروف», or «صحيح» beside «خطأ».
    static func weakOptions(_ options: [String]) -> Bool {
        let n = Set(options.map(norm))
        return !n.isDisjoint(with: noAnswer) || (n.contains("خطأ") && (n.contains("صحيح") || n.contains("صح")))
            || (n.contains("true") && n.contains("false"))
    }

    /// The provider's reply as a JSON object: ``` fences removed; else the outermost {...}; else empty.
    static func parseJSON(_ reply: String) -> [String: Any] {
        var t = reply.trimmingCharacters(in: .whitespacesAndNewlines)
        t = Pattern.replace(#"^```(?:json)?\s*|\s*```$"#, in: t, with: "")
        if let obj = try? JSONSerialization.jsonObject(with: Data(t.utf8)) {
            return obj as? [String: Any] ?? [:]
        }
        if let m = Pattern.firstMatch(#"\{.*\}"#, in: t, options: [.dotMatchesLineSeparators]),
           let obj = try? JSONSerialization.jsonObject(with: Data(m.utf8)) as? [String: Any] {
            return obj
        }
        return [:]
    }

    /// Lower-cased, every run of non-word characters made one space (for "is this the same question?").
    static func norm(_ s: String) -> String {
        Pattern.replace(#"[^\p{L}\p{N}_]+"#, in: s.lowercased(), with: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    /// One question from the provider's JSON, or nil when it fails the local checks: a stem of 5-300
    /// characters; four different non-empty options of at most 120 characters, none "all/none of the above";
    /// answer 0-3 (or "0"-"3", "A"-"D", "أ"-"د"). No explanation: the student asks for one with «اشرح لي»
    /// (owner, 2026-11-02), so any the provider writes anyway is dropped. A skill not among
    /// `skills` takes `fallback` (the skill it was asked for).
    static func clean(_ raw: Any, skills: [String], fallback: String) -> ReviewQuestion? {
        guard let d = raw as? [String: Any] else { return nil }
        let text = squash(pyString(d["text"]))
        guard (5...300).contains(text.unicodeScalars.count), !needsFigure(text), !asksOutline(text) else { return nil }

        guard let list = d["options"] as? [Any] else { return nil }
        let options = list.map { squash(pyString($0)) }
        guard options.count == 4,
              !options.contains(where: { $0.isEmpty || $0.unicodeScalars.count > 120 }),
              Set(options.map(norm)).count == 4,
              !weakOptions(options),
              !options.contains(where: { Pattern.firstMatch(banned, in: $0, options: [.caseInsensitive]) != nil })
        else { return nil }

        guard let answer = answerIndex(d["answer"]) else { return nil }

        let asked = squash(pyString(d["skill"]))
        let skill = skills.first { norm($0) == norm(asked) } ?? fallback
        return ReviewQuestion(skill: skill, text: text, options: options, answer: answer, explanation: "")
    }

    /// 0-3 from a JSON number, a digit string, or a letter A-D / أ-د.
    static func answerIndex(_ v: Any?) -> Int? {
        var answer: Int?
        if let s = v as? String {
            let t = s.trimmingCharacters(in: .whitespacesAndNewlines)
            if let n = decimalValue(t) {
                answer = n
            } else if t.count == 1 {
                answer = ["A", "B", "C", "D"].firstIndex(of: t.uppercased()) ?? ["أ", "ب", "ج", "د"].firstIndex(of: t)
            }
        } else {
            answer = jsonInt(v)
        }
        guard let answer, (0...3).contains(answer) else { return nil }
        return answer
    }

    /// Shuffles the options so the right letters are spread evenly (each as often as the others, within one)
    /// and never three equal letters in a row; the right option stays the right one.
    static func balance<G: RandomNumberGenerator>(_ questions: inout [ReviewQuestion], using rng: inout G) {
        var pool = (0..<questions.count).map { $0 % 4 }
        for _ in 0..<200 {
            pool.shuffle(using: &rng)
            if !hasTripleRun(pool) { break }
        }
        for (index, target) in pool.enumerated() {
            var q = questions[index]
            guard q.options.count == 4, (0...3).contains(q.answer) else { continue }
            let right = q.options[q.answer]
            var others = q.options.enumerated().filter { $0.offset != q.answer }.map { $0.element }
            others.shuffle(using: &rng)
            others.insert(right, at: target)
            q.options = others
            q.answer = target
            questions[index] = q
        }
    }

    /// The four comparison options of القدرات keep their printed order (owner, 2026-11-02).
    static let comparisonOptions = ["القيمة الأولى أكبر", "القيمة الثانية أكبر", "القيمتان متساويتان", "المعطيات غير كافية"]

    /// Also the sources' wordier form («القيمة الأولى أكبر من الثانية»…).
    static func fixedOrder(_ q: ReviewQuestion) -> Bool {
        q.options == comparisonOptions || q.options.contains { $0.hasPrefix("القيمة الأولى أكبر") }
    }

    /// Like `balance`, but a question whose options have a fixed order keeps them: the banks put the right
    /// answer under أ far more often than under د, so every review shuffles the others (owner, 2026-11-02).
    static func balanceKeepingFixed(_ questions: inout [ReviewQuestion], seed: UInt64?) {
        let movable = questions.indices.filter { !fixedOrder(questions[$0]) }
        var subset = movable.map { questions[$0] }
        balance(&subset, seed: seed)
        for (i, index) in movable.enumerated() { questions[index] = subset[i] }
    }

    static func balance(_ questions: inout [ReviewQuestion], seed: UInt64?) {
        if let seed {
            var rng = SplitMix64(seed: seed)
            balance(&questions, using: &rng)
        } else {
            var rng = SystemRandomNumberGenerator()
            balance(&questions, using: &rng)
        }
    }

    static func hasTripleRun(_ letters: [Int]) -> Bool {
        guard letters.count >= 3 else { return false }
        for i in 2..<letters.count where letters[i] == letters[i - 1] && letters[i - 1] == letters[i - 2] {
            return true
        }
        return false
    }

    /// The unit after a review was written: each skill's count raised, the new stems kept (newest last).
    static func record(_ questions: [ReviewQuestion], in unit: Unit) -> Unit {
        var u = unit
        for q in questions {
            u.asked[q.skill, default: 0] += 1
            u.stems.append(norm(q.text))
        }
        if u.stems.count > keptStems { u.stems = Array(u.stems.suffix(keptStems)) }
        return u
    }

    // MARK: JSON values

    /// The value as text: nil, null, false and 0 give "".
    static func pyString(_ v: Any?) -> String {
        guard let v, !(v is NSNull) else { return "" }
        if let s = v as? String { return s }
        if let n = v as? NSNumber {
            if isBoolNumber(n) { return n.boolValue ? "True" : "" }
            if n.doubleValue == 0 { return "" }
            return CFNumberIsFloatType(n as CFNumber) ? "\(n.doubleValue)" : n.stringValue
        }
        return String(describing: v)
    }

    /// A JSON whole number (never true/false or a fraction).
    static func jsonInt(_ v: Any?) -> Int? {
        guard let v, let n = v as? NSNumber, !isBoolNumber(n), !CFNumberIsFloatType(n as CFNumber) else { return nil }
        return n.intValue
    }

    static func isBoolNumber(_ n: NSNumber) -> Bool {
        CFGetTypeID(n) == CFBooleanGetTypeID()
    }

    /// Decimal digits of any script ("3", "٣") as a number.
    static func decimalValue(_ s: String) -> Int? {
        guard !s.isEmpty, s.unicodeScalars.count <= 18 else { return nil }
        var n = 0
        for u in s.unicodeScalars {
            guard u.properties.numericType == .decimal, let v = u.properties.numericValue else { return nil }
            n = n * 10 + Int(v)
        }
        return n
    }

    /// A review's question number from a whole number or a string of digits.
    static func reviewNumber(_ v: Any?) -> Int? {
        if let s = v as? String { return decimalValue(s) }
        guard let n = jsonInt(v), n >= 0 else { return nil }
        return n
    }

    /// Every whitespace run made one space, trimmed.
    static func squash(_ s: String) -> String {
        Pattern.replace(#"\s+"#, in: s, with: " ").trimmingCharacters(in: .whitespacesAndNewlines)
    }
}

// MARK: explain on request

/// A question explained on the student's request (owner, 2026-11-02), in the banks and in المنهج alike: no
/// question carries an explanation, so a «اشرح لي» button asks the student's own linked provider, giving it the
/// right answer to justify rather than solve from scratch, and for المنهج the unit's pages as the reference.
/// When the student chose a wrong option the explanation starts from it. The reply is kept on the phone by the
/// question's id and the chosen option's text: «أعد أخطائي» reorders the options and keeps the id, so options are
/// named by their text everywhere, never by a letter.
extension ReviewRules {
    static let maxExplanation = 900

    static let maxReference = 20000

    /// Where the explanation of this choice is kept; no choice counts as the right one.
    static func explanationKey(_ q: ReviewQuestion, chosen: Int?) -> String {
        let k = chosen ?? q.answer
        return q.id + "|" + (q.options.indices.contains(k) ? q.options[k] : "")
    }

    /// Whether an explanation names an option by its letter («الخيار ب»، «ب)»): one saved before 1.2 may then
    /// point to another option, because the order has changed since.
    static func mentionsLetter(_ text: String) -> Bool {
        Pattern.firstMatch(#"(?:الخيار|البديل|الإجابة|الاختيار)\s*[(«"]?\s*[أابجد](?![\p{L}\p{M}\p{N}])|(?<![\p{L}\p{M}\p{N}])[أبجد]\s?\)"#, in: text) != nil
    }

    static func explainMessages(_ q: ReviewQuestion, chosen: Int?, track: Track, hasImage: Bool,
                                reference: String? = nil) -> [[String: String]] {
        let exam = track == .qudurat ? "اختبار القدرات العامة" : (track == .tahsili ? "الاختبار التحصيلي" : "مراجعة المنهج")
        let wrong = chosen.flatMap { $0 != q.answer && q.options.indices.contains($0) ? q.options[$0] : nil }
        let start = wrong == nil ? "لماذا هذه الإجابة صحيحة: "
            : "خطأه، ابدأ باختياره: لماذا يبدو صحيحًا، وأين يخطئ بالضبط. ثم بيّن لماذا الإجابة المعتمدة صحيحة: "
        let end = wrong == nil ? "، ثم لماذا أقرب بديل خاطئ خطأ. " : ". "
        let system = "أنت معلم سعودي خبير في \(exam). يُعطى لك سؤال «اختر الإجابة الصحيحة» وبدائله الأربعة والإجابة الصحيحة "
            + "المعتمدة. اشرح للطالب بالعربية الفصحى المبسطة \(start)خطوات الحل باختصار في المسائل، "
            + "والمعنى أو العلاقة في الأسئلة اللفظية\(end)لا تغيّر الإجابة المعتمدة ولا تشكك فيها. "
            + "اذكر أي بديل بنصه، ولا تشر إليه بحرف أو رقم أو ترتيب، لأن ترتيب البدائل يتغير. "
            + "نص عادي بلا عناوين ولا رموز Markdown، في \(maxExplanation / 2) حرف تقريبًا ولا يتجاوز \(maxExplanation)."
        var user = (q.skill.isEmpty ? "" : "المهارة: \(q.skill)\n") + "السؤال: \(q.text)\n"
        if hasImage { user += "(مع السؤال شكل في الصورة المرفقة)\n" }
        user += "البدائل:\n" + q.options.map { "- \($0)\n" }.joined()
        if q.options.indices.contains(q.answer) { user += "الإجابة الصحيحة: \(q.options[q.answer])" }
        if let wrong { user += "\nاختيار الطالب، وهو خطأ: \(wrong)" }
        if let reference, !reference.isEmpty {
            // A summary is often bare points with no explanation (owner, 2026-11-02): the text is the reference,
            // and the model explains from its own knowledge of the subject where the text is too brief.
            user += "\n\nالسؤال مكتوب من هذا النص، وقد يكون ملخصًا مختصرًا بلا شرح. اعتمد عليه أولًا ولا تخالفه، "
                + "وإن لم يكفِ لبيان السبب فاشرح من معرفتك بالمادة في حدود مستوى الطالب:\n"
                + String(String.UnicodeScalarView(reference.unicodeScalars.prefix(maxReference)))
        }
        return [["role": "system", "content": system], ["role": "user", "content": user]]
    }

    /// The reply as plain text: code fences, Markdown marks and extra blank lines removed, capped in length;
    /// nil when nothing is left.
    static func cleanExplanation(_ reply: String) -> String? {
        var s = Pattern.replace(#"```[a-zA-Z]*"#, in: reply, with: "")
        s = Pattern.replace(#"(\*\*|__)"#, in: s, with: "")
        s = Pattern.replace(#"^#+ ?"#, in: s, with: "", options: .anchorsMatchLines)
        s = Pattern.replace(#"\n{3,}"#, in: s, with: "\n\n").trimmingCharacters(in: .whitespacesAndNewlines)
        if s.isEmpty { return nil }
        if s.count > maxExplanation { s = String(s.prefix(maxExplanation)).trimmingCharacters(in: .whitespaces) + "…" }
        return s
    }
}
