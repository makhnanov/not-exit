package com.notexit.tv;

import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.View;

import java.text.NumberFormat;
import java.util.Locale;

/**
 * Счётчик. Каждый следующий человек отсчитывается круговым прогресс-баром вокруг последней
 * цифры; слева кольцо обрезано по левой границе этой цифры. Когда отсчёт закончен:
 *  1) хвост дуги плавно скатывается вниз, дуга исчезает;
 *  2) изменившиеся цифры гаснут;
 *  3) новые цифры выезжают справа из темноты на свои места;
 *  4) только после этого начинается новый прогресс-бар.
 */
public class OdometerView extends View {

    private static final long DRAIN_MS = 700;  // дуга скатывается вниз
    private static final long FADE_MS = 1600;  // старые цифры гаснут
    private static final long SLIDE_MS = 1500; // новые выезжают справа
    private static final long TRANS_MS = DRAIN_MS + FADE_MS + SLIDE_MS;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final NumberFormat format = NumberFormat.getIntegerInstance(Locale.getDefault());
    private final Rect bounds = new Rect();
    private final RectF oval = new RectF();

    private String cur = "";      // что показываем (после перехода)
    private String prev = "";     // что было до перехода
    private long transStart = -1; // начало перехода, -1 — перехода нет
    private Source source;

    // ---- вступление перед первым показом цифр
    private static final long T1_IN = 0, T1_HOLD = 3000;       // первый текст
    private static final long T2_IN = 6000, T2_HOLD = 3000;    // второй текст
    private static final long QR_IN = 12000, QR_HOLD = 5000;   // QR-код на справку ВОЗ
    private static final long NUM_IN = 19500, NUM_FADE = 1500; // проявление цифр
    private static final long CAP_IN = 21000, CAP_HOLD = 3000; // подпись под цифрами
    private static final long INTRO_END = CAP_IN + 1000 + CAP_HOLD + 1000;
    private final TextPaint introPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint capPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private long introStart = -1;   // -1 — вступление ещё не начиналось
    private boolean introDone;
    private String text1, text2, caption;
    private final Paint qrPaint = new Paint();

    private static final String QR_URL = "who.int/news-room/fact-sheets/detail/suicide";
    /** QR-код ссылки https://www.who.int/news-room/fact-sheets/detail/suicide (qrencode -l M). */
    private static final String[] QR = {
            "111111101011001011100110001111111",
            "100000101000100011111010001000001",
            "101110101001000100001111001011101",
            "101110100011000101011100001011101",
            "101110101011011101110000001011101",
            "100000100001011001001011001000001",
            "111111101010101010101010101111111",
            "000000000011110000011000000000000",
            "100111111010101111000000010010111",
            "100010010110001101010011000011110",
            "101010111001101111100101111011111",
            "010000001101001101011000010100111",
            "010000101000011010001000101100011",
            "011100001000000010100101000101100",
            "001011111000110011011000101010100",
            "000110001100011100000000010110101",
            "010001110111110000001001111111000",
            "010111010010110101010110111010101",
            "001011101011001101011111001101101",
            "111000010101101110110011011011101",
            "100110101000010001011000100101010",
            "110011010101001010110111010111000",
            "101001101011011110100011011100111",
            "100010011001000011010010011000100",
            "110011100100101110110000111110010",
            "000000001000100110100101100010110",
            "111111101010000110010101101010100",
            "100000101101011110010011100011100",
            "101110101010010101110001111110011",
            "101110101000101000111110010101111",
            "101110100011010011010110100110011",
            "100000100101111110000010011111111",
            "111111101001100001000000101110000"
    };

    /** QR-код по центру экрана на белом квадрате, под ним — адрес. */
    private void drawQr(Canvas canvas, float alpha) {
        if (alpha <= 0) return;
        int n = QR.length, quiet = 3;
        float side = getHeight() * 0.5f;
        float m = (float) Math.floor(side / (n + 2 * quiet));
        side = m * (n + 2 * quiet);
        float x0 = Math.round((getWidth() - side) / 2f), y0 = Math.round((getHeight() - side) / 2f - getHeight() * 0.04f);
        int a = Math.round(255 * alpha);
        qrPaint.setColor(Color.WHITE); qrPaint.setAlpha(a);
        canvas.drawRect(x0, y0, x0 + side, y0 + side, qrPaint);
        qrPaint.setColor(Color.BLACK); qrPaint.setAlpha(a);
        for (int y = 0; y < n; y++)
            for (int x = 0; x < n; x++)
                if (QR[y].charAt(x) == '1')
                    canvas.drawRect(x0 + (quiet + x) * m, y0 + (quiet + y) * m,
                            x0 + (quiet + x + 1) * m, y0 + (quiet + y + 1) * m, qrPaint);
        drawCentered(canvas, capPaint, "World Health Organization: " + QR_URL,
                y0 + side + capPaint.getTextSize() * 1.6f, alpha);
    }

    /** Запустить вступление (только в первый раз); до него цифры не показываются. */
    public void startIntro(String t1, String t2, String cap) {
        if (introStart >= 0 || introDone) return;
        text1 = t1; text2 = t2; caption = cap;
        introStart = SystemClock.uptimeMillis();
        invalidate();
    }

    /** Плавно появиться, подержаться hold мс, плавно исчезнуть (по 1 с на появление и исчезновение). */
    private static float seg(long t, long start, long hold) {
        if (t < start) return 0;
        t -= start;
        if (t < 1000) return ease(t / 1000f);
        t -= 1000;
        if (t < hold) return 1;
        return 1 - ease((t - hold) / 1000f);
    }

    private void drawCentered(Canvas canvas, TextPaint tp, String s, float centerY, float alpha) {
        if (alpha <= 0) return;
        int w = (int) (getWidth() * (tp == capPaint ? 0.9f : 0.7f));
        StaticLayout l = new StaticLayout(s, tp, w, Layout.Alignment.ALIGN_CENTER, 1.15f, 0, false);
        tp.setAlpha(Math.round(255 * alpha));
        canvas.save();
        canvas.translate((getWidth() - w) / 2f, centerY - l.getHeight() / 2f);
        l.draw(canvas);
        canvas.restore();
    }

    /** Значение счётчика с дробной частью и длительность одного «человека» в мс. */
    public interface Source { double get(); double periodMs(); }

    public void setSource(Source s) { source = s; invalidate(); }

    public OdometerView(Context c) {
        super(c);
        paint.setColor(Color.WHITE);
        paint.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 120,
                getResources().getDisplayMetrics()));
        ring.setColor(Color.WHITE);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeCap(Paint.Cap.BUTT);
        Typeface light = Typeface.create("sans-serif-light", Typeface.NORMAL);
        introPaint.setColor(Color.WHITE);
        introPaint.setTypeface(light);
        introPaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 40,
                getResources().getDisplayMetrics()));
        capPaint.setColor(Color.WHITE);
        capPaint.setTypeface(light);
        capPaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 24,
                getResources().getDisplayMetrics()));
        setLayerType(LAYER_TYPE_SOFTWARE, null); // нужно для BlurMaskFilter
    }

    public void setBlur(float radiusPx) {
        BlurMaskFilter f = radiusPx > 0 ? new BlurMaskFilter(radiusPx, BlurMaskFilter.Blur.NORMAL) : null;
        paint.setMaskFilter(f);
        introPaint.setMaskFilter(f);
        capPaint.setMaskFilter(f);
        ring.setMaskFilter(f);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (source == null) return;
        long now = SystemClock.uptimeMillis();
        float master = 1f;  // общая прозрачность цифр и кольца
        float capA = 0;
        if (!introDone) {
            if (introStart < 0) {
                master = 0;
            } else {
                long t = now - introStart;
                if (t >= INTRO_END) introDone = true;
                float cy0 = getHeight() / 2f;
                drawCentered(canvas, introPaint, text1, cy0, seg(t, T1_IN, T1_HOLD));
                drawCentered(canvas, introPaint, text2, cy0, seg(t, T2_IN, T2_HOLD));
                drawQr(canvas, seg(t, QR_IN, QR_HOLD));
                master = t < NUM_IN ? 0 : ease((t - NUM_IN) / (float) NUM_FADE);
                capA = seg(t, CAP_IN, CAP_HOLD);
            }
        }
        double v = source.get();
        double period = source.periodMs();
        String target = format.format((long) Math.floor(v));

        if (cur.isEmpty()) {
            cur = target;                       // первый кадр — без анимации
        } else if (transStart >= 0 && now - transStart >= TRANS_MS) {
            transStart = -1;
        }
        if (transStart < 0 && !target.equals(cur)) {
            prev = cur; cur = target; transStart = now;
        }

        long e = transStart >= 0 ? now - transStart : Long.MAX_VALUE;
        boolean old = e < DRAIN_MS + FADE_MS;
        String shown = old ? prev : cur;

        paint.getTextBounds("0", 0, 1, bounds);
        float capH = bounds.height();
        float cy = getHeight() / 2f;
        float baseY = cy - (bounds.top + bounds.bottom) / 2f;
        float digitW = paint.measureText("0");

        float total = 0;
        for (int i = 0; i < shown.length(); i++) total += charWidth(shown.charAt(i), digitW);
        float x = (getWidth() - total) / 2f;
        float lastX = x;

        boolean[] changed = changedMask(shown, old ? cur : prev, transStart >= 0);

        for (int i = 0; i < shown.length(); i++) {
            char c = shown.charAt(i);
            float w = charWidth(c, digitW);
            String s = String.valueOf(c);
            float sx = x + (w - paint.measureText(s)) / 2f;
            float alpha = 1f, dx = 0, dy = 0;
            if (changed[i]) {
                if (e >= DRAIN_MS && e < DRAIN_MS + FADE_MS) {
                    // старая цифра гаснет, уходя вверх на высоту цифры
                    float k = ease((e - DRAIN_MS) / (float) FADE_MS);
                    alpha = 1f - k;
                    dy = -capH * k;
                } else if (e >= DRAIN_MS + FADE_MS && e < TRANS_MS) {
                    float k = ease((e - DRAIN_MS - FADE_MS) / (float) SLIDE_MS);
                    alpha = k;
                    dx = digitW * 1.0f * (1f - k);
                }
            }
            paint.setAlpha(Math.round(255 * alpha * master));
            canvas.drawText(s, sx + dx, baseY + dy, paint);
            if (i == shown.length() - 1) lastX = x;
            x += w;
        }
        paint.setAlpha(255);

        // ---- кольцо вокруг последней цифры, обрезанное по её левой границе
        float cx = lastX + digitW / 2f;
        float r = capH * 0.82f;
        float stroke = Math.max(3f, capH * 0.0525f);
        oval.set(cx - r, cy - r, cx + r, cy + r);
        // угол (по часовой от «3 часов»), где окружность пересекает левую границу цифры
        float th0 = (float) Math.toDegrees(Math.acos(-(digitW / 2f) / r));
        float start = -th0, span = 2 * th0;   // видимая часть: сверху-слева через правый бок вниз-влево

        float from, to;
        if (e < DRAIN_MS) {                   // дуга полная, хвост скатывается вниз
            from = span * ease(e / (float) DRAIN_MS);
            to = span;
        } else if (e < TRANS_MS) {
            from = to = 0;
        } else {                              // обычный отсчёт
            double elapsed = (v - Math.floor(v)) * period;
            float p = (float) Math.max(0, Math.min(1, (elapsed - TRANS_MS) / (period - TRANS_MS)));
            from = 0; to = span * p;
        }

        canvas.save();
        canvas.clipRect(lastX, 0, getWidth(), getHeight());
        if (to > from) {
            ring.setAlpha(Math.round(255 * master));
            ring.setStrokeWidth(stroke);
            canvas.drawArc(oval, start + from, to - from, false, ring);
        }
        canvas.restore();

        if (capA > 0) {
            // посередине между низом цифр и низом экрана
            drawCentered(canvas, capPaint, caption, (cy + capH / 2f + getHeight()) / 2f, capA);
        }

        if (isShown()) postInvalidateOnAnimation();
    }

    /** Какие символы строки a отличаются от b (сопоставление с правого края). */
    private static boolean[] changedMask(String a, String b, boolean active) {
        boolean[] m = new boolean[a.length()];
        if (!active) return m;
        for (int i = a.length() - 1, j = b.length() - 1; i >= 0; i--, j--) {
            char o = j >= 0 ? b.charAt(j) : ' ';
            m[i] = a.charAt(i) != o;
        }
        return m;
    }

    private float charWidth(char c, float digitW) {
        return Character.isDigit(c) ? digitW : paint.measureText(String.valueOf(c));
    }

    private static float ease(float t) {
        t = Math.max(0, Math.min(1, t));
        return (float) (0.5 - 0.5 * Math.cos(Math.PI * t));
    }
}
