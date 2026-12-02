package app.gooya.tts;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.textfield.TextInputEditText;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import app.gooya.tts.data.DbHelper;
import app.gooya.tts.data.DbHelper.TextDoc;
import app.gooya.tts.tts.Segmenter;

public class TextsFragment extends Fragment {

    private DbHelper db;
    private final List<TextDoc> items = new ArrayList<>();
    private Adapter adapter;
    private View empty;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_list, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        db = DbHelper.get(requireContext());
        RecyclerView recycler = v.findViewById(R.id.recycler);
        recycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new Adapter();
        recycler.setAdapter(adapter);

        empty = v.findViewById(R.id.empty);
        ((TextView) v.findViewById(R.id.empty_icon)).setText("📝");
        ((TextView) v.findViewById(R.id.empty_title)).setText(R.string.empty_texts_title);
        ((TextView) v.findViewById(R.id.empty_desc)).setText(R.string.empty_texts_desc);

        FloatingActionButton fab = v.findViewById(R.id.fab);
        fab.setOnClickListener(x -> showEditDialog(null));
        reload();
    }

    private void reload() {
        items.clear();
        items.addAll(db.listTexts());
        adapter.notifyDataSetChanged();
        empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void showEditDialog(@Nullable final TextDoc doc) {
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_text, null);
        final TextInputEditText inputTitle = view.findViewById(R.id.input_title);
        final TextInputEditText inputContent = view.findViewById(R.id.input_content);
        if (doc != null) {
            inputTitle.setText(doc.title);
            inputContent.setText(doc.content);
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(doc == null ? "متن جدید" : "ویرایش متن")
                .setView(view)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, (d, w) -> {
                    String title = inputTitle.getText() == null ? "" : inputTitle.getText().toString();
                    String content = inputContent.getText() == null ? "" : inputContent.getText().toString();
                    if (content.trim().isEmpty()) {
                        Toast.makeText(requireContext(), "متن نمی‌تواند خالی باشد.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (doc == null) db.insertText(title, content);
                    else db.updateText(doc.id, title, content);
                    reload();
                })
                .show();
    }

    private void openInStudio(TextDoc doc) {
        Bundle args = new Bundle();
        args.putString(StudioFragment.ARG_TITLE, doc.title);
        args.putString(StudioFragment.ARG_CONTENT, doc.content);
        args.putLong(StudioFragment.ARG_TEXT_ID, doc.id);
        ((MainActivity) requireActivity()).openStudio(args);
    }

    private class Adapter extends RecyclerView.Adapter<Adapter.VH> {

        class VH extends RecyclerView.ViewHolder {
            final TextView title, snippet, meta, star;
            final View play, edit, delete;

            VH(View v) {
                super(v);
                title = v.findViewById(R.id.title);
                snippet = v.findViewById(R.id.snippet);
                meta = v.findViewById(R.id.meta);
                star = v.findViewById(R.id.star);
                play = v.findViewById(R.id.btn_play);
                edit = v.findViewById(R.id.btn_edit);
                delete = v.findViewById(R.id.btn_delete);
            }
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_text, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            final TextDoc doc = items.get(position);
            h.title.setText(doc.title);
            h.snippet.setText(DbHelper.snippet(doc.content, 160));
            h.meta.setText(String.format(Locale.getDefault(), "%s واژه · %s", Segmenter.faNum(doc.wordCount),
                    DateFormat.getDateInstance(DateFormat.MEDIUM, new Locale("fa", "IR")).format(new Date(doc.updatedAt))));
            h.star.setText(doc.favorite ? "★" : "☆");
            h.star.setTextColor(doc.favorite ? 0xFFF59E0B : androidx.core.content.ContextCompat.getColor(h.star.getContext(), R.color.slate_400));
            h.star.setOnClickListener(v -> {
                doc.favorite = !doc.favorite;
                db.setFavorite(doc.id, doc.favorite);
                notifyItemChanged(h.getBindingAdapterPosition());
            });
            h.play.setOnClickListener(v -> openInStudio(doc));
            h.edit.setOnClickListener(v -> showEditDialog(doc));
            h.delete.setOnClickListener(v -> new MaterialAlertDialogBuilder(requireContext())
                    .setTitle("حذف متن")
                    .setMessage("«" + doc.title + "» حذف شود؟")
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.delete, (d, w) -> {
                        int pos = h.getBindingAdapterPosition();
                        db.deleteText(doc.id);
                        if (pos >= 0 && pos < items.size()) {
                            items.remove(pos);
                            notifyItemRemoved(pos);
                        } else {
                            reload();
                        }
                        empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
                    })
                    .show());
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }
}
