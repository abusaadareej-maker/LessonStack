package com.example.myapplication.ui.auth;


import com.example.myapplication.R;
import com.example.myapplication.data.AppWriteLink;
import com.example.myapplication.session.AppwriteSessionStore;
import com.example.myapplication.ui.SystemUiHelper;
import com.example.myapplication.ui.home.HomeActivity;
import android.content.Intent;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;
import android.widget.ProgressBar;

import androidx.activity.EdgeToEdge;
import androidx.constraintlayout.widget.ConstraintLayout;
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
 * تسجيل الدخول بالبريد وكلمة المرور عبر {@link AppWriteLink}؛ عند النجاح تُحفظ الجلسة في
 * {@link AppwriteSessionStore} ويُفتح {@link com.example.myapplication.ui.home.HomeActivity}.
 */
public class LoginActivity extends AppCompatActivity {

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private TextInputEditText inputEmail;
    private TextInputEditText inputPassword;
    /** يظهر أثناء انتظار رد خادم تسجيل الدخول. */
    private ProgressBar progress;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        SystemUiHelper.applyLessonStackSystemBars(this);
        setContentView(R.layout.activity_login);
        // هيدر: حشوة شريط الحالة. الجذر: حشوة سفلية للتنقل. الشعار: هامش إضافي تحت شريط الحالة حتى لا يتداخل مع الساعة.
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.loginHeader), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, 0);
            return insets;
        });
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.loginRoot), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, 0, bars.right, bars.bottom);
            return insets;
        });
        View loginBrand = findViewById(R.id.loginBrand);
        ViewCompat.setOnApplyWindowInsetsListener(loginBrand, (v, insets) -> {
            int statusTop = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top;
            int brandMargin = (int) TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, 48, getResources().getDisplayMetrics());
            ConstraintLayout.LayoutParams lp = (ConstraintLayout.LayoutParams) v.getLayoutParams();
            lp.topMargin = statusTop + brandMargin;
            v.setLayoutParams(lp);
            return insets;
        });

        inputEmail = findViewById(R.id.inputEmail);
        inputPassword = findViewById(R.id.inputPassword);
        progress = findViewById(R.id.loginProgress);
        MaterialButton btnLogin = findViewById(R.id.btnLogin);
        MaterialButton btnGoRegister = findViewById(R.id.btnGoRegister);

        btnLogin.setOnClickListener(v -> attemptLogin());
        btnGoRegister.setOnClickListener(v -> {
            startActivity(new Intent(this, RegisterActivity.class));
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        });
    }

    /**
     * التحقق من عدم فراغ الحقول، ثم استدعاء {@link AppWriteLink#loginUser} على الخيط الخلفي.
     * عند النجاح: حفظ الكوكي ومعرف المستخدم عبر {@link AppwriteSessionStore#save} والانتقال للرئيسية.
     */
    private void attemptLogin() {
        String email = text(inputEmail);
        String password = text(inputPassword);
        if (email.isEmpty() || password.isEmpty()) {
            Snackbar.make(findViewById(android.R.id.content), "أدخل البريد وكلمة المرور", Snackbar.LENGTH_LONG).show();
            return;
        }
        progress.setVisibility(View.VISIBLE);
        io.execute(() -> {
            AppWriteLink link = new AppWriteLink(getApplicationContext());
            AppWriteLink.OperationResult<AppWriteLink.UserData> res = link.loginUser(email, password);
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                if (res.success && res.data != null) {
                    AppwriteSessionStore.save(
                            this,
                            link.getSessionCookie(),
                            res.data.userId,
                            email
                    );
                    startActivity(new Intent(this, HomeActivity.class));
                    finish();
                } else {
                    String msg = res.message != null ? res.message : getString(R.string.error_generic);
                    Snackbar.make(findViewById(android.R.id.content), msg, Snackbar.LENGTH_LONG).show();
                }
            });
        });
    }

    /** نص الحقل بعد إزالة الفراغات من الطرفين. */
    private static String text(TextInputEditText e) {
        if (e.getText() == null) {
            return "";
        }
        return e.getText().toString().trim();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdown(); // إيقاف خيط تسجيل الدخول
    }
}
