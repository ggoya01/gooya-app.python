package app.gooya.tts;

import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBarDrawerToggle;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.navigation.NavigationView;

import app.gooya.tts.ui.ThemeToggleView;
import app.gooya.tts.ui.ThemeTransition;

public class MainActivity extends AppCompatActivity implements NavigationView.OnNavigationItemSelectedListener {

    private DrawerLayout drawer;
    private NavigationView navView;
    private ThemeToggleView themeToggle;
    /** تمی که نمای فعلی با آن ساخته شده است */
    private boolean builtNight;
    /** تغییر تم در جریان است (برای جلوگیری از لمس‌های پشت‌سرهم) */
    private boolean switching;
    /** حالت آیکون پیش از تغییر؛ تا آیکونِ تازه از همان حالت به حالت جدید تبدیل شود */
    private Boolean iconFromDark;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        builtNight = ThemeManager.isNight(this);
        bindContent();

        if (savedInstanceState == null) {
            Bundle args = null;
            Intent intent = getIntent();
            if (intent != null && Intent.ACTION_SEND.equals(intent.getAction()) && intent.hasExtra(Intent.EXTRA_TEXT)) {
                args = new Bundle();
                args.putString(StudioFragment.ARG_CONTENT, intent.getStringExtra(Intent.EXTRA_TEXT));
            }
            openStudio(args);
        } else {
            Fragment current = getSupportFragmentManager().findFragmentById(R.id.content);
            if (current != null) setTitle(titleFor(current));
        }

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (drawer.isDrawerOpen(GravityCompat.START)) {
                    drawer.closeDrawer(GravityCompat.START);
                } else if (!(getSupportFragmentManager().findFragmentById(R.id.content) instanceof StudioFragment)) {
                    openStudio(null);
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                    setEnabled(true);
                }
            }
        });
    }

    /** چیدمان اصلی را می‌سازد و نوار بالا، منوی کشویی و شنونده‌ها را وصل می‌کند */
    private void bindContent() {
        setContentView(R.layout.activity_main);
        // چیدمان همیشه راست‌به‌چپ، مستقل از زبان گوشی
        getWindow().getDecorView().setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        drawer = findViewById(R.id.drawer_layout);
        navView = findViewById(R.id.nav_view);
        navView.setNavigationItemSelectedListener(this);

        ActionBarDrawerToggle toggle = new ActionBarDrawerToggle(this, drawer, toolbar, R.string.nav_open, R.string.nav_close);
        drawer.addDrawerListener(toggle);
        toggle.syncState();
    }

    // ------------------------------------------------------------------ تم روشن/تاریک

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.toolbar_menu, menu);
        MenuItem item = menu.findItem(R.id.action_theme);
        themeToggle = (ThemeToggleView) item.getActionView();
        if (themeToggle != null) {
            final ThemeToggleView toggle = themeToggle;
            if (iconFromDark != null) {
                // آیکون از حالت قبلی شروع می‌کند و نرم به حالت جدید تبدیل می‌شود
                toggle.setDark(iconFromDark, false);
                iconFromDark = null;
                toggle.post(() -> toggle.setDark(builtNight, true));
            } else {
                toggle.setDark(builtNight, false);
            }
            updateToggleDescription(toggle);
            toggle.setOnClickListener(v -> onThemeToggleClicked(v));
        }
        return true;
    }

    private void updateToggleDescription(View toggle) {
        toggle.setContentDescription(getString(builtNight ? R.string.theme_to_light : R.string.theme_to_dark));
    }

    private void onThemeToggleClicked(View button) {
        if (switching) return;
        switching = true;
        button.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK); // لرزش خیلی نرم
        final boolean toDark = !builtNight;
        int[] loc = new int[2];
        button.getLocationInWindow(loc);
        float cx = loc[0] + button.getWidth() / 2f;
        float cy = loc[1] + button.getHeight() / 2f;
        ThemeTransition.run(this, cx, cy, () -> {
            iconFromDark = builtNight;
            ThemeManager.setDark(this, toDark);
            // اگر AppCompat onConfigurationChanged را صدا نزده بود، همین‌جا نما را بازسازی می‌کنیم
            if (builtNight != toDark) rebuildUi(toDark);
        }, () -> switching = false);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // رنگ مؤثر را از منابع خود Activity می‌خوانیم (AppCompat انتخاب کاربر را روی آن اعمال کرده است)
        boolean night = ThemeManager.isNight(this);
        if (night != builtNight) rebuildUi(night);
    }

    /**
     * Activity را بازسازی نمی‌کنیم (uiMode در Manifest خودمان مدیریت می‌شود)؛ چون بازسازی، پخش در
     * حال اجرا و متن ویرایشگر را از بین می‌برد. فقط نمای Activity و نمای Fragmentها دوباره ساخته
     * می‌شوند تا رنگ‌های تم تازه را بگیرند؛ خود Fragmentها (و موتور گفتار) زنده می‌مانند.
     */
    private void rebuildUi(boolean night) {
        FragmentManager fm = getSupportFragmentManager();
        Fragment current = fm.findFragmentById(R.id.content);
        CharSequence title = getTitle();
        if (current instanceof StudioFragment) ((StudioFragment) current).prepareForThemeSwitch();
        if (current != null) fm.beginTransaction().detach(current).commitNowAllowingStateLoss();
        builtNight = night;
        bindContent();
        setTitle(title);
        if (current != null) {
            fm.beginTransaction().attach(current).commitNowAllowingStateLoss();
            navView.setCheckedItem(navIdFor(current));
        }
        invalidateOptionsMenu();
    }

    private int navIdFor(Fragment f) {
        if (f instanceof TextsFragment) return R.id.nav_texts;
        if (f instanceof DictionaryFragment) return R.id.nav_dictionary;
        if (f instanceof HistoryFragment) return R.id.nav_history;
        if (f instanceof HelpFragment) return R.id.nav_help;
        return R.id.nav_studio;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null && Intent.ACTION_SEND.equals(intent.getAction()) && intent.hasExtra(Intent.EXTRA_TEXT)) {
            Bundle args = new Bundle();
            args.putString(StudioFragment.ARG_CONTENT, intent.getStringExtra(Intent.EXTRA_TEXT));
            openStudio(args);
        }
    }

    @Override
    public boolean onNavigationItemSelected(@NonNull MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.nav_studio) {
            openStudio(null);
        } else if (id == R.id.nav_pdf) {
            // کتابخانهٔ PDF هنوز ساخته نشده؛ فقط پیام می‌دهیم و آیتم انتخاب‌شده نمی‌شود
            android.widget.Toast.makeText(this, R.string.pdf_coming_soon, android.widget.Toast.LENGTH_LONG).show();
            drawer.closeDrawer(GravityCompat.START);
            return false;
        } else if (id == R.id.nav_texts) {
            show(new TextsFragment(), R.string.title_texts);
        } else if (id == R.id.nav_dictionary) {
            show(new DictionaryFragment(), R.string.title_dictionary);
        } else if (id == R.id.nav_history) {
            show(new HistoryFragment(), R.string.title_history);
        } else if (id == R.id.nav_help) {
            show(new HelpFragment(), R.string.title_help);
        }
        drawer.closeDrawer(GravityCompat.START);
        return true;
    }

    /** باز کردن استودیو؛ در صورت وجود آرگومان، متن داده‌شده بارگذاری می‌شود */
    public void openStudio(@Nullable Bundle args) {
        StudioFragment fragment = new StudioFragment();
        if (args != null) fragment.setArguments(args);
        show(fragment, R.string.title_studio);
        navView.setCheckedItem(R.id.nav_studio);
    }

    private void show(Fragment fragment, int titleRes) {
        getSupportFragmentManager().beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.content, fragment)
                .commit();
        setTitle(titleRes);
    }

    private int titleFor(Fragment f) {
        if (f instanceof TextsFragment) return R.string.title_texts;
        if (f instanceof DictionaryFragment) return R.string.title_dictionary;
        if (f instanceof HistoryFragment) return R.string.title_history;
        if (f instanceof HelpFragment) return R.string.title_help;
        return R.string.title_studio;
    }
}
