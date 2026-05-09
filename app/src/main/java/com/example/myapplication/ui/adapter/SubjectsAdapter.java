package com.example.myapplication.ui.adapter;


import com.example.myapplication.R;
import com.example.myapplication.model.LessonSubject;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/**
 * قائمة أفقية/عمودية لمواضيع {@link LessonSubject}: اسم، لون خلفية من {@code colorHex}، وتمييز الصف المختار.
 * {@link #moveItem} يُستدعى من {@link com.example.myapplication.ui.home.HomeActivity} مع
 * {@link androidx.recyclerview.widget.ItemTouchHelper}
 * ثم يُرسل ترتيب {@code sortOrder} للخادم.
 */
public class SubjectsAdapter extends RecyclerView.Adapter<SubjectsAdapter.Holder> {

    public interface Listener {
        void onSubjectSelected(@NonNull LessonSubject subject);
    }

    private final List<LessonSubject> items = new ArrayList<>();
    private final Listener listener;
    /** معرف الموضوع المميز بصريًا في القائمة؛ قد يكون null إن لم يُختر شيء. */
    @Nullable
    private String selectedId;

    public SubjectsAdapter(Listener listener) {
        this.listener = listener;
    }

    /** يستبدل القائمة بالكامل ويُحدّث الواجهة (مناسب بعد جلب الشبكة). */
    public void submit(List<LessonSubject> list) {
        items.clear();
        if (list != null) {
            items.addAll(list);
        }
        notifyDataSetChanged();
    }

    /** يحدّد الصف المظلّل دون تغيير ترتيب العناصر. */
    public void setSelectedId(@Nullable String id) {
        selectedId = id;
        notifyDataSetChanged();
    }

    /** آخر موضوع مُميَّز في الواجهة (قد لا يطابق الخادم إن تغيّرت القائمة من الخلف). */
    @Nullable
    public String getSelectedId() {
        return selectedId;
    }

    /** نسخة حالية من العناصر لحفظ الترتيب على الخادم بعد السحب. */
    public List<LessonSubject> getItems() {
        return new ArrayList<>(items);
    }

    /** يحرك عنصرًا في الذاكرة ويُخطر المحول بحركة واحدة (أنسب لـ ItemTouchHelper من notifyDataSetChanged). */
    public void moveItem(int fromPosition, int toPosition) {
        if (fromPosition < 0 || toPosition < 0 || fromPosition >= items.size() || toPosition >= items.size()) {
            return;
        }
        LessonSubject moved = items.remove(fromPosition);
        items.add(toPosition, moved);
        notifyItemMoved(fromPosition, toPosition);
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_subject_row, parent, false);
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int position) {
        LessonSubject s = items.get(position);
        h.name.setText(s.name);
        int c = parseColorSafe(s.colorHex);
        h.colorBar.setBackgroundColor(c);
        applyNameBoxBorder(h.nameBox, c);
        boolean sel = s.id != null && s.id.equals(selectedId);
        // خلفية مختلفة للصف المختار حتى يميزه المستخدم عن بقية المواضيع.
        h.itemView.setBackgroundResource(sel ? R.drawable.bg_subject_row_selected : android.R.color.transparent);
        h.itemView.setOnClickListener(v -> {
            selectedId = s.id;
            notifyDataSetChanged();
            listener.onSubjectSelected(s);
        });
    }

    /** حد مستطيل بلون الموضوع حول مربع الاسم مع تعبئة خفيفة شفافة. */
    private static void applyNameBoxBorder(FrameLayout box, int subjectColor) {
        float d = box.getResources().getDisplayMetrics().density;
        int stroke = Math.max(2, Math.round(2f * d));
        int r = Math.round(10f * d);
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setCornerRadius(r);
        gd.setColor(Color.argb(40, Color.red(subjectColor), Color.green(subjectColor), Color.blue(subjectColor)));
        gd.setStroke(stroke, subjectColor);
        box.setBackground(gd);
    }

    /** تحليل لون hex مع إضافة # تلقائيًا؛ عند الخطأ يُعاد الأبيض حتى لا تنهار الواجهة. */
    private static int parseColorSafe(String hex) {
        try {
            if (hex == null || hex.isEmpty()) {
                return Color.WHITE;
            }
            String h = hex.trim();
            if (!h.startsWith("#")) {
                h = "#" + h;
            }
            return Color.parseColor(h);
        } catch (Exception e) {
            return Color.WHITE;
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        /** شريط عمودي يلون بجانب اسم الموضوع. */
        final View colorBar;
        /** حاوية الاسم مع حدود بلون الموضوع. */
        final FrameLayout nameBox;
        final TextView name;

        Holder(@NonNull View itemView) {
            super(itemView);
            colorBar = itemView.findViewById(R.id.subjectColorBar);
            nameBox = itemView.findViewById(R.id.subjectNameBox);
            name = itemView.findViewById(R.id.tvSubjectName);
        }
    }
}
