package ru.school.nextlesson;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * Экран редактирования расписания. Текст можно открыть из TXT-файла, отредактировать
 * и сохранить обратно в тот же файл, либо сохранить в новый TXT.
 */
public class MainActivity extends Activity {

    private static final int REQ_OPEN = 1;
    private static final int REQ_SAVE_AS = 2;

    private static final String PREFS = "file";
    private static final String KEY_URI = "uri";
    private static final String KEY_TEMP = "temp_uri";

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private EditText editor;
    private TextView status, errors, fileInfo;
    private View unlink;

    /** Файл, в который сохраняются правки (null — только внутри приложения). */
    private Uri linked;
    /** true — ссылка только на этот сеанс (файл открыт через «Открыть с помощью»). */
    private boolean linkedTemporary;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        editor = findViewById(R.id.editor);
        status = findViewById(R.id.status);
        errors = findViewById(R.id.errors);
        fileInfo = findViewById(R.id.file_info);
        unlink = findViewById(R.id.unlink);

        ((TextView) findViewById(R.id.help)).setText(
                "Как записывать расписание:\n" +
                "• Строка с днём недели: Пн, Вт, Ср, Чт, Пт, Сб, Вс (или полностью: Понедельник…).\n" +
                "• Под ней уроки: 08:30-09:15 Математика\n" +
                "• Можно в одну строку: Пн 08:30-09:15 Математика\n" +
                "• Можно с номером: 1. 08:30-09:15 Математика\n" +
                "• Если указано только начало (08:30 Математика), урок считается длиной 45 минут.\n" +
                "• Строки, начинающиеся с #, игнорируются.\n\n" +
                "Работа с TXT:\n" +
                "• «Открыть TXT» — загрузить файл. Дальше «Сохранить» записывает правки и в приложение, и обратно в этот файл.\n" +
                "• «Сохранить как TXT» — сохранить расписание в новый файл (он тоже станет привязанным).\n" +
                "• «Отвязать» — правки больше не пишутся в файл, только в приложение.\n" +
                "• Можно открыть .txt из «Моих файлов» через «Открыть с помощью → Следующий урок».\n\n" +
                "Виджеты (долгое нажатие на рабочем столе → Виджеты → «Следующий урок»):\n" +
                "• «Уроки на день» — дни недели с количеством уроков и список уроков, текущий выделен.\n" +
                "• «Следующий урок (плитка)» — маленькая плитка, в том числе для экрана блокировки Samsung: " +
                "Настройки → Экран блокировки → Виджеты (или долгое нажатие на экране блокировки → Виджеты).");

        String saved = prefs().getString(KEY_URI, null);
        if (saved != null) linked = Uri.parse(saved);

        if (b == null) {
            editor.setText(Schedule.loadText(this));
            handleIntent(getIntent());
        } else if (b.getString(KEY_TEMP) != null) {
            linked = Uri.parse(b.getString(KEY_TEMP));
            linkedTemporary = true;
        }

        findViewById(R.id.save).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { save(); }
        });
        findViewById(R.id.sample).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { editor.setText(Schedule.SAMPLE); }
        });
        findViewById(R.id.open).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickFile(); }
        });
        findViewById(R.id.save_as).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { saveAs(); }
        });
        unlink.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                setLinked(null, false);
                toast("Файл отвязан. Правки сохраняются только в приложении");
            }
        });
        refreshFileInfo();
        refreshStatus();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (linked != null && linkedTemporary) out.putString(KEY_TEMP, linked.toString());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    /** Открыли .txt из файлового менеджера («Открыть с помощью»). */
    private void handleIntent(Intent i) {
        if (i == null || i.getData() == null) return;
        String a = i.getAction();
        if (!Intent.ACTION_VIEW.equals(a) && !Intent.ACTION_EDIT.equals(a)) return;
        Uri uri = i.getData();
        try {
            editor.setText(readText(uri));
        } catch (Exception e) {
            toast("Не удалось прочитать файл: " + e.getMessage());
            return;
        }
        boolean writable = (i.getFlags() & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0
                || "file".equals(uri.getScheme());
        if (writable) {
            setLinked(uri, true);
            toast("Файл открыт. «Сохранить» запишет правки обратно в него");
        } else {
            setLinked(null, false);
            toast("Файл открыт только для чтения. Сохраните, чтобы применить, или «Сохранить как TXT»");
        }
    }

    private void pickFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/*", "application/octet-stream"});
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_OPEN);
        } catch (Exception e) {
            toast("Не удалось открыть выбор файла");
        }
    }

    private void saveAs() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TITLE, "raspisanie.txt");
        try {
            startActivityForResult(i, REQ_SAVE_AS);
        } catch (Exception e) {
            toast("Не удалось открыть выбор папки");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();

        if (req == REQ_OPEN) {
            try {
                editor.setText(readText(uri));
            } catch (Exception e) {
                toast("Не удалось прочитать файл: " + e.getMessage());
                return;
            }
            setLinked(persist(uri) ? uri : null, false);
            save();
        } else if (req == REQ_SAVE_AS) {
            persist(uri);
            setLinked(uri, false);
            save();
        }
    }

    /** Сохранить постоянный доступ к файлу на чтение и запись. */
    private boolean persist(Uri uri) {
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            return true;
        } catch (Exception e) {
            return false; // провайдер не даёт права на запись — работаем без привязки
        }
    }

    private void save() {
        String text = editor.getText().toString();
        List<String> errs = new ArrayList<>();
        Schedule s = Schedule.parse(text, errs);
        showErrors(errs);
        Schedule.saveText(this, text);
        NextLessonWidget.updateAll(this);
        refreshStatus();

        String msg = "Сохранено уроков: " + s.lessons.size();
        if (linked != null) {
            try {
                writeText(linked, text);
                msg += ", файл «" + fileName(linked) + "» обновлён";
            } catch (final Exception e) {
                final Uri failed = linked;
                setLinked(null, false);
                new AlertDialog.Builder(this)
                        .setTitle("Не удалось записать файл")
                        .setMessage("«" + fileName(failed) + "»: " + e.getMessage()
                                + "\n\nРасписание сохранено в приложении. Можно сохранить его в новый TXT.")
                        .setPositiveButton("Сохранить как TXT", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) { saveAs(); }
                        })
                        .setNegativeButton("Закрыть", null)
                        .show();
                return;
            }
        }
        toast(msg);
    }

    private void setLinked(Uri uri, boolean temporary) {
        if (linked != null && !linked.equals(uri) && !linkedTemporary) {
            try {
                getContentResolver().releasePersistableUriPermission(linked,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Exception ignored) { }
        }
        linked = uri;
        linkedTemporary = temporary;
        SharedPreferences.Editor e = prefs().edit();
        if (uri != null && !temporary) e.putString(KEY_URI, uri.toString());
        else e.remove(KEY_URI);
        e.apply();
        refreshFileInfo();
    }

    private void refreshFileInfo() {
        if (linked == null) {
            fileInfo.setText("Файл не привязан — правки сохраняются только в приложении");
            unlink.setVisibility(View.GONE);
        } else {
            fileInfo.setText("Файл: " + fileName(linked) + " — «Сохранить» записывает правки и в него");
            unlink.setVisibility(View.VISIBLE);
        }
    }

    private String fileName(Uri uri) {
        Cursor c = null;
        try {
            c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getString(0);
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        String last = uri.getLastPathSegment();
        return last != null ? last : uri.toString();
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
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
            status.setText("Расписание ещё не сохранено. Вставьте его ниже, откройте TXT или нажмите «Пример».");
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

    private String readText(Uri uri) throws Exception {
        InputStream in = getContentResolver().openInputStream(uri);
        if (in == null) throw new Exception("пустой файл");
        try {
            byte[] buf = new byte[256 * 1024];
            int n = 0, r;
            while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) n += r;
            String utf8 = new String(buf, 0, n, UTF8);
            if (!utf8.isEmpty() && utf8.charAt(0) == 0xFEFF) utf8 = utf8.substring(1);
            // Файлы из Блокнота Windows часто в cp1251
            if (utf8.indexOf(0xFFFD) >= 0) return new String(buf, 0, n, Charset.forName("windows-1251"));
            return utf8;
        } finally {
            in.close();
        }
    }

    /** Перезаписать файл целиком (UTF-8). */
    private void writeText(Uri uri, String text) throws Exception {
        OutputStream out;
        try {
            out = getContentResolver().openOutputStream(uri, "wt");
        } catch (IllegalArgumentException | java.io.FileNotFoundException e) {
            out = getContentResolver().openOutputStream(uri, "w"); // провайдер без режима "wt"
        }
        if (out == null) throw new Exception("нет доступа на запись");
        try {
            out.write(text.getBytes(UTF8));
        } finally {
            out.close();
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}
