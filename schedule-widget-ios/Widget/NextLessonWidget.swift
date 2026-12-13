import SwiftUI
import WidgetKit

// MARK: - Таймлайн

struct LessonEntry: TimelineEntry {
    let date: Date
    let schedule: Schedule
}

struct Provider: TimelineProvider {
    func placeholder(in context: Context) -> LessonEntry {
        LessonEntry(date: .now, schedule: Schedule.parse(Schedule.sample).schedule)
    }

    func getSnapshot(in context: Context, completion: @escaping (LessonEntry) -> Void) {
        let s = Store.load()
        completion(LessonEntry(date: .now, schedule: s.isEmpty ? Schedule.parse(Schedule.sample).schedule : s))
    }

    /// Записи на каждое начало/конец урока (и за час до начала — чтобы включить обратный отсчёт)
    /// на двое суток вперёд. Счётчики минут рисует сама система (Text с таймером).
    func getTimeline(in context: Context, completion: @escaping (Timeline<LessonEntry>) -> Void) {
        let now = Date()
        let s = Store.load()
        var entries = [LessonEntry(date: now, schedule: s)]
        for d in s.boundaries(from: now).prefix(80) {
            entries.append(LessonEntry(date: d, schedule: s))
        }
        completion(Timeline(entries: entries, policy: .atEnd))
    }
}

// MARK: - Цвета

private enum Palette {
    static let background = Color(red: 0.125, green: 0.169, blue: 0.227)
    static let accent = Color(red: 0.239, green: 0.545, blue: 1.0)
    static let accentText = Color(red: 0.56, green: 0.83, blue: 1.0)
    static let text = Color.white.opacity(0.9)
    static let dim = Color.white.opacity(0.4)
    static let label = Color.white.opacity(0.7)
}

// MARK: - Общая модель для представлений

private struct Model {
    let date: Date
    let schedule: Schedule
    let status: ScheduleStatus

    init(_ e: LessonEntry) {
        date = e.date
        schedule = e.schedule
        status = e.schedule.status(at: e.date)
    }

    var nowMinute: Int { Schedule.weekMinute(date) % 1440 }
    var today: Int { Schedule.weekMinute(date) / 1440 }

    var nextDate: Date? {
        guard status.next != nil else { return nil }
        return Schedule.date(date, plusMinutes: status.minutesToNext)
    }

    var currentEndDate: Date? {
        guard let c = status.current else { return nil }
        return Schedule.date(date, plusMinutes: c.end - nowMinute)
    }

    var nextWhen: String {
        guard let n = status.next else { return "" }
        return Schedule.dayLabel(now: date, lesson: n, minutesAhead: status.minutesToNext)
    }

    var nextIsToday: Bool { nextWhen == "сегодня" }
    var nextSoon: Bool { nextIsToday && status.minutesToNext <= 60 }

    /// Короткая подпись времени следующего урока: «11:25», «завтра 08:30», «пн 08:30».
    var nextTimeShort: String {
        guard let n = status.next else { return "" }
        let t = Schedule.time(n.start)
        switch nextWhen {
        case "сегодня": return t
        case "завтра": return "завтра \(t)"
        default: return "\(Schedule.dayShort[n.day].lowercased()) \(t)"
        }
    }
}

// MARK: - Главное представление

struct WidgetView: View {
    @Environment(\.widgetFamily) var family
    let entry: LessonEntry

    var body: some View {
        let m = Model(entry)
        Group {
            if m.schedule.isEmpty {
                EmptyView_()
            } else {
                switch family {
                case .accessoryInline: InlineView(m: m)
                case .accessoryCircular: CircularView(m: m)
                case .accessoryRectangular: RectangularView(m: m)
                case .systemSmall: SmallView(m: m)
                case .systemMedium: DayView(m: m, rows: 4)
                case .systemLarge: DayView(m: m, rows: 9)
                case .systemExtraLarge: DayView(m: m, rows: 9, big: true)
                default: SmallView(m: m)
                }
            }
        }
        .containerBackground(for: .widget) { Palette.background }
    }
}

private struct EmptyView_: View {
    @Environment(\.widgetFamily) var family
    var body: some View {
        if family == .accessoryInline {
            Text("Нет расписания")
        } else {
            VStack(spacing: 4) {
                Text("Расписание не загружено").font(.caption).bold()
                Text("Откройте приложение").font(.caption2)
            }
            .foregroundStyle(family.isAccessory ? Color.primary : Palette.text)
            .multilineTextAlignment(.center)
        }
    }
}

extension WidgetFamily {
    var isAccessory: Bool {
        self == .accessoryInline || self == .accessoryCircular || self == .accessoryRectangular
    }
}

// MARK: - Экран блокировки

/// Строка над часами: «▸ 11:25 Геометрия».
private struct InlineView: View {
    let m: Model
    var body: some View {
        if let n = m.status.next {
            Text("▸ \(m.nextTimeShort) \(n.name)")
        }
    }
}

/// Круглый: время начала и сокращённое название.
private struct CircularView: View {
    let m: Model
    var body: some View {
        ZStack {
            AccessoryWidgetBackground()
            if let n = m.status.next {
                VStack(spacing: 0) {
                    Text(m.nextIsToday ? Schedule.time(n.start) : Schedule.dayShort[n.day])
                        .font(.system(size: 13, weight: .bold))
                        .minimumScaleFactor(0.6)
                    Text(n.name)
                        .font(.system(size: 10))
                        .lineLimit(2)
                        .minimumScaleFactor(0.7)
                        .multilineTextAlignment(.center)
                }
                .padding(4)
            }
        }
    }
}

/// Прямоугольный: следующий урок крупно, текущий — строкой ниже.
private struct RectangularView: View {
    let m: Model
    var body: some View {
        VStack(alignment: .leading, spacing: 1) {
            if let n = m.status.next {
                HStack(spacing: 3) {
                    Text("Далее")
                    if m.nextSoon, let d = m.nextDate {
                        Text("через")
                        Text(timerInterval: m.date...d, countsDown: true)
                            .monospacedDigit()
                    } else {
                        Text(m.nextTimeShort)
                    }
                }
                .font(.caption2)
                .lineLimit(1)
                .widgetAccentable()

                Text(n.name)
                    .font(.headline)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)

                if let c = m.status.current {
                    Text("Сейчас: \(c.name) до \(Schedule.time(c.end))")
                        .font(.caption2)
                        .lineLimit(1)
                } else if !m.nextSoon {
                    Text("\(Schedule.time(n.start))–\(Schedule.time(n.end))")
                        .font(.caption2)
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

// MARK: - Главный экран

/// Маленький: следующий урок + текущий.
private struct SmallView: View {
    let m: Model
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            if let n = m.status.next {
                Text("Следующий").font(.caption).foregroundStyle(Palette.label)
                Text(n.name)
                    .font(.system(size: 18, weight: .bold))
                    .foregroundStyle(.white)
                    .lineLimit(3)
                    .minimumScaleFactor(0.7)
                HStack(spacing: 3) {
                    if m.nextSoon, let d = m.nextDate {
                        Text("через")
                        Text(timerInterval: m.date...d, countsDown: true).monospacedDigit()
                    } else {
                        Text(m.nextTimeShort)
                    }
                }
                .font(.caption.bold())
                .foregroundStyle(Palette.accentText)
                Spacer(minLength: 0)
                if let c = m.status.current {
                    VStack(alignment: .leading, spacing: 1) {
                        Text("Сейчас до \(Schedule.time(c.end))").font(.caption2)
                        Text(c.name).font(.caption.bold()).lineLimit(1)
                    }
                    .foregroundStyle(.white)
                    .padding(.horizontal, 6)
                    .padding(.vertical, 3)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(Palette.accent, in: RoundedRectangle(cornerRadius: 6))
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }
}

/// Средний / большой: дни недели с количеством уроков, подпись и уроки дня.
private struct DayView: View {
    let m: Model
    let rows: Int
    var big = false

    var body: some View {
        let shown = m.schedule.dayToShow(at: m.date, status: m.status)
        let day = m.schedule.lessons(forDay: shown)
        VStack(alignment: .leading, spacing: big ? 8 : 4) {
            DayChips(m: m, shown: shown, big: big)
            HeaderLabel(m: m, shown: shown, dayLessons: day)
                .font(big ? .subheadline : .caption)
                .foregroundStyle(Palette.label)
                .lineLimit(1)
                .padding(.horizontal, 4)
            VStack(spacing: big ? 4 : 1) {
                ForEach(window(day), id: \.id) { l in
                    LessonRow(lesson: l, m: m, shownIsToday: shown == m.today, big: big)
                }
            }
            Spacer(minLength: 0)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }

    /// Окно уроков вокруг текущего / следующего, как в Android-версии.
    private func window(_ day: [Lesson]) -> [Lesson] {
        guard !day.isEmpty else { return [] }
        let anchorLesson = m.status.current ?? m.status.next
        let anchor = day.firstIndex(where: { $0.id == anchorLesson?.id }) ?? 0
        var start = anchor - (rows >= 3 ? 1 : 0)
        start = min(start, day.count - rows)
        start = max(0, start)
        let end = min(day.count, start + rows)
        return Array(day[start..<end])
    }
}

private struct HeaderLabel: View {
    let m: Model
    let shown: Int
    let dayLessons: [Lesson]

    var body: some View {
        if let c = m.status.current, let end = m.currentEndDate {
            HStack(spacing: 3) {
                Text("Идёт урок, до \(Schedule.time(c.end)) · ещё")
                Text(timerInterval: m.date...end, countsDown: true).monospacedDigit()
            }
        } else if let n = m.status.next {
            if m.nextSoon, let d = m.nextDate {
                HStack(spacing: 3) {
                    Text("Следующий в \(Schedule.time(n.start)) · через")
                    Text(timerInterval: m.date...d, countsDown: true).monospacedDigit()
                }
            } else if m.nextIsToday {
                Text("Следующий в \(Schedule.time(n.start))")
            } else {
                Text("Следующий: \(m.nextWhen) в \(Schedule.time(n.start))"
                     + (shown != n.day ? " · \(n.name)" : ""))
            }
        }
    }
}

private struct DayChips: View {
    let m: Model
    let shown: Int
    let big: Bool

    var body: some View {
        let counts = m.schedule.countsPerDay
        HStack(spacing: 3) {
            ForEach(0..<7, id: \.self) { d in
                let isToday = d == m.today
                VStack(spacing: 0) {
                    Text(Schedule.dayShort[d]).font(.system(size: big ? 12 : 10))
                    Text(counts[d] == 0 ? "–" : "\(counts[d])")
                        .font(.system(size: big ? 17 : 13, weight: .bold))
                }
                .foregroundStyle(isToday ? Color.white : counts[d] == 0 ? Palette.dim : Palette.text)
                .frame(maxWidth: .infinity)
                .padding(.vertical, big ? 5 : 2)
                .background {
                    if isToday {
                        RoundedRectangle(cornerRadius: 8).fill(Palette.accent)
                    } else if d == shown {
                        RoundedRectangle(cornerRadius: 8).stroke(Palette.accent, lineWidth: 1)
                    }
                }
            }
        }
    }
}

private struct LessonRow: View {
    let lesson: Lesson
    let m: Model
    let shownIsToday: Bool
    let big: Bool

    var body: some View {
        let isCurrent = lesson.id == m.status.current?.id
        let isNext = lesson.id == m.status.next?.id
        let isPast = shownIsToday && lesson.end <= m.nowMinute
        let color: Color = isCurrent ? .white : isNext ? Palette.accentText : isPast ? Palette.dim : Palette.text

        HStack(spacing: 6) {
            Text(Schedule.time(lesson.start))
                .monospacedDigit()
                .frame(width: big ? 52 : 42, alignment: .leading)
            Text(isNext ? "▸ \(lesson.name)" : lesson.name)
                .fontWeight(isCurrent || isNext ? .bold : .regular)
                .lineLimit(1)
            Spacer(minLength: 0)
            if big {
                Text("до \(Schedule.time(lesson.end))").font(.caption).opacity(0.8)
            }
        }
        .font(big ? .body : .system(size: 13))
        .foregroundStyle(color)
        .padding(.horizontal, 6)
        .padding(.vertical, big ? 4 : 2)
        .background {
            if isCurrent { RoundedRectangle(cornerRadius: 6).fill(Palette.accent) }
        }
    }
}

// MARK: - Виджет

struct NextLessonWidget: Widget {
    let kind = "NextLessonWidget"

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: Provider()) { entry in
            WidgetView(entry: entry)
        }
        .configurationDisplayName("Следующий урок")
        .description("Следующий урок, текущий урок и уроки по дням недели.")
        .supportedFamilies([
            .systemSmall, .systemMedium, .systemLarge, .systemExtraLarge,
            .accessoryInline, .accessoryCircular, .accessoryRectangular,
        ])
    }
}

@main
struct NextLessonWidgetBundle: WidgetBundle {
    var body: some Widget {
        NextLessonWidget()
    }
}
