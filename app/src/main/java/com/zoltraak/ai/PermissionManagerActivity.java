package com.zoltraak.ai;

import android.Manifest;
import android.app.AlarmManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.PowerManager;
import android.provider.Settings;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

/**
 * v0.2 Android Permission Manager:
 * Displays live status and one-tap grant actions for Storage, Notifications,
 * Unrestricted Battery, Exact Circadian Alarms, Media Access, and App Info.
 */
public class PermissionManagerActivity extends AppCompatActivity {

    private TextView txtSummaryBanner;
    private TextView txtStatusStorage;
    private TextView txtStatusNotifications;
    private TextView txtStatusBattery;
    private TextView txtStatusAlarms;
    private TextView txtStatusMedia;

    private final ActivityResultLauncher<String[]> runtimePermLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),
                    result -> refreshAllStatuses());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_permission_manager);

        txtSummaryBanner = findViewById(R.id.txtPermSummaryBanner);
        txtStatusStorage = findViewById(R.id.txtStatusStorage);
        txtStatusNotifications = findViewById(R.id.txtStatusNotifications);
        txtStatusBattery = findViewById(R.id.txtStatusBattery);
        txtStatusAlarms = findViewById(R.id.txtStatusAlarms);
        txtStatusMedia = findViewById(R.id.txtStatusMedia);

        ImageButton btnBack = findViewById(R.id.btnPermBack);
        Button btnFixStorage = findViewById(R.id.btnFixStorage);
        Button btnFixNotifications = findViewById(R.id.btnFixNotifications);
        Button btnFixBattery = findViewById(R.id.btnFixBattery);
        Button btnFixAlarms = findViewById(R.id.btnFixAlarms);
        Button btnFixMedia = findViewById(R.id.btnFixMedia);
        Button btnOpenAppInfo = findViewById(R.id.btnOpenAppInfo);

        btnBack.setOnClickListener(v -> finish());
        btnFixStorage.setOnClickListener(v -> requestStorageAccess());
        btnFixNotifications.setOnClickListener(v -> requestNotificationsAndMedia());
        btnFixBattery.setOnClickListener(v -> requestBatteryExemption());
        btnFixAlarms.setOnClickListener(v -> requestExactAlarms());
        btnFixMedia.setOnClickListener(v -> requestNotificationsAndMedia());
        btnOpenAppInfo.setOnClickListener(v -> openAppDetailsSettings());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshAllStatuses();
    }

    private void refreshAllStatuses() {
        boolean storageOk = hasAllFilesAccess();
        boolean notifOk = hasNotificationAccess();
        boolean batteryOk = hasBatteryExemption();
        boolean alarmOk = hasExactAlarmAccess();
        boolean mediaOk = hasMediaAccess();

        applyBadge(txtStatusStorage, storageOk);
        applyBadge(txtStatusNotifications, notifOk);
        applyBadge(txtStatusBattery, batteryOk);
        applyBadge(txtStatusAlarms, alarmOk);
        applyBadge(txtStatusMedia, mediaOk);

        int granted = (storageOk ? 1 : 0) + (notifOk ? 1 : 0) + (batteryOk ? 1 : 0)
                + (alarmOk ? 1 : 0) + (mediaOk ? 1 : 0);

        if (granted == 5) {
            txtSummaryBanner.setText("All 5 Core Permissions Active — Zoltraak Ready");
            txtSummaryBanner.setTextColor(Color.parseColor("#00A884"));
        } else {
            txtSummaryBanner.setText(granted + " of 5 Permissions Granted — Tap Fix below");
            txtSummaryBanner.setTextColor(Color.parseColor("#FF7043"));
        }
    }

    private void applyBadge(TextView view, boolean ok) {
        view.setText(ok ? "GRANTED" : "MISSING");
        view.setTextColor(ok ? Color.parseColor("#00A884") : Color.parseColor("#FF7043"));
    }

    private boolean hasAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager();
        }
        return ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasNotificationAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    private boolean hasBatteryExemption() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private boolean hasExactAlarmAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
            return am != null && am.canScheduleExactAlarms();
        }
        return true;
    }

    private boolean hasMediaAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestStorageAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            }
        } else {
            Toast.makeText(this, "All Files Access already granted", Toast.LENGTH_SHORT).show();
        }
    }

    private void requestNotificationsAndMedia() {
        List<String> needed = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (!hasNotificationAccess()) needed.add(Manifest.permission.POST_NOTIFICATIONS);
            if (!hasMediaAccess()) needed.add(Manifest.permission.READ_MEDIA_IMAGES);
        } else if (!hasMediaAccess()) {
            needed.add(Manifest.permission.READ_EXTERNAL_STORAGE);
        }

        if (!needed.isEmpty()) {
            runtimePermLauncher.launch(needed.toArray(new String[0]));
        } else {
            openAppDetailsSettings();
        }
    }

    private void requestBatteryExemption() {
        if (!hasBatteryExemption()) {
            try {
                Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            } catch (Exception e) {
                openAppDetailsSettings();
            }
        } else {
            Toast.makeText(this, "Battery optimization already disabled", Toast.LENGTH_SHORT).show();
        }
    }

    private void requestExactAlarms() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hasExactAlarmAccess()) {
            try {
                Intent intent = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            } catch (Exception e) {
                openAppDetailsSettings();
            }
        } else {
            Toast.makeText(this, "Exact circadian alarms already allowed", Toast.LENGTH_SHORT).show();
        }
    }

    private void openAppDetailsSettings() {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.parse("package:" + getPackageName()));
        startActivity(intent);
    }
}
