package app.gooya.tts;

import android.animation.ValueAnimator;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.text.style.BackgroundColorSpan;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.widget.NestedScrollView;
import androidx.core.content.FileProvider;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.slider.Slider;
import com.google.android.material.textfield.TextInputEditText;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import app.gooya.tts.data.DbHelper;
import app.gooya.tts.pdf.PdfImportController;
import app.gooya.tts.tts.Diacritizer;
import app.gooya.tts.tts.Lexicon;
import app.gooya.tts.tts.Personas;
import app.gooya.tts.tts.Personas.Persona;
import app.gooya.tts.tts.Personas.VoiceSettings;
import app.gooya.tts.tts.Segmenter;
import app.gooya.tts.tts.Segmenter.Segment;
import app.gooya.tts.tts.SpeechEngine;

public class StudioFragment extends Fragment implements SpeechEngine.Listener {

    public static final String ARG_TITLE = "title";
    public static final String ARG_CONTENT = "content";
    public static final String ARG_TEXT_ID = "textId";

    private static final String[][] SAMPLES = {
            {"جملهٔ آزمایشی تلفظ", "مرد عصبانی، گل سرخ را روی میز گذاشت و با صدایی آرام گفت: «حتی اگر کشتی غرق شود، مهر تو در دل من می‌ماند.»\nکرم کوچک، زیر برگ خوابیده بود؛ اما شکر در فنجان، هنوز حل نشده بود."},
            {"شعر", "یوسف گم‌گشته بازآید به کنعان، غم مخور.\nکلبهٔ احزان شود روزی گلستان، غم مخور.\n\nای دل غم‌دیده حالت به شود، دل بد مکن.\nوین سر شوریده بازآید به سامان، غم مخور."},
            {"خبر", "به گزارش خبرگزاری گویا، نسل تازه‌ای از دستیارهای صوتی فارسی امروز رونمایی شد. این سامانه می‌تواند متن را با لحنی طبیعی و شمرده بخواند و در تلفظ واژه‌های دشوار دقت بالایی دارد."},
    };

    private EditText editText;
    private TextView stats, personaDesc, engineHint, playerVoice, playerStatus, playerEngine, playerError, reader, labelRate, labelPitch, labelPause;
    private ChipGroup personaChips, unknownChips;
    private View unknownBox, readerCard, diacriticScroll;
    private LinearLayout diacriticBar;
    private MaterialButtonToggleGroup engineGroup;
    private Slider sliderRate, sliderPitch, sliderPause;
    private MaterialButton btnPlay, btnStop, btnDownload, btnStrip;
    private Slider progress;
    /** کاربر دارد نوار را می‌کشد */
    private boolean seeking;
    /** بعد از رها کردن نوار، تا رسیدن قطعهٔ تازه نوار به صفر برنگردد */
    private boolean keepProgress;

    private SpeechEngine engine;
    // وضعیتی که هنگام تغییر تم نگه داشته می‌شود
    private boolean themeSwitching;
    private String keptText;
    private int keptSelStart, keptSelEnd, keptScrollY;
    private boolean keptDiacriticVisible;
    private float keptProgressValue, keptProgressTo;
    private List<String> keptUnknown;
    /** وارد کردن PDF؛ باید همین‌جا ساخته شود تا فایل‌انتخاب‌کن پیش از STARTED ثبت شود */
    private final PdfImportController pdfImport = new PdfImportController(this);
    private View pdfChipRoot, pdfGlow;
    private boolean pdfChipShown;
    private ValueAnimator pdfGlowPulse;
    private Prefs prefs;
    private DbHelper db;
    private Diacritizer diacritizer;
    private VoiceSettings settings;
    private List<Segment> segments = new ArrayList<>();
    private int currentIndex = -1;
    private SpeechEngine.Status status = SpeechEngine.Status.IDLE;
    private boolean lastOnline = true;
    private long sourceTextId = -1;
    private String title = "";
    private boolean suppressSettingEvents;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_studio, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        prefs = new Prefs(requireContext());
        db = DbHelper.get(requireContext());
        settings = prefs.loadSettings();
        // هنگام تغییر تم، موتور گفتار (و پخش در حال اجرا) زنده می‌ماند
        if (engine == null) engine = new SpeechEngine(requireContext(), this);

        editText = v.findViewById(R.id.edit_text);
        stats = v.findViewById(R.id.stats);
        personaDesc = v.findViewById(R.id.persona_desc);
        engineHint = v.findViewById(R.id.engine_hint);
        playerVoice = v.findViewById(R.id.player_voice);
        playerStatus = v.findViewById(R.id.player_status);
        playerEngine = v.findViewById(R.id.player_engine);
        playerError = v.findViewById(R.id.player_error);
        reader = v.findViewById(R.id.reader);
        readerCard = v.findViewById(R.id.reader_card);
        labelRate = v.findViewById(R.id.label_rate);
        labelPitch = v.findViewById(R.id.label_pitch);
        labelPause = v.findViewById(R.id.label_pause);
        personaChips = v.findViewById(R.id.persona_chips);
        unknownChips = v.findViewById(R.id.unknown_chips);
        unknownBox = v.findViewById(R.id.unknown_box);
        diacriticScroll = v.findViewById(R.id.diacritic_scroll);
        diacriticBar = v.findViewById(R.id.diacritic_bar);
        engineGroup = v.findViewById(R.id.engine_group);
        sliderRate = v.findViewById(R.id.slider_rate);
        sliderPitch = v.findViewById(R.id.slider_pitch);
        sliderPause = v.findViewById(R.id.slider_pause);
        btnPlay = v.findViewById(R.id.btn_play);
        btnStop = v.findViewById(R.id.btn_stop);
        btnDownload = v.findViewById(R.id.btn_download);
        btnStrip = v.findViewById(R.id.btn_strip);
        progress = v.findViewById(R.id.progress);
        setupSeekBar();

        // متن اولیه: آرگومان (از لیست متن‌ها/تاریخچه) یا پیش‌نویس
        Bundle args = getArguments();
        if (keptText != null) {
            editText.setText(keptText);
        } else if (args != null && args.containsKey(ARG_CONTENT)) {
            editText.setText(args.getString(ARG_CONTENT, ""));
            title = args.getString(ARG_TITLE, "");
            sourceTextId = args.getLong(ARG_TEXT_ID, -1);
        } else {
            editText.setText(prefs.loadDraft());
        }

        pdfImport.bind(editText);
        pdfChipRoot = v.findViewById(R.id.pdf_chip_root);
        pdfGlow = v.findViewById(R.id.pdf_glow);
        v.findViewById(R.id.pdf_chip).setOnClickListener(x -> pdfImport.pickPdf());

        editText.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) { }
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                updateStats();
                updatePdfChip(true);
            }
        });

        DiacriticBar.attach(diacriticBar, editText);
        v.findViewById(R.id.btn_keyboard).setOnClickListener(x ->
                diacriticScroll.setVisibility(diacriticScroll.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        v.findViewById(R.id.btn_diacritize).setOnClickListener(x -> runDiacritize());
        btnStrip.setOnClickListener(x -> editText.setText(Diacritizer.strip(text())));
        v.findViewById(R.id.btn_sample).setOnClickListener(x -> showSamples());
        v.findViewById(R.id.btn_save).setOnClickListener(x -> showSaveDialog());
        v.findViewById(R.id.btn_clear).setOnClickListener(x -> {
            engine.stop();
            editText.setText("");
            title = "";
            sourceTextId = -1;
            unknownBox.setVisibility(View.GONE);
            readerCard.setVisibility(View.GONE);
        });
        v.findViewById(R.id.btn_preview).setOnClickListener(x -> {
            Persona p = settings.persona();
            engine.play(Segmenter.segment(p.sample, settings.pauseScale * p.pauseScale), settings, 0);
        });

        btnPlay.setOnClickListener(x -> {
            if (status == SpeechEngine.Status.IDLE) startPlayback(0);
            else if (status == SpeechEngine.Status.PAUSED) engine.resume();
            else engine.pause();
        });
        btnStop.setOnClickListener(x -> engine.stop());
        btnDownload.setOnClickListener(x -> exportMp3());

        setupPersonaChips();
        setupEngineAndSliders();
        updatePdfChip(false);
        updateStats();
        updatePlayerHeader();
        applyStatusUi();
        restoreAfterThemeSwitch(v);
    }

    @Override
    public void onPause() {
        super.onPause();
        if (sourceTextId < 0) prefs.saveDraft(text());
        prefs.saveSettings(settings);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        pdfImport.release();
        stopPdfGlow();
        pdfChipRoot = null;
        pdfGlow = null;
        if (engine != null && !themeSwitching) {
            engine.release();
            engine = null;
        }
        themeSwitching = false;
    }

    // ------------------------------------------------------------------ تغییر تم

    /**
     * پیش از ساخته شدن دوبارهٔ نما (برای رنگ‌های تم تازه) صدا زده می‌شود؛ متن، جای نشانگر، اسکرول،
     * نوار اعراب، پیشرفت پخش و واژه‌های ناشناخته را نگه می‌دارد و موتور گفتار را زنده نگه می‌دارد.
     */
    public void prepareForThemeSwitch() {
        if (getView() == null || editText == null) return;
        themeSwitching = true;
        keptText = text();
        keptSelStart = editText.getSelectionStart();
        keptSelEnd = editText.getSelectionEnd();
        keptScrollY = getView() instanceof NestedScrollView ? ((NestedScrollView) getView()).getScrollY() : 0;
        keptDiacriticVisible = diacriticScroll.getVisibility() == View.VISIBLE;
        keptProgressValue = progress.getValue();
        keptProgressTo = progress.getValueTo();
        keptUnknown = new ArrayList<>();
        for (int i = 0; i < unknownChips.getChildCount(); i++) {
            View c = unknownChips.getChildAt(i);
            if (c instanceof Chip) {
                String label = String.valueOf(((Chip) c).getText());
                keptUnknown.add(label.endsWith(" +") ? label.substring(0, label.length() - 2) : label);
            }
        }
        if (prefs != null && settings != null) prefs.saveSettings(settings);
    }

    private void restoreAfterThemeSwitch(final View root) {
        if (keptText == null) return;
        int len = editText.length();
        editText.setSelection(Math.min(Math.max(0, keptSelStart), len), Math.min(Math.max(0, keptSelEnd), len));
        diacriticScroll.setVisibility(keptDiacriticVisible ? View.VISIBLE : View.GONE);
        if (keptProgressTo > 0f) {
            progress.setValueTo(keptProgressTo);
            progress.setValue(Math.max(0f, Math.min(keptProgressValue, keptProgressTo)));
        }
        if (keptUnknown != null && !keptUnknown.isEmpty()) {
            unknownBox.setVisibility(View.VISIBLE);
            addUnknownChips(keptUnknown);
        }
        renderReader();
        final int y = keptScrollY;
        if (root instanceof NestedScrollView) root.post(() -> ((NestedScrollView) root).scrollTo(0, y));
        keptText = null;
        keptUnknown = null;
    }

    // ------------------------------------------------------------------ setup

    private void setupPersonaChips() {
        personaChips.removeAllViews();
        for (Persona p : Personas.ALL) {
            Chip chip = new Chip(requireContext());
            chip.setId(View.generateViewId());
            chip.setText(p.label());
            chip.setCheckable(true);
            chip.setCheckedIconVisible(false);
            chip.setChipBackgroundColor(ColorStateList.valueOf(ContextCompat.getColor(requireContext(), p.id.equals(settings.personaId) ? R.color.indigo_100 : R.color.slate_100)));
            chip.setTag(p.id);
            chip.setChecked(p.id.equals(settings.personaId));
            personaChips.addView(chip);
        }
        personaChips.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            Chip chip = group.findViewById(checkedIds.get(0));
            if (chip == null || chip.getTag() == null) return;
            settings.personaId = (String) chip.getTag();
            for (int i = 0; i < group.getChildCount(); i++) {
                Chip c = (Chip) group.getChildAt(i);
                c.setChipBackgroundColor(ColorStateList.valueOf(ContextCompat.getColor(requireContext(), c.isChecked() ? R.color.indigo_100 : R.color.slate_100)));
            }
            prefs.saveSettings(settings);
            updatePlayerHeader();
        });
        updatePlayerHeader();
    }

    private void setupEngineAndSliders() {
        suppressSettingEvents = true;
        engineGroup.check(settings.online ? R.id.btn_online : R.id.btn_device);
        sliderRate.setValue(snap(settings.rate, 0.6f, 1.4f, 0.05f));
        sliderPitch.setValue(snap(settings.pitch, 0.7f, 1.3f, 0.05f));
        sliderPause.setValue(snap(settings.pauseScale, 0.5f, 2.0f, 0.1f));
        suppressSettingEvents = false;

        engineGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked || suppressSettingEvents) return;
            settings.online = checkedId == R.id.btn_online;
            prefs.saveSettings(settings);
            updatePlayerHeader();
        });
        sliderRate.addOnChangeListener((s, value, fromUser) -> {
            settings.rate = value;
            updateSliderLabels();
            if (fromUser) prefs.saveSettings(settings);
        });
        sliderPitch.addOnChangeListener((s, value, fromUser) -> {
            settings.pitch = value;
            updateSliderLabels();
            if (fromUser) prefs.saveSettings(settings);
        });
        sliderPause.addOnChangeListener((s, value, fromUser) -> {
            settings.pauseScale = value;
            updateSliderLabels();
            if (fromUser) prefs.saveSettings(settings);
        });
        updateSliderLabels();
    }

    private static float snap(double value, float from, float to, float step) {
        float v = (float) Math.min(to, Math.max(from, value));
        float snapped = from + Math.round((v - from) / step) * step;
        snapped = Math.round(snapped * 100f) / 100f;
        return Math.min(to, Math.max(from, snapped));
    }

    // ------------------------------------------------------------------ گزینهٔ PDF

    /**
     * گزینهٔ PDF فقط وقتی کادر کاملاً خالی است (با trim) دیده می‌شود. چون Overlay است،
     * نمایش/مخفی شدنش روی اندازه و چیدمان کادر و صفحه اثری ندارد.
     */
    private void updatePdfChip(boolean animate) {
        if (pdfChipRoot == null || editText == null) return;
        boolean show = PdfImportController.isBlank(editText.getText());
        if (show == pdfChipShown && (animate || pdfChipRoot.getVisibility() == (show ? View.VISIBLE : View.GONE))) return;
        pdfChipShown = show;
        pdfChipRoot.animate().cancel();
        if (show) {
            pdfChipRoot.setVisibility(View.VISIBLE);
            if (animate) {
                pdfChipRoot.setAlpha(0f);
                pdfChipRoot.setScaleX(0.85f);
                pdfChipRoot.setScaleY(0.85f);
                pdfChipRoot.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).start();
            } else {
                pdfChipRoot.setAlpha(1f);
                pdfChipRoot.setScaleX(1f);
                pdfChipRoot.setScaleY(1f);
            }
            startPdfGlow();
        } else {
            stopPdfGlow();
            if (animate) {
                final View root = pdfChipRoot;
                root.animate().alpha(0f).scaleX(0.85f).scaleY(0.85f).setDuration(180).withEndAction(() -> {
                    if (!pdfChipShown) root.setVisibility(View.GONE);
                }).start();
            } else {
                pdfChipRoot.setVisibility(View.GONE);
            }
        }
    }

    private void startPdfGlow() {
        if (pdfGlow == null || pdfGlowPulse != null) return;
        pdfGlowPulse = ValueAnimator.ofFloat(0.5f, 1f);
        pdfGlowPulse.setDuration(1600);
        pdfGlowPulse.setRepeatMode(ValueAnimator.REVERSE);
        pdfGlowPulse.setRepeatCount(ValueAnimator.INFINITE);
        pdfGlowPulse.addUpdateListener(a -> {
            if (pdfGlow != null) pdfGlow.setAlpha((float) a.getAnimatedValue());
        });
        pdfGlowPulse.start();
    }

    private void stopPdfGlow() {
        if (pdfGlowPulse != null) {
            pdfGlowPulse.cancel();
            pdfGlowPulse = null;
        }
    }

    // ------------------------------------------------------------------ UI helpers

    private String text() {
        return editText.getText() == null ? "" : editText.getText().toString();
    }

    private void updateStats() {
        String t = text();
        int words = Segmenter.countWords(t);
        Persona p = settings.persona();
        List<Segment> preview = Segmenter.segment(t, settings.pauseScale * p.pauseScale);
        double est = Segmenter.estimateSeconds(preview, settings.rate * p.rate);
        stats.setText(String.format(Locale.getDefault(), "%s واژه · %s نویسه · %s قطعه · زمان تقریبی: %s%s",
                Segmenter.faNum(words), Segmenter.faNum(t.length()), Segmenter.faNum(preview.size()), Segmenter.formatDuration(est),
                title.isEmpty() ? "" : " · " + title));
        btnStrip.setVisibility(Diacritizer.hasDiacritics(t) ? View.VISIBLE : View.GONE);
    }

    private void updateSliderLabels() {
        labelRate.setText(String.format(Locale.getDefault(), "%s: %s ×%s", getString(R.string.label_rate),
                settings.rate < 0.85 ? "شمرده" : settings.rate > 1.15 ? "تند" : "عادی", Segmenter.faNum(String.format(Locale.US, "%.2f", settings.rate))));
        labelPitch.setText(String.format(Locale.getDefault(), "%s: %s", getString(R.string.label_pitch),
                settings.pitch < 0.9 ? "بم" : settings.pitch > 1.1 ? "زیر" : "طبیعی"));
        labelPause.setText(String.format(Locale.getDefault(), "%s: %s ×%s", getString(R.string.label_pause),
                settings.pauseScale < 0.8 ? "کوتاه" : settings.pauseScale > 1.3 ? "بلند" : "طبیعی", Segmenter.faNum(String.format(Locale.US, "%.1f", settings.pauseScale))));
        updateStats();
    }

    private void updatePlayerHeader() {
        Persona p = settings.persona();
        playerVoice.setText(p.label() + " — " + p.tagline);
        personaDesc.setText(p.description);
        boolean online = status == SpeechEngine.Status.IDLE ? settings.online : lastOnline;
        playerEngine.setText(online ? "نیورال · آنلاین" : "صدای دستگاه · آفلاین");
        engineHint.setText(settings.online
                ? "کیفیت بالا با دو صدای طبیعی مرد و زن؛ به اینترنت نیاز دارد."
                : engine != null && engine.hasDeviceVoice()
                    ? "صدای فارسی روی این دستگاه یافت شد؛ بدون اینترنت کار می‌کند."
                    : "صدای فارسی روی این دستگاه نصب نیست (راهنما را ببینید). در این حالت از موتور آنلاین استفاده می‌شود.");
    }

    private void applyStatusUi() {
        switch (status) {
            case IDLE:
                btnPlay.setIconResource(R.drawable.ic_play);
                playerStatus.setText(R.string.status_idle);
                if (!keepProgress) progress.setValue(progress.getValueFrom());
                break;
            case LOADING:
                btnPlay.setIconResource(R.drawable.ic_pause);
                playerStatus.setText("در حال آماده‌سازی صدا…");
                break;
            case PLAYING:
                btnPlay.setIconResource(R.drawable.ic_pause);
                playerStatus.setText(String.format(Locale.getDefault(), "در حال خواندن قطعهٔ %s از %s",
                        Segmenter.faNum(currentIndex + 1), Segmenter.faNum(segments.size())));
                break;
            case PAUSED:
                btnPlay.setIconResource(R.drawable.ic_play);
                playerStatus.setText("مکث شده");
                break;
        }
        btnStop.setEnabled(status != SpeechEngine.Status.IDLE);
        updatePlayerHeader();
    }

    private void renderReader() {
        if (segments.isEmpty()) {
            readerCard.setVisibility(View.GONE);
            return;
        }
        readerCard.setVisibility(View.VISIBLE);
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (final Segment seg : segments) {
            int start = sb.length();
            sb.append(seg.text);
            int end = sb.length();
            boolean active = seg.index == currentIndex && status != SpeechEngine.Status.IDLE;
            boolean done = status != SpeechEngine.Status.IDLE && seg.index < currentIndex;
            if (active) {
                sb.setSpan(new BackgroundColorSpan(ContextCompat.getColor(requireContext(), R.color.highlight)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (done) {
                sb.setSpan(new ForegroundColorSpan(ContextCompat.getColor(requireContext(), R.color.slate_400)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            sb.setSpan(new ClickableSpan() {
                @Override
                public void onClick(@NonNull View widget) {
                    startPlayback(seg.index);
                }

                @Override
                public void updateDrawState(@NonNull TextPaint ds) {
                    ds.setUnderlineText(false);
                }
            }, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (seg.kind == Segmenter.KIND_PARAGRAPH) sb.append("\n\n");
            else if (seg.kind == Segmenter.KIND_LINE) sb.append("\n");
            else sb.append(" ");
        }
        reader.setText(sb);
        reader.setMovementMethod(LinkMovementMethod.getInstance());
    }

    private void toast(String message) {
        if (getContext() != null) Toast.makeText(getContext(), message, Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------------ actions

    // ------------------------------------------------------------------ seek bar

    private void setupSeekBar() {
        progress.setValueFrom(0f);
        progress.setValueTo(1f);
        progress.setValue(0f);
        // قبل از اینکه نوار لمس را پردازش کند، بازه را با تعداد قطعات متن تنظیم می‌کنیم
        progress.setOnTouchListener((view, event) -> {
            if (event.getAction() == android.view.MotionEvent.ACTION_DOWN) prepareSeekRange();
            return false;
        });
        progress.addOnChangeListener((slider, value, fromUser) -> {
            if (!fromUser) return;
            int total = (int) slider.getValueTo() + 1;
            playerStatus.setText(String.format(Locale.getDefault(), "رفتن به قطعهٔ %s از %s",
                    Segmenter.faNum((int) value + 1), Segmenter.faNum(total)));
        });
        progress.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override
            public void onStartTrackingTouch(@NonNull Slider slider) {
                seeking = true;
            }

            @Override
            public void onStopTrackingTouch(@NonNull Slider slider) {
                seeking = false;
                keepProgress = true;
                startPlayback((int) slider.getValue());
            }
        });
    }

    private void prepareSeekRange() {
        int total = segments == null ? 0 : segments.size();
        if (status == SpeechEngine.Status.IDLE || total == 0) {
            String t = text().trim();
            total = t.isEmpty() ? 0 : Segmenter.segment(t, 1.0).size();
        }
        setSeekRange(total);
    }

    private void setSeekRange(int total) {
        float to = total > 1 ? total - 1 : 1f;
        float value = Math.min(Math.max(progress.getValue(), 0f), to);
        progress.setValueTo(to);
        progress.setValue(Math.round(value));
    }

    private void startPlayback(int startIndex) {
        String t = text().trim();
        if (t.isEmpty()) {
            toast("ابتدا متنی بنویسید یا بچسبانید.");
            editText.requestFocus();
            return;
        }
        playerError.setVisibility(View.GONE);
        Persona p = settings.persona();
        segments = Segmenter.segment(t, settings.pauseScale * p.pauseScale);
        if (segments.isEmpty()) {
            keepProgress = false;
            toast("متنی برای خواندن پیدا نشد.");
            return;
        }
        startIndex = Math.max(0, Math.min(startIndex, segments.size() - 1));
        currentIndex = startIndex;
        renderReader();
        engine.play(segments, settings, startIndex);
    }

    private Diacritizer diacritizer() {
        if (diacritizer == null) {
            Map<String, String> lex;
            try {
                lex = Lexicon.parse(getResources().openRawResource(R.raw.lexicon));
            } catch (IOException e) {
                lex = new java.util.HashMap<>();
            }
            diacritizer = new Diacritizer(lex, Lexicon.verbs());
        }
        return diacritizer;
    }

    private void runDiacritize() {
        String t = text();
        if (t.trim().isEmpty()) {
            toast("متنی برای اعراب‌گذاری وجود ندارد.");
            return;
        }
        Diacritizer.Result r = diacritizer().diacritize(t, db.dictionaryMap());
        int sel = editText.getSelectionStart();
        editText.setText(r.text);
        editText.setSelection(Math.min(Math.max(0, sel), r.text.length()));
        toast(String.format(Locale.getDefault(), "%s از %s واژه اعراب‌گذاری شد.", Segmenter.faNum(r.markedWords), Segmenter.faNum(r.totalWords)));

        unknownChips.removeAllViews();
        if (r.unknownWords.isEmpty()) {
            unknownBox.setVisibility(View.GONE);
            return;
        }
        unknownBox.setVisibility(View.VISIBLE);
        addUnknownChips(r.unknownWords);
    }

    private void addUnknownChips(Iterable<String> words) {
        int shown = 0;
        for (final String w : words) {
            if (shown++ >= 14) break;
            Chip chip = new Chip(requireContext());
            chip.setText(w + " +");
            chip.setChipBackgroundColor(ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.surface_white)));
            chip.setOnClickListener(x -> DictionaryFragment.showEditDialog(requireContext(), db, -1, w, w, "", () -> {
                unknownChips.removeView(chip);
                if (unknownChips.getChildCount() == 0) unknownBox.setVisibility(View.GONE);
                toast("به واژه‌نامه اضافه شد. دوباره «اعراب‌گذاری خودکار» را بزنید.");
            }));
            unknownChips.addView(chip);
        }
    }

    private void showSamples() {
        String[] labels = new String[SAMPLES.length];
        for (int i = 0; i < SAMPLES.length; i++) labels[i] = SAMPLES[i][0];
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("نمونه متن")
                .setItems(labels, (d, which) -> {
                    engine.stop();
                    editText.setText(SAMPLES[which][1]);
                    title = SAMPLES[which][0];
                    sourceTextId = -1;
                    unknownBox.setVisibility(View.GONE);
                    updateStats();
                })
                .show();
    }

    private void showSaveDialog() {
        if (text().trim().isEmpty()) {
            toast("متنی برای ذخیره وجود ندارد.");
            return;
        }
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_text, null);
        TextInputEditText inputTitle = view.findViewById(R.id.input_title);
        TextInputEditText inputContent = view.findViewById(R.id.input_content);
        inputTitle.setText(title);
        inputContent.setText(text());
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(sourceTextId >= 0 ? "به‌روزرسانی متن" : "ذخیرهٔ متن")
                .setView(view)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, (d, w) -> {
                    String newTitle = inputTitle.getText() == null ? "" : inputTitle.getText().toString();
                    String content = inputContent.getText() == null ? "" : inputContent.getText().toString();
                    if (content.trim().isEmpty()) {
                        toast("متن نمی‌تواند خالی باشد.");
                        return;
                    }
                    if (sourceTextId >= 0) {
                        db.updateText(sourceTextId, newTitle, content);
                        toast("متن به‌روزرسانی شد.");
                    } else {
                        sourceTextId = db.insertText(newTitle, content);
                        toast("متن ذخیره شد.");
                    }
                    title = DbHelper.autoTitle(newTitle, content);
                    editText.setText(content);
                    updateStats();
                })
                .show();
    }

    private void exportMp3() {
        final String t = text().trim();
        if (t.isEmpty()) {
            toast("متنی برای تبدیل وجود ندارد.");
            return;
        }
        if (!settings.online) {
            toast("ساخت فایل MP3 فقط با موتور نیورال (آنلاین) ممکن است.");
            return;
        }
        btnDownload.setEnabled(false);
        btnDownload.setText("در حال ساخت فایل صوتی…");
        final VoiceSettings snapshot = settings.copy();
        final String fileTitle = (title.isEmpty() ? "gooya" : title).replaceAll("[\\\\/:*?\"<>|]", "-");
        new Thread(() -> {
            String error = null;
            File out = null;
            try {
                byte[] mp3 = SpeechEngine.renderMp3(t, snapshot);
                File dir = requireContext().getExternalFilesDir(Environment.DIRECTORY_MUSIC);
                if (dir == null) dir = requireContext().getFilesDir();
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                out = new File(dir, fileTitle + ".mp3");
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    fos.write(mp3);
                }
            } catch (Exception e) {
                error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final String err = error;
            final File file = out;
            if (getActivity() == null) return;
            requireActivity().runOnUiThread(() -> {
                btnDownload.setEnabled(true);
                btnDownload.setText(R.string.btn_download);
                if (err != null || file == null) {
                    toast("ساخت فایل ناموفق بود: " + err);
                    return;
                }
                toast("فایل ذخیره شد: " + file.getName());
                try {
                    Uri uri = FileProvider.getUriForFile(requireContext(), requireContext().getPackageName() + ".fileprovider", file);
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("audio/mpeg");
                    share.putExtra(Intent.EXTRA_STREAM, uri);
                    share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(share, "اشتراک‌گذاری فایل صوتی"));
                } catch (Exception ignored) {
                }
            });
        }).start();
    }

    // ------------------------------------------------------------------ SpeechEngine.Listener

    @Override
    public void onStatus(SpeechEngine.Status s, boolean online) {
        if (getView() == null) return;
        status = s;
        lastOnline = online;
        if (s == SpeechEngine.Status.IDLE) currentIndex = -1;
        applyStatusUi();
        renderReader();
    }

    @Override
    public void onSegment(int index, int total) {
        if (getView() == null) return;
        currentIndex = index;
        keepProgress = false;
        if (!seeking) {
            setSeekRange(total);
            progress.setValue(Math.max(0f, Math.min(index, progress.getValueTo())));
        }
        applyStatusUi();
        renderReader();
    }

    @Override
    public void onNotice(String message) {
        toast(message);
    }

    @Override
    public void onError(String message) {
        if (getView() == null) return;
        keepProgress = false;
        playerError.setText("⚠️ " + message);
        playerError.setVisibility(View.VISIBLE);
    }

    @Override
    public void onDeviceVoiceMissing() {
        if (getContext() == null) return;
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("صدای فارسی روی دستگاه نیست")
                .setMessage("موتور گفتار این گوشی زبان فارسی ندارد. می‌توانید از موتور نیورال (آنلاین) استفاده کنید، یا یک موتور گفتار فارسی نصب و در تنظیمات گفتار دستگاه انتخاب کنید.")
                .setPositiveButton("استفاده از آنلاین", (d, w) -> {
                    engineGroup.check(R.id.btn_online);
                    startPlayback(Math.max(0, currentIndex));
                })
                .setNeutralButton("تنظیمات گفتار", (d, w) -> {
                    try {
                        startActivity(new Intent("com.android.settings.TTS_SETTINGS"));
                    } catch (Exception e) {
                        startActivity(new Intent(Settings.ACTION_SETTINGS));
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    @Override
    public void onComplete(boolean online, long elapsedMs) {
        if (getContext() == null) return;
        Persona p = settings.persona();
        db.addHistory(title, text().trim(), p.name + " — " + p.tagline, online, elapsedMs);
        toast("خواندن متن به پایان رسید ✨");
    }
}
