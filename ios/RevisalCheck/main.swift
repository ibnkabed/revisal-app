import Foundation

// CI only (macOS): checks Revisal's pure rules without a phone.
//   RevisalCheck --review-selftest      the question checks, skills, targets, letter balance, «اشرح لي», «مهاراتي»
//   RevisalCheck --bank-selftest        bank loading and the no-repeat draw
//   RevisalCheck --bank-check <folder>  every bank/<track>.json in the repository loads without an error

var failures = 0

func check(_ ok: Bool, _ what: String) {
    if ok {
        print("ok   \(what)")
    } else {
        failures += 1
        print("FAIL \(what)")
    }
}

func json(_ s: String) -> Any { try! JSONSerialization.jsonObject(with: Data(s.utf8)) }

func reviewSelftest() {
    let good = json(#"{"skill":"المبني للمجهول","text":"ما الفعل المبني للمجهول في الجملة؟","options":["كُتب","كتب","يكتب","اكتب"],"answer":0,"explanation":"كُتب فعل ماضٍ ضُمّ أوله وكُسر ما قبل آخره، فهو مبني للمجهول."}"#)
    let q = ReviewRules.clean(good, skills: ["المبني للمجهول", "الفاعل"], fallback: "الفاعل")
    check(q != nil && q?.answer == 0 && q?.skill == "المبني للمجهول", "a good question passes with its skill")

    let letter = json(#"{"skill":"غير مذكورة","text":"What is the capital of Saudi Arabia?","options":["Jeddah","Riyadh","Dammam","Abha"],"answer":"ب","explanation":"Riyadh is the capital city of the Kingdom."}"#)
    let l = ReviewRules.clean(letter, skills: ["Reading"], fallback: "Reading")
    check(l?.answer == 1 && l?.skill == "Reading", "answer letter ب is option 2 and an unknown skill takes the asked one")

    let banned = json(#"{"skill":"x","text":"أي مما يأتي صحيح؟","options":["أ","ب","ج","جميع ما سبق"],"answer":3,"explanation":"لأن الخيارات كلها صحيحة كما في النص."}"#)
    check(ReviewRules.clean(banned, skills: [], fallback: "x") == nil, "«جميع ما سبق» is refused")

    let three = json(#"{"skill":"x","text":"سؤال بثلاثة بدائل فقط؟","options":["1","2","3"],"answer":0,"explanation":"شرح كافٍ للإجابة الصحيحة."}"#)
    check(ReviewRules.clean(three, skills: [], fallback: "x") == nil, "three options are refused")

    let same = json(#"{"skill":"x","text":"سؤال ببديلين متماثلين؟","options":["نعم","نعم.","لا","ربما"],"answer":0,"explanation":"شرح كافٍ للإجابة الصحيحة."}"#)
    check(ReviewRules.clean(same, skills: [], fallback: "x") == nil, "repeated options are refused")

    let noWhy = json(#"{"skill":"x","text":"سؤال بلا شرح للإجابة؟","options":["1","2","3","4"],"answer":0,"explanation":""}"#)
    check(ReviewRules.clean(noWhy, skills: [], fallback: "x") != nil, "a question without an explanation is kept (explained on request)")
    check(ReviewRules.clean(good, skills: [], fallback: "x")?.explanation == "", "a written explanation is dropped")
    check(!ReviewRules.systemPrompt("ar").contains("\"explanation\""), "the writer is not asked for an explanation")

    let fenced = "```json\n{\"skills\":[\"القواعد\",\"المفردات\",\"القواعد \",\"\",\"الفهم القرائي\"]}\n```"
    check(ReviewRules.parseSkills(fenced) == ["القواعد", "المفردات", "الفهم القرائي"], "skills: fences, blanks and repeats removed")

    var rng = SplitMix64(seed: 7)
    let skills = ["a", "b", "c", "d", "e", "f"]
    let t1 = ReviewRules.targets(skills: skills, asked: ["a": 2, "b": 2, "c": 0, "d": 1, "e": 0, "f": 1], count: 2, using: &rng)
    check(Set(t1) == ["c", "e"], "the least asked skills come first")
    let t2 = ReviewRules.targets(skills: ["a", "b", "c"], asked: [:], count: 7, using: &rng)
    check(t2.count == 7 && Set(t2) == ["a", "b", "c"], "more questions than skills go round again")

    // refreshing walks through every skill: three reviews of 4 over 12 skills ask each once
    var unit = Unit(name: "u", pageFrom: 1, pageTo: 2)
    unit.skills = (1...12).map { "s\($0)" }
    var covered = Set<String>()
    for _ in 0..<3 {
        let t = ReviewRules.targets(skills: unit.skills, asked: unit.asked, count: 4, using: &rng)
        covered.formUnion(t)
        unit = ReviewRules.record(t.map { ReviewQuestion(skill: $0, text: "q \($0)", options: ["1", "2", "3", "4"],
                                                         answer: 0, explanation: "e") }, in: unit)
    }
    check(covered.count == 12, "three refreshes of 4 cover all 12 skills")

    var items = (0..<10).map { i in
        ReviewQuestion(skill: "s", text: "q\(i)", options: ["r\(i)", "w1", "w2", "w3"], answer: 0, explanation: "e")
    }
    ReviewRules.balance(&items, seed: 42)
    let letters = items.map(\.answer)
    let counts = (0..<4).map { k in letters.filter { $0 == k }.count }
    check(counts.max()! - counts.min()! <= 1, "answer letters spread evenly \(counts)")
    check(!ReviewRules.hasTripleRun(letters), "no three equal letters in a row")
    check(items.enumerated().allSatisfy { $0.element.options[$0.element.answer] == "r\($0.offset)" }, "the right option stays right")

    check(ReviewRules.language(of: "هذا نص عربي about") == "ar", "Arabic text is ar")
    check(ReviewRules.language(of: "This is English نص") == "en", "English text is en")

    var many = Unit(name: "u", pageFrom: 1, pageTo: 1)
    many.stems = (0..<ReviewRules.keptStems).map { "old \($0)" }
    many = ReviewRules.record([ReviewQuestion(skill: "k", text: "New?", options: ["1", "2", "3", "4"], answer: 0, explanation: "e")], in: many)
    check(many.stems.count == ReviewRules.keptStems && many.stems.last == "new" && many.asked["k"] == 1, "stems are capped, newest kept")

    var mixed = (0..<8).map { i in ReviewQuestion(skill: "s", text: "q\(i)", options: ["r\(i)", "w1", "w2", "w3"], answer: 0, explanation: "") }
    mixed.insert(ReviewQuestion(skill: "المقارنة", text: "قارن", options: ReviewRules.comparisonOptions, answer: 2, explanation: ""), at: 3)
    ReviewRules.balanceKeepingFixed(&mixed, seed: 7)
    check(mixed[3].options == ReviewRules.comparisonOptions && mixed[3].answer == 2, "bank: comparison options keep their order")
    check(Set(mixed.enumerated().filter { $0.offset != 3 }.map { $0.element.answer }).count > 1
          && mixed.allSatisfy { $0.options[$0.answer].hasPrefix("r") || $0.text == "قارن" }, "bank: other options are shuffled, the right one kept")
    let bankQ = ReviewQuestion(skill: "التناظر", text: "قلم : كتابة", options: ["كتاب : مكتبة", "مقص : قص", "ورق : شجر", "معلم : طالب"],
                               answer: 1, explanation: "")
    let ask = ReviewRules.explainMessages(bankQ, chosen: 1, track: .qudurat, hasImage: true)
    check(ask.count == 2 && ask[1]["content"]!.contains("الإجابة الصحيحة: مقص : قص") && ask[1]["content"]!.contains("الصورة")
          && ask[0]["content"]!.contains("القدرات"), "explain: the bank's right answer and the figure are in the request")
    check(ReviewRules.cleanExplanation("```\n## الحل\n**المقص** أداة للقص.\n\n\n\nكما القلم للكتابة.\n```") == "الحل\nالمقص أداة للقص.\n\nكما القلم للكتابة.",
          "explain: fences, Markdown marks and blank runs are removed")
    let unitAsk = ReviewRules.explainMessages(bankQ, chosen: nil, track: .curriculum, hasImage: false, reference: "نص الوحدة")
    check(unitAsk[1]["content"]!.hasSuffix("نص الوحدة") && !unitAsk[1]["content"]!.contains("الصورة"),
          "explain: a curriculum question carries its unit's pages")
    let wrongAsk = ReviewRules.explainMessages(bankQ, chosen: 3, track: .qudurat, hasImage: false)
    check(wrongAsk[1]["content"]!.contains("اختيار الطالب، وهو خطأ: معلم : طالب") && wrongAsk[0]["content"]!.contains("ابدأ باختياره")
          && wrongAsk[0]["content"]!.contains("لا تغيّر الإجابة المعتمدة"), "explain: a wrong choice is sent and the explanation starts from it")
    check(!ask[1]["content"]!.contains("اختيار الطالب") && !ask[0]["content"]!.contains("ابدأ باختياره"), "explain: a right choice is not called wrong")
    check([ask, wrongAsk, unitAsk].allSatisfy { m in !m.contains { ReviewRules.mentionsLetter($0["content"]!) } }, "explain: no option is named by a letter")
    var turned = bankQ
    turned.options = bankQ.options.reversed()
    turned.answer = 2
    check(ReviewRules.explanationKey(bankQ, chosen: 3) == ReviewRules.explanationKey(turned, chosen: 0)
          && ReviewRules.explanationKey(bankQ, chosen: 3) != ReviewRules.explanationKey(bankQ, chosen: 0)
          && ReviewRules.explanationKey(bankQ, chosen: nil) == ReviewRules.explanationKey(turned, chosen: 2),
          "explain: the saved explanation follows the option's text, not its place")
    check(["الخيار ب خطأ", "لأن (ج) أقرب، والبديل د بعيد", "ب) مقص"].allSatisfy(ReviewRules.mentionsLetter)
          && !["المقص أداة للقص", "الخيار بعيد عن المعنى", "دالة الجيب (س)"].contains(where: ReviewRules.mentionsLetter), "explain: old letters are noticed")
    check(ReviewRules.cleanExplanation("  \n ") == nil, "explain: an empty reply is refused")
    check(ReviewRules.cleanExplanation(String(repeating: "ا", count: 2000))!.count == ReviewRules.maxExplanation + 1,
          "explain: a long reply is capped")
    let prompt = ReviewRules.userPrompt(subject: "لغتي", targets: ["أ", "ب"], text: "النص", avoid: ["قديم"])
    check(prompt.contains("1. أ") && prompt.contains("2. ب") && prompt.contains("- قديم"), "the prompt lists the skills and the old stems")
}

/// The same cases as android/.../SkillStatsTest.kt.
func skillStatsSelftest() {
    func set(_ day: Int, _ answers: [(String, Bool)], retry: Bool = false, done: Bool = true, track: Track = .qudurat) -> ReviewSet {
        let qs = answers.map { ReviewQuestion(skill: $0.0, text: "q", options: ["1", "2", "3", "4"], answer: 0, explanation: "", section: "verbal") }
        var s = ReviewSet(title: "القدرات" + (retry ? ReviewSet.retrySuffix : ""), source: ReviewSource(track: track, count: 10), questions: qs)
        s.choices = answers.map { $0.1 ? 0 : 1 }
        s.unitId = track == .curriculum ? "u1" : nil
        if done { s.finishedAt = "2026-01-0\(day)T00:00:00Z" }
        return s
    }
    let old = set(1, [("أ", false), ("أ", false), ("أ", true), ("ب", true), ("ج", false), ("", false)])
    let new = set(2, [("أ", true), ("أ", true), ("أ", false), ("ب", true), ("ب", false)])
    let stats = SkillStats.of([new, old, set(3, [("أ", true), ("ج", true)], retry: true), set(4, [("ب", false)], done: false)])
    check(stats.map(\.skill) == ["ج", "أ", "ب"] && stats.map(\.percent) == [0, 50, 67], "my skills: weakest first, from finished reviews only")
    check(stats.map(\.questions) == [1, 6, 3] && stats.map(\.early) == [true, false, false], "my skills: the questions behind each, a first sign under 3")
    check(stats[1].earlier == 33 && stats[1].later == 67 && stats[1].improved, "my skills: the newer half against the older one")
    check(stats[2].earlier == nil && !stats[2].improved, "my skills: too few questions say nothing about improving")
    check(stats.filter(\.weak).map(\.skill) == ["ج", "أ"] && SkillStats.of([]).isEmpty, "my skills: under 60 is weak")

    var unit = Unit(name: "u", pageFrom: 1, pageTo: 2)
    unit.id = "u1"
    unit.skills = ["أ", "ب"]
    let mine = SkillStats.of([set(1, [("أ", false), ("ج", false), ("ب", true)], track: .curriculum)])
    check(SkillStats.targets(mine, unit: unit, count: 3) == ["أ", "أ", "أ"], "weak review: only weak skills the unit still has")
    unit.id = "u2"
    check(SkillStats.targets(mine, unit: unit, count: 3).isEmpty, "weak review: another unit's skills do not count")

    // the weak skill comes first, and still every question comes once before any repeats
    let pool = (0..<12).map { ReviewQuestion(id: "p\($0)", skill: $0 < 4 ? "أ" : "ب\($0)", text: "q", options: ["1", "2", "3", "4"], answer: 0, explanation: "", section: "verbal") }
    var rng = SplitMix64(seed: 5)
    let weak: Set<String> = [SkillStats.key("verbal", "أ")]
    var seen: Set<String> = ["p0"], given: [String] = []
    for i in 0..<2 {
        let d = Bank.draw(pool, count: 5, seen: seen, weak: weak, using: &rng)
        if i == 0 { check(Set(d.questions.prefix(3).map(\.id)) == ["p1", "p2", "p3"] && d.questions.count == 5, "weak review: the bank's unseen weak questions first, then others") }
        given += d.questions.map(\.id)
        seen = d.seen
    }
    check(Set(given).count == 10 && !given.contains("p0"), "weak review: no question repeats before the round ends")
    let end = Bank.draw(pool, count: 5, seen: seen, weak: weak, using: &rng)
    check(Set(end.questions.map(\.id)).count == 5 && end.questions.contains { !given.contains($0.id) && $0.id != "p0" } && end.seen.count == 5,
          "weak review: the last unseen question still comes before the new round")
}

let sampleBank = """
{"track":"qudurat","version":1,
 "sections":[{"id":"verbal","name":"اللفظي"},{"id":"quant","name":"الكمي"}],
 "questions":[
  {"id":"q1","section":"verbal","skill":"التناظر اللفظي","text":"قلم : كتابة","options":["مقص : قص","باب : خشب","ماء : بحر","شمس : نهار"],"answer":0,"explanation":"القلم أداة الكتابة، والمقص أداة القص."},
  {"id":"q2","section":"verbal","skill":"إكمال الجمل","text":"العلم ...... والجهل ظلام","options":["نور","ماء","طريق","باب"],"answer":0,"explanation":"المقابلة بين النور والظلام."},
  {"id":"q3","section":"verbal","skill":"التناظر اللفظي","text":"طبيب : مستشفى","options":["معلم : مدرسة","كتاب : ورق","سيارة : طريق","قمر : ليل"],"answer":0,"explanation":"مكان العمل."},
  {"id":"q4","section":"quant","skill":"الحساب","text":"٢ + ٣ × ٤ = ؟","options":["14","20","24","9"],"answer":0,"explanation":"الضرب قبل الجمع: ٣×٤=١٢ ثم +٢."},
  {"id":"q5","section":"quant","skill":"الهندسة","text":"مجموع زوايا المثلث؟","options":["180","90","360","270"],"answer":0,"explanation":"مجموع زوايا أي مثلث ١٨٠ درجة."}
 ]}
"""

func bankSelftest() {
    guard let bank = try? Bank.load(Data(sampleBank.utf8)) else {
        check(false, "the sample bank loads")
        return
    }
    check(bank.questions.count == 5 && bank.section["q4"] == "quant", "the sample bank loads with its sections")
    check(Bank.pool(bank, section: "verbal").count == 3 && Bank.pool(bank, section: nil).count == 5, "pools by section")

    let dup = sampleBank.replacingOccurrences(of: "\"id\":\"q2\"", with: "\"id\":\"q1\"")
    check((try? Bank.load(Data(dup.utf8))) == nil, "a repeated id is refused")
    let noWhy = sampleBank.replacingOccurrences(of: "\"explanation\":\"مكان العمل.\"", with: "\"explanation\":\"\"")
    check((try? Bank.load(Data(noWhy.utf8))) != nil, "a bank question needs no explanation")
    let badSection = sampleBank.replacingOccurrences(of: "\"section\":\"quant\",\"skill\":\"الهندسة\"", with: "\"section\":\"x\",\"skill\":\"الهندسة\"")
    check((try? Bank.load(Data(badSection.utf8))) == nil, "an unknown section is refused")
    let signed = sampleBank.replacingOccurrences(of: "[\"14\",\"20\",\"24\",\"9\"]", with: "[\"14\",\"−14\",\"24\",\"9\"]")
    check(signed != sampleBank && (try? Bank.load(Data(signed.utf8))) != nil, "options that differ only by a sign are different")
    let same = sampleBank.replacingOccurrences(of: "[\"14\",\"20\",\"24\",\"9\"]", with: "[\"14\",\"1 4\",\"24\",\"9\"]")
    check((try? Bank.load(Data(same.utf8))) == nil, "options that differ only by spaces are refused")

    var rng = SplitMix64(seed: 3)
    let pool = bank.questions
    var seen = Set<String>()
    var firstRound: [String] = []
    for _ in 0..<2 {
        let d = Bank.draw(pool, count: 2, seen: seen, using: &rng)
        firstRound += d.questions.map(\.id)
        seen = d.seen
    }
    check(Set(firstRound).count == 4, "no question comes twice before the pool is done")
    let last = Bank.draw(pool, count: 2, seen: seen, using: &rng)
    check(last.questions.count == 2 && Set(last.questions.map(\.id)).count == 2, "the round's end fills from a new round, no repeat in one review")
    check(last.questions.contains { !firstRound.contains($0.id) }, "the last unseen question comes in the round's end")
    check(last.seen.count == 2, "the new round counts both questions it gave as seen")

    let spread = Bank.spread(Bank.pool(bank, section: "verbal"), count: 2, using: &rng)
    check(Set(spread.map(\.skill)).count == 2, "two questions of a section cover two skills")

    let mixed = Bank.draw(pool, count: 10, seen: [], using: &rng)
    check(mixed.questions.count == 5, "asking more than the pool gives the whole pool once")
}

/// The rules added in 1.3, on the same cases as android/app/src/androidTest/.../RulesTest.kt.
func largeBookSelftest() {
    let full = String(repeating: "نص ", count: 100)
    // one full page among many empty ones once made a whole unit count as readable
    let pages = (0..<28).map { $0 == 25 ? String(repeating: "نص ", count: 700) : "\($0)" }
    check(BookRules.unreadPages(pages) == (0..<28).filter { $0 != 25 }, "each page is judged by itself")
    check(BookRules.unreadPages([full, full]).isEmpty, "pages with text are read")
    check(BookRules.pageList([20, 21, 22, 25, 27, 28]) == "20–22، 25، 27–28", "page numbers in runs")
    check(ReviewRules.splitPages("[[page]]\nأ\n[[page]]\n[[page]]\nج", count: 3) == ["أ", "", "ج"], "a transcription split by page")
    check(ReviewRules.splitPages("بلا علامات", count: 2) == nil, "a transcription without marks")

    let text = (0..<4000).map { "كلمة\($0)" }.joined(separator: " ")
    let messages = [["role": "system", "content": "s"],
                    ["role": "user", "content": ReviewRules.userPrompt(subject: "العلوم", targets: ["أ"], text: text, avoid: [], grade: "السادس")]]
    check(ReviewRules.textLength(messages) == text.unicodeScalars.count, "the text in a prompt is found")
    var rng = SplitMix64(seed: 1)
    let short = ReviewRules.shorten(messages, to: 6000, using: &rng)[1]["content"] ?? ""
    check(short.unicodeScalars.count < 7000 && short.contains("1. أ") && short.contains("مقتطفات"), "a long text becomes excerpts")
    check(short.suffix(1500).contains("كلمة3"), "the excerpts reach the text's end")
    check(ReviewRules.shorten(messages, to: 100_000, using: &rng) == messages, "a short text is left alone")
    check(short.contains("الصف: السادس"), "the class is in the prompt")

    func passes(_ text: String, _ options: [String] = ["أ1", "ب1", "ج1", "د1"]) -> Bool {
        ReviewRules.clean(["skill": "x", "text": text, "options": options, "answer": 0] as [String: Any], skills: ["x"], fallback: "x") != nil
    }
    for t in ["الشكل يوضح خلية نباتية، ما الجزء المشار إليه؟", "ما الذي يبينه الرسم التالي؟", "في الشكل، ما اسم العضية؟", "What does the figure below show?"] {
        check(!passes(t), "refused, it needs a figure: \(t)")
    }
    for t in ["في الشكل الرباعي، ما مجموع قياسات الزوايا؟", "فيم تتشابه الخليتان من حيث الشكل؟", "ما موقع الهيليوم في الجدول الدوري؟", "ما صفات الصورة في المرآة المستوية؟"] {
        check(passes(t), "kept: \(t)")
    }
    for t in ["ما هو موضوع الدرس الثاني في الفصل الثاني وفق الفهرس؟", "ما عنوان الوحدة الأولى؟", "ما اسم الوحدة الثالثة؟", "كم عدد دروس هذه الوحدة؟",
              "وفقًا للفهرس، ماذا يأتي بعد الخلية؟", "في أي درس نتعلم انقسام الخلايا؟", "What is the title of the second lesson?", "Which chapter is about cells?"] {
        check(!passes(t), "refused, it asks about the book's outline: \(t)")
    }
    for t in ["ما وحدة قياس القوة؟", "ما اسم الوحدة البنائية للبروتين؟", "في أي فصل تتساقط أوراق الأشجار؟", "ما الدرس المستفاد من القصة؟",
              "ما وظيفة الفهرس في قاعدة البيانات؟", "كم عدد فصول السنة؟", "What is the name of the unit of force?"] {
        check(passes(t), "kept, it only looks like the outline: \(t)")
    }
    check(!passes("هل النبات كائن حي؟", ["صحيح", "خطأ", "غير معروف", "لا يمكن التحديد"]), "true, false and unknown are refused")
    check(!passes("ما عاصمة المملكة؟", ["الرياض", "جدة", "أبها", "غير معروف"]), "«غير معروف» is refused")
    check(passes("ما ناتج جمع العددين؟", ["عدد صحيح", "عدد كسري", "عدد سالب", "صفر"]), "«عدد صحيح» is an ordinary option")
}

func bankCheck(_ folder: String) {
    for track in [Track.tahsili, Track.qudurat] {
        let url = URL(fileURLWithPath: folder).appendingPathComponent("\(track.rawValue).json")
        do {
            let bank = try Bank.load(Data(contentsOf: url))
            check(bank.track == track, "\(track.rawValue).json: \(bank.questions.count) questions, \(bank.sections.count) sections")
            formulasInBank(bank)
            let images = Set(bank.questions.compactMap(\.image))
            for name in images {
                let path = URL(fileURLWithPath: folder).appendingPathComponent("images").appendingPathComponent(name).path
                check(FileManager.default.fileExists(atPath: path), "\(track.rawValue): image \(name) is in bank/images")
            }
        } catch {
            check(false, "\(track.rawValue).json: \(error.localizedDescription)")
        }
    }
}

/// Every formula inside an Arabic sentence is one piece read from the left (the cases of FormulaTest.kt).
func marked(_ text: String) -> String {
    Formula.isolate(text).replacingOccurrences(of: "\u{2066}", with: "⟦").replacingOccurrences(of: "\u{2069}", with: "⟧")
}

func formulaSelftest() {
    for (text, want) in [("التفاعل N₂ + 3H₂ → 2NH₃ هو", "التفاعل ⟦N₂ + 3H₂ → 2NH₃⟧ هو"),
                         ("النقطة A(3, 5) تقع", "النقطة ⟦A(3, 5)⟧ تقع"),
                         ("المتجه ⟨5، 3⟩ هو", "المتجه ⟦⟨5، 3⟩⟧ هو"),
                         ("نهاية lim x→∞ (8x² + x)/(4x³) تساوي", "نهاية ⟦lim x→∞ (8x² + x)/(4x³)⟧ تساوي"),
                         ("المصفوفة |2 −3; 0 1| هي", "المصفوفة ⟦|2 −3; 0 1|⟧ هي"),
                         ("من 10–30 سنة", "من 10–30 سنة"),
                         ("5(2م + 2) = 10 + 2م", "5(2م + 2) = 10 + 2م"),
                         ("إذا كانت س³ = 343", "إذا كانت س³ = 343"),
                         ("العنصر و₈Y → ₉X هو", "العنصر و⟦₈Y → ₉X⟧ هو"),
                         ("(m∠A = 40° و m∠B = 50°)", "(⟦m∠A = 40°⟧ و ⟦m∠B = 50°⟧)"),
                         ("ما شحنة أيون الأمونيوم NH₄⁺؟", "ما شحنة أيون الأمونيوم ⟦NH₄⁺⟧؟"),
                         ("احسب 1¼ من العدد", "احسب ⟦1¼⟧ من العدد"),
                         ("إذا كانت س⁻³ + 5 = 6", "إذا كانت س⟦⁻³⟧ + 5 = 6"),
                         ("القيمة الثانية: ١٠⁻⁶", "القيمة الثانية: ١٠⟦⁻⁶⟧"),
                         ("عند درجة 50°C تمامًا", "عند درجة ⟦50°C⟧ تمامًا"),
                         ("إذا كان 2س + 6 = 12، أوجد س", "إذا كان 2س + 6 = 12، أوجد س"),
                         ("القيمة 10 × 10 × س = 5", "القيمة 10 × 10 × س = 5"),
                         ("س × −3 = 6", "س × ⟦−3⟧ = 6"),
                         ("س = 12 − 5", "س = ⟦12 − 5⟧"),
                         ("8(2√3 + ط)", "8(⟦2√3⟧ + ط)"),
                         ("س²/س³ + سⁿ⁻¹/سⁿ", "س²/س³ + سⁿ⟦⁻¹⟧/سⁿ")] {
        check(marked(text) == want, "formula: \(marked(text))")
    }
    check(Formula.shown("−5") == "\u{2066}−5\u{2069}", "a lone number keeps its sign on the left")
}

func formulasInBank(_ bank: BankFile) {
    let left = bank.questions.flatMap { q in ([q.text] + q.options).filter { text in
        Pattern.firstMatch(#"[\u0600-\u06ff]"#, in: text) != nil && Pattern.firstMatch(#"[A-Za-z0-9₀-₉⁺⁻)⟧]\s*[→⇌]\s*[A-Za-z0-9⟦]|∠\s*[A-Z0-9]|[(⟨]\s*[\-−]?[0-9]+\s*[,،]\s*[\-−]?[0-9]+\s*[)⟩]"#, in: Pattern.replace("⟦.*?⟧", in: marked(text), with: "⟦⟧")) != nil
    } }
    check(left.isEmpty, "\(bank.track.rawValue): every formula is one piece \(left.prefix(3))")
}

let args = CommandLine.arguments
if args.contains("--review-selftest") { reviewSelftest(); skillStatsSelftest(); largeBookSelftest(); formulaSelftest() }
if args.contains("--bank-selftest") { bankSelftest() }
if let i = args.firstIndex(of: "--bank-check"), i + 1 < args.count { bankCheck(args[i + 1]) }
if args.count < 2 {
    print("RevisalCheck --review-selftest | --bank-selftest | --bank-check <folder>")
    exit(2)
}
print(failures == 0 ? "all checks passed" : "\(failures) failed")
exit(failures == 0 ? 0 : 1)
