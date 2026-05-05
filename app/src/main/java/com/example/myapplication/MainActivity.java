package com.example.myapplication;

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

public class MainActivity extends AppCompatActivity {

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private ShapeableImageView avatar;
    private TextView tvWelcome;
    private TextView tvSubtitle;
    private ProgressBar progress;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!AppwriteSessionStore.hasSession(this)) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }

        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.mainRoot), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        avatar = findViewById(R.id.avatar);
        tvWelcome = findViewById(R.id.tvWelcome);
        tvSubtitle = findViewById(R.id.tvSubtitle);
        progress = findViewById(R.id.mainProgress);
        MaterialButton btnEdit = findViewById(R.id.btnEditProfile);
        MaterialButton btnLogout = findViewById(R.id.btnLogout);

        btnEdit.setOnClickListener(v ->
                startActivity(new Intent(this, ProfileEditActivity.class)));
        btnLogout.setOnClickListener(v -> doLogout());
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadDashboard();
    }

    private void loadDashboard() {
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
            String welcome = getString(R.string.welcome);
            String name = (profile.firstName + " " + profile.lastName).trim();
            if (!name.isEmpty()) {
                welcome = welcome + "، " + profile.firstName;
            }
            StringBuilder sub = new StringBuilder();
            String mail = profile.email != null && !profile.email.isEmpty() ? profile.email : acc.email;
            if (mail != null && !mail.isEmpty()) {
                sub.append(mail);
            }
            if (profile.phone != null && !profile.phone.isEmpty()) {
                if (sub.length() > 0) {
                    sub.append("\n");
                }
                sub.append(profile.phone);
            }
            if (profile.birthDate != null && !profile.birthDate.isEmpty()) {
                if (sub.length() > 0) {
                    sub.append("\n");
                }
                sub.append(getString(R.string.birth_date)).append(": ").append(profile.birthDate);
            }
            Bitmap finalBmp = avatarBmp;
            String finalWelcome = welcome;
            String subText = sub.toString();
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                tvWelcome.setText(finalWelcome);
                tvSubtitle.setText(subText.isEmpty() ? " " : subText);
                if (finalBmp != null) {
                    avatar.setImageBitmap(finalBmp);
                } else {
                    avatar.setImageResource(R.mipmap.ic_launcher);
                }
            });
        });
    }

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
                startActivity(new Intent(this, LoginActivity.class));
                finish();
            });
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdown();
    }
}
