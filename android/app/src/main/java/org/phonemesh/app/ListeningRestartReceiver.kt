package org.phonemesh.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Keep listening comes back after the app is updated or the phone restarts, when the person had it on (owner, 18 Dec
 * 2026; v0.1.3 code 5). Only Android's own two broadcasts reach it (not exported); a stop the person made in Android
 * since listening last started is still kept (AppCore.resumeAfterRestart). Nothing else starts here.
 */
class ListeningRestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val updated = when (intent.action) {
            Intent.ACTION_MY_PACKAGE_REPLACED -> true
            Intent.ACTION_BOOT_COMPLETED -> false
            else -> return
        }
        val updatedAt = if (!updated) null else runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        }.getOrNull()
        AppCore.get(context).resumeAfterRestart(updatedAt)
    }
}
