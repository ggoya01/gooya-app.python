package app.gooya.tts.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

import app.gooya.tts.ThemeManager;

/**
 * انتقال «موج دایره‌ای» هنگام تغییر تم.
 * یک تصویر لحظه‌ای (snapshot) از صفحهٔ قدیمی روی همه‌چیز می‌ماند، تغییر تم زیر آن انجام می‌شود، و یک
 * «سوراخ» دایره‌ای از مرکز دکمه باز می‌شود که تم تازه را نشان می‌دهد (حدود ۵۵۰ms).
 * اگر انیمیشن‌های دستگاه خاموش باشند، تغییر تم بدون هیچ حرکتی انجام می‌شود.
 */
public final class ThemeTransition {

    private static final long DURATION = 550;

    private ThemeTransition() { }

    /**
     * @param change تغییر واقعی تم (روی نخ اصلی و همزمان اجرا می‌شود)
     * @param onEnd  پس از پایان انتقال (یا بلافاصله اگر انتقال اجرا نشد)
     */
    public static void run(Activity activity, float cx, float cy, Runnable change, Runnable onEnd) {
        View decor = activity.getWindow().getDecorView();
        if (!ThemeManager.animationsEnabled(activity) || decor.getWidth() == 0 || decor.getHeight() == 0
                || !(decor instanceof ViewGroup)) {
            change.run();
            onEnd.run();
            return;
        }
        Bitmap snapshot;
        try {
            snapshot = Bitmap.createBitmap(decor.getWidth(), decor.getHeight(), Bitmap.Config.ARGB_8888);
            decor.draw(new Canvas(snapshot));
        } catch (Throwable e) { // کمبود حافظه و مانند آن؛ تغییر ساده
            change.run();
            onEnd.run();
            return;
        }

        final ViewGroup root = (ViewGroup) decor;
        final RevealView overlay = new RevealView(activity, snapshot, cx, cy);
        root.addView(overlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        change.run();

        float w = decor.getWidth();
        float h = decor.getHeight();
        float max = (float) Math.max(Math.max(Math.hypot(cx, cy), Math.hypot(w - cx, cy)),
                Math.max(Math.hypot(cx, h - cy), Math.hypot(w - cx, h - cy))) + 8f;

        ValueAnimator animator = ValueAnimator.ofFloat(0.5f, max);
        animator.setDuration(DURATION);
        animator.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        animator.addUpdateListener(a -> overlay.setRadius((float) a.getAnimatedValue()));
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean finished;

            private void finish() {
                if (finished) return;
                finished = true;
                try {
                    root.removeView(overlay);
                } catch (Exception ignored) { // Activity در حال بسته شدن است
                }
                overlay.release();
                onEnd.run();
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                finish();
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                finish();
            }
        });
        overlay.attachAnimator(animator);
        animator.start();
    }

    /** نمای قدیمی با یک سوراخ دایره‌ای در حال بزرگ شدن */
    private static final class RevealView extends View {
        private Bitmap bitmap;
        private final float cx;
        private final float cy;
        private final Paint clear = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float radius = 0.5f;
        private ValueAnimator animator;

        RevealView(Context context, Bitmap bitmap, float cx, float cy) {
            super(context);
            this.bitmap = bitmap;
            this.cx = cx;
            this.cy = cy;
            clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
            setClickable(true); // در طول انتقال لمس‌ها را می‌بلعد
        }

        void attachAnimator(ValueAnimator a) {
            animator = a;
        }

        void setRadius(float r) {
            radius = r;
            invalidate();
        }

        void release() {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
            bitmap = null;
        }

        @Override
        protected void onDetachedFromWindow() {
            // اگر Activity وسط انتقال بسته شود، انیمیشن و تصویر آزاد شوند
            if (animator != null && animator.isRunning()) animator.cancel();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (bitmap == null || bitmap.isRecycled()) return;
            int layer = canvas.saveLayer(0, 0, getWidth(), getHeight(), null);
            canvas.drawBitmap(bitmap, 0, 0, null);
            canvas.drawCircle(cx, cy, radius, clear);
            canvas.restoreToCount(layer);
        }
    }
}
