package com.notexit.tv;

import android.app.Activity;
import android.graphics.BlurMaskFilter;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Collator;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    /** Сколько насчитывается за год (оценка ВОЗ числа самоубийств в мире за 2023 год). */
    private static final long TOTAL_PER_YEAR = 746_000L;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private OdometerView counter;
    private View overlay;
    private ScrollView scroll;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            counter.invalidate(); // сам счётчик перерисовывается каждый кадр, это страховка
            handler.postDelayed(this, 1000);
        }
    };

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        counter = new OdometerView(this);
        counter.setSource(new OdometerView.Source() {
            @Override public double get() { return currentValue(); }
            @Override public double periodMs() { return yearMs() / (double) TOTAL_PER_YEAR; }
        });
        counter.setOnClickListener(v -> showHelplines());
        root.addView(counter, new FrameLayout.LayoutParams(-1, -1));

        overlay = buildOverlay();
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));

        setContentView(root);
        showHelplines(); // сразу после открытия — номера
    }

    @Override protected void onResume() { super.onResume(); handler.post(tick); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(tick); }

    // ---------------------------------------------------------------- counter

    /** Значение счётчика с дробной частью: сколько насчитано с начала года. */
    private double currentValue() {
        Calendar now = Calendar.getInstance();
        Calendar start = (Calendar) now.clone();
        start.set(now.get(Calendar.YEAR), Calendar.JANUARY, 1, 0, 0, 0);
        start.set(Calendar.MILLISECOND, 0);
        Calendar end = (Calendar) start.clone();
        end.add(Calendar.YEAR, 1);

        long t0 = start.getTimeInMillis(), t1 = end.getTimeInMillis();
        return (double) TOTAL_PER_YEAR * (now.getTimeInMillis() - t0) / (t1 - t0);
    }

    private long yearMs() {
        Calendar start = Calendar.getInstance();
        start.set(start.get(Calendar.YEAR), Calendar.JANUARY, 1, 0, 0, 0);
        start.set(Calendar.MILLISECOND, 0);
        Calendar end = (Calendar) start.clone();
        end.add(Calendar.YEAR, 1);
        return end.getTimeInMillis() - start.getTimeInMillis();
    }

    // ---------------------------------------------------------------- toggling

    private boolean overlayVisible() { return overlay.getVisibility() == View.VISIBLE; }

    private void showHelplines() {
        overlay.setVisibility(View.VISIBLE);
        scroll.scrollTo(0, 0);
        counter.setBlur(dp(18));
    }

    private void showCounter() {
        overlay.setVisibility(View.GONE);
        counter.setBlur(0);
        long every = Math.round(yearMs() / 1000.0 / TOTAL_PER_YEAR);
        String today = new java.text.SimpleDateFormat("MMMM d", Locale.US).format(new java.util.Date());
        counter.startIntro(
                "According to the World Health Organization, 746,000 people took their own lives in 2023.",
                "That is one person every " + every + " seconds.",
                "This many people, from January 1 to " + today + ", 2023, are no longer with us.");
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        boolean confirm = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BUTTON_A;

        if (confirm) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
                if (overlayVisible()) showCounter(); else showHelplines();
            }
            return true;
        }

        if (overlayVisible()) {
            int step = scroll.getHeight() / 3;
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_DOWN:
                case KeyEvent.KEYCODE_PAGE_DOWN:
                    if (e.getAction() == KeyEvent.ACTION_DOWN) scroll.smoothScrollBy(0, step);
                    return true;
                case KeyEvent.KEYCODE_DPAD_UP:
                case KeyEvent.KEYCODE_PAGE_UP:
                    if (e.getAction() == KeyEvent.ACTION_DOWN) scroll.smoothScrollBy(0, -step);
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    // ---------------------------------------------------------------- overlay UI

    private View buildOverlay() {
        FrameLayout box = new FrameLayout(this);
        box.setBackgroundColor(0xB3000000); // полупрозрачный чёрный поверх размытых цифр
        box.setClickable(true);             // не пропускать тапы к цифрам

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(48), dp(28), dp(48), dp(16));

        TextView title = text(getString(R.string.title), 28, Color.WHITE, true);
        column.addView(title);
        TextView subtitle = text(getString(R.string.subtitle), 16, 0xFFB0B0B0, false);
        subtitle.setPadding(0, dp(4), 0, dp(16));
        column.addView(subtitle);

        scroll = new ScrollView(this);
        scroll.setFocusable(false);
        scroll.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(false);
        scroll.addView(buildList());
        column.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        TextView footer = text(getString(R.string.footer), 14, 0xFF909090, false);
        footer.setPadding(0, dp(12), dp(140), 0);
        column.addView(footer);

        box.addView(column, new FrameLayout.LayoutParams(-1, -1));

        TextView ok = text(getString(R.string.ok), 22, Color.BLACK, true);
        ok.setGravity(Gravity.CENTER);
        ok.setPadding(dp(36), dp(12), dp(36), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(28));
        ok.setBackground(bg);
        ok.setOnClickListener(v -> showCounter());
        FrameLayout.LayoutParams okLp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        okLp.setMargins(0, 0, dp(48), dp(24));
        box.addView(ok, okLp);

        return box;
    }

    private static final class Line {
        final String flag, name, contact, iso;
        Line(String flag, String name, String contact, String iso) {
            this.flag = flag; this.name = name; this.contact = contact; this.iso = iso;
        }
    }

    private View buildList() {
        List<Line> lines = loadLines();
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);

        // Своя страна — первой и крупно
        String myIso = Locale.getDefault().getCountry();
        List<Line> mine = new ArrayList<>();
        for (Line l : lines) if (!l.iso.isEmpty() && l.iso.equalsIgnoreCase(myIso)) mine.add(l);
        if (!mine.isEmpty()) {
            TextView label = text(getString(R.string.your_country), 14, 0xFFB0B0B0, false);
            label.setPadding(dp(4), 0, 0, dp(6));
            list.addView(label);
            for (Line l : mine) {
                View card = cell(l, true);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.bottomMargin = dp(16);
                list.addView(card, lp);
            }
        }

        int widthDp = (int) (getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density);
        int cols = Math.max(1, Math.min(5, (widthDp - 96) / 210));

        LinearLayout row = null;
        for (int i = 0; i < lines.size(); i++) {
            if (i % cols == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                list.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            row.addView(cell(lines.get(i), false), lp);
        }
        // добить последнюю строку пустыми ячейками, чтобы ширина колонок совпадала
        if (row != null) {
            for (int k = lines.size() % cols; k != 0 && k < cols; k++) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
                lp.setMargins(dp(4), dp(4), dp(4), dp(4));
                row.addView(new View(this), lp);
            }
        }
        list.setPadding(0, 0, 0, dp(64)); // чтобы низ списка не прятался под OK
        return list;
    }

    private View cell(Line l, boolean big) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(10), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(big ? 0x33FFFFFF : 0x1AFFFFFF);
        bg.setCornerRadius(dp(10));
        c.setBackground(bg);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView flag = text(l.flag, big ? 30 : 22, Color.WHITE, false);
        flag.setPadding(0, 0, dp(8), 0);
        head.addView(flag);
        head.addView(text(l.name, big ? 20 : 15, 0xFFCCCCCC, false));
        c.addView(head);

        // первая строка — номер крупно, остальные (пояснения, доп. номера) мельче
        TextView num = text("", big ? 32 : 20, Color.WHITE, false);
        android.text.SpannableString sp = new android.text.SpannableString(l.contact);
        int nl = l.contact.indexOf('\n');
        int end = l.contact.length();
        sp.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), 0, nl > 0 ? nl : end, 0);
        if (nl > 0) {
            sp.setSpan(new android.text.style.RelativeSizeSpan(0.6f), nl, end, 0);
            sp.setSpan(new android.text.style.ForegroundColorSpan(0xFFCCCCCC), nl, end, 0);
        }
        num.setText(sp);
        num.setPadding(0, dp(4), 0, 0);
        c.addView(num);
        return c;
    }

    private List<Line> loadLines() {
        List<Line> out = new ArrayList<>();
        try (InputStream in = getAssets().open("hotlines.json")) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) buf.write(b, 0, n);
            JSONArray arr = new JSONArray(new String(buf.toByteArray(), StandardCharsets.UTF_8));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String iso = o.optString("iso");
                String name = o.getString("name");
                if (!iso.isEmpty()) {
                    String local = new Locale("", iso).getDisplayCountry();
                    if (!local.isEmpty() && !local.equalsIgnoreCase(iso)) name = local;
                }
                out.add(new Line(o.getString("flag"), name, o.getString("contact"), iso));
            }
        } catch (Exception ex) {
            throw new RuntimeException("hotlines.json", ex);
        }
        Collator coll = Collator.getInstance();
        java.util.Collections.sort(out, (a, b) -> coll.compare(a.name, b.name));
        return out;
    }

    // ---------------------------------------------------------------- helpers

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
