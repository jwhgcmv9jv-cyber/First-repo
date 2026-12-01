package ru.school.nextlesson;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** Экран редактирования/загрузки расписания. */
public class MainActivity extends Activity {

    private static final int REQ_OPEN = 1;

    private EditText editor;
    private TextView status, errors;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        editor = findViewById(R.id.editor);
        status = findViewById(R.id.status);
        errors = findViewById(R.id.errors);

        ((TextView) findViewById(R.id.help)).setText(
                "Как записывать расписание:\n" +
                "• Строка с днём недели: Пн, Вт, Ср, Чт, Пт, Сб, Вс (или полностью: Понедельник…).\n" +
                "• Под ней уроки: 08:30-09:15 Математика\n" +
                "• Можно в одну строку: Пн 08:30-09:15 Математика\n" +
                "• Можно с номером: 1. 08:30-09:15 Математика\n" +
                "• Если указано только начало (08:30 Математика), урок считается длиной 45 минут.\n" +
                "• Строки, начинающиеся с #, игнорируются.\n\n" +
                "Кнопка «Из файла» загружает такой же текст из .txt (или .csv с ; вместо пробелов).\n\n" +
                "Виджеты (долгое нажатие на рабочем столе → Виджеты → «Следующий урок»):\n" +
                "• «Уроки на день» — дни недели с количеством уроков и список уроков, текущий выделен.\n" +
                "• «Следующий урок (плитка)» — маленькая плитка, в том числе для экрана блокировки Samsung: " +
                "Настройки → Экран блокировки → Виджеты (или долгое нажатие на экране блокировки → Виджеты).");

        if (b == null) editor.setText(Schedule.loadText(this));

        findViewById(R.id.save).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { save(); }
        });
        findViewById(R.id.sample).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { editor.setText(Schedule.SAMPLE); }
        });
        findViewById(R.id.open).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/*", "application/octet-stream"});
                try {
                    startActivityForResult(i, REQ_OPEN);
                } catch (Exception e) {
                    toast("Не удалось открыть выбор файла");
                }
            }
        });
        refreshStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    private void save() {
        String text = editor.getText().toString();
        List<String> errs = new ArrayList<>();
        Schedule s = Schedule.parse(text, errs);
        showErrors(errs);
        Schedule.saveText(this, text);
        NextLessonWidget.updateAll(this);
        refreshStatus();
        toast("Сохранено уроков: " + s.lessons.size());
    }

    private void showErrors(List<String> errs) {
        if (errs.isEmpty()) {
            errors.setVisibility(View.GONE);
        } else {
            StringBuilder sb = new StringBuilder("Пропущены строки:\n");
            for (String e : errs) sb.append(e).append('\n');
            errors.setText(sb.toString().trim());
            errors.setVisibility(View.VISIBLE);
        }
    }

    private void refreshStatus() {
        Schedule s = Schedule.load(this);
        if (s.isEmpty()) {
            status.setText("Расписание ещё не сохранено. Вставьте его ниже, загрузите из файла или нажмите «Пример».");
            return;
        }
        Calendar now = Calendar.getInstance();
        Schedule.Status st = s.statusAt(now);
        StringBuilder sb = new StringBuilder();
        if (st.current != null) {
            sb.append("Сейчас: ").append(st.current.name)
              .append(" (до ").append(Schedule.time(st.current.end)).append(")\n");
        }
        sb.append("Следующий урок: ").append(st.next.name).append("\n")
          .append(Schedule.dayLabel(now, st.next, st.minutesToNext)).append(", ")
          .append(Schedule.time(st.next.start)).append("–").append(Schedule.time(st.next.end))
          .append("\n\nУроков в расписании: ").append(s.lessons.size());
        status.setText(sb.toString());
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_OPEN || res != RESULT_OK || data == null || data.getData() == null) return;
        try {
            editor.setText(readText(data.getData()));
            save();
        } catch (Exception e) {
            toast("Не удалось прочитать файл: " + e.getMessage());
        }
    }

    private String readText(Uri uri) throws Exception {
        InputStream in = getContentResolver().openInputStream(uri);
        if (in == null) throw new Exception("пустой файл");
        try {
            byte[] buf = new byte[256 * 1024];
            int n = 0, r;
            while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) n += r;
            String utf8 = new String(buf, 0, n, Charset.forName("UTF-8"));
            if (!utf8.isEmpty() && utf8.charAt(0) == 0xFEFF) utf8 = utf8.substring(1);
            // Файлы из Блокнота Windows часто в cp1251
            if (utf8.indexOf('�') >= 0) return new String(buf, 0, n, Charset.forName("windows-1251"));
            return utf8;
        } finally {
            in.close();
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
