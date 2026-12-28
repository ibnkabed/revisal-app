import CryptoKit
import Foundation
import SwiftUI

/// Everything Revisal keeps, in one JSON file (docs/DATA.md).
struct StoreFile: Codable {
    var books: [Book] = []
    var sets: [ReviewSet] = []
    var bankSeen: [String: [String]] = [:]    // Bank.seenKey -> question ids seen in the current round
    var settings = Settings()
    /// ReviewRules.explanationKey (question id + chosen option) -> the explanation; before 1.2 the id alone.
    var explanations: [String: String] = [:]

    /// Some of the file could not be read (never saved).
    var lost = false

    enum CodingKeys: String, CodingKey { case books, sets, bankSeen, settings, explanations }

    init() {}

    /// One record of a list, nil when it is damaged, so it does not take the others with it.
    private struct Record<T: Decodable>: Decodable {
        let value: T?
        init(from decoder: Decoder) throws { value = try? T(from: decoder) }
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let bookList = (try? c.decodeIfPresent([Record<Book>].self, forKey: .books)) ?? []
        let setList = (try? c.decodeIfPresent([Record<ReviewSet>].self, forKey: .sets)) ?? []
        books = bookList.compactMap(\.value)
        sets = setList.compactMap(\.value)
        lost = books.count < bookList.count || sets.count < setList.count
        bankSeen = (try? c.decodeIfPresent([String: [String]].self, forKey: .bankSeen)) ?? [:]
        settings = (try? c.decodeIfPresent(Settings.self, forKey: .settings)) ?? Settings()
        explanations = (try? c.decodeIfPresent([String: String].self, forKey: .explanations)) ?? [:]
    }
}

struct StoreError: LocalizedError {
    let message: String
    var errorDescription: String? { message }
}

/// Local store: Application Support/Revisal/ store.json, books/<id>.pdf, texts/<unitId>.pages.txt (a unit's
/// text) and texts/<bookId>-p<page>.txt (a page Gemini transcribed), kept because reading them costs a provider call.
@MainActor
final class Store: ObservableObject {
    @Published private(set) var db: StoreFile
    /// What the student must know about their data (a damaged file, a save that failed), until they close it.
    @Published var notice: String?

    /// Reviews kept in the history.
    static let keptSets = 200

    let folder: URL
    private var booksFolder: URL { folder.appendingPathComponent("books", isDirectory: true) }
    private var textsFolder: URL { folder.appendingPathComponent("texts", isDirectory: true) }

    nonisolated static var dataFolder: URL {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("Revisal", isDirectory: true)
    }

    init(folder: URL = Store.dataFolder) {
        self.folder = folder
        db = StoreFile()
        load()
    }

    private func load() {
        for dir in [folder, booksFolder, textsFolder] {
            try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        }
        let fm = FileManager.default
        let url = folder.appendingPathComponent("store.json")
        db = StoreFile()
        guard fm.fileExists(atPath: url.path) else { return }
        let file = (try? Data(contentsOf: url)).flatMap { try? JSONDecoder().decode(StoreFile.self, from: $0) }
        if let file { db = file }
        if let file, !file.lost { return }
        // a file that cannot be read whole is kept beside the new one, never written over
        let kept = folder.appendingPathComponent("store-damaged-\(Int(Date().timeIntervalSince1970 * 1000)).json")
        let saved: Bool
        if file == nil { saved = (try? fm.moveItem(at: url, to: kept)) != nil } else { saved = (try? fm.copyItem(at: url, to: kept)) != nil }
        notice = "ملف بياناتك تالف" + (file == nil ? "، فبدأ التطبيق ببيانات فارغة." : " في جزء منه، فلم يُقرأ ذلك الجزء.")
            + (saved ? " وبقيت نسخة من الملف التالف في الجوال." : "") + " إن كانت عندك نسخة احتياطية فاستعدها من «الإعدادات»."
        if file != nil && saved { save() }       // told once
    }

    private func save() {
        do {
            try JSONEncoder().encode(db).write(to: folder.appendingPathComponent("store.json"), options: .atomic)
        } catch {
            notice = "تعذّر حفظ بياناتك في الجوال. تحقق من المساحة الفارغة، ثم أعد ما فعلته."
        }
    }

    func bookURL(_ id: String) -> URL {
        booksFolder.appendingPathComponent("\(id).pdf")
    }

    private func textURL(_ unitId: String) -> URL { textsFolder.appendingPathComponent("\(unitId).pages.txt") }
    /// A unit's text that misses pages: one from before 1.3, or one whose pages without text are still unread.
    private func oldTextURL(_ unitId: String) -> URL { textsFolder.appendingPathComponent("\(unitId).txt") }
    private func pageURL(_ bookId: String, _ page: Int) -> URL { textsFolder.appendingPathComponent("\(bookId)-p\(page).txt") }

    private func forgetText(_ unitId: String) {
        try? FileManager.default.removeItem(at: textURL(unitId))
        try? FileManager.default.removeItem(at: oldTextURL(unitId))
    }

    // MARK: - Books and units

    var books: [Book] { db.books.sorted { $0.addedAt > $1.addedAt } }

    func book(_ id: String?) -> Book? {
        guard let id else { return nil }
        return db.books.first { $0.id == id }
    }

    /// Copies the whole PDF in, whatever its size (a school book reaches 300 MB): piece by piece to the disk, never
    /// in memory. A book of at most BookRules.maxPages pages gets one unit, the whole book. `progress`: the percent.
    func addBook(from url: URL, progress: @escaping @MainActor (Int) -> Void = { _ in }) async throws -> Book {
        let access = url.startAccessingSecurityScopedResource()
        defer { if access { url.stopAccessingSecurityScopedResource() } }
        let fm = FileManager.default
        let tmp = fm.temporaryDirectory.appendingPathComponent("\(UUID().uuidString).pdf")
        defer { try? fm.removeItem(at: tmp) }
        let (id, size) = try await Task.detached(priority: .userInitiated) { try Self.copyBook(url, to: tmp, progress: progress) }.value
        if let existing = book(id) { return existing }
        let pages = await Task.detached(priority: .userInitiated) { BookText.pageCount(tmp) }.value
        guard pages > 0 else { throw StoreError(message: "تعذّر فتح ملف PDF: قد يكون تالفًا أو محميًا بكلمة مرور") }
        if let existing = book(id) { return existing }
        do {
            try? fm.removeItem(at: bookURL(id))
            try fm.moveItem(at: tmp, to: bookURL(id))
        } catch {
            throw StoreError(message: "تعذّر حفظ الكتاب في الجوال")
        }
        var book = Book(id: id, name: url.deletingPathExtension().lastPathComponent, pages: pages, size: size, addedAt: Stamp.now())
        if pages <= BookRules.maxPages {
            book.units = [Unit(name: "الملف كله", pageFrom: 1, pageTo: pages)]
        }
        db.books.append(book)
        save()
        return book
    }

    /// The PDF in `out`; returns the book's id, from its SHA-256, and its size.
    nonisolated private static func copyBook(_ url: URL, to out: URL, progress: @escaping @MainActor (Int) -> Void) throws -> (String, Int) {
        let noSpace = StoreError(message: "لا تكفي المساحة الفارغة في الجوال")
        let total = (try? url.resourceValues(forKeys: [.fileSizeKey]))?.fileSize ?? 0
        let free = (try? out.deletingLastPathComponent().resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey]))?
            .volumeAvailableCapacityForImportantUsage ?? 0
        if free > 0 && Int64(total) > free { throw noSpace }
        guard let input = try? FileHandle(forReadingFrom: url) else { throw StoreError(message: "تعذّر فتح الملف") }
        defer { try? input.close() }
        FileManager.default.createFile(atPath: out.path, contents: nil)
        do {
            let output = try FileHandle(forWritingTo: out)
            defer { try? output.close() }
            var sha = SHA256()
            var done = 0, shown = -1
            var more = true
            while more {
                try autoreleasepool {
                    guard let piece = try input.read(upToCount: 1 << 20), !piece.isEmpty else { more = false; return }
                    if done == 0 && !piece.starts(with: Array("%PDF-".utf8)) { throw StoreError(message: "الملف ليس PDF") }
                    sha.update(data: piece)
                    try output.write(contentsOf: piece)
                    done += piece.count
                }
                let percent = total > 0 ? min(done * 100 / total, 100) : 0
                if percent != shown {
                    shown = percent
                    Task { @MainActor in progress(percent) }
                }
            }
            if done == 0 { throw StoreError(message: "الملف فارغ") }
            return (sha.finalize().prefix(8).map { String(format: "%02x", $0) }.joined(), done)
        } catch let e as StoreError {
            throw e
        } catch {
            throw (error as NSError).code == NSFileWriteOutOfSpaceError ? noSpace
                : StoreError(message: "انقطعت قراءة الملف. نزّله في الجوال أولًا ثم أضفه.")
        }
    }

    func updateBook(_ id: String, name: String, subject: String, grade: String) {
        guard let i = db.books.firstIndex(where: { $0.id == id }) else { return }
        let n = name.trimmingCharacters(in: .whitespacesAndNewlines)
        if !n.isEmpty { db.books[i].name = String(n.prefix(80)) }
        db.books[i].subject = String(subject.trimmingCharacters(in: .whitespacesAndNewlines).prefix(60))
        db.books[i].grade = String(grade.trimmingCharacters(in: .whitespacesAndNewlines).prefix(40))
        save()
    }

    func deleteBook(_ id: String) {
        guard let book = book(id) else { return }
        for u in book.units { forgetText(u.id) }
        for name in (try? FileManager.default.contentsOfDirectory(atPath: textsFolder.path)) ?? [] where name.hasPrefix("\(id)-p") {
            try? FileManager.default.removeItem(at: textsFolder.appendingPathComponent(name))
        }
        db.books.removeAll { $0.id == id }
        try? FileManager.default.removeItem(at: bookURL(id))
        save()
    }

    func addUnit(_ bookId: String, name: String, from a: Int, to b: Int) throws {
        guard let i = db.books.firstIndex(where: { $0.id == bookId }) else { return }
        try BookRules.checkRange(from: a, to: b, pages: db.books[i].pages)
        let n = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let title = n.isEmpty ? "الوحدة \(db.books[i].units.count + 1)" : String(n.prefix(60))
        db.books[i].units.append(Unit(name: title, pageFrom: a, pageTo: b))
        save()
    }

    /// The unit's new name and pages. A changed page range forgets its text and skills (they belonged to the old pages).
    func updateUnit(_ bookId: String, _ unit: Unit) throws {
        guard let i = db.books.firstIndex(where: { $0.id == bookId }),
              let j = db.books[i].units.firstIndex(where: { $0.id == unit.id }) else { return }
        try BookRules.checkRange(from: unit.pageFrom, to: unit.pageTo, pages: db.books[i].pages)
        let old = db.books[i].units[j]
        var u = old
        let n = unit.name.trimmingCharacters(in: .whitespacesAndNewlines)
        if !n.isEmpty { u.name = String(n.prefix(60)) }
        u.pageFrom = unit.pageFrom
        u.pageTo = unit.pageTo
        if old.pageFrom != u.pageFrom || old.pageTo != u.pageTo {
            u.skills = []
            u.asked = [:]
            forgetText(u.id)
        }
        db.books[i].units[j] = u
        save()
    }

    func deleteUnit(_ bookId: String, _ unitId: String) {
        guard let i = db.books.firstIndex(where: { $0.id == bookId }) else { return }
        forgetText(unitId)
        db.books[i].units.removeAll { $0.id == unitId }
        save()
    }

    /// The unit's text, for «اشرح لي».
    func unitText(_ unitId: String) -> String? {
        checkedText(unitId) ?? (try? String(contentsOf: oldTextURL(unitId), encoding: .utf8))
    }

    /// The unit's text with every page checked.
    func checkedText(_ unitId: String) -> String? { try? String(contentsOf: textURL(unitId), encoding: .utf8) }

    /// `whole` is false when pages are missing: the text then serves «اشرح لي» only, and the next review reads again.
    func saveUnitText(_ bookId: String, _ unit: Unit, _ text: String, whole: Bool) {
        if self.unit(bookId, unit) == nil { return }
        if !whole {
            try? text.write(to: oldTextURL(unit.id), atomically: true, encoding: .utf8)
            return
        }
        // skills listed from a text that missed pages are listed again
        let old = try? String(contentsOf: oldTextURL(unit.id), encoding: .utf8)
        try? text.write(to: textURL(unit.id), atomically: true, encoding: .utf8)
        try? FileManager.default.removeItem(at: oldTextURL(unit.id))
        if let old, Double(text.unicodeScalars.count) > Double(old.unicodeScalars.count) * 1.2 {
            record(bookId, unit) { $0.skills = []; $0.asked = [:] }
        }
    }

    /// A page Gemini transcribed, kept for every unit that has it.
    func pageText(_ bookId: String, _ page: Int) -> String? { try? String(contentsOf: pageURL(bookId, page), encoding: .utf8) }

    func savePageText(_ bookId: String, _ page: Int, _ text: String) {
        if book(bookId) != nil { try? text.write(to: pageURL(bookId, page), atomically: true, encoding: .utf8) }
    }

    // MARK: - Reviews

    func reviewSet(_ id: String?) -> ReviewSet? {
        guard let id else { return nil }
        return db.sets.first { $0.id == id }
    }

    /// Newest first: a track's reviews, or one book's.
    func history(_ track: Track, bookId: String? = nil) -> [ReviewSet] {
        db.sets.filter { $0.source.track == track && (bookId == nil || $0.source.bookId == bookId) }
            .sorted { $0.createdAt > $1.createdAt }
    }

    func add(_ set: ReviewSet) {
        db.sets.append(set)
        if db.sets.count > Self.keptSets {
            db.sets = Array(db.sets.sorted { $0.createdAt < $1.createdAt }.suffix(Self.keptSets))
        }
        save()
    }

    func choose(_ setId: String, question index: Int, option: Int) {
        guard let i = db.sets.firstIndex(where: { $0.id == setId }), index < db.sets[i].choices.count,
              db.sets[i].choices[index] == nil else { return }
        db.sets[i].choices[index] = option
        save()
    }

    /// An explanation by its key (ReviewRules.explanationKey), or an older one by the question's id alone.
    func explanation(_ key: String) -> String? { db.explanations[key] }

    func saveExplanation(_ key: String, _ text: String) {
        db.explanations[key] = text
        save()
    }

    func finish(_ setId: String) {
        guard let i = db.sets.firstIndex(where: { $0.id == setId }), db.sets[i].finishedAt == nil else { return }
        db.sets[i].finishedAt = Stamp.now()
        save()
    }

    func deleteSet(_ id: String) {
        db.sets.removeAll { $0.id == id }
        save()
    }

    /// The unit as it is now; nil when it was deleted, or its pages changed, since `unit` was read.
    func unit(_ bookId: String, _ unit: Unit) -> Unit? {
        book(bookId)?.units.first { $0.id == unit.id && $0.pageFrom == unit.pageFrom && $0.pageTo == unit.pageTo }
    }

    /// What a review found is added to the unit as it is now, so a name changed meanwhile stays.
    private func record(_ bookId: String, _ unit: Unit, _ change: (inout Unit) -> Void) {
        guard self.unit(bookId, unit) != nil, let i = db.books.firstIndex(where: { $0.id == bookId }),
              let j = db.books[i].units.firstIndex(where: { $0.id == unit.id }) else { return }
        change(&db.books[i].units[j])
        save()
    }

    func recordSkills(_ bookId: String, _ unit: Unit) { record(bookId, unit) { $0.skills = unit.skills } }

    func recordAsked(_ bookId: String, _ unit: Unit, _ questions: [ReviewQuestion]) {
        record(bookId, unit) { $0 = ReviewRules.record(questions, in: $0) }
    }

    // MARK: - Question banks

    func bankSeen(_ track: Track) -> Set<String> {
        Set(db.bankSeen[Bank.seenKey(track)] ?? [])
    }

    func setBankSeen(_ track: Track, _ ids: Set<String>) {
        db.bankSeen[Bank.seenKey(track)] = ids.sorted()
        save()
    }

    // MARK: - Settings and backup

    func updateSettings(_ s: Settings) {
        db.settings = s
        save()
    }

    /// Off the main thread: the books in a backup are large.
    func exportBackup() async throws -> URL {
        save()
        let folder = folder
        return try await Task.detached(priority: .userInitiated) { try Backup.export(folder: folder) }.value
    }

    func restoreBackup(_ url: URL) async throws {
        let access = url.startAccessingSecurityScopedResource()
        defer { if access { url.stopAccessingSecurityScopedResource() } }
        let folder = folder
        try await Task.detached(priority: .userInitiated) { try Backup.restore(url, into: folder) }.value
        load()
    }
}
