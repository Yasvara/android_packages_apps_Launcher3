/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.yasvara;

import static com.android.launcher3.util.Executors.MAIN_EXECUTOR;
import static com.android.launcher3.util.Executors.THREAD_POOL_EXECUTOR;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Process;
import android.os.UserHandle;
import android.security.yasvara.IYasvaraUpdatePolicy;
import android.security.yasvara.YasvaraUpdatePolicy;
import android.util.Log;
import android.view.View;
import android.widget.Toast;

import com.android.launcher3.LauncherSettings;
import com.android.launcher3.R;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.popup.SystemShortcut;
import com.android.launcher3.views.ActivityContext;

/**
 * Long-press "Pause updates" / "Resume updates": toggles the app's store update
 * policy between Never and Auto. Delay and Ask are set from App info. Store-installed user apps
 * of this user only; system apps are core apps, which Laras keeps behind its Lab gate.
 */
public class YasUpdateShortcut<T extends ActivityContext> extends SystemShortcut<T> {
    private static final String TAG = "YasUpdateShortcut";

    public static final Factory<ActivityContext> FACTORY = (target, itemInfo, originalView) -> {
        if (originalView == null
                || itemInfo.itemType != LauncherSettings.Favorites.ITEM_TYPE_APPLICATION
                || !Process.myUserHandle().equals(itemInfo.user)) {
            return null;
        }
        ComponentName cn = itemInfo.getTargetComponent();
        IYasvaraUpdatePolicy service = YasvaraUpdatePolicy.service();
        if (cn == null || service == null) return null;
        String pkg = cn.getPackageName();
        PackageManager pm = originalView.getContext().getPackageManager();
        try {
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            if ((info.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    || pm.getInstallSourceInfo(pkg).getInstallingPackageName() == null) {
                return null;
            }
            boolean paused = service.getPolicy(pkg, UserHandle.myUserId())
                    == YasvaraUpdatePolicy.POLICY_NEVER;
            return new YasUpdateShortcut<>(target, itemInfo, originalView, pkg, paused);
        } catch (Exception e) {
            // Not installed for this user, or no access to the policy service: no shortcut.
            return null;
        }
    };

    private final String mPackage;
    private final boolean mPaused;

    private YasUpdateShortcut(T target, ItemInfo itemInfo, View originalView, String pkg,
            boolean paused) {
        super(paused ? R.drawable.ic_yas_updates_resume : R.drawable.ic_yas_updates_pause,
                paused ? R.string.yas_updates_resume : R.string.yas_updates_pause,
                target, itemInfo, originalView);
        mPackage = pkg;
        mPaused = paused;
    }

    @Override
    public void onClick(View view) {
        dismissTaskMenuView();
        Context context = view.getContext().getApplicationContext();
        int policy = mPaused ? YasvaraUpdatePolicy.POLICY_AUTO : YasvaraUpdatePolicy.POLICY_NEVER;
        THREAD_POOL_EXECUTOR.execute(() -> {
            boolean ok;
            try {
                YasvaraUpdatePolicy.service().setPolicy(mPackage, policy, 0, UserHandle.myUserId());
                ok = true;
            } catch (Exception e) {
                Log.w(TAG, "setPolicy " + mPackage, e);
                ok = false;
            }
            int message = !ok ? R.string.yas_updates_failed
                    : mPaused ? R.string.yas_updates_resumed : R.string.yas_updates_paused;
            MAIN_EXECUTOR.execute(() -> Toast.makeText(context, message, Toast.LENGTH_SHORT).show());
        });
    }
}
