package com.zoltraak.ai;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import org.json.JSONObject;

/**
 * First-launch onboarding & profile customization screen:
 * - Sets user display name, AI 1 & AI 2 custom names, and gallery avatars
 * - Configures the Group Chat password (saved as lock.hash in Zoltraak_Save)
 * - Requests All Files Access, Notifications, and Battery Optimization exemption
 */
public class SetupActivity extends AppCompatActivity {

    private SaveManager saveManager;
    private EditText edtUserName;
    private EditText edtAi1Name;
    private EditText edtAi2Name;
    private EditText edtPassword;
    private CheckBox chkFingerprint;
    private ImageView imgSetupAi1;
    private ImageView imgSetupAi2;
    private TextView txtStorageStatus;

    private final ActivityResultLauncher<String> pickAi1AvatarLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null && saveManager.saveAvatarFromUri(uri, true)) {
                    refreshAvatars();
                    Toast.makeText(this, "AI 1 avatar updated", Toast.LENGTH_SHORT).show();
                }
            });

    private final ActivityResultLauncher<String> pickAi2AvatarLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null && saveManager.saveAvatarFromUri(uri, false)) {
                    refreshAvatars();
                    Toast.makeText(this, "AI 2 avatar updated", Toast.LENGTH_SHORT).show();
                }
            });

    private final ActivityResultLauncher<String[]> runtimePermLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {});

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_setup);

        saveManager = new SaveManager(this);

        edtUserName = findViewById(R.id.edtUserName);
        edtAi1Name = findViewById(R.id.edtAi1Name);
        edtAi2Name = findViewById(R.id.edtAi2Name);
        edtPassword = findViewById(R.id.edtPassword);
        chkFingerprint = findViewById(R.id.chkFingerprint);
        imgSetupAi1 = findViewById(R.id.imgSetupAi1);
        imgSetupAi2 = findViewById(R.id.imgSetupAi2);
        txtStorageStatus = findViewById(R.id.txtStorageStatus);

        Button btnPickAi1 = findViewById(R.id.btnPickAi1);
        Button btnPickAi2 = findViewById(R.id.btnPickAi2);
        Button btnGrantStorage = findViewById(R.id.btnGrantStorage);
        Button btnGrantBattery = findViewById(R.id.btnGrantBattery);
        Button btnCompleteSetup = findViewById(R.id.btnCompleteSetup);

        JSONObject existing = saveManager.loadConfig();
        edtUserName.setText(existing.optString("userName", "Traveler"));
        edtAi1Name.setText(existing.optString("ai1Name", "Fern"));
        edtAi2Name.setText(existing.optString("ai2Name", "Frieren"));
        chkFingerprint.setChecked(existing.optBoolean("fingerprintEnabled", false));

        btnPickAi1.setOnClickListener(v -> pickAi1AvatarLauncher.launch("image/*"));
        btnPickAi2.setOnClickListener(v -> pickAi2AvatarLauncher.launch("image/*"));
        btnGrantStorage.setOnClickListener(v -> requestAllFilesAccess());
        btnGrantBattery.setOnClickListener(v -> requestBatteryExemption());
        btnCompleteSetup.setOnClickListener(v -> saveAndLaunch());

        requestBasicPermissions();
        refreshAvatars();
        updatePermissionStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updatePermissionStatus();
    }

    private void refreshAvatars() {
        String a1 = edtAi1Name.getText().toString().trim();
        String a2 = edtAi2Name.getText().toString().trim();
        AvatarHelper.bindAvatar(
                imgSetupAi1,
                saveManager.getAvatarFile(true),
                a1.isEmpty() ? "Fern" : a1,
                Color.parseColor("#FF7043")
        );
        AvatarHelper.bindAvatar(
                imgSetupAi2,
                saveManager.getAvatarFile(false),
                a2.isEmpty() ? "Frieren" : a2,
                Color.parseColor("#53BDEB")
        );
    }

    private void updatePermissionStatus() {
        boolean storageOk = SaveManager.hasAllFilesAccess();
        String pathNote = storageOk
                ? "All Files Access: GRANTED (Documents/Zoltraak_Save)"
                : "All Files Access: Tap above to store saves in Documents/Zoltraak_Save";
        txtStorageStatus.setText(pathNote);
    }

    private void requestBasicPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                runtimePermLauncher.launch(new String[]{
                        Manifest.permission.POST_NOTIFICATIONS,
                        Manifest.permission.READ_MEDIA_IMAGES
                });
            }
        }
    }

    private void requestAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !SaveManager.hasAllFilesAccess()) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            }
        } else {
            Toast.makeText(this, "All Files Access already active", Toast.LENGTH_SHORT).show();
        }
    }

    private void requestBatteryExemption() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isIgnoringBatteryOptimizations(getPackageName())) {
                Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            } else {
                Toast.makeText(this, "Background power unrestricted", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception ignored) {}
    }

    private void saveAndLaunch() {
        String pass = edtPassword.getText().toString().trim();
        if (pass.length() < 4 && !saveManager.getLockFile().exists()) {
            edtPassword.setError("Enter at least 4 characters");
            return;
        }
        try {
            if (!pass.isEmpty()) {
                saveManager.saveGroupPassword(pass);
            }
            saveManager.saveConfig(
                    edtUserName.getText().toString(),
                    edtAi1Name.getText().toString(),
                    edtAi2Name.getText().toString(),
                    chkFingerprint.isChecked()
            );
            ContextCompat.startForegroundService(this, new Intent(this, ZoltraakBrainService.class));
            startActivity(new Intent(this, MainActivity.class));
            finish();
        } catch (Exception e) {
            Toast.makeText(this, "Save failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
