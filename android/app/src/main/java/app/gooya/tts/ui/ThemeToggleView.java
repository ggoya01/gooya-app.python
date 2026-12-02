package app.gooya.tts.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.OvershootInterpolator;

import app.gooya.tts.ThemeManager;

/**
 * دکمهٔ خورشید/ماه. خورشید: هستهٔ گرد + هشت پرتوی ظریف؛ ماه: هلال + دو ستارهٔ خیلی کوچک.
 * پشت آیکون یک دایرهٔ سفیدِ ۱۲٪ شفاف است. با تغییر حالت، آیکون‌ها با چرخش ۹۰ درجه، مقیاس (از ۰٫۴)
 * و محو شدن در ۴۵۰ms به هم تبدیل می‌شوند. آیکون‌ها با Canvas کشیده می‌شوند (بدون کتابخانه).
 */
public final class ThemeToggleView extends View {

    private static final int SUN = 0xFFFCD34D;
    private static final int MOON = 0xFFE0E7FF;
    private static final long DURATION = 450;

    private final float dp;
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ray = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path moon = new Path();

    /** ۰ = خورشید (حالت روشن)، ۱ = ماه (حالت تاریک) */
    private float t;
    private boolean dark;
    private ValueAnimator animator;

    public ThemeToggleView(Context context, AttributeSet attrs) {
        super(context, attrs);
        dp = getResources().getDisplayMetrics().density;
        bg.setColor(0x1FFFFFFF); // سفید با ۱۲٪ شفافیت
        ray.setStyle(Paint.Style.STROKE);
        ray.setStrokeCap(Paint.Cap.ROUND);
        ray.setStrokeWidth(2f * dp);
        ray.setColor(SUN);
        fill.setStyle(Paint.Style.FILL);

        // هلال = دایرهٔ ماه منهای یک دایرهٔ کوچک‌تر که کمی بالا-راست آن قرار دارد
        Path full = new Path();
        full.addCircle(-1f * dp, 1f * dp, 9f * dp, Path.Direction.CW);
        Path hole = new Path();
        hole.addCircle(5f * dp, -4f * dp, 7.5f * dp, Path.Direction.CW);
        moon.op(full, hole, Path.Op.DIFFERENCE);

        setClickable(true);
        setFocusable(true);
    }

    public boolean isDark() {
        return dark;
    }

    /** حالت آیکون را عوض می‌کند؛ اگر انیمیشن‌های دستگاه خاموش باشند بدون حرکت */
    public void setDark(boolean newDark, boolean animate) {
        dark = newDark;
        float target = newDark ? 1f : 0f;
        if (animator != null) animator.cancel();
        if (!animate || !ThemeManager.animationsEnabled(getContext()) || t == target) {
            t = target;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(t, target);
        animator.setDuration(DURATION);
        animator.setInterpolator(new OvershootInterpolator(0.9f));
        animator.addUpdateListener(a -> {
            t = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) animator.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        canvas.drawCircle(cx, cy, 20f * dp, bg);

        float sunAlpha = clamp01(1f - t);
        float moonAlpha = clamp01(t);

        if (sunAlpha > 0.01f) {
            canvas.save();
            canvas.translate(cx, cy);
            canvas.rotate(90f * t);
            float s = 1f - 0.6f * t;
            canvas.scale(s, s);
            fill.setColor(SUN);
            fill.setAlpha((int) (255 * sunAlpha));
            ray.setAlpha((int) (255 * sunAlpha));
            canvas.drawCircle(0, 0, 5f * dp, fill);
            for (int i = 0; i < 8; i++) {
                canvas.save();
                canvas.rotate(45f * i);
                canvas.drawLine(0, -7.5f * dp, 0, -10.5f * dp, ray);
                canvas.restore();
            }
            canvas.restore();
        }

        if (moonAlpha > 0.01f) {
            canvas.save();
            canvas.translate(cx, cy);
            canvas.rotate(-90f * (1f - t));
            float s = 0.4f + 0.6f * t;
            canvas.scale(s, s);
            fill.setColor(MOON);
            fill.setAlpha((int) (255 * moonAlpha));
            canvas.drawPath(moon, fill);
            canvas.drawCircle(7f * dp, -6f * dp, 1.5f * dp, fill);
            fill.setAlpha((int) (190 * moonAlpha));
            canvas.drawCircle(10f * dp, -1f * dp, 1f * dp, fill);
            canvas.restore();
        }
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }
}
