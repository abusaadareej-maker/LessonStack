package com.example.myapplication.ui.auth;


import com.example.myapplication.R;
import com.example.myapplication.data.AppWriteLink;
import com.example.myapplication.session.AppwriteSessionStore;
import com.example.myapplication.ui.SystemUiHelper;
import com.example.myapplication.ui.home.HomeActivity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ProgressBar;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * إنشاء حساب جديد في Appwrite ثم تسجيل الدخول التلقائي وحفظ الجلسة؛ الانتقال إلى الشاشة الرئيسية عند النجاح.
 */
public class RegisterActivity extends AppCompatActivity {

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private TextInputEditText email;
    private TextInputEditText password;
    private ProgressBar progress;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        SystemUiHelper.applyLessonStackSystemBars(this);
        setContentView(R.layout.activity_register);
        // التمرير: حشوة سفلية = الأكبر بين شريط التنقل ولوحة المفاتيح حتى يبقى زر التسجيل ظاهرًا.
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.registerScroll), (v, insets) -> {
            int bottom = Math.max(
                    insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom,
                    insets.getInsets(WindowInsetsCompat.Type.ime()).bottom);
            v.setPadding(0, 0, 0, bottom);
            return insets;
        });
        // الهيدر العلوي: حشوة = شريط الحالة فقط.
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.registerTopHeader), (v, insets) -> {
            int top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top;
            v.setPadding(0, top, 0, 0);
            return insets;
        });

        email = findViewById(R.id.regEmail);
        password = findViewById(R.id.regPassword);
        progress = findViewById(R.id.regProgress);

        findViewById(R.id.btnRegister).setOnClickListener(v -> register());
        findViewById(R.id.btnGoLogin).setOnClickListener(v -> finish());
    }

    /**
     * إنشاء حساب ثم تسجيل دخول فوري بنفس البيانات؛ الجلسة تُحفظ مثل {@link LoginActivity}.
     * مستند البروفايل في قاعدة البيانات يُؤجَّل حتى أول حفظ من {@link com.example.myapplication.ui.profile.ProfileEditActivity}.
     */
    private void register() {
        String em = text(email);
        String pw = text(password);
        if (em.isEmpty() || pw.isEmpty()) {
            Snackbar.make(findViewById(android.R.id.content), "أدخل البريد وكلمة المرور", Snackbar.LENGTH_LONG).show();
            return;
        }
        String displayName = displayNameFromEmail(em);
        progress.setVisibility(View.VISIBLE);
        io.execute(() -> {
            AppWriteLink link = new AppWriteLink(getApplicationContext());
            AppWriteLink.OperationResult<AppWriteLink.UserData> created = link.createAccountWithEmail(em, pw, displayName);
            if (!created.success) {
                runOnUiThread(() -> {
                    progress.setVisibility(View.GONE);
                    Snackbar.make(findViewById(android.R.id.content),
                            created.message != null ? created.message : getString(R.string.error_generic),
                            Snackbar.LENGTH_LONG).show();
                });
                return;
            }
            AppWriteLink.OperationResult<AppWriteLink.UserData> login = link.loginUser(em, pw);
            if (!login.success || login.data == null) {
                runOnUiThread(() -> {
                    progress.setVisibility(View.GONE);
                    String msg = login.message != null ? login.message : getString(R.string.error_generic);
                    Snackbar.make(findViewById(android.R.id.content), msg, Snackbar.LENGTH_LONG).show();
                });
                return;
            }
            // لا نُنشئ مستند البروفايل هنا؛ يُنشأ عند أول «حفظ» من شاشة التعديل لتجنب أخطاء المخطط دون تسجيل في Logcat.
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                AppwriteSessionStore.save(this, link.getSessionCookie(), login.data.userId, em);
                startActivity(new Intent(this, HomeActivity.class));
                finish();
            });
        });
    }

    /** اسم عرض بسيط لـ Appwrite (حقل name) مأخوذ من جزء البريد قبل @. */
    private static String displayNameFromEmail(String email) {
        if (email == null) {
            return "";
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return email.trim();
        }
        return email.substring(0, at).trim();
    }

    /** نص الحقل بعد trim (نفس منطق شاشة الدخول). */
    private static String text(TextInputEditText e) {
        if (e.getText() == null) {
            return "";
        }
        return e.getText().toString().trim();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdown();
    }
}
