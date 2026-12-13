import Foundation

/// Урок из недельного расписания.
struct Lesson: Hashable, Identifiable {
    let id: Int        // порядковый номер в файле
    let day: Int       // 0 = понедельник … 6 = воскресенье
    let start: Int     // минуты от полуночи
    let end: Int
    let name: String

    var weekStart: Int { day * 1440 + start }
    var weekEnd: Int { day * 1440 + end }
}

/// Что происходит в данный момент.
struct ScheduleStatus {
    var current: Lesson?          // идёт сейчас
    var next: Lesson?             // следующий, ещё не начавшийся
    var minutesToNext = Int.max
    var minutesToChange = Int.max // до ближайшего начала/конца урока
}

/// Расписание на неделю: разбор текста и поиск текущего/следующего урока.
/// Формат и логика совпадают с Android-версией.
struct Schedule {
    static let weekMin = 7 * 1440
    static let defaultLessonMin = 45
    static let dayShort = ["Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс"]
    static let dayFull = ["Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота", "Воскресенье"]

    let lessons: [Lesson]
    var isEmpty: Bool { lessons.isEmpty }

    private static let dayNames: [String: Int] = {
        let names: [[String]] = [
            ["пн", "пон", "понедельник", "mon", "monday"],
            ["вт", "вто", "вторник", "tue", "tuesday"],
            ["ср", "сре", "среда", "wed", "wednesday"],
            ["чт", "чет", "четверг", "thu", "thursday"],
            ["пт", "пят", "пятница", "fri", "friday"],
            ["сб", "суб", "суббота", "sat", "saturday"],
            ["вс", "вос", "воскресенье", "sun", "sunday"],
        ]
        var map: [String: Int] = [:]
        for (d, list) in names.enumerated() { for n in list { map[n] = d } }
        return map
    }()

    // [номер урока] ЧЧ:ММ[-ЧЧ:ММ] название
    private static let lessonRegex = try! NSRegularExpression(
        pattern: "^(?:\\d{1,2}[.)]\\s+)?(\\d{1,2})[:.](\\d{2})(?:\\s*[-–—]\\s*(\\d{1,2})[:.](\\d{2}))?\\s*(.*)$")

    /// Разбирает текст. Ошибочные строки пропускаются и описываются в errors.
    static func parse(_ text: String) -> (schedule: Schedule, errors: [String]) {
        var out: [Lesson] = []
        var errors: [String] = []
        var day = -1
        let lines = text.replacingOccurrences(of: "\r", with: "").components(separatedBy: "\n")

        for (i, raw) in lines.enumerated() {
            let n = i + 1
            var line = raw.replacingOccurrences(of: "\t", with: " ")
                .replacingOccurrences(of: ";", with: " ")
                .trimmingCharacters(in: .whitespaces)
            if line.isEmpty || line.hasPrefix("#") || line.hasPrefix("//") { continue }

            // День недели в начале строки
            let firstToken: String
            let rest: String
            if let sp = line.firstIndex(of: " ") {
                firstToken = String(line[..<sp])
                rest = String(line[line.index(after: sp)...]).trimmingCharacters(in: .whitespaces)
            } else {
                firstToken = line
                rest = ""
            }
            let key = firstToken.lowercased().trimmingCharacters(in: CharacterSet(charactersIn: ":.,"))
            if let d = dayNames[key] {
                day = d
                line = rest
                if line.isEmpty { continue }
            }

            let ns = line as NSString
            guard let m = lessonRegex.firstMatch(in: line, range: NSRange(location: 0, length: ns.length)) else {
                errors.append("Строка \(n): не понял «\(raw.trimmingCharacters(in: .whitespaces))»")
                continue
            }
            guard day >= 0 else {
                errors.append("Строка \(n): не указан день недели перед уроком")
                continue
            }
            func group(_ k: Int) -> String? {
                let r = m.range(at: k)
                return r.location == NSNotFound ? nil : ns.substring(with: r)
            }
            let sh = Int(group(1)!)!, sm = Int(group(2)!)!
            if sh > 23 || sm > 59 { errors.append("Строка \(n): неверное время"); continue }
            let start = sh * 60 + sm
            var end: Int
            if let ehS = group(3), let emS = group(4) {
                let eh = Int(ehS)!, em = Int(emS)!
                if eh > 24 || em > 59 { errors.append("Строка \(n): неверное время"); continue }
                end = eh * 60 + em
            } else {
                end = start + defaultLessonMin
            }
            if end <= start { errors.append("Строка \(n): конец урока раньше начала"); continue }
            end = min(end, 24 * 60)

            var name = group(5) ?? ""
            while let c = name.first, " -–—:|".contains(c) { name.removeFirst() }
            name = name.trimmingCharacters(in: .whitespaces)
            if name.isEmpty { name = "Урок" }
            out.append(Lesson(id: out.count, day: day, start: start, end: end, name: name))
        }
        return (Schedule(lessons: out), errors)
    }

    // MARK: - Время

    static var calendar: Calendar {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = .current
        c.locale = Locale(identifier: "ru_RU")
        return c
    }

    /// Минута недели: 0 = понедельник 00:00.
    static func weekMinute(_ date: Date) -> Int {
        let c = calendar.dateComponents([.weekday, .hour, .minute], from: date)
        let day = (c.weekday! + 5) % 7 // воскресенье(1) -> 6, понедельник(2) -> 0
        return day * 1440 + c.hour! * 60 + c.minute!
    }

    /// Сколько минут от now до момента t недели (строго в будущем).
    private static func ahead(_ now: Int, _ t: Int) -> Int {
        let d = ((t - now) % weekMin + weekMin) % weekMin
        return d == 0 ? weekMin : d
    }

    func status(at date: Date) -> ScheduleStatus {
        let now = Schedule.weekMinute(date)
        var s = ScheduleStatus()
        for l in lessons {
            if l.weekStart <= now && now < l.weekEnd {
                if s.current == nil || l.weekStart > s.current!.weekStart { s.current = l }
            }
            let toStart = Schedule.ahead(now, l.weekStart)
            if toStart < s.minutesToNext { s.minutesToNext = toStart; s.next = l }
            s.minutesToChange = min(s.minutesToChange, toStart, Schedule.ahead(now, l.weekEnd))
        }
        return s
    }

    /// Уроки дня (0 = Пн), по времени начала.
    func lessons(forDay day: Int) -> [Lesson] {
        lessons.filter { $0.day == day }.sorted { ($0.start, $0.end) < ($1.start, $1.end) }
    }

    /// Количество уроков по дням недели, индекс 0 = Пн.
    var countsPerDay: [Int] {
        var c = Array(repeating: 0, count: 7)
        for l in lessons { c[l.day] += 1 }
        return c
    }

    /// Какой день показывать: сегодня, если уроки ещё не кончились, иначе день следующего урока.
    func dayToShow(at date: Date, status: ScheduleStatus) -> Int {
        let w = Schedule.weekMinute(date), today = w / 1440, minute = w % 1440
        if lessons.contains(where: { $0.day == today && $0.end > minute }) { return today }
        return status.next?.day ?? today
    }

    /// Момент, отстоящий от date на minutes минут (с обнулением секунд).
    static func date(_ date: Date, plusMinutes minutes: Int) -> Date {
        let cal = calendar
        let base = cal.date(bySetting: .second, value: 0, of: date) ?? date
        let truncated = cal.dateInterval(of: .minute, for: base)?.start ?? base
        return truncated.addingTimeInterval(TimeInterval(minutes * 60))
    }

    static func time(_ min: Int) -> String {
        String(format: "%02d:%02d", (min / 60) % 24, min % 60)
    }

    /// «сегодня», «завтра» или день недели урока, который начнётся через minutesAhead.
    static func dayLabel(now: Date, lesson: Lesson, minutesAhead: Int) -> String {
        let cal = calendar
        let t = date(now, plusMinutes: minutesAhead)
        if cal.isDate(t, inSameDayAs: now) { return "сегодня" }
        if let tomorrow = cal.date(byAdding: .day, value: 1, to: now), cal.isDate(t, inSameDayAs: tomorrow) {
            return "завтра"
        }
        return dayFull[lesson.day].lowercased()
    }

    /// Все моменты начала/конца уроков (и за час до начала) в ближайшие days дней — для таймлайна виджета.
    func boundaries(from now: Date, days: Int = 2) -> [Date] {
        let cal = Schedule.calendar
        let today = cal.startOfDay(for: now)
        var out: [Date] = []
        for offset in 0...days {
            guard let dayStart = cal.date(byAdding: .day, value: offset, to: today) else { continue }
            let wd = (cal.component(.weekday, from: dayStart) + 5) % 7
            out.append(dayStart) // полночь — смена дня
            for l in lessons where l.day == wd {
                for m in [l.start - 60, l.start, l.end] where m >= 0 {
                    out.append(dayStart.addingTimeInterval(TimeInterval(m * 60)))
                }
            }
        }
        return Array(Set(out.filter { $0 > now })).sorted()
    }

    static let sample = """
    # Формат: день недели, затем уроки «ЧЧ:ММ-ЧЧ:ММ Название»
    Пн
    08:30-09:15 Математика, каб. 21
    09:25-10:10 Русский язык
    10:30-11:15 Физика
    Вт
    08:30-09:15 История
    09:25-10:10 Английский язык
    Ср
    08:30-09:15 Литература
    09:25-10:10 Химия
    Чт
    08:30-09:15 Биология
    09:25-10:10 Математика
    Пт
    08:30-09:15 Физкультура
    09:25-10:10 Информатика

    """
}
