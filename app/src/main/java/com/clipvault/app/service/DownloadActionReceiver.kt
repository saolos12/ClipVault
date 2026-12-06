package com.clipvault.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.clipvault.app.ClipVaultApp

class DownloadActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext as? ClipVaultApp ?: return
        when (intent?.action) {
            ACTION_CANCEL_DOWNLOAD -> {
                val jobId = intent.getLongExtra(EXTRA_JOB_ID, -1L)
                if (jobId > 0L) app.queueManager.cancel(jobId)
            }
            ACTION_CANCEL_ALL -> {
                app.queueManager.cancelAll()
            }
        }
    }

    companion object {
        const val ACTION_CANCEL_DOWNLOAD = "com.clipvault.app.ACTION_CANCEL_DOWNLOAD"
        const val ACTION_CANCEL_ALL = "com.clipvault.app.ACTION_CANCEL_ALL"
        const val EXTRA_JOB_ID = "extra_job_id"
    }
}
