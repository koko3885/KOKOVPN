package app.koko.vpn;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.Random;

/** The globe and the switch share a canvas. Only the central disk is tappable. */
final class OrbitButton extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF oval = new RectF();
    private final float[] stars = new float[126];
    private final Typeface bold;
    private String label = "اتصال";
    private int phase = KokoService.OFF;
    private int percent = 0;
    private boolean working, linked, locked;
    private final int mint = 0xff72f6d4;
    private final Shader inactive = halo(false), active = halo(true);
    private final Shader idleDisk = disk(false), activeDisk = disk(true);
    private static Shader halo(boolean linked) {
        return new RadialGradient(0, 0, 143, new int[]{
                linked ? 0x6038e2bd : 0x4548c6d7, 0x2128bfc8, 0x002bb6c9},
                new float[]{0, .58f, 1}, Shader.TileMode.CLAMP);
    }
    private static Shader disk(boolean dark) {
        return new LinearGradient(-50, -60, 46, 68,
                dark ? 0xff184c50 : 0xff93ffe0,
                dark ? 0xff102b3c : 0xff29cfbd, Shader.TileMode.CLAMP);
    }
    public OrbitButton(Context c) { this(c, Typeface.DEFAULT_BOLD); }
    OrbitButton(Context c, Typeface type) {
        super(c);
        bold = type;
        setClickable(true);
        setFocusable(true);
        setContentDescription(label);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        Random random = new Random(314);
        for (int i = 0; i < stars.length; i += 3) {
            stars[i] = 352 * (random.nextFloat() - .5f);
            stars[i + 1] = 270 * (random.nextFloat() - .5f);
            stars[i + 2] = .35f + random.nextFloat() * .8f;
        }
    }
    void update(int state, int value) {
        if (state == phase && percent == value) return;
        phase = state;
        percent = value;
        linked = state == KokoService.CONNECTED;
        locked = state == KokoService.STOPPING;
        working = state == KokoService.STARTING || state == KokoService.RETRYING
                || state == KokoService.OFFLINE;
        label = linked ? "قطع اتصال" : working ? "انصراف" : locked ? "در حال قطع" : "اتصال";
        setContentDescription(label);
        setEnabled(!locked);
        invalidate();
    }
    private float scale() {
        return Math.min(getWidth() / 346f, getHeight() / 284f);
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN &&
                Math.hypot(event.getX() - getWidth() * .5f, event.getY() - getHeight() * .5f)
                        > 86 * scale()) return false;
        return super.dispatchTouchEvent(event);
    }
    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.Button");
    }
    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        invalidate();
    }
    private void stroke(int color, float thickness) {
        p.setShader(null); p.setColor(color);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(thickness);
    }
    private void fill(int color) {
        p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(color);
    }
    private void ring(Canvas canvas, float r, int color, float width) {
        stroke(color, width);
        canvas.drawCircle(0, 0, r, p);
    }
    private void marker(Canvas canvas, float x, float y, float radius, int color) {
        fill((color & 0x00ffffff) | 0x1a000000);
        canvas.drawCircle(x, y, radius * 2.45f, p);
        fill(color);
        canvas.drawCircle(x, y, radius, p);
    }
    @Override protected void onDraw(Canvas c) {
        float factor = scale();
        if (factor <= 0) return;
        c.translate(getWidth() * .5f, getHeight() * .5f);
        c.scale(factor, factor);
        fill(0xffffffff);
        p.setShader(linked ? active : inactive);
        c.drawCircle(0, 0, 143, p);
        for (int i = 0; i < stars.length; i += 3) {
            fill(i % 2 == 0 ? 0x8554b6b7 : 0x623b839d);
            c.drawCircle(stars[i], stars[i + 1], stars[i + 2], p);
        }
        c.save();
        c.rotate(-20);
        ring(c, 118, 0x5861c2c7, .8f);
        stroke(0x3648bfc6, .65f);
        for (int i = 1; i <= 5; i++) {
            float w = (float)(118 * Math.cos(i * Math.PI / 12));
            oval.set(-w, -118, w, 118);
            c.drawOval(oval, p);
        }
        for (int i = -4; i <= 4; i++) {
            float y = i * 24;
            float w = (float)Math.sqrt(118 * 118 - y * y);
            path.reset(); path.moveTo(-w, y);
            path.quadTo(0, y + 35 * (1 - y * y / 13924), w, y);
            c.drawPath(path, p);
        }
        oval.set(-164, -49, 164, 49);
        stroke(0x646adbdb, 1);
        c.drawOval(oval, p);
        stroke(0x987df3db, 1.15f);
        c.drawArc(oval, 5, 79, false, p);
        c.drawArc(oval, 184, 47, false, p);
        float a = !working || phase == KokoService.OFFLINE ? 2.68f :
                (float)((SystemClock.elapsedRealtime() % 4300) * Math.PI * 2 / 4300);
        marker(c, (float)Math.cos(a) * 164, (float)Math.sin(a) * 49, 3.7f, mint);
        marker(c, 130.12f, -29.82f, 2.4f, 0xff72c5f2);
        marker(c, -50, -107, 2.45f, 0xff6eead1);
        marker(c, 54, 105, 2, 0xff7acaff);
        c.restore();
        fill(0xf9091d2a);
        c.drawCircle(0, 0, 92, p);
        ring(c, 92, 0x6349c7c2, .9f);
        for (int i = 0; i < 80; i++) {
            stroke(i % 5 == 0 ? 0xb454ccbd : 0x4a42b7bd, i % 5 == 0 ? 1.2f : .8f);
            c.drawLine(0, -89, 0, i % 5 == 0 ? -84.5f : -87, p);
            c.rotate(4.5f);
        }
        ring(c, 78, 0x6656dec9, 1.4f);
        if (working) {
            stroke(phase == KokoService.OFFLINE ? 0xfff4c77a : mint, 3);
            oval.set(-78, -78, 78, 78);
            c.drawArc(oval, -90, Math.max(5, Math.min(99, percent) * 3.6f), false, p);
        } else if (linked) ring(c, 78, mint, 2);
        if (isPressed()) c.scale(.95f, .95f);
        if (isFocused() && !isInTouchMode()) ring(c, 81, 0xffe9fffb, 1);
        fill(0xffffffff);
        p.setShader(working || linked ? activeDisk : idleDisk);
        c.drawCircle(0, 0, 71, p);
        ring(c, 70.6f, 0xc6a8ffe9, 1.05f);
        int ink = linked || working ? mint : 0xff062936;
        stroke(ink, 5.5f);
        oval.set(-22, -34, 22, 10);
        c.drawArc(oval, -56, 292, false, p);
        c.drawLine(0, -39, 0, -16, p);
        fill(ink);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(bold);
        p.setTextSize(locked ? 15 : 18);
        c.drawText(label, 0, 40, p);
        if (working && phase != KokoService.OFFLINE && isShown()) postInvalidateDelayed(42);
    }
}
