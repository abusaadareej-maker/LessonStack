package com.example.myapplication.ui.profile;


import com.example.myapplication.R;
import com.example.myapplication.data.AppWriteLink;
import com.example.myapplication.model.UserProfile;
import com.example.myapplication.session.AppwriteSessionStore;
import com.example.myapplication.ui.SystemUiHelper;
import com.example.myapplication.ui.auth.LoginActivity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.datepicker.CalendarConstraints;
import com.google.android.material.datepicker.MaterialDatePicker;
import com.google.android.material.imageview.ShapeableImageView;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;

import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * نموذج تعديل البروفايل: حقول نصية، منتقي تاريخ، واختيار صورة من المعرض مع رفعها إلى تخزين Appwrite
 * وتحديث مستند البروفايل.
 */
public class ProfileEditActivity extends AppCompatActivity {

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private TextInputEditText editFirstName;
    private TextInputEditText editLastName;
    /** يُعبأ تلقائيًا من منتقي التاريخ (نقر على الحقل أو على الحاوية). */
    private TextInputEditText editBirthDate;
    /** يُقفل للقراءة فقط — الهوية في Appwrite مرتبطة بالبريد المسجّل. */
    private TextInputEditText editEmail;
    private TextInputEditText editPhone;
    private ShapeableImageView editAvatar;
    private ProgressBar progress;

    /** صورة جديدة اختارها المستخدم ولم تُرفَع بعد؛ تُرفع عند الضغط على حفظ. */
    private byte[] pendingAvatarBytes;
    private String pendingAvatarMime = "image/jpeg";
    private String pendingAvatarFileName = "avatar.jpg";

    /** اختيار صورة من المعرض (Photo Picker) دون طلب أذونات تخزين واسعة عند الإصدارات الحديثة. */
    private final ActivityResultLauncher<PickVisualMediaRequest> pickImage =
            registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), this::onImagePicked);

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
        setContentView(R.layout.activity_profile_edit);
        // نفس منطق العرض: هيدر تحت شريط الحالة، وجذر يحترم شريط التنقل وارتفاع لوحة المفاتيح.
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.lessonstackHeader), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, 0);
            return insets;
        });
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.profileEditRoot), (v, insets) -> {
            int bottom = Math.max(
                    insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom,
                    insets.getInsets(WindowInsetsCompat.Type.ime()).bottom);
            v.setPadding(0, 0, 0, bottom);
            return insets;
        });

        View header = findViewById(R.id.lessonstackHeader);
        header.setClickable(false);
        header.setFocusable(false);
        TextView headerSubtitle = findViewById(R.id.headerSubtitle);
        headerSubtitle.setVisibility(View.VISIBLE);
        headerSubtitle.setText(getString(R.string.lessonstack_header_subtitle_edit));
        findViewById(R.id.headerOverflow).setVisibility(View.GONE);
        findViewById(R.id.headerAvatar).setVisibility(View.GONE);
        findViewById(R.id.headerBack).setVisibility(View.VISIBLE);
        findViewById(R.id.headerBack).setOnClickListener(v -> finish());

        editFirstName = findViewById(R.id.editFirstName);
        editLastName = findViewById(R.id.editLastName);
        editBirthDate = findViewById(R.id.editBirthDate);
        editEmail = findViewById(R.id.editEmail);
        editPhone = findViewById(R.id.editPhone);
        editAvatar = findViewById(R.id.editAvatar);
        progress = findViewById(R.id.profileProgress);

        findViewById(R.id.btnPickPhoto).setOnClickListener(v ->
                pickImage.launch(new PickVisualMediaRequest.Builder()
                        .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                        .build()));

        findViewById(R.id.layoutBirth).setOnClickListener(v -> showDatePicker());
        editBirthDate.setOnClickListener(v -> showDatePicker());

        findViewById(R.id.btnSaveProfile).setOnClickListener(v -> saveProfile());

        lockEmailField();
        // تعبئة الحقول من الخادم بعد تهيئة الواجهة.
        loadExisting();
    }

    /**
     * يعرض البريد المخزّن في الجلسة ويُعطّل التعديل حتى لا يُحاول المستخدم تغيير معرّف الحساب يدويًا.
     */
    private void lockEmailField() {
        String em = AppwriteSessionStore.getEmail(this);
        if (em != null && !em.isEmpty()) {
            editEmail.setText(em);
        }
        com.google.android.material.textfield.TextInputLayout layEmail = findViewById(R.id.layoutEmail);
        layEmail.setEnabled(false);
        editEmail.setEnabled(false);
        editEmail.setFocusable(false);
        editEmail.setClickable(false);
        editEmail.setLongClickable(false);
        editEmail.setCursorVisible(false);
    }

    /**
     * يقرأ بايتات الصورة على خيط الخلفية، يحدد الامتداد من MIME، ويحدّث المعاينة والمتغيرات المعلقة للرفع لاحقًا.
     */
    private void onImagePicked(@Nullable Uri uri) {
        if (uri == null) {
            return;
        }
        io.execute(() -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) {
                    return;
                }
                byte[] all = readAllBytes(in);
                String mimeRaw = getContentResolver().getType(uri);
                final String mimeFinal = (mimeRaw == null || mimeRaw.isEmpty()) ? "image/jpeg" : mimeRaw;
                final String extFinal = mimeFinal.contains("png") ? "png" : "jpg";
                Bitmap bmp = BitmapFactory.decodeByteArray(all, 0, all.length);
                final Bitmap bmpFinal = bmp;
                runOnUiThread(() -> {
                    pendingAvatarBytes = all;
                    pendingAvatarMime = mimeFinal;
                    pendingAvatarFileName = "avatar." + extFinal;
                    if (bmpFinal != null) {
                        editAvatar.setImageBitmap(bmpFinal);
                    }
                });
            } catch (Exception ignored) {
            }
        });
    }

    /** قراءة تيار بالكامل إلى مصفوفة بايت (بديل بسيط لـ InputStream.readAllBytes على إصدارات أقدم). */
    private static byte[] readAllBytes(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) {
            b.write(buf, 0, n);
        }
        return b.toByteArray();
    }

    /**
     * منتقي تاريخ Material مع حدود عمر معقولة (٦–١٢٠ سنة) لتقليل إدخال تواريخ خاطئة.
     */
    private void showDatePicker() {
        long minMs = minBirthSelectableUtcMillis();
        long maxMs = maxBirthSelectableUtcMillis();
        Long initial = parseBirthMillis(text(editBirthDate));
        if (initial == null || initial < minMs || initial > maxMs) {
            initial = maxMs;
        }
        CalendarConstraints constraints = new CalendarConstraints.Builder()
                .setStart(minMs)
                .setEnd(maxMs)
                .build();
        MaterialDatePicker<Long> picker = MaterialDatePicker.Builder.datePicker()
                .setCalendarConstraints(constraints)
                .setSelection(initial)
                .build();
        picker.addOnPositiveButtonClickListener(selection -> {
            editBirthDate.setText(formatUtcDay(selection));
        });
        picker.show(getSupportFragmentManager(), "birth");
    }

    /** أقدم تاريخ ميلاد مسموح (UTC منتصف الليل): حوالي ١٢٠ سنة. */
    private static long minBirthSelectableUtcMillis() {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.YEAR, -120);
        return c.getTimeInMillis();
    }

    /** أحدث تاريخ ميلاد مسموح: من يبلغ ٦ سنوات اليوم (UTC). */
    private static long maxBirthSelectableUtcMillis() {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.YEAR, -6);
        return c.getTimeInMillis();
    }

    private static long todayStartUtcMillis() {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    /**
     * يتحقق أن التاريخ ضمن النطاق المسموح وأنه ليس في المستقبل (منتصف ليل UTC).
     */
    private boolean isBirthDateValid(String ymd) {
        Long m = parseBirthMillis(ymd);
        if (m == null) {
            return false;
        }
        long minMs = minBirthSelectableUtcMillis();
        long maxMs = maxBirthSelectableUtcMillis();
        long todayStart = todayStartUtcMillis();
        if (m > todayStart) {
            return false;
        }
        if (m > maxMs) {
            return false;
        }
        return m >= minMs;
    }

    /** يحوّل الأرقام العربية/الفارسية إلى أرقام لاتينية فقط. */
    private static String normalizeWesternDigits(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= '0' && ch <= '9') {
                sb.append(ch);
            } else if (ch >= '\u0660' && ch <= '\u0669') {
                sb.append((char) ('0' + (ch - '\u0660')));
            } else if (ch >= '\u06F0' && ch <= '\u06F9') {
                sb.append((char) ('0' + (ch - '\u06F0')));
            }
        }
        return sb.toString();
    }

    /**
     * @return رسالة خطأ للمستخدم أو {@code null} إن كان النموذج صالحًا.
     */
    @Nullable
    private String validateProfileForm() {
        if (text(editFirstName).isEmpty() || text(editLastName).isEmpty()) {
            return getString(R.string.profile_error_names);
        }
        String birth = text(editBirthDate);
        if (birth.isEmpty()) {
            return getString(R.string.profile_error_birth_required);
        }
        if (!isBirthDateValid(birth)) {
            return getString(R.string.profile_error_birth_rules);
        }
        String phoneNorm = normalizeWesternDigits(text(editPhone));
        if (!phoneNorm.matches("^05\\d{8}$")) {
            return getString(R.string.profile_error_phone);
        }
        return null;
    }

    /** يحلّل أول ١٠ أحرف كـ yyyy-MM-dd بتوقيت UTC. */
    private static Long parseBirthMillis(String ymd) {
        if (ymd == null || ymd.length() < 10) {
            return null;
        }
        try {
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
            return sdf.parse(ymd.substring(0, 10)).getTime();
        } catch (Exception e) {
            return null;
        }
    }

    /** يحوّل millis في UTC إلى سلسلة yyyy-MM-dd للحقل النصي. */
    private static String formatUtcDay(long utcMillis) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.setTimeInMillis(utcMillis);
        return String.format(Locale.US, "%04d-%02d-%02d",
                c.get(Calendar.YEAR),
                c.get(Calendar.MONTH) + 1,
                c.get(Calendar.DAY_OF_MONTH));
    }

    /**
     * يجلب المستند الحالي، يطبّق قيمًا افتراضية من الحساب إن طلبها {@link AppWriteLink}،
     * ويحمّل الصورة الرمزية إن وُجدت.
     */
    private void loadExisting() {
        progress.setVisibility(View.VISIBLE);
        io.execute(() -> {
            AppWriteLink link = new AppWriteLink(getApplicationContext());
            link.restoreSession(
                    AppwriteSessionStore.getCookie(this),
                    AppwriteSessionStore.getUserId(this),
                    AppwriteSessionStore.getEmail(this)
            );
            String uid = AppwriteSessionStore.getUserId(this);
            AppWriteLink.OperationResult<UserProfile> res = link.fetchUserProfile(uid);
            UserProfile p = res.success && res.data != null ? res.data : new UserProfile();
            link.applyAccountDefaultsToProfileIfMissing(p);
            Bitmap bmp = null;
            if (p.avatarFileId != null && !p.avatarFileId.isEmpty()) {
                AppWriteLink.OperationResult<byte[]> dl = link.downloadStorageFile(p.avatarFileId);
                if (dl.success && dl.data != null) {
                    bmp = BitmapFactory.decodeByteArray(dl.data, 0, dl.data.length);
                }
            }
            Bitmap finalBmp = bmp;
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                editFirstName.setText(p.firstName);
                editLastName.setText(p.lastName);
                editBirthDate.setText(p.birthDate);
                editPhone.setText(p.phone);
                lockEmailField();
                if (finalBmp != null) {
                    editAvatar.setImageBitmap(finalBmp);
                }
            });
        });
    }

    /**
     * يتحقق محليًا، يبني {@link UserProfile}، يرفع الصورة المعلقة إن وُجدت، يكمّل {@code imageUrl} إن فرضه المخطط،
     * ثم يستدعي upsert للمستند. عند النجاح يُغلق النشاط ليعود المستخدم لشاشة العرض.
     */
    private void saveProfile() {
        String err = validateProfileForm();
        if (err != null) {
            Snackbar.make(findViewById(android.R.id.content), err, Snackbar.LENGTH_LONG).show();
            return;
        }
        String phoneNorm = normalizeWesternDigits(text(editPhone));
        editPhone.setText(phoneNorm);

        String uid = AppwriteSessionStore.getUserId(this);
        if (uid.isEmpty()) {
            return;
        }
        final String firstName = text(editFirstName);
        final String lastName = text(editLastName);
        final String birthDate = text(editBirthDate);
        final String emailFromSession = AppwriteSessionStore.getEmail(this);
        final String phoneFinal = phoneNorm;
        progress.setVisibility(View.VISIBLE);
        io.execute(() -> {
            AppWriteLink link = new AppWriteLink(getApplicationContext());
            link.restoreSession(
                    AppwriteSessionStore.getCookie(this),
                    AppwriteSessionStore.getUserId(this),
                    AppwriteSessionStore.getEmail(this)
            );
            UserProfile profile = new UserProfile();
            profile.firstName = firstName;
            profile.lastName = lastName;
            profile.birthDate = birthDate;
            profile.email = emailFromSession != null ? emailFromSession : "";
            profile.phone = phoneFinal;

            AppWriteLink.OperationResult<UserProfile> existing = link.fetchUserProfile(uid);
            if (existing.success && existing.data != null) {
                UserProfile ex = existing.data;
                if (ex.avatarFileId != null && !ex.avatarFileId.isEmpty()) {
                    profile.avatarFileId = ex.avatarFileId;
                }
                if (ex.age != 0) {
                    profile.age = ex.age;
                }
                if (ex.imageUrl != null && !ex.imageUrl.trim().isEmpty()) {
                    profile.imageUrl = ex.imageUrl.trim();
                }
            }

            if (pendingAvatarBytes != null && pendingAvatarBytes.length > 0) {
                AppWriteLink.OperationResult<AppWriteLink.FileInfo> up =
                        link.uploadFile(pendingAvatarBytes, pendingAvatarFileName, pendingAvatarMime, null);
                if (up.success && up.data != null) {
                    profile.avatarFileId = up.data.fileId;
                    if (up.data.fileUrl != null && !up.data.fileUrl.trim().isEmpty()) {
                        profile.imageUrl = up.data.fileUrl.trim();
                    }
                }
            }

            if (profile.imageUrl.isEmpty() && profile.avatarFileId != null && !profile.avatarFileId.isEmpty()) {
                profile.imageUrl = link.storageFileDownloadUrl(profile.avatarFileId);
            }
            /* مخطط std يفرض imageUrl حتى بلا صورة؛ رابط ثابت صالح كقيمة مؤقتة إن لزم */
            if (profile.imageUrl.isEmpty()) {
                profile.imageUrl = "https://placehold.co/1x1/cccccc/cccccc.png";
            }

            AppWriteLink.OperationResult<UserProfile> saved = link.upsertUserProfile(uid, profile);
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                if (saved.success) {
                    finish();
                } else {
                    String msg = saved.message != null ? saved.message : getString(R.string.error_generic);
                    Snackbar.make(findViewById(android.R.id.content), msg, Snackbar.LENGTH_LONG).show();
                }
            });
        });
    }

    /** نص الحقل بعد trim؛ فارغ إن كان null. */
    private static String text(TextInputEditText e) {
        if (e.getText() == null) {
            return "";
        }
        return e.getText().toString().trim();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // إيقاف خيط الشبكة عند مغادرة الشاشة.
        io.shutdown();
    }
}
