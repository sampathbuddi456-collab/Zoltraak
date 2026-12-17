package com.zoltraak.ai;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.Executor;

public class MainActivity extends AppCompatActivity implements BrainEngine.Listener {

    private SaveManager saveManager;
    private BrainEngine brainEngine;
    private ChatAdapter backchannelAdapter;

    private DrawerLayout drawerLayout;
    private TextView txtCircadianBadge;
    private TextView txtSaveStatus;
    private TextView txtAi1Stats;
    private TextView txtAi2Stats;
    private ImageView imgDashAi1;
    private ImageView imgDashAi2;
    private RecyclerView rvBackchannel;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat saveTimeFmt = new SimpleDateFormat("hh:mm:ss a", Locale.US);

    private final Runnable telemetryTicker = new Runnable() {
        @Override
        public void run() {
            refreshDashboardStats();
            uiHandler.postDelayed(this, 2500L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        CrashActivity.install(getApplicationContext());
        super.onCreate(savedInstanceState);

        saveManager = new SaveManager(this);
        if (!saveManager.isSetupComplete()) {
            startActivity(new Intent(this, SetupActivity.class));
            finish();
            return;
        }

        setContentView(R.layout.activity_main);

        try {
            ContextCompat.startForegroundService(this, new Intent(this, ZoltraakBrainService.class));
        } catch (Exception e) {
            CrashActivity.writeCrashToDisk("Service start warning: " + e);
            Toast.makeText(this, "Service notice: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }

        brainEngine = BrainEngine.getInstance(this);

        drawerLayout = findViewById(R.id.drawerLayout);
        txtCircadianBadge = findViewById(R.id.txtCircadianBadge);
        txtSaveStatus = findViewById(R.id.txtSaveStatus);
        txtAi1Stats = findViewById(R.id.txtAi1Stats);
        txtAi2Stats = findViewById(R.id.txtAi2Stats);
        imgDashAi1 = findViewById(R.id.imgDashAi1);
        imgDashAi2 = findViewById(R.id.imgDashAi2);
        rvBackchannel = findViewById(R.id.rvBackchannel);

        Button btnMenuDrawer = findViewById(R.id.btnMenuDrawer);
        Button btnOpenGroupChat = findViewById(R.id.btnOpenGroupChat);
        Button btnPulseBackchannel = findViewById(R.id.btnPulseBackchannel);
        Button btnOpenModelManager = findViewById(R.id.btnOpenModelManager);
        Button btnOpenPermissions = findViewById(R.id.btnOpenPermissions);
        Button btnEditProfiles = findViewById(R.id.btnEditProfiles);

        backchannelAdapter = new ChatAdapter(saveManager, new ChatAdapter.OnMessageActionListener() {
            @Override
            public void onQuoteMessage(ChatMessage msg) {
                Toast.makeText(MainActivity.this, "Private AI channel (read-only)", Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onSpeakMessage(ChatMessage msg) {
                if (brainEngine != null) {
                    brainEngine.getVoiceController().speak(msg.senderId, msg.text);
                }
            }
        });

        LinearLayoutManager lm = new LinearLayoutManager(this);
        lm.setStackFromEnd(true);
        rvBackchannel.setLayoutManager(lm);
        rvBackchannel.setAdapter(backchannelAdapter);

        btnMenuDrawer.setOnClickListener(v -> {
            if (drawerLayout != null) {
                drawerLayout.openDrawer(GravityCompat.START);
            }
        });

        btnOpenGroupChat.setOnClickListener(v -> authenticateAndOpenGroupChat());
        btnPulseBackchannel.setOnClickListener(v -> {
            if (brainEngine != null) {
                new Thread(() -> brainEngine.stepAutonomousBackchannel()).start();
            }
        });

        btnOpenModelManager.setOnClickListener(v -> {
            if (drawerLayout != null) drawerLayout.closeDrawer(GravityCompat.START);
            startActivity(new Intent(this, ModelManagerActivity.class));
        });
        btnOpenPermissions.setOnClickListener(v -> {
            if (drawerLayout != null) drawerLayout.closeDrawer(GravityCompat.START);
            startActivity(new Intent(this, PermissionManagerActivity.class));
        });
        btnEditProfiles.setOnClickListener(v -> {
            if (drawerLayout != null) drawerLayout.closeDrawer(GravityCompat.START);
            startActivity(new Intent(this, SetupActivity.class));
        });
    }

    @Override
    public void onBackPressed() {
        if (drawerLayout != null && drawerLayout.isDrawerOpen(GravityCompat.START)) {
            drawerLayout.closeDrawer(GravityCompat.START);
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (brainEngine == null) return;
        brainEngine.addListener(this);
        refreshAvatarsAndNames();
        refreshDashboardStats();
        onMessagesUpdated();
        uiHandler.postDelayed(telemetryTicker, 1500L);
    }

    @Override
    protected void onPause() {
        uiHandler.removeCallbacks(telemetryTicker);
        if (brainEngine != null) {
            brainEngine.removeListener(this);
        }
        super.onPause();
    }

    private void refreshAvatarsAndNames() {
        JSONObject cfg = saveManager.loadConfig();
        String ai1Name = cfg.optString("ai1Name", "Fern");
        String ai2Name = cfg.optString("ai2Name", "Frieren");

        AvatarHelper.bindAvatar(imgDashAi1, saveManager.getAvatarFile(true), ai1Name, Color.parseColor("#F2B8B5"));
        AvatarHelper.bindAvatar(imgDashAi2, saveManager.getAvatarFile(false), ai2Name, Color.parseColor("#A8C7FA"));
    }

    private void refreshDashboardStats() {
        if (brainEngine == null) return;
        JSONObject cfg = saveManager.loadConfig();
        String ai1Name = cfg.optString("ai1Name", "Fern");
        String ai2Name = cfg.optString("ai2Name", "Frieren");

        boolean dreaming = brainEngine.isDreamingActive();
        txtCircadianBadge.setText(dreaming ? "DREAMING (11 PM – 5 AM)" : "AWAKE & OBSERVING");
        txtCircadianBadge.setTextColor(dreaming ? Color.parseColor("#B39DDB") : Color.parseColor("#81C995"));

        AiOneMind m1 = brainEngine.getAiOne();
        AiTwoMind m2 = brainEngine.getAiTwo();

        txtAi1Stats.setText(String.format(Locale.US,
                "%s [AI 1] • Arousal %.0f%% • Mem %d • %d hops",
                ai1Name, m1.getArousal() * 100f, m1.getTotalMemories(), m1.getLastHopsCount()));

        txtAi2Stats.setText(String.format(Locale.US,
                "%s [AI 2] • Curiosity %.0f%% • Mem %d • %d hops",
                ai2Name, m2.getCuriosity() * 100f, m2.getTotalMemories(), m2.getLastHopsCount()));

        long lastSave = brainEngine.getLastSaveTimestampMs();
        String saveStr = (lastSave > 0) ? saveTimeFmt.format(new Date(lastSave)) : "Syncing...";
        txtSaveStatus.setText("Shared Knowledge: " + brainEngine.getSharedKnowledgeCount()
                + " vectors  |  Auto-Save: " + saveStr);
    }

    private void authenticateAndOpenGroupChat() {
        JSONObject cfg = saveManager.loadConfig();
        boolean useBio = cfg.optBoolean("fingerprintEnabled", false);
        BiometricManager bm = BiometricManager.from(this);
        boolean canBio = useBio && bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                == BiometricManager.BIOMETRIC_SUCCESS;

        if (canBio) {
            Executor executor = ContextCompat.getMainExecutor(this);
            BiometricPrompt prompt = new BiometricPrompt(this, executor,
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                            launchGroupChat();
                        }

                        @Override
                        public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                            showPasswordDialog();
                        }
                    });

            BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
                    .setTitle("Unlock Group Chat")
                    .setSubtitle("Verify fingerprint or use your Zoltraak password")
                    .setNegativeButtonText("Use Password")
                    .build();
            prompt.authenticate(info);
        } else {
            showPasswordDialog();
        }
    }

    private void showPasswordDialog() {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHint("Group Chat password");

        new AlertDialog.Builder(this)
                .setTitle("Locked Group Chat")
                .setMessage("Enter password (or delete lock.hash in Documents/Zoltraak_Save to reset):")
                .setView(input)
                .setPositiveButton("Unlock", (dialog, which) -> {
                    if (saveManager.verifyGroupPassword(input.getText().toString())) {
                        launchGroupChat();
                    } else {
                        Toast.makeText(this, "Incorrect password", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void launchGroupChat() {
        startActivity(new Intent(this, GroupChatActivity.class));
    }

    @Override
    public void onMessagesUpdated() {
        uiHandler.post(() -> {
            if (brainEngine == null) return;
            backchannelAdapter.submitList(brainEngine.getBackchannelMessages());
            int count = backchannelAdapter.getItemCount();
            if (count > 0) {
                rvBackchannel.scrollToPosition(count - 1);
            }
        });
    }

    @Override
    public void onStateChanged(boolean isDreaming, String statusText) {
        uiHandler.post(this::refreshDashboardStats);
    }
}
