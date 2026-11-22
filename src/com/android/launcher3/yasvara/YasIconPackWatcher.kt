/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.yasvara

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import com.android.launcher3.util.SafeCloseable

/**
 * Tells the launcher when the chosen icon pack is installed, updated or removed:
 * a new version redraws with it, a removed pack falls back to the apps' own icons.
 */
object YasIconPackWatcher {
    fun watch(context: Context, chosen: () -> String?, onChange: () -> Unit): SafeCloseable {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    val pkg = intent.data?.schemeSpecificPart ?: return
                    if (pkg == chosen()) onChange()
                }
            }
        val filter =
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addDataScheme("package")
            }
        context.registerReceiver(
            receiver, filter, null, Handler(Looper.getMainLooper()), Context.RECEIVER_NOT_EXPORTED,
        )
        return SafeCloseable { context.unregisterReceiver(receiver) }
    }
}
