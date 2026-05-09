package com.example.myapplication.ui.home;


import com.example.myapplication.R;
import com.example.myapplication.data.AppWriteLink;
import com.example.myapplication.model.LessonSubject;
import com.example.myapplication.model.SubjectActivityEntry;
import com.example.myapplication.model.UserProfile;
import com.example.myapplication.session.AppwriteSessionStore;
import com.example.myapplication.ui.SystemUiHelper;
import com.example.myapplication.ui.adapter.SubjectActivitiesAdapter;
import com.example.myapplication.ui.adapter.SubjectsAdapter;
import com.example.myapplication.ui.auth.LoginActivity;
import com.example.myapplication.ui.profile.ProfileViewActivity;
import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.media.MediaRecorder;
import android.os.SystemClock;
import android.widget.Chronometer;
import android.widget.GridLayout;
import android.widget.ImageButton;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.imageview.ShapeableImageView;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * <h2>الشاشة الرئيسية للدروس</h2>
 * <p>
 * تجمع واجهة «عمودين»: قائمة مواضيع المستخدم مع إمكانية سحب العناصر لإعادة الترتيب (يُحفظ {@code sortOrder} في الخادم)،
 * وعمود أحداث الموضوع المختار بعرض يشبه المحادثة (تاريخ + فقاعة) عبر {@link SubjectActivitiesAdapter}.
 * </p>
 * <h3>تدفق البيانات</h3>
 * <p>
 * {@link #loadHomeData()} يتحقق من الجلسة، يضمن وجود مجموعات lessonstack، يجلب البروفايل والصورة الرمزية،
 * ثم قائمة المواضيع وأحداث الموضوع الحالي (أو الأول). التحديث بعد إنشاء موضوع قد يدمج {@link #pendingSubjectAfterCreate}
 * إذا لم يُرجِع الخادم المستند فورًا في القائمة.
 * </p>
 * <h3>وصف الموضوع (details)</h3>
 * <p>
 * إن كان الحقل فارغًا من الخادم، تُستخدم {@link #subjectDetailsDisplayOverride} ثم {@link #subjectDetailsPrefs()}
 * لعرض النص الذي أدخله المستخدم أو المخزّن محليًا حتى تتطابق المزامنة.
 * </p>
 */
public class HomeActivity extends AppCompatActivity {

    /** خيط خلفي واحد لكل طلبات Appwrite وتجهيز الملفات؛ يُستدعى runOnUiThread عند لمس الواجهة. */
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    /** صورة المستخدم في الهيدر؛ تُحمَّل من بروفايل Appwrite. */
    private ShapeableImageView headerAvatar;
    private ProgressBar progress;
    private RecyclerView rvSubjects;
    /** قائمة أحداث الموضوع المختار (محادثة). */
    private RecyclerView rvActivities;
    /** يظهر عندما لا يوجد موضوع مختار أو لا توجد مواضيع. */
    private TextView tvActivitiesPlaceholder;
    /** بطاقة عنوان الموضوع + الوصف + أزرار التعديل/الحذف. */
    private MaterialCardView subjectEventsHeaderCard;
    private TextView tvSelectedSubjectTitle;
    private TextView tvSelectedSubjectDetails;
    private ImageButton btnEditSubject;
    private ImageButton btnDeleteSubject;
    private SubjectsAdapter subjectsAdapter;
    private SubjectActivitiesAdapter activitiesAdapter;

    @Nullable
    private String selectedSubjectId;
    @Nullable
    private String currentUserId;
    /** يُدمَج في القائمة بعد الإنشاء إن لم يُعاد الخادم في الجلب فوراً */
    @Nullable
    private volatile LessonSubject pendingSubjectAfterCreate;

    /**
     * إن لم يُرجِع الخادم حقل التفاصيل (مثلاً قبل إضافة السمة في Appwrite أو تعطل PATCH الثاني)،
     * نُبقي النص الذي أدخله المستخدم للعرض ولنموذج التعديل حتى تتطابق المزامنة.
     */
    private final Map<String, String> subjectDetailsDisplayOverride = new ConcurrentHashMap<>();

    /**
     * ملف تفضيلات لكل مستخدم: مفتاحه معرف الموضوع، القيمة نص الوصف المحفوظ على الجهاز
     * حتى يعود من الخادم بعد إعادة التشغيل إن تأخر التحديث.
     */
    private SharedPreferences subjectDetailsPrefs() {
        String uid = currentUserId != null ? currentUserId : AppwriteSessionStore.getUserId(this);
        if (uid == null || uid.isEmpty()) {
            uid = "_";
        }
        return getSharedPreferences("lessonstack_subject_details_" + uid, MODE_PRIVATE);
    }

    /** يكتب أو يحذف وصف الموضوع من التخزين المحلي (يُستدعى مع الخريطة الذاكرة أعلاه). */
    private void persistSubjectDetailsLocal(@Nullable String subjectId, @NonNull String detailsTrimmed) {
        if (subjectId == null || subjectId.isEmpty()) {
            return;
        }
        SharedPreferences sp = subjectDetailsPrefs();
        if (detailsTrimmed.isEmpty()) {
            sp.edit().remove(subjectId).apply();
        } else {
            sp.edit().putString(subjectId, detailsTrimmed).apply();
        }
    }

    /** يقرأ الوصف المخزّن على القرص لموضوع معيّن؛ سلسلة فارغة إن لم يُحفظ شيء. */
    @NonNull
    private String readSubjectDetailsLocal(@Nullable String subjectId) {
        if (subjectId == null || subjectId.isEmpty()) {
            return "";
        }
        String v = subjectDetailsPrefs().getString(subjectId, "");
        return v != null ? v : "";
    }

    /** يُستدعى عند تسجيل الخروج لعدم ترك أوصاف مواضيع مستخدم سابق على الجهاز. */
    private void clearSubjectDetailsDiskCacheForCurrentUser() {
        subjectDetailsPrefs().edit().clear().apply();
    }

    /** {@code content://} لملف التقاط الكاميرا عبر FileProvider. */
    private Uri cameraCaptureUri;

    /** اختيار صورة من المعرض لرفعها كحدث صورة. */
    private final ActivityResultLauncher<PickVisualMediaRequest> pickActivityImage =
            registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> {
                if (uri != null) {
                    uploadImageAndCreateActivity(uri);
                }
            });

    /** التقاط صورة بالكاميرا؛ النتيجة تُمرَّر إلى نفس مسار رفع الصورة. */
    private final ActivityResultLauncher<Uri> takePictureLauncher =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), success -> {
                if (success && cameraCaptureUri != null) {
                    uploadImageAndCreateActivity(cameraCaptureUri);
                }
            });

    /** اختيار ملف صوتي من الجهاز (مثلاً تسجيل جاهز) لرفعه كحدث صوتي. */
    private final ActivityResultLauncher<String> pickActivityAudioFile =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) {
                    uploadAudioAndCreateActivity(uri);
                }
            });

    /** بعد منح إذن الكاميرا يُطلق التقاط الصورة. */
    private final ActivityResultLauncher<String[]> requestCameraPermission =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                if (Boolean.TRUE.equals(result.getOrDefault(Manifest.permission.CAMERA, false))) {
                    launchCameraCaptureAfterPermission();
                } else {
                    Snackbar.make(rvActivities, R.string.permission_camera_denied, Snackbar.LENGTH_LONG).show();
                }
            });

    /** بعد منح إذن الميكروفون يُفتح نموذج التسجيل الصوتي. */
    private final ActivityResultLauncher<String[]> requestMicPermission =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                if (Boolean.TRUE.equals(result.getOrDefault(Manifest.permission.RECORD_AUDIO, false))) {
                    showRecordVoiceSheet();
                } else {
                    Snackbar.make(rvActivities, R.string.permission_mic_denied, Snackbar.LENGTH_LONG).show();
                }
            });

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!AppwriteSessionStore.hasSession(this)) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }

        EdgeToEdge.enable(this);
        SystemUiHelper.applyLessonStackSystemBars(this);
        setContentView(R.layout.activity_home);
        // هيدر الشاشة الرئيسية: حشوة علوية = شريط الحالة (الصورة والقائمة لا تختبئ تحته).
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.lessonstackHeader), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, 0);
            return insets;
        });

        // في الرئيسية لا زر «رجوع» في الهيدر؛ يظهر زر القائمة والصورة للبروفايل.
        findViewById(R.id.headerBack).setVisibility(View.GONE);
        findViewById(R.id.headerOverflow).setVisibility(View.VISIBLE);
        headerAvatar = findViewById(R.id.headerAvatar);
        headerAvatar.setVisibility(View.VISIBLE);
        headerAvatar.setOnClickListener(v -> startActivity(new Intent(this, ProfileViewActivity.class)));

        ImageButton overflow = findViewById(R.id.headerOverflow);
        overflow.setOnClickListener(this::showHomeOverflowMenu);

        progress = findViewById(R.id.homeProgress);
        tvActivitiesPlaceholder = findViewById(R.id.tvActivitiesPlaceholder);
        subjectEventsHeaderCard = findViewById(R.id.subjectEventsHeaderCard);
        tvSelectedSubjectTitle = findViewById(R.id.tvSelectedSubjectTitle);
        tvSelectedSubjectDetails = findViewById(R.id.tvSelectedSubjectDetails);
        btnEditSubject = findViewById(R.id.btnEditSubject);
        btnDeleteSubject = findViewById(R.id.btnDeleteSubject);
        btnEditSubject.setOnClickListener(v -> {
            LessonSubject s = findSubjectById(selectedSubjectId);
            if (s != null) {
                showSubjectFormSheet(s);
            }
        });
        btnDeleteSubject.setOnClickListener(v -> confirmDeleteSubject());

        rvSubjects = findViewById(R.id.rvSubjects);
        rvSubjects.setLayoutManager(new LinearLayoutManager(this));
        subjectsAdapter = new SubjectsAdapter(this::onSubjectSelectedFromList);
        rvSubjects.setAdapter(subjectsAdapter);

        // سحب طويل لإعادة ترتيب المواضيع؛ عند الإفلات يُستدعى persistSubjectOrder لكتابة sortOrder على الخادم.
        ItemTouchHelper touchHelper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(
                ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
            @Override
            public boolean isLongPressDragEnabled() {
                return true;
            }

            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView,
                                  @NonNull RecyclerView.ViewHolder viewHolder,
                                  @NonNull RecyclerView.ViewHolder target) {
                int from = viewHolder.getBindingAdapterPosition();
                int to = target.getBindingAdapterPosition();
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) {
                    return false;
                }
                subjectsAdapter.moveItem(from, to);
                return true;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
            }

            @Override
            public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                super.clearView(recyclerView, viewHolder);
                persistSubjectOrder();
            }
        });
        touchHelper.attachToRecyclerView(rvSubjects);

        rvActivities = findViewById(R.id.rvActivities);
        rvActivities.setLayoutManager(new LinearLayoutManager(this));
        activitiesAdapter = new SubjectActivitiesAdapter(this, this::onDeleteActivity,
                io, new AppWriteLink(getApplicationContext()));
        rvActivities.setAdapter(activitiesAdapter);

        findViewById(R.id.btnAddSubject).setOnClickListener(v -> showSubjectFormSheet(null));
        findViewById(R.id.btnActivityText).setOnClickListener(v -> {
            if (!ensureSubjectSelectedForActivity(v)) {
                return;
            }
            showActivityTextSheet();
        });
        findViewById(R.id.btnActivityImage).setOnClickListener(v -> {
            if (!ensureSubjectSelectedForActivity(v)) {
                return;
            }
            showImageSourceChooser();
        });
        findViewById(R.id.btnActivityVoice).setOnClickListener(v -> {
            if (!ensureSubjectSelectedForActivity(v)) {
                return;
            }
            showVoiceSourceChooser();
        });
    }

    /** يمنع إضافة حدث (نص/صورة/صوت) دون اختيار موضوع؛ يعرض Snackbar على العنصر الذي ضغطه المستخدم. */
    private boolean ensureSubjectSelectedForActivity(@NonNull View anchor) {
        if (selectedSubjectId == null || selectedSubjectId.isEmpty()) {
            Snackbar.make(anchor, R.string.select_subject_first, Snackbar.LENGTH_SHORT).show();
            return false;
        }
        return true;
    }

    /** عند النقر على صف في قائمة المواضيع: يحدّث الهيدر ويعيد تحميل أحداث ذلك الموضوع فقط. */
    private void onSubjectSelectedFromList(@NonNull LessonSubject subject) {
        selectedSubjectId = subject.id;
        applySubjectHeader(true, subject.name, subject.details);
        loadActivitiesForSelection();
    }

    /** بحث خطي في عناصر المحول الحالية لمطابقة {@code id}. */
    @Nullable
    private LessonSubject findSubjectById(@Nullable String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        for (LessonSubject s : subjectsAdapter.getItems()) {
            if (id.equals(s.id)) {
                return s;
            }
        }
        return null;
    }

    /**
     * @param hasSelection إن لم يُختر موضوع، يُعرض النص التوضيحي ويُخفى الشريط.
     */
    private void applySubjectHeader(boolean hasSelection, @NonNull String title, @Nullable String details) {
        if (!hasSelection) {
            tvActivitiesPlaceholder.setVisibility(View.VISIBLE);
            subjectEventsHeaderCard.setVisibility(View.GONE);
            return;
        }
        tvActivitiesPlaceholder.setVisibility(View.GONE);
        subjectEventsHeaderCard.setVisibility(View.VISIBLE);
        tvSelectedSubjectTitle.setText(title);
        if (details != null && !details.trim().isEmpty()) {
            tvSelectedSubjectDetails.setVisibility(View.VISIBLE);
            tvSelectedSubjectDetails.setText(details.trim());
        } else {
            tvSelectedSubjectDetails.setVisibility(View.GONE);
            tvSelectedSubjectDetails.setText("");
        }
    }

    /**
     * يزامن الذاكرة والقرص مع نص الوصف الذي يراه المستخدم عندما يختلف عن رد الخادم المؤقت.
     */
    private void setSubjectDetailsDisplayOverride(@Nullable String subjectId, @NonNull String detailsText) {
        if (subjectId == null || subjectId.isEmpty()) {
            return;
        }
        String t = detailsText.trim();
        if (t.isEmpty()) {
            subjectDetailsDisplayOverride.remove(subjectId);
            persistSubjectDetailsLocal(subjectId, "");
        } else {
            subjectDetailsDisplayOverride.put(subjectId, t);
            persistSubjectDetailsLocal(subjectId, t);
        }
    }

    /**
     * لكل موضوع: إن جاء {@code details} من الخادم يُزال التجاوز المحلي؛ وإلا يُستبدل من الخريطة أو من القرص.
     */
    private void applySubjectDetailsOverrides(@NonNull ArrayList<LessonSubject> subjects) {
        for (LessonSubject s : subjects) {
            String from = s.details != null ? s.details.trim() : "";
            if (!from.isEmpty()) {
                subjectDetailsDisplayOverride.remove(s.id);
                persistSubjectDetailsLocal(s.id, from);
            } else {
                String o = subjectDetailsDisplayOverride.get(s.id);
                if (o != null && !o.trim().isEmpty()) {
                    s.details = o.trim();
                } else {
                    String disk = readSubjectDetailsLocal(s.id);
                    if (!disk.isEmpty()) {
                        s.details = disk;
                    }
                }
            }
        }
    }

    /** حوار تأكيد ثم حذف متسلسل للموضوع (وأحداثه على الخادم عبر {@link AppWriteLink#deleteLessonSubjectCascade}). */
    private void confirmDeleteSubject() {
        LessonSubject s = findSubjectById(selectedSubjectId);
        if (s == null) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.delete_subject)
                .setMessage(getString(R.string.delete_subject_confirm, s.name))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.delete_subject_action, (d, w) -> {
                    progress.setVisibility(View.VISIBLE);
                    final String sid = s.id;
                    io.execute(() -> {
                        AppWriteLink link = new AppWriteLink(getApplicationContext());
                        link.restoreSession(
                                AppwriteSessionStore.getCookie(this),
                                AppwriteSessionStore.getUserId(this),
                                AppwriteSessionStore.getEmail(this)
                        );
                        AppWriteLink.OperationResult<Void> del = link.deleteLessonSubjectCascade(sid);
                        runOnUiThread(() -> {
                            progress.setVisibility(View.GONE);
                            if (del.success) {
                                subjectDetailsDisplayOverride.remove(sid);
                                persistSubjectDetailsLocal(sid, "");
                                selectedSubjectId = null;
                                Snackbar.make(rvActivities, R.string.subject_deleted, Snackbar.LENGTH_SHORT).show();
                                loadHomeData();
                            } else {
                                Snackbar.make(rvActivities,
                                        del.message != null ? del.message : getString(R.string.error_generic),
                                        Snackbar.LENGTH_LONG).show();
                            }
                        });
                    });
                })
                .show();
    }

    /** حذف مستند نشاط واحد ثم تحديث قائمة الأحداث. */
    private void onDeleteActivity(@NonNull SubjectActivityEntry entry) {
        progress.setVisibility(View.VISIBLE);
        io.execute(() -> {
            AppWriteLink link = new AppWriteLink(getApplicationContext());
            link.restoreSession(
                    AppwriteSessionStore.getCookie(this),
                    AppwriteSessionStore.getUserId(this),
                    AppwriteSessionStore.getEmail(this)
            );
            AppWriteLink.OperationResult<Void> del = link.deleteSubjectActivity(entry.id);
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                if (del.success) {
                    loadActivitiesForSelection();
                } else {
                    Snackbar.make(rvActivities, del.message != null ? del.message : getString(R.string.error_generic),
                            Snackbar.LENGTH_LONG).show();
                }
            });
        });
    }

    /** بعد إعادة ترتيب القائمة بالسحب: يُرسل ترتيب الفهرس لكل معرف موضوع (٠، ١، …). */
    private void persistSubjectOrder() {
        List<LessonSubject> list = subjectsAdapter.getItems();
        io.execute(() -> {
            AppWriteLink link = new AppWriteLink(getApplicationContext());
            link.restoreSession(
                    AppwriteSessionStore.getCookie(this),
                    AppwriteSessionStore.getUserId(this),
                    AppwriteSessionStore.getEmail(this)
            );
            for (int i = 0; i < list.size(); i++) {
                link.patchLessonSubjectSortOrder(list.get(i).id, i);
            }
        });
    }

    /** قائمة منبثقة من زر overflow (حالياً: تسجيل الخروج). */
    private void showHomeOverflowMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenuInflater().inflate(R.menu.menu_home_overflow, popup.getMenu());
        popup.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_logout) {
                doLogout();
                return true;
            }
            return false;
        });
        popup.show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadHomeData();
    }

    /**
     * يُستدعى من {@link #onResume()} لإعادة مزامنة الجلسة، المواضيع، والأحداث والصورة في الهيدر.
     * عند انتهاء الجلسة يُفرغ التخزين ويُعاد توجيه المستخدم لتسجيل الدخول.
     */
    private void loadHomeData() {
        progress.setVisibility(View.VISIBLE);
        io.execute(() -> {
            AppWriteLink link = new AppWriteLink(getApplicationContext());
            link.restoreSession(
                    AppwriteSessionStore.getCookie(this),
                    AppwriteSessionStore.getUserId(this),
                    AppwriteSessionStore.getEmail(this)
            );
            AppWriteLink.OperationResult<AppWriteLink.UserData> session = link.validateSession();
            if (!session.success || session.data == null) {
                runOnUiThread(() -> {
                    progress.setVisibility(View.GONE);
                    AppwriteSessionStore.clear(this);
                    startActivity(new Intent(this, LoginActivity.class));
                    finish();
                });
                return;
            }
            AppWriteLink.UserData acc = session.data;
            currentUserId = acc.userId;
            // إنشاء مجموعات المواضيع/الأنشطة تلقائيًا إن لم تكن موجودة في المشروع.
            link.ensureLessonstackCollections();

            AppWriteLink.OperationResult<UserProfile> profRes = link.fetchUserProfile(acc.userId);
            UserProfile profile = profRes.success && profRes.data != null ? profRes.data : new UserProfile();
            Bitmap avatarBmp = null;
            if (profile.avatarFileId != null && !profile.avatarFileId.isEmpty()) {
                AppWriteLink.OperationResult<byte[]> dl = link.downloadStorageFile(profile.avatarFileId);
                if (dl.success && dl.data != null && dl.data.length > 0) {
                    avatarBmp = BitmapFactory.decodeByteArray(dl.data, 0, dl.data.length);
                }
            }

            AppWriteLink.OperationResult<ArrayList<LessonSubject>> subRes = link.listLessonSubjects(acc.userId);
            final String subjectsErr = subRes.success ? null : subRes.message;
            ArrayList<LessonSubject> subjects = subRes.success && subRes.data != null ? subRes.data : new ArrayList<>();

            ArrayList<SubjectActivityEntry> acts = new ArrayList<>();
            String sel = selectedSubjectId;
            // إن لم يكن هناك اختيار سابق (أول تشغيل أو بعد حذف)، نختار أول موضوع في القائمة.
            if (sel == null || sel.isEmpty()) {
                if (!subjects.isEmpty()) {
                    sel = subjects.get(0).id;
                }
            }
            if (sel != null && !sel.isEmpty()) {
                AppWriteLink.OperationResult<ArrayList<SubjectActivityEntry>> ar = link.listSubjectActivities(sel);
                if (ar.success && ar.data != null) {
                    acts = ar.data;
                }
            }

            Bitmap finalBmp = avatarBmp;
            String finalSel = sel;
            ArrayList<LessonSubject> finalSubjects = new ArrayList<>(subjects);
            ArrayList<SubjectActivityEntry> finalActs = acts;
            LessonSubject pending = pendingSubjectAfterCreate;
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                if (subjectsErr != null) {
                    Snackbar.make(rvSubjects, subjectsErr, Snackbar.LENGTH_LONG).show();
                }
                if (finalBmp != null) {
                    headerAvatar.setImageBitmap(finalBmp);
                } else {
                    headerAvatar.setImageResource(R.mipmap.ic_launcher);
                }
                if (pending != null) {
                    boolean found = false;
                    for (LessonSubject s : finalSubjects) {
                        if (pending.id.equals(s.id)) {
                            found = true;
                            break;
                        }
                    }
                    if (!found) {
                        finalSubjects.add(0, pending);
                    }
                    pendingSubjectAfterCreate = null;
                }
                applySubjectDetailsOverrides(finalSubjects);
                subjectsAdapter.submit(finalSubjects);
                if (finalSel != null && !finalSel.isEmpty()) {
                    selectedSubjectId = finalSel;
                    subjectsAdapter.setSelectedId(finalSel);
                    String title = getString(R.string.subject_detail_placeholder);
                    String det = null;
                    for (LessonSubject s : finalSubjects) {
                        if (finalSel.equals(s.id)) {
                            title = s.name;
                            det = s.details;
                            break;
                        }
                    }
                    applySubjectHeader(true, title, det);
                    activitiesAdapter.submit(finalActs);
                    scrollActivitiesToTop();
                } else {
                    selectedSubjectId = null;
                    subjectsAdapter.setSelectedId(null);
                    applySubjectHeader(false, getString(R.string.subject_detail_placeholder), null);
                    activitiesAdapter.submit(new ArrayList<>());
                }
            });
        });
    }

    /**
     * يعيد جلب أحداث الموضوع المختار فقط (بعد إضافة حدث أو حذفه) دون إعادة تحميل قائمة المواضيع بالكامل.
     */
    private void loadActivitiesForSelection() {
        if (selectedSubjectId == null || selectedSubjectId.isEmpty()) {
            applySubjectHeader(false, getString(R.string.subject_detail_placeholder), null);
            activitiesAdapter.submit(new ArrayList<>());
            return;
        }
        progress.setVisibility(View.VISIBLE);
        io.execute(() -> {
            AppWriteLink link = new AppWriteLink(getApplicationContext());
            link.restoreSession(
                    AppwriteSessionStore.getCookie(this),
                    AppwriteSessionStore.getUserId(this),
                    AppwriteSessionStore.getEmail(this)
            );
            AppWriteLink.OperationResult<ArrayList<SubjectActivityEntry>> ar =
                    link.listSubjectActivities(selectedSubjectId);
            ArrayList<SubjectActivityEntry> list = ar.success && ar.data != null ? ar.data : new ArrayList<>();
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                activitiesAdapter.submit(list);
                scrollActivitiesToTop();
            });
        });
    }

    /** الأحداث تُعرض من الأحدث؛ التمرير لأعلى القائمة. */
    private void scrollActivitiesToTop() {
        rvActivities.post(() -> {
            if (activitiesAdapter.getItemCount() > 0) {
                rvActivities.scrollToPosition(0);
            }
        });
    }

    /**
     * @param editing إن كان null يُفتح نموذج إنشاء موضوع جديد؛ وإلا تعديل الموضوع.
     */
    private void showSubjectFormSheet(@Nullable LessonSubject editing) {
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View sheet = LayoutInflater.from(this).inflate(R.layout.bottom_sheet_add_subject, null, false);
        dialog.setContentView(sheet);

        TextView tvFormTitle = sheet.findViewById(R.id.tvSheetSubjectFormTitle);
        TextInputEditText inputName = sheet.findViewById(R.id.inputSubjectName);
        TextInputEditText inputDetails = sheet.findViewById(R.id.inputSubjectDetails);
        GridLayout grid = sheet.findViewById(R.id.gridSubjectColors);
        MaterialButton btnSave = sheet.findViewById(R.id.btnSaveSubject);

        final boolean isEdit = editing != null;
        final LessonSubject editingRef = editing;
        if (isEdit && editingRef != null) {
            tvFormTitle.setText(R.string.edit_subject);
            btnSave.setText(R.string.save_subject_changes);
            inputName.setText(editingRef.name);
            inputDetails.setText(editingRef.details);
        } else {
            tvFormTitle.setText(R.string.add_subject_title);
            btnSave.setText(R.string.save_subject);
        }

        String[] palette = new String[]{
                "#F4A261", "#2A9D8F", "#E76F51", "#264653", "#E9C46A", "#8AB17D", "#C9A227", "#FFFFFF"
        };
        String initialColor = isEdit && editingRef != null && editingRef.colorHex != null && !editingRef.colorHex.isEmpty()
                ? editingRef.colorHex.trim()
                : palette[0];
        if (!initialColor.startsWith("#")) {
            initialColor = "#" + initialColor;
        }
        final String[] chosen = {initialColor};
        grid.removeAllViews();
        int dp40 = (int) (40 * getResources().getDisplayMetrics().density);
        int dp8 = (int) (8 * getResources().getDisplayMetrics().density);
        for (int i = 0; i < palette.length; i++) {
            String hex = palette[i];
            View dot = new View(this);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = dp40;
            lp.height = dp40;
            lp.setMargins(dp8, dp8, dp8, dp8);
            dot.setLayoutParams(lp);
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            gd.setColor(android.graphics.Color.parseColor(hex));
            gd.setStroke(2, android.graphics.Color.parseColor("#66FFFFFF"));
            dot.setBackground(gd);
            dot.setOnClickListener(v -> {
                chosen[0] = hex;
                String cn = normalizeHex(chosen[0]);
                for (int j = 0; j < grid.getChildCount(); j++) {
                    View c = grid.getChildAt(j);
                    c.setAlpha(normalizeHex(palette[j]).equals(cn) ? 1f : 0.45f);
                }
            });
            dot.setAlpha(normalizeHex(hex).equals(normalizeHex(chosen[0])) ? 1f : 0.45f);
            grid.addView(dot);
        }

        btnSave.setOnClickListener(v -> {
            String name = inputName.getText() != null ? inputName.getText().toString().trim() : "";
            if (name.isEmpty()) {
                Snackbar.make(sheet, R.string.subject_name_required, Snackbar.LENGTH_SHORT).show();
                return;
            }
            progress.setVisibility(View.VISIBLE);
            String colorRaw = chosen[0];
            final String colorFinal = colorRaw.startsWith("#") ? colorRaw : "#" + colorRaw;
            final String nameFinal = name;
            final String detailsFinal = inputDetails.getText() != null ? inputDetails.getText().toString() : "";
            io.execute(() -> {
                AppWriteLink link = new AppWriteLink(getApplicationContext());
                link.restoreSession(
                        AppwriteSessionStore.getCookie(this),
                        AppwriteSessionStore.getUserId(this),
                        AppwriteSessionStore.getEmail(this)
                );
                if (isEdit && editingRef != null) {
                    AppWriteLink.OperationResult<Void> patch =
                            link.patchLessonSubject(editingRef.id, nameFinal, colorFinal, detailsFinal);
                    runOnUiThread(() -> {
                        progress.setVisibility(View.GONE);
                        if (patch.success) {
                            dialog.dismiss();
                            setSubjectDetailsDisplayOverride(editingRef.id, detailsFinal);
                            Snackbar.make(rvActivities, R.string.subject_updated, Snackbar.LENGTH_SHORT).show();
                            loadHomeData();
                        } else {
                            Snackbar.make(sheet, patch.message != null ? patch.message : getString(R.string.error_generic),
                                    Snackbar.LENGTH_LONG).show();
                        }
                    });
                } else {
                    String uid = currentUserId != null ? currentUserId : AppwriteSessionStore.getUserId(this);
                    AppWriteLink.OperationResult<LessonSubject> res =
                            link.createLessonSubject(uid, nameFinal, colorFinal, detailsFinal);
                    runOnUiThread(() -> {
                        progress.setVisibility(View.GONE);
                        if (res.success && res.data != null) {
                            dialog.dismiss();
                            selectedSubjectId = res.data.id;
                            pendingSubjectAfterCreate = res.data;
                            setSubjectDetailsDisplayOverride(res.data.id, detailsFinal);
                            Snackbar.make(rvSubjects, R.string.subject_saved, Snackbar.LENGTH_SHORT).show();
                            loadHomeData();
                        } else {
                            Snackbar.make(sheet, res.message != null ? res.message : getString(R.string.error_generic),
                                    Snackbar.LENGTH_LONG).show();
                        }
                    });
                }
            });
        });

        dialog.show();
    }

    /** توحيد شكل اللون لمقارنة النقاط في شبكة الألوان (# + أحرف كبيرة). */
    private static String normalizeHex(String hex) {
        if (hex == null) {
            return "";
        }
        String h = hex.trim();
        if (!h.startsWith("#")) {
            h = "#" + h;
        }
        return h.toUpperCase(Locale.US);
    }

    /** Bottom sheet: نص طويل يُحفظ كحدث من نوع TYPE_TEXT. */
    private void showActivityTextSheet() {
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View sheet = LayoutInflater.from(this).inflate(R.layout.bottom_sheet_activity_text, null, false);
        dialog.setContentView(sheet);
        TextInputEditText input = sheet.findViewById(R.id.inputActivityLongText);
        MaterialButton btnSave = sheet.findViewById(R.id.btnSaveActivityText);
        btnSave.setOnClickListener(v -> {
            String text = input.getText() != null ? input.getText().toString().trim() : "";
            if (text.isEmpty()) {
                Snackbar.make(sheet, R.string.activity_text_required, Snackbar.LENGTH_SHORT).show();
                return;
            }
            progress.setVisibility(View.VISIBLE);
            io.execute(() -> {
                AppWriteLink link = new AppWriteLink(getApplicationContext());
                link.restoreSession(
                        AppwriteSessionStore.getCookie(this),
                        AppwriteSessionStore.getUserId(this),
                        AppwriteSessionStore.getEmail(this)
                );
                String uid = currentUserId != null ? currentUserId : AppwriteSessionStore.getUserId(this);
                AppWriteLink.OperationResult<SubjectActivityEntry> res = link.createSubjectActivity(
                        uid, selectedSubjectId, SubjectActivityEntry.TYPE_TEXT, "", text, "");
                runOnUiThread(() -> {
                    progress.setVisibility(View.GONE);
                    if (res.success) {
                        dialog.dismiss();
                        Snackbar.make(rvActivities, R.string.activity_saved, Snackbar.LENGTH_SHORT).show();
                        loadActivitiesForSelection();
                    } else {
                        Snackbar.make(sheet, res.message != null ? res.message : getString(R.string.error_generic),
                                Snackbar.LENGTH_LONG).show();
                    }
                });
            });
        });
        dialog.show();
    }

    /** كاميرا (مع إذن) أو معرض صور لإنشاء حدث صورة. */
    private void showImageSourceChooser() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.image_source_title)
                .setItems(new String[]{
                        getString(R.string.image_source_camera),
                        getString(R.string.image_source_gallery)
                }, (d, which) -> {
                    if (which == 0) {
                        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                                != PackageManager.PERMISSION_GRANTED) {
                            requestCameraPermission.launch(new String[]{Manifest.permission.CAMERA});
                        } else {
                            launchCameraCaptureAfterPermission();
                        }
                    } else {
                        pickActivityImage.launch(
                                new PickVisualMediaRequest.Builder()
                                        .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                                        .build());
                    }
                })
                .show();
    }

    /** يُنشئ ملف JPG في الذاكرة المؤقتة ويمنحه لـ TakePicture عبر FileProvider. */
    private void launchCameraCaptureAfterPermission() {
        try {
            File img = new File(getCacheDir(), "capture_" + System.currentTimeMillis() + ".jpg");
            cameraCaptureUri = FileProvider.getUriForFile(
                    this,
                    getPackageName() + ".fileprovider",
                    img);
            takePictureLauncher.launch(cameraCaptureUri);
        } catch (Exception e) {
            Snackbar.make(rvActivities, R.string.error_generic, Snackbar.LENGTH_SHORT).show();
        }
    }

    /** تسجيل جديد بالميكروفون أو اختيار ملف صوتي من الجهاز. */
    private void showVoiceSourceChooser() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.activity_add_voice)
                .setItems(new String[]{
                        getString(R.string.voice_menu_record_mic),
                        getString(R.string.pick_audio_for_activity)
                }, (d, which) -> {
                    if (which == 0) {
                        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                                != PackageManager.PERMISSION_GRANTED) {
                            requestMicPermission.launch(new String[]{Manifest.permission.RECORD_AUDIO});
                        } else {
                            showRecordVoiceSheet();
                        }
                    } else {
                        pickActivityAudioFile.launch("audio/*");
                    }
                })
                .show();
    }

    /**
     * تسجيل AAC داخل ملف m4a مؤقت؛ عند الحفظ يُمرَّر الملف كـ Uri إلى {@link #uploadAudioAndCreateActivity}.
     * يُحرَّر MediaRecorder عند إغلاق الـ sheet أو بعد الإيقاف لتفادي تسرّب الموارد.
     */
    private void showRecordVoiceSheet() {
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View sheet = LayoutInflater.from(this).inflate(R.layout.bottom_sheet_record_voice, null, false);
        dialog.setContentView(sheet);
        TextView tvStatus = sheet.findViewById(R.id.tvVoiceStatus);
        Chronometer chrono = sheet.findViewById(R.id.chronometerVoice);
        MaterialButton btnStart = sheet.findViewById(R.id.btnVoiceStart);
        MaterialButton btnStop = sheet.findViewById(R.id.btnVoiceStop);
        MaterialButton btnSave = sheet.findViewById(R.id.btnVoiceSave);
        final MediaRecorder[] recorderRef = {null};
        final File[] outFileRef = {null};
        Runnable releaseRecorder = () -> {
            if (recorderRef[0] != null) {
                try {
                    recorderRef[0].stop();
                } catch (Exception ignored) {
                }
                try {
                    recorderRef[0].reset();
                } catch (Exception ignored) {
                }
                try {
                    recorderRef[0].release();
                } catch (Exception ignored) {
                }
                recorderRef[0] = null;
            }
        };
        dialog.setOnDismissListener(d -> {
            releaseRecorder.run();
            chrono.stop();
        });
        btnStart.setOnClickListener(v -> {
            try {
                releaseRecorder.run();
                File out = new File(getCacheDir(), "voice_" + System.currentTimeMillis() + ".m4a");
                outFileRef[0] = out;
                MediaRecorder mr = new MediaRecorder();
                mr.setAudioSource(MediaRecorder.AudioSource.MIC);
                mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                mr.setOutputFile(out.getAbsolutePath());
                mr.prepare();
                mr.start();
                recorderRef[0] = mr;
                tvStatus.setText(R.string.voice_status_recording);
                chrono.setVisibility(View.VISIBLE);
                chrono.setBase(SystemClock.elapsedRealtime());
                chrono.start();
                btnStop.setEnabled(true);
                btnSave.setEnabled(false);
            } catch (Exception e) {
                tvStatus.setText(R.string.voice_status_idle);
                Snackbar.make(sheet, R.string.error_generic, Snackbar.LENGTH_SHORT).show();
            }
        });
        btnStop.setOnClickListener(v -> {
            releaseRecorder.run();
            chrono.stop();
            tvStatus.setText(R.string.voice_status_idle);
            btnSave.setEnabled(outFileRef[0] != null && outFileRef[0].exists() && outFileRef[0].length() > 0);
        });
        btnSave.setOnClickListener(v -> {
            File f = outFileRef[0];
            if (f == null || !f.exists() || f.length() == 0) {
                Snackbar.make(sheet, R.string.activity_audio_required, Snackbar.LENGTH_SHORT).show();
                return;
            }
            dialog.dismiss();
            uploadAudioAndCreateActivity(FileProvider.getUriForFile(
                    this, getPackageName() + ".fileprovider", f));
        });
        dialog.show();
    }

    /** قراءة الصورة، رفعها للتخزين، ثم إنشاء مستند نشاط يشير إلى fileId. */
    private void uploadImageAndCreateActivity(@NonNull Uri imageUri) {
        progress.setVisibility(View.VISIBLE);
        io.execute(() -> {
            AppWriteLink link = new AppWriteLink(getApplicationContext());
            link.restoreSession(
                    AppwriteSessionStore.getCookie(this),
                    AppwriteSessionStore.getUserId(this),
                    AppwriteSessionStore.getEmail(this)
            );
            String uid = currentUserId != null ? currentUserId : AppwriteSessionStore.getUserId(this);
            String fileId = "";
            try {
                byte[] bytes = readAllBytesFromUri(imageUri);
                String mime = getContentResolver().getType(imageUri);
                if (mime == null) {
                    mime = "image/jpeg";
                }
                AppWriteLink.OperationResult<AppWriteLink.FileInfo> up =
                        link.uploadFile(bytes, "activity.jpg", mime, null);
                if (up.success && up.data != null) {
                    fileId = up.data.fileId;
                }
            } catch (Exception e) {
                runOnUiThread(() -> {
                    progress.setVisibility(View.GONE);
                    Snackbar.make(rvActivities, e.getMessage() != null ? e.getMessage() : getString(R.string.error_generic),
                            Snackbar.LENGTH_LONG).show();
                });
                return;
            }
            if (fileId.isEmpty()) {
                runOnUiThread(() -> {
                    progress.setVisibility(View.GONE);
                    Snackbar.make(rvActivities, R.string.error_generic, Snackbar.LENGTH_LONG).show();
                });
                return;
            }
            AppWriteLink.OperationResult<SubjectActivityEntry> res = link.createSubjectActivity(
                    uid, selectedSubjectId, SubjectActivityEntry.TYPE_IMAGE, "", "", fileId);
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                if (res.success) {
                    Snackbar.make(rvActivities, R.string.activity_saved, Snackbar.LENGTH_SHORT).show();
                    loadActivitiesForSelection();
                } else {
                    Snackbar.make(rvActivities, res.message != null ? res.message : getString(R.string.error_generic),
                            Snackbar.LENGTH_LONG).show();
                }
            });
        });
    }

    /** نفس مسار الصورة لكن MIME الافتراضي للصوت واسم ملف من المسار إن وُجد. */
    private void uploadAudioAndCreateActivity(@NonNull Uri audioUri) {
        progress.setVisibility(View.VISIBLE);
        io.execute(() -> {
            AppWriteLink link = new AppWriteLink(getApplicationContext());
            link.restoreSession(
                    AppwriteSessionStore.getCookie(this),
                    AppwriteSessionStore.getUserId(this),
                    AppwriteSessionStore.getEmail(this)
            );
            String uid = currentUserId != null ? currentUserId : AppwriteSessionStore.getUserId(this);
            String fileId = "";
            try {
                byte[] bytes = readAllBytesFromUri(audioUri);
                String mime = getContentResolver().getType(audioUri);
                if (mime == null) {
                    mime = "audio/mp4";
                }
                String fn = "voice.m4a";
                try {
                    if (audioUri.getLastPathSegment() != null) {
                        fn = audioUri.getLastPathSegment();
                    }
                } catch (Exception ignored) {
                }
                AppWriteLink.OperationResult<AppWriteLink.FileInfo> up =
                        link.uploadFile(bytes, fn, mime, null);
                if (up.success && up.data != null) {
                    fileId = up.data.fileId;
                }
            } catch (Exception e) {
                runOnUiThread(() -> {
                    progress.setVisibility(View.GONE);
                    Snackbar.make(rvActivities, e.getMessage() != null ? e.getMessage() : getString(R.string.error_generic),
                            Snackbar.LENGTH_LONG).show();
                });
                return;
            }
            if (fileId.isEmpty()) {
                runOnUiThread(() -> {
                    progress.setVisibility(View.GONE);
                    Snackbar.make(rvActivities, R.string.error_generic, Snackbar.LENGTH_LONG).show();
                });
                return;
            }
            AppWriteLink.OperationResult<SubjectActivityEntry> res = link.createSubjectActivity(
                    uid, selectedSubjectId, SubjectActivityEntry.TYPE_AUDIO, "", "", fileId);
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                if (res.success) {
                    Snackbar.make(rvActivities, R.string.activity_saved, Snackbar.LENGTH_SHORT).show();
                    loadActivitiesForSelection();
                } else {
                    Snackbar.make(rvActivities, res.message != null ? res.message : getString(R.string.error_generic),
                            Snackbar.LENGTH_LONG).show();
                }
            });
        });
    }

    /** قراءة محتوى Uri (محتوى أو ملف مؤقت) إلى بايتات للرفع. */
    private byte[] readAllBytesFromUri(Uri uri) throws Exception {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) {
                throw new Exception("openInputStream null");
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        }
    }

    /** تسجيل خروج من الخادم، مسح تجاوزات الوصف المحلية والتفضيلات، ثم شاشة دخول جديدة. */
    private void doLogout() {
        progress.setVisibility(View.VISIBLE);
        io.execute(() -> {
            AppWriteLink link = new AppWriteLink(getApplicationContext());
            link.restoreSession(
                    AppwriteSessionStore.getCookie(this),
                    AppwriteSessionStore.getUserId(this),
                    AppwriteSessionStore.getEmail(this)
            );
            link.logoutUser();
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                subjectDetailsDisplayOverride.clear();
                clearSubjectDetailsDiskCacheForCurrentUser();
                AppwriteSessionStore.clear(this);
                startActivity(new Intent(this, LoginActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                finish();
            });
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // إيقاف خيط الخلفية؛ أي مهام قيد التنفيذ لن تُحدّث واجهة بعد تدمير النشاط.
        io.shutdown();
    }
}
