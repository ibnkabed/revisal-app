import SwiftUI
import UniformTypeIdentifiers

/// AI providers (a key pasted once, used by المناهج only), the review options, backup, about.
struct SettingsView: View {
    @EnvironmentObject private var store: Store
    @EnvironmentObject private var ai: AIClient
    @State private var keys: [String: String] = [:]
    @State private var linking: String?
    @State private var aiMessage: [String: String] = [:]
    @State private var shared: SharedFile?
    @State private var restoring = false
    @State private var backupMessage: String?
    @State private var backingUp = false
    @State private var confirmRestore: URL?

    private var appVersion: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    ForEach(AIProviders.all, id: \.id) { p in
                        provider(p)
                    }
                } header: {
                    Text("الذكاء الاصطناعي")
                } footer: {
                    Text("يكتب أسئلة المنهج من كتابك أو ملخصك، ويكتب الشرح حين تضغط «اشرح لي» تحت أي سؤال. أما أسئلة التحصيلي والقدرات نفسها ففي التطبيق بلا مفتاح. افتح صفحة المفتاح، وأنشئ مفتاحًا مجانيًا، ثم الصقه هنا. يكفي واحد، وربط اثنين يجعل الثاني يراجع إجابات الأول. والمفاتيح تبقى في هذا الجوال.")
                }

                Section {
                    Toggle("التصحيح بعد كل إجابة", isOn: Binding(get: { store.db.settings.explainEach },
                                                              set: { v in var s = store.db.settings; s.explainEach = v; store.updateSettings(s) }))
                } header: {
                    Text("المراجعة")
                } footer: {
                    Text("يظهر بعد كل اختيار هل أصبت والإجابة الصحيحة، وتحتها زر «اشرح لي». وإن أطفأته ظهر ذلك كله في النتيجة.")
                }

                Section {
                    Button {
                        backup("أجمع بياناتك وكتبك في ملف واحد…") {
                            shared = SharedFile(url: try await store.exportBackup())
                            return nil
                        }
                    } label: {
                        Label("انسخ بياناتك احتياطًا", systemImage: "externaldrive.badge.icloud")
                    }
                    Button {
                        restoring = true
                    } label: {
                        Label("استعد نسخة احتياطية", systemImage: "arrow.counterclockwise")
                    }
                    if let backupMessage {
                        HStack(spacing: 8) {
                            if backingUp { ProgressView() }
                            Text(backupMessage).font(.callout)
                        }
                    }
                } header: {
                    Text("بياناتك")
                } footer: {
                    Text("كل بياناتك في هذا الجوال وحده: الكتب ووحداتها والمراجعات وتقدّمك في البنوك. احفظ نسخة في «الملفات» أو iCloud Drive من حين لآخر.")
                }

                Section {
                    Link(destination: Support.url) { Label("الدعم الفني", systemImage: "text.bubble") }
                }

                Section("عن التطبيق") {
                    LabeledContent("النسخة", value: appVersion)
                    Link("Revisal على GitHub", destination: URL(string: "https://github.com/ibnkabed/revisal-app")!)
                    Text("مجاني ومفتوح المصدر. يراجع معك أي منهج بأسئلة «اختر الإجابة الصحيحة» يكتبها الذكاء الاصطناعي من كتابك أو ملخصك، ومعه بنكا التحصيلي والقدرات.")
                        .font(.footnote)
                        .foregroundColor(.secondary)
                    // the owner's copyright, kept in every copy (MIT; owner, 2026-11-03)
                    Text("Copyright (c) 2026 IbnKabed")
                        .font(.caption2)
                        .foregroundColor(.secondary)
                        .environment(\.layoutDirection, .leftToRight)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
            }
            .navigationTitle("الإعدادات")
            .sheet(item: $shared) { file in
                ShareSheet(items: [file.url])
            }
            .fileImporter(isPresented: $restoring, allowedContentTypes: [.zip]) { result in
                if case .success(let url) = result { confirmRestore = url }
            }
            .confirmationDialog("تحل النسخة الاحتياطية محل كل بياناتك الحالية؟",
                                isPresented: Binding(get: { confirmRestore != nil }, set: { if !$0 { confirmRestore = nil } }),
                                titleVisibility: .visible) {
                Button("استعدها", role: .destructive) {
                    if let url = confirmRestore {
                        backup("أستعيد النسخة الاحتياطية…") {
                            try await store.restoreBackup(url)
                            return "استُعيدت النسخة الاحتياطية."
                        }
                    }
                    confirmRestore = nil
                }
                Button("إلغاء", role: .cancel) { confirmRestore = nil }
            }
        }
    }

    /// Writes or restores a backup; `work` returns the line to show at the end.
    private func backup(_ line: String, _ work: @escaping @MainActor () async throws -> String?) {
        if backingUp { return }
        backingUp = true
        backupMessage = line
        Task {
            defer { backingUp = false }
            do {
                backupMessage = try await work()
            } catch {
                backupMessage = error.localizedDescription
            }
        }
    }

    @ViewBuilder
    private func provider(_ p: AIProvider) -> some View {
        let mine = ai.linked.first { $0.id == p.id }
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text(p.name).font(.headline)
                Text(p.free ? "مجاني" : "رخيص")
                    .font(.caption.bold())
                    .padding(.horizontal, 8)
                    .padding(.vertical, 2)
                    .background(Capsule().fill(p.free ? Color.green.opacity(0.15) : Color.orange.opacity(0.15)))
                Spacer()
                if mine != nil {
                    Image(systemName: "checkmark.seal.fill").foregroundColor(.green)
                }
            }
            Text(p.note).font(.footnote).foregroundColor(.secondary)
            if let mine {
                Text("النموذج: \(mine.model)").font(.caption).foregroundColor(.secondary)
                if let err = mine.lastError {
                    Text("آخر خطأ: \(err)").font(.caption).foregroundColor(.red)
                }
                Button("ألغِ الربط", role: .destructive) { ai.unlink(p.id) }
                    .buttonStyle(.borderless)
            } else {
                Link(destination: p.keyURL) {
                    Label("افتح صفحة المفتاح", systemImage: "safari")
                }
                .buttonStyle(.borderless)
                HStack {
                    SecureField("الصق المفتاح هنا", text: Binding(get: { keys[p.id] ?? "" }, set: { keys[p.id] = $0 }))
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    if linking == p.id {
                        ProgressView()
                    } else {
                        Button("اربط") { link(p.id) }
                            .buttonStyle(.borderless)
                            .disabled((keys[p.id] ?? "").trimmingCharacters(in: .whitespaces).isEmpty || linking != nil)
                    }
                }
            }
            if let msg = aiMessage[p.id] {
                Text(msg).font(.caption).foregroundColor(msg.hasPrefix("رُبط") ? .green : .red)
            }
        }
        .padding(.vertical, 4)
    }

    private func link(_ id: String) {
        linking = id
        aiMessage[id] = nil
        Task {
            defer { linking = nil }
            do {
                let model = try await ai.link(id, key: keys[id] ?? "")
                keys[id] = nil
                aiMessage[id] = "رُبط بنجاح، والنموذج المختار \(model)"
            } catch {
                aiMessage[id] = error.localizedDescription
            }
        }
    }
}
