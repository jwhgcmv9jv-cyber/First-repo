import Foundation
import Security

/// Хранилище текста расписания, общее для приложения и виджета (через App Group).
enum Store {
    static let baseGroup = "group.ru.school.nextlesson"
    private static let textKey = "text"

    /// Реально доступная App Group. Программы установки (AltStore, Sideloadly и др.)
    /// иногда дописывают к идентификатору группы Team ID — проверяем оба варианта.
    static let groupID: String? = {
        var candidates = [baseGroup]
        if let team = teamID() {
            candidates.append("\(baseGroup).\(team)")
        }
        if let bid = Bundle.main.bundleIdentifier {
            let app = bid.hasSuffix(".widget") ? String(bid.dropLast(".widget".count)) : bid
            candidates.append("group.\(app)")
        }
        return candidates.first {
            FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: $0) != nil
        }
    }()

    /// true — изменения из приложения видны виджету.
    static var isShared: Bool { groupID != nil }

    static var defaults: UserDefaults {
        if let g = groupID, let d = UserDefaults(suiteName: g) { return d }
        return .standard
    }

    /// Текст расписания. Если ещё ничего не сохранено — встроенное расписание.
    static func loadText() -> String {
        if let t = defaults.string(forKey: textKey) { return t }
        return bundledText()
    }

    static func saveText(_ text: String) {
        defaults.set(text, forKey: textKey)
    }

    static func load() -> Schedule {
        Schedule.parse(loadText()).schedule
    }

    static func bundledText() -> String {
        guard let url = Bundle.main.url(forResource: "default_schedule", withExtension: "txt"),
              let t = try? String(contentsOf: url, encoding: .utf8) else { return "" }
        return t
    }

    /// Team ID подписи — из префикса keychain access group.
    private static func teamID() -> String? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrAccount as String: "team-id-probe",
            kSecAttrService as String: "ru.school.nextlesson",
            kSecReturnAttributes as String: true,
        ]
        var result: CFTypeRef?
        var status = SecItemCopyMatching(query as CFDictionary, &result)
        if status == errSecItemNotFound {
            status = SecItemAdd(query as CFDictionary, &result)
        }
        guard status == errSecSuccess,
              let attrs = result as? [String: Any],
              let group = attrs[kSecAttrAccessGroup as String] as? String,
              let team = group.split(separator: ".").first else { return nil }
        return String(team)
    }
}
