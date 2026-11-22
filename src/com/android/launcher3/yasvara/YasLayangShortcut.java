/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.yasvara;

import static com.android.launcher3.util.Executors.MAIN_EXECUTOR;
import static com.android.launcher3.util.Executors.THREAD_POOL_EXECUTOR;

import android.app.yasvara.ILayangManager;
import android.app.yasvara.Layang;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.UserHandle;
import android.util.Log;
import android.view.View;
import android.widget.Toast;

import com.android.launcher3.LauncherSettings;
import com.android.launcher3.R;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.popup.SystemShortcut;
import com.android.launcher3.views.ActivityContext;

/**
 * Long-press "Floating window": opens the app as a Layang window. The window
 * grows out of the icon (OPT_SOURCE_BOUNDS).
 */
public class YasLayangShortcut<T extends ActivityContext> extends SystemShortcut<T> {
    private static final String TAG = "YasLayangShortcut";

    public static final Factory<ActivityContext> FACTORY = (target, itemInfo, originalView) -> {
        if (originalView == null
                || itemInfo.itemType != LauncherSettings.Favorites.ITEM_TYPE_APPLICATION) {
            return null;
        }
        final ComponentName cn = itemInfo.getTargetComponent();
        if (cn == null || Layang.service() == null) {
            return null;
        }
        return new YasLayangShortcut<>(target, itemInfo, originalView, cn);
    };

    private final ComponentName mComponent;

    private YasLayangShortcut(T target, ItemInfo itemInfo, View originalView,
            ComponentName component) {
        super(R.drawable.ic_yas_layang, R.string.yas_layang_open, target, itemInfo,
                originalView);
        mComponent = component;
    }

    @Override
    public void onClick(View view) {
        final Rect source = new Rect();
        if (mOriginalView != null) {
            final int[] loc = new int[2];
            mOriginalView.getLocationOnScreen(loc);
            source.set(loc[0], loc[1], loc[0] + mOriginalView.getWidth(),
                    loc[1] + mOriginalView.getHeight());
        }
        dismissTaskMenuView();
        final Context context = view.getContext().getApplicationContext();
        final UserHandle user = mItemInfo.user;
        THREAD_POOL_EXECUTOR.execute(() -> open(context, mComponent, user, source));
    }

    static void open(Context context, ComponentName component, UserHandle user, Rect source) {
        final ILayangManager service = Layang.service();
        int result = Layang.RESULT_FAILED;
        if (service != null) {
            try {
                final Bundle opts = new Bundle();
                if (!source.isEmpty()) {
                    opts.putParcelable(Layang.OPT_SOURCE_BOUNDS, source);
                }
                result = service.openApp(component, user.getIdentifier(), opts);
            } catch (Exception e) {
                Log.w(TAG, "openApp " + component, e);
            }
        }
        final int message = result == Layang.RESULT_OK ? 0
                : result == Layang.RESULT_BLOCKED ? R.string.yas_layang_blocked
                : result == Layang.RESULT_DISABLED ? R.string.yas_layang_disabled
                : R.string.yas_layang_failed;
        if (message != 0) {
            MAIN_EXECUTOR.execute(() -> Toast.makeText(context, message, Toast.LENGTH_SHORT)
                    .show());
        }
    }
}
