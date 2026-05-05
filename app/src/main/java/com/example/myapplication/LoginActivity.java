package com.example.myapplication;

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

public class LoginActivity extends AppCompatActivity {

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private TextInputEditText inputEmail;
    private TextInputEditText inputPassword;
    private ProgressBar progress;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_login);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.loginHeader), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, 0);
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
                    startActivity(new Intent(this, MainActivity.class));
                    finish();
                } else {
                    String msg = res.message != null ? res.message : getString(R.string.error_generic);
                    Snackbar.make(findViewById(android.R.id.content), msg, Snackbar.LENGTH_LONG).show();
                }
            });
        });
    }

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
