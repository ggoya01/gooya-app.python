package app.gooya.tts;

import android.content.Context;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.google.android.material.button.MaterialButton;

/** نوار دکمه‌های اعراب: فتحه، کسره، ضمه، تشدید، سکون، تنوین و نیم‌فاصله را در محل مکان‌نما درج می‌کند. */
public final class DiacriticBar {

    private static final String[][] KEYS = {
            {"\u064E", "اَ  فتحه"},
            {"\u0650", "اِ  کسره"},
            {"\u064F", "اُ  ضمه"},
            {"\u0651", "ـّ  تشدید"},
            {"\u0652", "ـْ  سکون"},
            {"\u064B", "ـاً  تنوین"},
            {"\u200C", "نیم‌فاصله"},
    };

    private DiacriticBar() {}

    public static void attach(LinearLayout bar, final EditText target) {
        bar.removeAllViews();
        Context ctx = bar.getContext();
        for (final String[] key : KEYS) {
            MaterialButton b = new MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
            b.setText(key[1]);
            b.setTextSize(13f);
            b.setTextColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.indigo_600));
            b.setInsetTop(0);
            b.setInsetBottom(0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(6);
            b.setLayoutParams(lp);
            b.setOnClickListener(v -> insert(target, key[0]));
            bar.addView(b);
        }
    }

    public static void insert(EditText target, String ch) {
        if (target.getText() == null) return;
        int start = Math.max(0, target.getSelectionStart());
        int end = Math.max(0, target.getSelectionEnd());
        if (start > end) {
            int t = start;
            start = end;
            end = t;
        }
        target.getText().replace(start, end, ch);
        target.setSelection(start + ch.length());
        target.requestFocus();
    }
}
