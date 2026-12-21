import SwiftUI

/// «مهاراتي» of a bank or of one book, and «راجع مهاراتي الضعيفة».
struct MySkillsView: View {
    let track: Track
    var bookId: String? = nil
    @EnvironmentObject private var store: Store
    @EnvironmentObject private var ai: AIClient
    @AppStorage private var count: Int
    @State private var running = false
    @State private var lines: [String] = []
    @State private var error: String?
    @State private var opened: OpenSet?

    init(track: Track, bookId: String? = nil) {
        self.track = track
        self.bookId = bookId
        _count = AppStorage(wrappedValue: ReviewRules.defaultCount, "\(track.rawValue).count")
    }

    var body: some View {
        let stats = SkillStats.of(store.history(track, bookId: bookId))
        List {
            if stats.isEmpty {
                Section {
                    Text("أكمل مراجعة واحدة على الأقل لتظهر مهاراتك هنا.").foregroundColor(.secondary)
                }
            } else {
                Section {
                    CountPicker(count: $count)
                    if track != .curriculum && stats.contains(where: \.weak) { weakButton(unitId: nil) }
                } footer: {
                    Text(note(stats))
                }
                ProgressLines(lines: lines, running: running, error: error)
                ForEach(places(stats)) { place in
                    Section(place.name) {
                        ForEach(stats.filter { $0.place == place.id }) { SkillStatRow(stat: $0) }
                        if track == .curriculum, let unit = store.book(bookId)?.units.first(where: { $0.id == place.id }),
                           !SkillStats.targets(stats, unit: unit, count: 1).isEmpty {
                            weakButton(unitId: unit.id)
                        }
                    }
                }
            }
        }
        .navigationTitle("مهاراتي")
        .navigationBarTitleDisplayMode(.inline)
        .fullScreenCover(item: $opened) { open in RunView(setId: open.id) }
    }

    private func note(_ stats: [SkillStat]) -> String {
        let base = "من مراجعاتك المكتملة، والأضعف أولًا. ولا تدخل فيها «أعد أخطائي» لأنك رأيت إجاباتها."
        if !stats.contains(where: \.weak) { return base + " ولا مهارة عندك دون \(SkillStats.passPercent)٪." }
        return base + (track == .curriculum
            ? " و«راجع مهاراتي الضعيفة» يكتب أسئلة جديدة على ما دون \(SkillStats.passPercent)٪ في الوحدة."
            : " و«راجع مهاراتي الضعيفة» يبدأ بأسئلة لم تمر عليك مما دون \(SkillStats.passPercent)٪، ثم يكمل من غيرها.")
    }

    private func weakButton(unitId: String?) -> some View {
        Button {
            start(unitId)
        } label: {
            Label("راجع مهاراتي الضعيفة", systemImage: "target").frame(maxWidth: .infinity)
        }
        .buttonStyle(.borderedProminent)
        .disabled(running || (track == .curriculum && ai.linked.isEmpty))
    }

    /// The bank's sections or the book's units that have results, in their own order.
    private func places(_ stats: [SkillStat]) -> [BankSection] {
        let all: [BankSection] = track == .curriculum
            ? (store.book(bookId)?.units ?? []).map { BankSection(id: $0.id, name: $0.name) }
            : BankStore.bank(track)?.sections ?? []
        let used = Set(stats.map(\.place)), known = Set(all.map(\.id))
        return all.filter { used.contains($0.id) }
            + used.subtracting(known).sorted().map { BankSection(id: $0, name: track == .curriculum ? "وحدة محذوفة" : "أسئلة أخرى") }
    }

    private func start(_ unitId: String?) {
        let source = ReviewSource(track: track, bookId: bookId, unitId: unitId, section: nil, count: count, weak: true)
        running = true
        error = nil
        lines = []
        Task {
            defer { running = false }
            do {
                let set = try await ReviewMaker.make(source, store: store, ai: ai) { lines.append($0) }
                lines = []
                opened = OpenSet(id: set.id)
            } catch {
                self.error = error.localizedDescription
            }
        }
    }
}

private struct SkillStatRow: View {
    let stat: SkillStat

    var body: some View {
        let color = ScoreColor.of(stat.percent)
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(stat.skill).font(.body.weight(.medium))
                Spacer()
                Text("\(stat.percent)٪").font(.headline.monospacedDigit()).foregroundColor(color)
            }
            ProgressView(value: Double(stat.percent), total: 100).tint(color)
            HStack(spacing: 8) {
                Text("مبني على " + countWord(stat.questions, questionsForms)).foregroundColor(.secondary)
                if stat.early { Text("مؤشر أولي").foregroundColor(.orange) }
            }
            .font(.caption)
            if stat.improved, let a = stat.earlier, let b = stat.later {
                Label("تحسّنت من \(a)٪ إلى \(b)٪", systemImage: "arrow.up.right").font(.caption).foregroundColor(.green)
            }
        }
        .padding(.vertical, 2)
    }
}
