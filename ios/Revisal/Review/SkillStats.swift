import Foundation

/// «مهاراتي»: how the student does in each skill over the finished reviews, by fixed code on the phone (no AI).
/// The same rules as `SkillStats` in android/.../Rules.kt. Foundation only, so RevisalCheck compiles it too.
struct SkillStat: Identifiable, Hashable {
    let place: String             // the bank section, or the المنهج unit's id; "" when unknown
    let skill: String
    let right: Int
    let questions: Int
    let earlier: Int?             // percent in the older half of the questions, nil when they are too few
    let later: Int?               // percent in the newer half

    var id: String { SkillStats.key(place, skill) }
    var percent: Int { SkillStats.percent(right, questions) }
    var early: Bool { questions < SkillStats.enoughQuestions }
    var weak: Bool { percent < SkillStats.passPercent }
    var improved: Bool {
        guard let earlier, let later else { return false }
        return later >= earlier + SkillStats.clearChange
    }
}

enum SkillStats {
    static let passPercent = 60
    /// Fewer questions than this are only «مؤشر أولي».
    static let enoughQuestions = 3
    /// The rise, in points, that counts as an improvement.
    static let clearChange = 10

    static func key(_ place: String, _ skill: String) -> String { place + "|" + skill }

    static func percent(_ right: Int, _ total: Int) -> Int {
        total == 0 ? 0 : Int((Double(right) / Double(total) * 100).rounded())
    }

    /// Each skill of the finished reviews, the weakest first. «أعد أخطائي» does not count: the student has just
    /// seen those answers.
    static func of(_ sets: [ReviewSet]) -> [SkillStat] {
        let done = sets.filter { $0.finishedAt != nil && !$0.isRetry }
            .sorted { ($0.finishedAt ?? "", $0.id) < ($1.finishedAt ?? "", $1.id) }
        var answers: [String: [Bool]] = [:]
        var names: [String: (place: String, skill: String)] = [:]
        for set in done {
            for (q, c) in zip(set.questions, set.choices) where !q.skill.isEmpty {
                let place = set.source.track == .curriculum ? (set.unitId ?? set.source.unitId ?? "") : (q.section ?? "")
                let k = key(place, q.skill)
                names[k] = (place, q.skill)
                answers[k, default: []].append(c == q.answer)
            }
        }
        return answers.map { k, list -> SkillStat in
            let half = list.count / 2
            let enough = half >= enoughQuestions
            let old = list.prefix(half), new = list.suffix(half)
            return SkillStat(place: names[k]!.place, skill: names[k]!.skill, right: list.filter { $0 }.count, questions: list.count,
                             earlier: enough ? percent(old.filter { $0 }.count, half) : nil,
                             later: enough ? percent(new.filter { $0 }.count, half) : nil)
        }.sorted { ($0.percent, -$0.questions, $0.id) < ($1.percent, -$1.questions, $1.id) }
    }

    /// «راجع مهاراتي الضعيفة» in a unit: its weak skills, the weakest first, going round until `count`.
    /// Only skills the unit still has (changing its pages renames them).
    static func targets(_ stats: [SkillStat], unit: Unit, count: Int) -> [String] {
        let weak = stats.filter { $0.weak && $0.place == unit.id && unit.skills.contains($0.skill) }.map(\.skill)
        return weak.isEmpty || count <= 0 ? [] : (0..<count).map { weak[$0 % weak.count] }
    }
}
