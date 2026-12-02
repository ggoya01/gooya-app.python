package app.gooya.tts;

import android.app.Application;

/** تم ذخیره‌شده را همان ابتدای اجرای برنامه اعمال می‌کند (پیش از ساخته شدن هر صفحه). */
public class GooyaApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        ThemeManager.applySaved(this);
    }
}
