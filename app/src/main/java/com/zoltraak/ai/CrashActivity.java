package com.zoltraak.ai;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Environment;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Global uncaught exception handler & crash viewer.
 * Prevents silent app exits and writes stacktraces to Documents/Zoltraak_Save/crash_log.txt.
 */
public class CrashActivity extends AppCompatActivity {

    public static final String EXTRA_TRACE = "extra_trace";

    public static void install(final Context appContext) {
        final Thread.UncaughtExceptionHandler defaultHandler =
                Thread.getDefaultUncaughtExceptionHandler();

        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            StringWriter sw = new StringWriter();
            throwable.printStackTrace(new PrintWriter(sw));
            String trace = "Thread: " + thread.getName() + "\n" + sw.toString();

            writeCrashToDisk(trace);

            try {
                Intent intent = new Intent(appContext, CrashActivity.class);
                intent.putExtra(EXTRA_TRACE, trace);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                appContext.startActivity(intent);
            } catch (Exception ignored) {
                if (defaultHandler != null) {
                    defaultHandler.uncaughtException(thread, throwable);
                }
            }

            android.os.Process.killProcess(android.os.Process.myPid());
            System.exit(10);
        });
    }

    public static void writeCrashToDisk(String trace) {
        try {
            File docs = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS);
            File saveDir = new File(docs, "Zoltraak_Save");
            if (!saveDir.exists()) saveDir.mkdirs();

            File logFile = new File(saveDir, "crash_log.txt");
            try (FileWriter fw = new FileWriter(logFile, true)) {
                String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
                fw.write("=== CRASH @ " + stamp + " ===\n" + trace + "\n\n");
            }
        } catch (Exception ignored) {}
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        String trace = getIntent().getStringExtra(EXTRA_TRACE);
        if (trace == null) trace = "No stacktrace captured.";

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0B141A"));
        root.setPadding(32, 48, 32, 32);

        TextView title = new TextView(this);
        title.setText("Zoltraak Diagnostic Crash Report");
        title.setTextColor(Color.parseColor("#FF7043"));
        title.setTextSize(18f);
        root.addView(title);

        final String finalTrace = trace;
        Button btnCopy = new Button(this);
        btnCopy.setText("Copy Error Log");
        btnCopy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Zoltraak Crash", finalTrace));
                Toast.makeText(this, "Copied to clipboard", Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(btnCopy);

        ScrollView scroll = new ScrollView(this);
        TextView body = new TextView(this);
        body.setText(trace);
        body.setTextColor(Color.parseColor("#E9EDEF"));
        body.setTextSize(12f);
        body.setPadding(0, 20, 0, 20);
        scroll.addView(body);
        root.addView(scroll);

        setContentView(root);
    }
}
