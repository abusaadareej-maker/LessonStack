package com.example.myapplication;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ProgressBar;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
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

public class ProfileEditActivity extends AppCompatActivity {

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private TextInputEditText editFirstName;
    private TextInputEditText editLastName;
    private TextInputEditText editBirthDate;
    private TextInputEditText editEmail;
    private TextInputEditText editPhone;
    private ShapeableImageView editAvatar;
    private ProgressBar progress;

    private byte[] pendingAvatarBytes;
    private String pendingAvatarMime = "image/jpeg";
    private String pendingAvatarFileName = "avatar.jpg";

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
        setContentView(R.layout.activity_profile_edit);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.profileToolbar), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, 0);
            return insets;
        });

        MaterialToolbar toolbar = findViewById(R.id.profileToolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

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

        loadExisting();
    }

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

    private static byte[] readAllBytes(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) {
            b.write(buf, 0, n);
        }
        return b.toByteArray();
    }

    private void showDatePicker() {
        Long initial = parseBirthMillis(text(editBirthDate));
        MaterialDatePicker<Long> picker = MaterialDatePicker.Builder.datePicker()
                .setSelection(initial != null ? initial : MaterialDatePicker.todayInUtcMilliseconds())
                .build();
        picker.addOnPositiveButtonClickListener(selection -> {
            editBirthDate.setText(formatUtcDay(selection));
        });
        picker.show(getSupportFragmentManager(), "birth");
    }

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

    private static String formatUtcDay(long utcMillis) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.setTimeInMillis(utcMillis);
        return String.format(Locale.US, "%04d-%02d-%02d",
                c.get(Calendar.YEAR),
                c.get(Calendar.MONTH) + 1,
                c.get(Calendar.DAY_OF_MONTH));
    }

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
                editEmail.setText(p.email);
                editPhone.setText(p.phone);
                if (finalBmp != null) {
                    editAvatar.setImageBitmap(finalBmp);
                }
            });
        });
    }

    private void saveProfile() {
        String uid = AppwriteSessionStore.getUserId(this);
        if (uid.isEmpty()) {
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
            UserProfile profile = new UserProfile();
            profile.firstName = text(editFirstName);
            profile.lastName = text(editLastName);
            profile.birthDate = text(editBirthDate);
            profile.email = text(editEmail);
            profile.phone = text(editPhone);

            AppWriteLink.OperationResult<UserProfile> existing = link.fetchUserProfile(uid);
            if (existing.success && existing.data != null && existing.data.avatarFileId != null
                    && !existing.data.avatarFileId.isEmpty()) {
                profile.avatarFileId = existing.data.avatarFileId;
            }

            if (pendingAvatarBytes != null && pendingAvatarBytes.length > 0) {
                AppWriteLink.OperationResult<AppWriteLink.FileInfo> up =
                        link.uploadFile(pendingAvatarBytes, pendingAvatarFileName, pendingAvatarMime, null);
                if (up.success && up.data != null) {
                    profile.avatarFileId = up.data.fileId;
                }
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
