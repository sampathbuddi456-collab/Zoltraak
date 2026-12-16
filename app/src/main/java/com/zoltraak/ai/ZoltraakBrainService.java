package com.zoltraak.ai;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import androidx.core.app.NotificationCompat;

import java.util.Calendar;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Persistent foreground service keeping AI 1 (Fern) and AI 2 (Frieren) alive
 * in the background with a 4.5-second atomic dirty-check auto-save loop
 * and 5:00 AM / 11:00 PM circadian transitions.
 */
public class ZoltraakBrainService extends Service {

    public static final String CHANNEL_ID = "zoltraak_mind_channel";
    public static final int NOTIF_ID = 1001;
    public static final String ACTION_CIRCADIAN_TICK = "com.zoltraak.ai.ACTION_CIRCADIAN_TICK";

    private static final long AUTO_SAVE_INTERVAL_MS = 4500L;
    private static final long AUTONOMOUS_STEP_MS = 45000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    private BrainEngine brainEngine;
    private DualWebBrowserManager webManager;
    private boolean browseAiOneNext = true;

    private final Runnable autoSaveTask = new Runnable() {
        @Override
        public void run() {
            worker.execute(() -> {
                if (brainEngine != null) {
                    brainEngine.flushDirtyStateNow();
                }
            });
            handler.postDelayed(this, AUTO_SAVE_INTERVAL_MS);
        }
    };

    private final Runnable autonomousLoopTask = new Runnable() {
        @Override
        public void run() {
            worker.execute(() -> {
                if (brainEngine == null) return;
                boolean dreaming = brainEngine.evaluateCircadianState();
                updateNotification(dreaming);

                if (!dreaming) {
                    brainEngine.stepAutonomousBackchannel();
                    if (webManager != null) {
                        webManager.triggerAutonomousBrowse(browseAiOneNext);
                        browseAiOneNext = !browseAiOneNext;
                    }
                }
            });
            handler.postDelayed(this, AUTONOMOUS_STEP_MS);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        brainEngine = BrainEngine.getInstance(this);
        webManager = new DualWebBrowserManager(this, brainEngine);

        Notification notif = buildNotification(brainEngine.isDreamingActive());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, notif);
        }

        scheduleNextCircadianAlarm(this);
        handler.postDelayed(autoSaveTask, AUTO_SAVE_INTERVAL_MS);
        handler.postDelayed(autonomousLoopTask, 8000L);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_CIRCADIAN_TICK.equals(intent.getAction())) {
            worker.execute(() -> {
                if (brainEngine != null) {
                    boolean dreaming = brainEngine.evaluateCircadianState();
                    updateNotification(dreaming);
                }
            });
            scheduleNextCircadianAlarm(this);
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(autoSaveTask);
        handler.removeCallbacks(autonomousLoopTask);
        worker.execute(() -> {
            if (brainEngine != null) {
                brainEngine.flushDirtyStateNow();
            }
        });
        if (webManager != null) {
            webManager.destroy();
        }
        worker.shutdown();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void updateNotification(boolean dreaming) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIF_ID, buildNotification(dreaming));
        }
    }

    private Notification buildNotification(boolean dreaming) {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
                this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        String title = dreaming ? "Zoltraak • Dreaming Cycle" : "Zoltraak • Active Minds";
        String text = dreaming
                ? "11:00 PM – 5:00 AM: Consolidating memories & pruning old chatter."
                : "AI 1 & AI 2 are awake, observing, and auto-saving every 4.5s.";

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    private void createNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "Zoltraak Background Mind",
                NotificationManager.IMPORTANCE_LOW
        );
        channel.setDescription("Keeps AI 1 and AI 2 running continuously with atomic auto-save.");
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.createNotificationChannel(channel);
        }
    }

    public static void scheduleNextCircadianAlarm(Context context) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        Calendar now = Calendar.getInstance();
        Calendar next = Calendar.getInstance();
        next.set(Calendar.MINUTE, 0);
        next.set(Calendar.SECOND, 5);
        next.set(Calendar.MILLISECOND, 0);

        int hour = now.get(Calendar.HOUR_OF_DAY);
        if (hour < 5) {
            next.set(Calendar.HOUR_OF_DAY, 5);
        } else if (hour < 23) {
            next.set(Calendar.HOUR_OF_DAY, 23);
        } else {
            next.add(Calendar.DAY_OF_YEAR, 1);
            next.set(Calendar.HOUR_OF_DAY, 5);
        }

        Intent intent = new Intent(context, ScheduleAlarmReceiver.class);
        intent.setAction(ACTION_CIRCADIAN_TICK);
        PendingIntent pi = PendingIntent.getBroadcast(
                context, 2002, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.getTimeInMillis(), pi);
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.getTimeInMillis(), pi);
            }
        } catch (SecurityException ignored) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.getTimeInMillis(), pi);
        }
    }
}
