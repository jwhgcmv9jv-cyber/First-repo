// Проверка логики расписания (запускается в CI: swiftc Shared/Schedule.swift Tests/main.swift).
import Foundation

var failed = 0
func check(_ cond: Bool, _ msg: String) {
    print((cond ? "OK   " : "FAIL ") + msg)
    if !cond { failed += 1 }
}

func at(_ y: Int, _ mo: Int, _ d: Int, _ h: Int, _ mi: Int) -> Date {
    Schedule.calendar.date(from: DateComponents(year: y, month: mo, day: d, hour: h, minute: mi))!
}

let url = URL(fileURLWithPath: CommandLine.arguments[1])
let text = try! String(contentsOf: url, encoding: .utf8)
let (s, errs) = Schedule.parse(text + "Сб 1. 9.00 Кружок\nчепуха\n10:00-09:00 Плохой\n")
check(s.lessons.count == 42, "уроков \(s.lessons.count) (ожидалось 41 + кружок)")
check(errs.count == 2, "ошибок \(errs.count): \(errs)")
check(s.countsPerDay == [8, 8, 8, 9, 8, 1, 0], "по дням \(s.countsPerDay)")

// 2026-11-30 — понедельник
var st = s.status(at: at(2026, 11, 30, 7, 0))
check(st.current == nil && st.next?.name == "Разговор о важном" && st.minutesToNext == 90, "Пн 07:00 → \(st.next?.name ?? "-") через \(st.minutesToNext)")

st = s.status(at: at(2026, 11, 30, 10, 26))
check(st.current?.name == "Русский язык" && st.next?.name == "Биология" && st.minutesToNext == 59, "Пн 10:26 сейчас \(st.current?.name ?? "-"), далее \(st.next?.name ?? "-") через \(st.minutesToNext)")

st = s.status(at: at(2026, 11, 30, 10, 5))
check(st.current == nil && st.next?.name == "Русский язык" && st.minutesToNext == 20, "Пн 10:05 перемена → \(st.next?.name ?? "-")")

let late = at(2026, 11, 30, 17, 0)
st = s.status(at: late)
check(st.next?.name == "Алгебра" && Schedule.dayLabel(now: late, lesson: st.next!, minutesAhead: st.minutesToNext) == "завтра", "Пн 17:00 → завтра Алгебра")
check(s.dayToShow(at: late, status: st) == 1, "Пн вечером показываем вторник")

st = s.status(at: at(2026, 12, 3, 15, 20)) // Чт: наложение 14:55–15:40 и 15:15–16:00
check(st.current?.name == "Решение задач по химии", "Чт 15:20 текущий \(st.current?.name ?? "-")")

let sat = at(2026, 12, 5, 9, 30)
st = s.status(at: sat)
check(st.current?.name == "Кружок" && st.next?.name == "Разговор о важном"
      && Schedule.dayLabel(now: sat, lesson: st.next!, minutesAhead: st.minutesToNext) == "понедельник", "Сб 09:30 → понедельник")

let d = Schedule.date(at(2026, 11, 30, 10, 26).addingTimeInterval(37), plusMinutes: 59)
check(d == at(2026, 11, 30, 11, 25), "дата начала следующего урока \(d)")

let b = s.boundaries(from: at(2026, 11, 30, 10, 26))
check(b.first == at(2026, 11, 30, 10, 30) || b.first == at(2026, 11, 30, 11, 5), "первая граница \(String(describing: b.first))")
check(b.contains(at(2026, 11, 30, 11, 25)) && b.contains(at(2026, 12, 1, 0, 0)), "границы содержат 11:25 и полночь")

print(failed == 0 ? "Все проверки пройдены" : "Провалено: \(failed)")
exit(failed == 0 ? 0 : 1)
