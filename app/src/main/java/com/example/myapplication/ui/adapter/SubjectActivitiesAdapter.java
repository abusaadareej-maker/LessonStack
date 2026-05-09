package com.example.myapplication.ui.adapter;


import com.example.myapplication.R;
import com.example.myapplication.data.AppWriteLink;
import com.example.myapplication.model.LessonSubject;
import com.example.myapplication.model.SubjectActivityEntry;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaPlayer;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;

/**
 * <p>يعرض قائمة {@link SubjectActivityEntry} كمحادثة: صفوف تاريخ بين مجموعات الرسائل، ثم فقاعة لكل حدث.</p>
 * <p>الترتيب: من الأحدث إلى الأقدم (حسب {@code createdAtMs} ثم {@code id}). أنواع المحتوى:
 * نص، ملاحظة، صورة (تحميل من التخزين عبر {@link AppWriteLink})، صوت (تشغيل من ملف مؤقت).</p>
 * <p>العمليات الثقيلة (الشبكة، فك الصور) تُنفَّذ على {@code Executor} الخارجي لتجنب حظر الخيط الرئيسي.</p>
 */
public class SubjectActivitiesAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    /** صف يعرض تاريخ اليوم كعنوان بين مجموعات الرسائل. */
    private static final int VIEW_DATE = 0;
    /** صف فقاعة رسالة واحدة (نص/صورة/صوت). */
    private static final int VIEW_MESSAGE = 1;

    public interface Listener {
        void onDelete(@NonNull SubjectActivityEntry entry);
    }

    private static final class RowDate {
        final String label;

        RowDate(String label) {
            this.label = label;
        }
    }

    private static final class RowMsg {
        final SubjectActivityEntry entry;

        RowMsg(SubjectActivityEntry entry) {
            this.entry = entry;
        }
    }

    /** قائمة مختلطة: {@link RowDate} أو {@link RowMsg} بالترتيب المعروض. */
    private final ArrayList<Object> rows = new ArrayList<>();
    private final Listener listener;
    private final Executor io;
    private final AppWriteLink link;
    private final Context appCtx;

    public SubjectActivitiesAdapter(Context context, Listener listener, Executor io, AppWriteLink link) {
        this.appCtx = context.getApplicationContext();
        this.listener = listener;
        this.io = io;
        this.link = link;
    }

    /**
     * يبني الصفوف من جديد: ترتيب تنازلي بالوقت، ثم إدراج صف تاريخ عند تغيّر «يوم التقويم» للحدث.
     */
    public void submit(List<SubjectActivityEntry> list) {
        rows.clear();
        if (list != null && !list.isEmpty()) {
            ArrayList<SubjectActivityEntry> sorted = new ArrayList<>(list);
            sorted.sort(Comparator
                    .<SubjectActivityEntry>comparingLong(a -> a.createdAtMs > 0 ? a.createdAtMs : 0L)
                    .reversed()
                    .thenComparing((a, b) -> b.id.compareTo(a.id)));
            String lastDayKey = "";
            for (SubjectActivityEntry e : sorted) {
                if (e.createdAtMs > 0) {
                    String day = dayKey(e.createdAtMs);
                    if (!day.equals(lastDayKey)) {
                        rows.add(new RowDate(formatDateHeading(e.createdAtMs)));
                        lastDayKey = day;
                    }
                }
                rows.add(new RowMsg(e));
            }
        }
        notifyDataSetChanged();
    }

    /** مفتاح يوم واحد (سنة + رقم يوم السنة) لمقارنة ما إذا نحتاج صف تاريخ جديد. */
    private static String dayKey(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return c.get(Calendar.YEAR) + "-" + c.get(Calendar.DAY_OF_YEAR);
    }

    /** عنوان الصف التاريخي بصيغة محلية (يوم الأسبوع + التاريخ). */
    private static String formatDateHeading(long ms) {
        SimpleDateFormat fmt = new SimpleDateFormat("EEEE، d MMMM yyyy", Locale.getDefault());
        return fmt.format(new Date(ms));
    }

    /** وقت داخل الفقاعة (ساعة:دقيقة). */
    private static String formatTime(long ms) {
        if (ms <= 0) {
            return "";
        }
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
        return fmt.format(new Date(ms));
    }

    @Override
    public int getItemViewType(int position) {
        return rows.get(position) instanceof RowDate ? VIEW_DATE : VIEW_MESSAGE;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (viewType == VIEW_DATE) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_chat_date_row, parent, false);
            return new DateHolder(v);
        }
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_subject_activity_row, parent, false);
        return new MsgHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        Object o = rows.get(position);
        if (holder instanceof DateHolder) {
            ((DateHolder) holder).label.setText(((RowDate) o).label);
        } else if (holder instanceof MsgHolder) {
            bindMessage((MsgHolder) holder, ((RowMsg) o).entry, position);
        }
    }

    /**
     * يضبط الرؤية حسب النوع: نص في {@code body}، صورة تُحمَّل بشكل غير متزامن مع التحقق من موضع الـ ViewHolder،
     * صوت يظهر صف التشغيل. يستخدم {@code h.img.setTag(fileId)} لتجنب عرض صورة خاطئة بعد إعادة التدوير.
     */
    private void bindMessage(MsgHolder h, SubjectActivityEntry e, int position) {
        h.type.setText(labelForType(e.type));
        boolean hasTitle = e.title != null && !e.title.trim().isEmpty();
        h.title.setVisibility(hasTitle ? View.VISIBLE : View.GONE);
        h.title.setText(hasTitle ? e.title.trim() : "");

        h.body.setVisibility(View.GONE);
        h.img.setVisibility(View.GONE);
        h.img.setImageDrawable(null);
        h.img.setTag(e.fileId);
        h.rowAudio.setVisibility(View.GONE);
        h.btnPlay.setOnClickListener(null);

        switch (e.type) {
            case SubjectActivityEntry.TYPE_IMAGE:
                h.body.setVisibility(View.GONE);
                if (!e.fileId.isEmpty()) {
                    final String fid = e.fileId;
                    final int pos = position;
                    io.execute(() -> {
                        AppWriteLink.OperationResult<byte[]> dl = link.downloadStorageFile(fid);
                        Bitmap bmp = null;
                        if (dl.success && dl.data != null && dl.data.length > 0) {
                            bmp = BitmapFactory.decodeByteArray(dl.data, 0, dl.data.length);
                        }
                        Bitmap finalBmp = bmp;
                        h.itemView.post(() -> {
                            if (h.getAbsoluteAdapterPosition() != pos || !fid.equals(String.valueOf(h.img.getTag()))) {
                                return;
                            }
                            if (finalBmp != null) {
                                h.img.setImageBitmap(finalBmp);
                                h.img.setVisibility(View.VISIBLE);
                            }
                        });
                    });
                }
                break;
            case SubjectActivityEntry.TYPE_AUDIO:
                h.rowAudio.setVisibility(View.VISIBLE);
                h.body.setVisibility(View.GONE);
                if (!e.fileId.isEmpty()) {
                    h.btnPlay.setOnClickListener(v -> playAudioFile(e, h));
                }
                break;
            default:
                h.body.setVisibility(View.VISIBLE);
                h.body.setText(e.textContent != null ? e.textContent : "");
                break;
        }

        h.time.setText(formatTime(e.createdAtMs));
        h.delete.setOnClickListener(v -> listener.onDelete(e));
    }

    /** تنزيل بايتات الملف إلى ملف مؤقت ثم تشغيله بـ MediaPlayer على الخيط الرئيسي بعد التحميل. */
    private void playAudioFile(SubjectActivityEntry e, MsgHolder h) {
        if (e.fileId == null || e.fileId.isEmpty()) {
            return;
        }
        h.btnPlay.setEnabled(false);
        io.execute(() -> {
            AppWriteLink.OperationResult<byte[]> dl = link.downloadStorageFile(e.fileId);
            File tmp = new File(appCtx.getCacheDir(), "play_" + e.id + ".bin");
            boolean ok = false;
            try {
                if (dl.success && dl.data != null && dl.data.length > 0) {
                    try (FileOutputStream fos = new FileOutputStream(tmp)) {
                        fos.write(dl.data);
                    }
                    ok = true;
                }
            } catch (Exception ignored) {
            }
            boolean wrote = ok;
            h.itemView.post(() -> {
                h.btnPlay.setEnabled(true);
                if (!wrote || !tmp.exists()) {
                    return;
                }
                try {
                    MediaPlayer mp = new MediaPlayer();
                    mp.setDataSource(appCtx, Uri.fromFile(tmp));
                    mp.setOnCompletionListener(m -> {
                        try {
                            m.release();
                        } catch (Exception ignored) {
                        }
                    });
                    mp.prepare();
                    mp.start();
                } catch (Exception ignored) {
                }
            });
        });
    }

    /** تسمية نوع الحدث للعرض حسب الموارد. */
    private String labelForType(String type) {
        if (SubjectActivityEntry.TYPE_TEXT.equals(type)) {
            return appCtx.getString(R.string.activity_type_text);
        }
        if (SubjectActivityEntry.TYPE_IMAGE.equals(type)) {
            return appCtx.getString(R.string.activity_type_image);
        }
        if (SubjectActivityEntry.TYPE_AUDIO.equals(type)) {
            return appCtx.getString(R.string.activity_type_audio);
        }
        return appCtx.getString(R.string.activity_type_note);
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    static class DateHolder extends RecyclerView.ViewHolder {
        final TextView label;

        DateHolder(@NonNull View itemView) {
            super(itemView);
            label = itemView.findViewById(R.id.tvChatDateLabel);
        }
    }

    static class MsgHolder extends RecyclerView.ViewHolder {
        final TextView type;
        final TextView title;
        final TextView body;
        final ImageView img;
        final LinearLayout rowAudio;
        final ImageButton btnPlay;
        final ImageButton delete;
        final TextView time;

        MsgHolder(@NonNull View itemView) {
            super(itemView);
            type = itemView.findViewById(R.id.tvActivityType);
            title = itemView.findViewById(R.id.tvActivityTitle);
            body = itemView.findViewById(R.id.tvActivityBody);
            img = itemView.findViewById(R.id.imgActivityPreview);
            rowAudio = itemView.findViewById(R.id.rowAudioPreview);
            btnPlay = itemView.findViewById(R.id.btnPlayAudio);
            delete = itemView.findViewById(R.id.btnDeleteActivity);
            time = itemView.findViewById(R.id.tvActivityTime);
        }
    }
}
