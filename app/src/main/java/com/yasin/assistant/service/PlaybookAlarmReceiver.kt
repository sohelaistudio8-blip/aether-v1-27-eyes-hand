package com.yasin.assistant.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager

/**
 * 1.20.5: AlarmManager path for a scheduled task. It only kicks the same unique WorkManager
 * work as the delay path; the worker claims the task, so the task runs once.
 */
class PlaybookAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            val id = intent.getStringExtra(PlaybookScheduler.EXTRA_ID) ?: return
            if (PlaybookScheduler.isDone(context, id)) return
            val req = OneTimeWorkRequestBuilder<PlaybookWorker>()
                .setInputData(Data.Builder().putString(PlaybookScheduler.EXTRA_ID, id).build())
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(PlaybookScheduler.workName(id), ExistingWorkPolicy.REPLACE, req)
        } catch (e: Exception) {
            // never crash in a receiver
        }
    }
}
