package com.zoltraak.ai;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import androidx.core.content.ContextCompat;

/**
 * Receives exact circadian alarms at 5:00 AM (wake) and 11:00 PM (Dreaming)
 * and forwards the tick to ZoltraakBrainService.
 */
public class ScheduleAlarmReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        Intent serviceIntent = new Intent(context, ZoltraakBrainService.class);
        serviceIntent.setAction(ZoltraakBrainService.ACTION_CIRCADIAN_TICK);
        ContextCompat.startForegroundService(context, serviceIntent);
    }
}
