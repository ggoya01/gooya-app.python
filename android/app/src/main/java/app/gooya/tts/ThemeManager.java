package app.gooya.tts;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.provider.Settings;

import androidx.appcompat.app.AppCompatDelegate;

/**
 * مدیریت تم روشن/تاریک. انتخاب کاربر در SharedPreferences ذخیره می‌شود؛
 * تا وقتی کاربر چیزی انتخاب نکرده، برنامه از حالت فعلی سیستم پیروی می‌کند.
 */
public final class ThemeManager {

    private static final String PREFS = "gooya";
    private static final String KEY_DARK = "theme_dark";

    private ThemeManager() { }

    /** در GooyaApp.onCreate صدا زده می‌شود */
    public static void applySaved(Context context) {
        SharedPreferences sp = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (sp.contains(KEY_DARK)) {
            AppCompatDelegate.setDefaultNightMode(sp.getBoolean(KEY_DARK, false)
                    ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
        } else {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
        }
    }

    /** انتخاب کاربر را ذخیره و اعمال می‌کند */
    public static void setDark(Context context, boolean dark) {
        context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_DARK, dark).apply();
        AppCompatDelegate.setDefaultNightMode(dark
                ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
    }

    public static boolean isNight(Configuration config) {
        return (config.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    public static boolean isNight(Context context) {
        return isNight(context.getResources().getConfiguration());
    }

    /** اگر کاربر انیمیشن‌ها را در تنظیمات دستگاه خاموش کرده باشد false برمی‌گرداند */
    public static boolean animationsEnabled(Context context) {
        try {
            return Settings.Global.getFloat(context.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f;
        } catch (Exception e) {
            return true;
        }
    }
}
