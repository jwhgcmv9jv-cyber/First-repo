import SwiftUI
import UniformTypeIdentifiers
import WidgetKit

@main
struct NextLessonApp: App {
    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}

/// Документ для «Сохранить как TXT».
struct TextFile: FileDocument {
    static var readableContentTypes: [UTType] { [.plainText] }
    var text: String

    init(text: String) { self.text = text }

    init(configuration: ReadConfiguration) throws {
        text = String(decoding: configuration.file.regularFileContents ?? Data(), as: UTF8.self)
    }

    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: Data(text.utf8))
    }
}

/// Привязанный TXT-файл: правки сохраняются и в него.
enum LinkedFile {
    private static let key = "linkedBookmark"

    static var url: URL? {
        guard let data = UserDefaults.standard.data(forKey: key) else { return nil }
        var stale = false
        guard let url = try? URL(resolvingBookmarkData: data, bookmarkDataIsStale: &stale) else { return nil }
        if stale { link(url) }
        return url
    }

    @discardableResult
    static func link(_ url: URL) -> Bool {
        let ok = url.startAccessingSecurityScopedResource()
        defer { if ok { url.stopAccessingSecurityScopedResource() } }
        guard let data = try? url.bookmarkData(options: [], includingResourceValuesForKeys: nil, relativeTo: nil) else {
            return false
        }
        UserDefaults.standard.set(data, forKey: key)
        return true
    }

    static func unlink() {
        UserDefaults.standard.removeObject(forKey: key)
    }

    static func read(_ url: URL) throws -> String {
        let ok = url.startAccessingSecurityScopedResource()
        defer { if ok { url.stopAccessingSecurityScopedResource() } }
        let data = try Data(contentsOf: url)
        if var s = String(data: data, encoding: .utf8) {
            if s.hasPrefix("\u{FEFF}") { s.removeFirst() }
            return s
        }
        // Файлы из Блокнота Windows часто в cp1251
        if let s = String(data: data, encoding: .windowsCP1251) { return s }
        throw CocoaError(.fileReadInapplicableStringEncoding)
    }

    static func write(_ text: String, to url: URL) throws {
        let ok = url.startAccessingSecurityScopedResource()
        defer { if ok { url.stopAccessingSecurityScopedResource() } }
        var error: NSError?
        var writeError: Error?
        NSFileCoordinator().coordinate(writingItemAt: url, options: .forReplacing, error: &error) { u in
            do { try Data(text.utf8).write(to: u) } catch { writeError = error }
        }
        if let e = error ?? writeError { throw e }
    }
}

struct ContentView: View {
    @State private var text = Store.loadText()
    @State private var errors: [String] = []
    @State private var linkedName: String? = LinkedFile.url?.lastPathComponent
    @State private var showImporter = false
    @State private var showExporter = false
    @State private var message: String?
    @State private var saveFailed: String?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TimelineView(.everyMinute) { ctx in
                        StatusText(schedule: Store.load(), date: ctx.date)
                    }
                    if !Store.isShared {
                        Label("Виджет не видит общее хранилище (App Group), поэтому показывает встроенное расписание. "
                              + "Правки из приложения в виджет не попадут — см. README.",
                              systemImage: "exclamationmark.triangle")
                            .font(.footnote)
                            .foregroundStyle(.orange)
                    }
                }

                Section("Расписание на неделю") {
                    TextEditor(text: $text)
                        .font(.system(.body, design: .monospaced))
                        .autocorrectionDisabled()
                        .textInputAutocapitalization(.never)
                        .frame(minHeight: 320)

                    if let name = linkedName {
                        Label("Файл: \(name) — «Сохранить» записывает правки и в него", systemImage: "doc.text")
                            .font(.footnote).foregroundStyle(.blue)
                    } else {
                        Text("Файл не привязан — правки сохраняются только в приложении")
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                }

                Section {
                    Button("Сохранить", systemImage: "checkmark.circle.fill", action: save)
                        .font(.headline)
                    Button("Открыть TXT", systemImage: "folder") { showImporter = true }
                    Button("Сохранить как TXT", systemImage: "square.and.arrow.down") { showExporter = true }
                    if linkedName != nil {
                        Button("Отвязать файл", systemImage: "link.badge.plus") {
                            LinkedFile.unlink()
                            linkedName = nil
                            message = "Файл отвязан. Правки сохраняются только в приложении"
                        }
                    }
                    Button("Пример", systemImage: "text.badge.plus") { text = Schedule.sample }
                    Button("Встроенное расписание", systemImage: "arrow.counterclockwise") { text = Store.bundledText() }
                }

                if !errors.isEmpty {
                    Section("Пропущены строки") {
                        ForEach(errors, id: \.self) { Text($0).foregroundStyle(.red).font(.footnote) }
                    }
                }

                Section("Как записывать расписание") {
                    Text("""
                    • Строка с днём недели: Пн, Вт, Ср, Чт, Пт, Сб, Вс (или полностью: Понедельник…).
                    • Под ней уроки: 08:30-09:15 Математика
                    • Можно в одну строку: Пн 08:30-09:15 Математика
                    • Можно с номером: 1. 08:30-09:15 Математика
                    • Если указано только начало (08:30 Математика), урок длится 45 минут.
                    • Строки с # игнорируются.
                    """)
                    .font(.footnote)
                }

                Section("Виджеты") {
                    Text("""
                    • Главный экран: нажмите и удерживайте пустое место → «Изменить» → «Добавить виджет» → «Следующий урок». \
                    Маленький — следующий урок; средний и большие — дни недели с количеством уроков и уроки дня, текущий выделен.
                    • Экран блокировки (iPadOS 17+): нажмите и удерживайте экран блокировки → «Настроить» → «Экран блокировки» → \
                    поле виджетов → «Следующий урок» (строка, круг или прямоугольник).
                    """)
                    .font(.footnote)
                }
            }
            .navigationTitle("Следующий урок")
            .fileImporter(isPresented: $showImporter,
                          allowedContentTypes: [.plainText, .text, .commaSeparatedText, .utf8PlainText]) { result in
                if case .success(let url) = result { open(url) }
            }
            .fileExporter(isPresented: $showExporter, document: TextFile(text: text),
                          contentType: .plainText, defaultFilename: "raspisanie") { result in
                switch result {
                case .success(let url):
                    if LinkedFile.link(url) { linkedName = url.lastPathComponent }
                    save()
                case .failure(let e):
                    message = "Не удалось сохранить файл: \(e.localizedDescription)"
                }
            }
            .onOpenURL { url in open(url) } // «Открыть в…» из Файлов
            .alert(message ?? "", isPresented: Binding(get: { message != nil }, set: { if !$0 { message = nil } })) {
                Button("OK", role: .cancel) {}
            }
            .alert("Не удалось записать файл", isPresented: Binding(get: { saveFailed != nil },
                                                                     set: { if !$0 { saveFailed = nil } })) {
                Button("Сохранить как TXT") { showExporter = true }
                Button("Закрыть", role: .cancel) {}
            } message: {
                Text((saveFailed ?? "") + "\n\nРасписание сохранено в приложении.")
            }
        }
    }

    private func open(_ url: URL) {
        do {
            text = try LinkedFile.read(url)
        } catch {
            message = "Не удалось прочитать файл: \(error.localizedDescription)"
            return
        }
        if LinkedFile.link(url) {
            linkedName = url.lastPathComponent
        } else {
            LinkedFile.unlink()
            linkedName = nil
        }
        save()
    }

    private func save() {
        let parsed = Schedule.parse(text)
        errors = parsed.errors
        Store.saveText(text)
        WidgetCenter.shared.reloadAllTimelines()

        var msg = "Сохранено уроков: \(parsed.schedule.lessons.count)"
        if let url = LinkedFile.url {
            do {
                try LinkedFile.write(text, to: url)
                msg += ", файл «\(url.lastPathComponent)» обновлён"
            } catch {
                LinkedFile.unlink()
                linkedName = nil
                saveFailed = "«\(url.lastPathComponent)»: \(error.localizedDescription)"
                return
            }
        }
        message = msg
    }
}

private struct StatusText: View {
    let schedule: Schedule
    let date: Date

    var body: some View {
        if schedule.isEmpty {
            Text("Расписание ещё не сохранено. Вставьте его ниже, откройте TXT или нажмите «Пример».")
        } else {
            let st = schedule.status(at: date)
            VStack(alignment: .leading, spacing: 4) {
                if let c = st.current {
                    Text("Сейчас: \(c.name) (до \(Schedule.time(c.end)))").bold()
                }
                if let n = st.next {
                    Text("Следующий урок: \(n.name)")
                    Text("\(Schedule.dayLabel(now: date, lesson: n, minutesAhead: st.minutesToNext)), "
                         + "\(Schedule.time(n.start))–\(Schedule.time(n.end))")
                        .foregroundStyle(.secondary)
                }
                Text("Уроков в расписании: \(schedule.lessons.count)")
                    .font(.footnote).foregroundStyle(.secondary)
            }
        }
    }
}
