/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.yasvara

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import com.android.launcher3.util.SafeCloseable
import org.json.JSONException
import org.json.JSONObject

/**
 * The icon fields of `yasvara_theme` the launcher applies: the icon shape and
 * the icon pack. Each falls back to null (the launcher's own choice, no pack) on its own when
 * missing or malformed, so the JSON never takes the launcher down.
 */
data class YasThemeIcons(val iconShape: String?, val iconPack: String?) {

    companion object {
        private const val TAG = "YasThemeIcons"
        const val KEY = "yasvara_theme"
        val NONE = YasThemeIcons(null, null)

        fun read(context: Context): YasThemeIcons {
            val raw =
                try {
                    Settings.Secure.getString(context.contentResolver, KEY)
                } catch (e: SecurityException) {
                    Log.w(TAG, "Cannot read $KEY", e)
                    null
                } ?: return NONE
            val json =
                try {
                    JSONObject(raw)
                } catch (e: JSONException) {
                    Log.w(TAG, "Ignoring a malformed $KEY")
                    return NONE
                }
            return YasThemeIcons(
                iconShape = json.optString("iconShape").takeIf { it.isNotEmpty() },
                iconPack = json.optString("iconPack").takeIf { it.isNotEmpty() && it != "null" },
            )
        }

        /** Calls [onChange] on the main thread each time `yasvara_theme` changes. */
        fun observe(context: Context, onChange: () -> Unit): SafeCloseable {
            val observer =
                object : ContentObserver(Handler(Looper.getMainLooper())) {
                    override fun onChange(selfChange: Boolean) = onChange()
                }
            context.contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(KEY), false, observer,
            )
            return SafeCloseable { context.contentResolver.unregisterContentObserver(observer) }
        }
    }
}
