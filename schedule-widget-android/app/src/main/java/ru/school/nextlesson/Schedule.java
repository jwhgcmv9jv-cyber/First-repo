package ru.school.nextlesson;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Расписание на неделю: разбор текста и поиск текущего/следующего урока. */
public final class Schedule {

    public static final int WEEK_MIN = 7 * 24 * 60;
    static final int DEFAULT_LESSON_MIN = 45;

    public static final String[] DAY_SHORT = {"Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс"};
    public static final String[] DAY_FULL = {
            "Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота", "Воскресенье"};

    public static final class Lesson {
        public final int day;    // 0 = понедельник … 6 = воскресенье
        public final int start;  // минуты от полуночи
        public final int end;
        public final String name;

        Lesson(int day, int start, int end, String name) {
            this.day = day;
            this.start = start;
            this.end = end;
            this.name = name;
        }

        int weekStart() { return day * 1440 + start; }
        int weekEnd() { return day * 1440 + end; }
    }

    /** Результат поиска для момента времени. */
    public static final class Status {
        public Lesson current;     // идёт сейчас (может быть null)
        public Lesson next;        // следующий, ещё не начавшийся (может быть null, если уроков нет)
        public int minutesToNext;  // через сколько минут начнётся next
        public int minutesToChange; // через сколько минут что-то поменяется (начало/конец урока)
    }

    private static final Map<String, Integer> DAYS = new HashMap<>();
    static {
        String[][] names = {
                {"пн", "пон", "понедельник", "mon", "monday"},
                {"вт", "вто", "вторник", "tue", "tuesday"},
                {"ср", "сре", "среда", "wed", "wednesday"},
                {"чт", "чет", "четверг", "thu", "thursday"},
                {"пт", "пят", "пятница", "fri", "friday"},
                {"сб", "суб", "суббота", "sat", "saturday"},
                {"вс", "вос", "воскресенье", "sun", "sunday"},
        };
        for (int d = 0; d < names.length; d++) for (String n : names[d]) DAYS.put(n, d);
    }

    // [номер урока] ЧЧ:ММ[-ЧЧ:ММ] название
    private static final Pattern LESSON = Pattern.compile(
            "^(?:\\d{1,2}[.)]\\s+)?(\\d{1,2})[:.](\\d{2})(?:\\s*[-–—]\\s*(\\d{1,2})[:.](\\d{2}))?\\s*(.*)$");

    public final List<Lesson> lessons;

    private Schedule(List<Lesson> lessons) { this.lessons = lessons; }

    /** Разбирает текст. Ошибочные строки пропускаются и описываются в errors. */
    public static Schedule parse(String text, List<String> errors) {
        List<Lesson> out = new ArrayList<>();
        int day = -1;
        String[] lines = text.replace("\r", "").split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].replace('\t', ' ').replace(';', ' ').trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) continue;

            // День недели в начале строки
            int sp = line.indexOf(' ');
            String first = (sp < 0 ? line : line.substring(0, sp))
                    .toLowerCase(Locale.ROOT).replaceAll("[:.,]+$", "");
            Integer d = DAYS.get(first);
            if (d != null) {
                day = d;
                line = sp < 0 ? "" : line.substring(sp + 1).trim();
                if (line.isEmpty()) continue;
            }

            Matcher m = LESSON.matcher(line);
            if (!m.matches()) {
                if (errors != null) errors.add("Строка " + (i + 1) + ": не понял «" + lines[i].trim() + "»");
                continue;
            }
            if (day < 0) {
                if (errors != null) errors.add("Строка " + (i + 1) + ": не указан день недели перед уроком");
                continue;
            }
            int sh = Integer.parseInt(m.group(1)), sm = Integer.parseInt(m.group(2));
            if (sh > 23 || sm > 59) {
                if (errors != null) errors.add("Строка " + (i + 1) + ": неверное время");
                continue;
            }
            int start = sh * 60 + sm;
            int end;
            if (m.group(3) != null) {
                int eh = Integer.parseInt(m.group(3)), em = Integer.parseInt(m.group(4));
                if (eh > 24 || em > 59) {
                    if (errors != null) errors.add("Строка " + (i + 1) + ": неверное время");
                    continue;
                }
                end = eh * 60 + em;
            } else {
                end = start + DEFAULT_LESSON_MIN;
            }
            if (end <= start) {
                if (errors != null) errors.add("Строка " + (i + 1) + ": конец урока раньше начала");
                continue;
            }
            end = Math.min(end, 24 * 60);
            String name = m.group(5).replaceAll("^[\\s\\-–—:|]+", "").trim();
            if (name.isEmpty()) name = "Урок";
            out.add(new Lesson(day, start, end, name));
        }
        return new Schedule(out);
    }

    /** Минута недели: 0 = понедельник 00:00. */
    public static int weekMinute(Calendar c) {
        int day = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7; // MONDAY(2)->0 … SUNDAY(1)->6
        return day * 1440 + c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
    }

    /** Сколько минут от now до момента t (строго в будущем, в пределах недели). */
    private static int ahead(int now, int t) {
        int d = ((t - now) % WEEK_MIN + WEEK_MIN) % WEEK_MIN;
        return d == 0 ? WEEK_MIN : d;
    }

    public Status statusAt(Calendar c) {
        int now = weekMinute(c);
        Status s = new Status();
        s.minutesToNext = Integer.MAX_VALUE;
        s.minutesToChange = Integer.MAX_VALUE;
        for (Lesson l : lessons) {
            if (l.weekStart() <= now && now < l.weekEnd()) {
                if (s.current == null || l.weekStart() > s.current.weekStart()) s.current = l;
            }
            int toStart = ahead(now, l.weekStart());
            if (toStart < s.minutesToNext) {
                s.minutesToNext = toStart;
                s.next = l;
            }
            s.minutesToChange = Math.min(s.minutesToChange, toStart);
            s.minutesToChange = Math.min(s.minutesToChange, ahead(now, l.weekEnd()));
        }
        return s;
    }

    public boolean isEmpty() { return lessons.isEmpty(); }

    /** Уроки дня (0 = Пн), отсортированные по времени начала. */
    public List<Lesson> forDay(int day) {
        List<Lesson> out = new ArrayList<>();
        for (Lesson l : lessons) if (l.day == day) out.add(l);
        Collections.sort(out, new Comparator<Lesson>() {
            @Override public int compare(Lesson a, Lesson b) {
                return a.start != b.start ? a.start - b.start : a.end - b.end;
            }
        });
        return out;
    }

    /** Количество уроков по дням недели, индекс 0 = Пн. */
    public int[] countsPerDay() {
        int[] c = new int[7];
        for (Lesson l : lessons) c[l.day]++;
        return c;
    }

    /** День, уроки которого показывать: сегодня, если уроки ещё не кончились, иначе день следующего урока. */
    public int dayToShow(Calendar now, Status st) {
        int w = weekMinute(now), today = w / 1440, min = w % 1440;
        for (Lesson l : lessons) if (l.day == today && l.end > min) return today;
        return st.next != null ? st.next.day : today;
    }

    public static String time(int min) {
        return String.format(Locale.ROOT, "%02d:%02d", (min / 60) % 24, min % 60);
    }

    /** «сегодня», «завтра» или день недели для урока, который начнётся через minutesAhead. */
    public static String dayLabel(Calendar now, Lesson l, int minutesAhead) {
        Calendar t = (Calendar) now.clone();
        t.set(Calendar.SECOND, 0);
        t.set(Calendar.MILLISECOND, 0);
        t.add(Calendar.MINUTE, minutesAhead);
        Calendar today = (Calendar) now.clone();
        if (sameDay(t, today)) return "сегодня";
        today.add(Calendar.DAY_OF_YEAR, 1);
        if (sameDay(t, today)) return "завтра";
        return DAY_FULL[l.day].toLowerCase(Locale.ROOT);
    }

    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    // ---------- хранение ----------

    private static final String PREFS = "schedule";
    private static final String KEY = "text";

    /**
     * Текст расписания. При первом запуске (ничего ещё не сохранено) берётся
     * встроенное расписание из assets/default_schedule.txt и сохраняется.
     */
    public static String loadText(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String t = p.getString(KEY, null);
        if (t != null) return t;
        t = readAsset(ctx, "default_schedule.txt");
        p.edit().putString(KEY, t).apply();
        return t;
    }

    private static String readAsset(Context ctx, String name) {
        try {
            java.io.InputStream in = ctx.getAssets().open(name);
            try {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                return new String(out.toByteArray(), "UTF-8");
            } finally {
                in.close();
            }
        } catch (java.io.IOException e) {
            return "";
        }
    }

    public static void saveText(Context ctx, String text) {
        SharedPreferences.Editor e = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
        e.putString(KEY, text);
        e.apply();
    }

    public static Schedule load(Context ctx) {
        return parse(loadText(ctx), null);
    }

    public static final String SAMPLE =
            "# Формат: день недели, затем уроки «ЧЧ:ММ-ЧЧ:ММ Название»\n" +
            "Пн\n" +
            "08:30-09:15 Математика, каб. 21\n" +
            "09:25-10:10 Русский язык\n" +
            "10:30-11:15 Физика\n" +
            "Вт\n" +
            "08:30-09:15 История\n" +
            "09:25-10:10 Английский язык\n" +
            "Ср\n" +
            "08:30-09:15 Литература\n" +
            "09:25-10:10 Химия\n" +
            "Чт\n" +
            "08:30-09:15 Биология\n" +
            "09:25-10:10 Математика\n" +
            "Пт\n" +
            "08:30-09:15 Физкультура\n" +
            "09:25-10:10 Информатика\n";
}
