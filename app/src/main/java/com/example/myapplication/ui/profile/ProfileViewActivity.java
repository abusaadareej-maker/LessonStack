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
import android.os.Bundle;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.imageview.ShapeableImageView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * <p>قراءة-only لبيانات {@link UserProfile} المرتبطة بالمستخدم الحالي: الاسم، البريد، الهاتف، تاريخ الميلاد، والصورة.</p>
 * <p>الصورة تُحمَّل من التخزين إن وُجد {@code avatarFileId}. زر التعديل يفتح {@link ProfileEditActivity}.</p>
 */
public class ProfileViewActivity extends AppCompatActivity {

    /** تنفيذ طلبات الشبكة خارج الخيط الرئيسي حتى لا تتجمّد الواجهة أثناء جلب البروفايل أو تسجيل الخروج. */
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    /** صورة المستخدم؛ إما من التخزين أو أيقونة التطبيق الافتراضية. */
    private ShapeableImageView viewAvatar;
    private TextView tvFullName;
    private TextView tvEmail;
    /** يُخفى إذا لم يُدخل المستخدم رقمًا في البروفايل. */
    private TextView tvPhone;
    /** يُخفى إذا لم يُحدَّد تاريخ ميلاد. */
    private TextView tvBirth;
    /** يظهر أثناء أي عملية شبكة (تحميل بيانات أو خروج). */
    private ProgressBar progress;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // بدون جلسة لا معنى لعرض البروفايل — نعيد المستخدم لشاشة الدخول.
        if (!AppwriteSessionStore.hasSession(this)) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        EdgeToEdge.enable(this);
        SystemUiHelper.applyLessonStackSystemBars(this);
        setContentView(R.layout.activity_profile_view);
        // هيدر: حشوة علوية تتبع شريط الحالة؛ الجذر: حشوة سفلية للتنقل وللوحة المفاتيح حتى لا يُغطى المحتوى.
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.lessonstackHeader), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, 0);
            return insets;
        });
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.profileViewRoot), (v, insets) -> {
            int bottom = Math.max(
                    insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom,
                    insets.getInsets(WindowInsetsCompat.Type.ime()).bottom);
            v.setPadding(0, 0, 0, bottom);
            return insets;
        });

        // تخصيص الهيدر المشترك: زر رجوع فقط، بدون قائمة overflow أو صورة صغيرة في الشريط (الصورة الكبيرة في المحتوى).
        View header = findViewById(R.id.lessonstackHeader);
        header.setClickable(false);
        header.setFocusable(false);
        findViewById(R.id.headerBack).setVisibility(View.VISIBLE);
        findViewById(R.id.headerBack).setOnClickListener(v -> finish());
        findViewById(R.id.headerOverflow).setVisibility(View.GONE);
        findViewById(R.id.headerAvatar).setVisibility(View.GONE);
        TextView headerSubtitle = findViewById(R.id.headerSubtitle);
        headerSubtitle.setVisibility(View.VISIBLE);
        headerSubtitle.setText(R.string.lessonstack_header_subtitle_view);

        viewAvatar = findViewById(R.id.viewAvatar);
        tvFullName = findViewById(R.id.tvViewFullName);
        tvEmail = findViewById(R.id.tvViewEmail);
        tvPhone = findViewById(R.id.tvViewPhone);
        tvBirth = findViewById(R.id.tvViewBirth);
        progress = findViewById(R.id.profileViewProgress);

        findViewById(R.id.btnEditFromView).setOnClickListener(v ->
                startActivity(new Intent(this, ProfileEditActivity.class)));
        findViewById(R.id.btnLogoutFromView).setOnClickListener(v -> doLogout());
    }

    @Override
    protected void onResume() {
        super.onResume();
        // بعد العودة من شاشة التعديل نعيد تحميل البيانات لعرض أي تغيير.
        loadProfile();
    }

    /**
     * يتحقق من صلاحية الجلسة، يجلب مستند البروفايل من Appwrite، ويحمّل الصورة إن وُجد {@code avatarFileId}.
     * البريد في العرض يأتي من البروفايل أو من بيانات الحساب كاحتياط. النصوص الفارغة تُخفى أو تُستبدل بعناصر نائبة.
     */
    private void loadProfile() {
        progress.setVisibility(View.VISIBLE);
        io.execute(() -> {
            AppWriteLink link = new AppWriteLink(getApplicationContext());
            // إعادة حقن الكوكي في الكائن قبل أي استدعاء يتطلب مستخدمًا مسجّلًا.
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
            // جلب حقول البروفايل المخصّصة (الاسم، الهاتف، الميلاد، إلخ) من مجموعة user_profiles.
            AppWriteLink.OperationResult<UserProfile> profRes =
                    link.fetchUserProfile(acc.userId);
            UserProfile profile = profRes.success && profRes.data != null ? profRes.data : new UserProfile();
            Bitmap avatarBmp = null;
            if (profile.avatarFileId != null && !profile.avatarFileId.isEmpty()) {
                AppWriteLink.OperationResult<byte[]> dl = link.downloadStorageFile(profile.avatarFileId);
                if (dl.success && dl.data != null && dl.data.length > 0) {
                    avatarBmp = BitmapFactory.decodeByteArray(dl.data, 0, dl.data.length);
                }
            }
            // الاسم المعروض: دمج الاسم الأول والأخير؛ إن كانا فارغين نعرض نصًا توضيحيًا من الموارد.
            String nameLine = (profile.firstName + " " + profile.lastName).trim();
            final String displayName = nameLine.isEmpty()
                    ? getString(R.string.profile_name_placeholder)
                    : nameLine;
            final String mail = profile.email != null && !profile.email.isEmpty() ? profile.email : acc.email;
            final String phone = profile.phone != null ? profile.phone : "";
            final String birth = profile.birthDate != null ? profile.birthDate : "";
            final Bitmap finalBmp = avatarBmp;
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                tvFullName.setText(displayName);
                tvEmail.setText(mail != null && !mail.isEmpty() ? mail : "—");
                if (phone.isEmpty()) {
                    tvPhone.setVisibility(View.GONE);
                } else {
                    tvPhone.setVisibility(View.VISIBLE);
                    tvPhone.setText(phone);
                }
                if (birth.isEmpty()) {
                    tvBirth.setVisibility(View.GONE);
                } else {
                    tvBirth.setVisibility(View.VISIBLE);
                    tvBirth.setText(getString(R.string.birth_date) + ": " + birth);
                }
                if (finalBmp != null) {
                    viewAvatar.setImageBitmap(finalBmp);
                } else {
                    viewAvatar.setImageResource(R.mipmap.ic_launcher);
                }
            });
        });
    }

    /**
     * يستدعي واجهة تسجيل الخروج في Appwrite (إن وُجدت)، يمسح التفضيلات المحلية،
     * ويفتح شاشة الدخول مع مسح مكدس الأنشطة حتى لا يعود للخلف إلى شاشة محمية.
     */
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
        // منع تسرّب الخيط عند إغلاق النشاط؛ المهام الجارية تُرفض بأمان.
        io.shutdown();
    }
}
