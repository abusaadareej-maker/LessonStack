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

public class RegisterActivity extends AppCompatActivity {

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private TextInputEditText firstName;
    private TextInputEditText lastName;
    private TextInputEditText email;
    private TextInputEditText phone;
    private TextInputEditText password;
    private ProgressBar progress;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_register);
        View root = findViewById(android.R.id.content);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        firstName = findViewById(R.id.regFirstName);
        lastName = findViewById(R.id.regLastName);
        email = findViewById(R.id.regEmail);
        phone = findViewById(R.id.regPhone);
        password = findViewById(R.id.regPassword);
        progress = findViewById(R.id.regProgress);

        findViewById(R.id.btnRegister).setOnClickListener(v -> register());
        findViewById(R.id.btnGoLogin).setOnClickListener(v -> finish());
    }

    private void register() {
        String fn = text(firstName);
        String ln = text(lastName);
        String em = text(email);
        String ph = text(phone);
        String pw = text(password);
        if (fn.isEmpty() || ln.isEmpty() || em.isEmpty() || pw.isEmpty()) {
            Snackbar.make(findViewById(android.R.id.content), "أكمل الحقول المطلوبة", Snackbar.LENGTH_LONG).show();
            return;
        }
        String displayName = (fn + " " + ln).trim();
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
            UserProfile profile = new UserProfile();
            profile.firstName = fn;
            profile.lastName = ln;
            profile.email = em;
            profile.phone = ph;
            link.upsertUserProfile(login.data.userId, profile);
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                AppwriteSessionStore.save(this, link.getSessionCookie(), login.data.userId, em);
                startActivity(new Intent(this, MainActivity.class));
                finish();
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
