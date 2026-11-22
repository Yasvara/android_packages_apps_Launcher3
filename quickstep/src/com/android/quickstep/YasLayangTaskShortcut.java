/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.quickstep;

import static com.android.launcher3.util.Executors.MAIN_EXECUTOR;
import static com.android.launcher3.util.Executors.THREAD_POOL_EXECUTOR;

import android.app.ActivityOptions;
import android.app.yasvara.ILayangManager;
import android.app.yasvara.Layang;
import android.content.Context;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Toast;

import com.android.launcher3.R;
import com.android.launcher3.popup.SystemShortcut;
import com.android.launcher3.yasvara.YasLayangState;
import com.android.quickstep.views.RecentsView;
import com.android.quickstep.views.RecentsViewContainer;
import com.android.quickstep.views.TaskContainer;
import com.android.systemui.shared.recents.model.Task;
import com.android.systemui.shared.system.ActivityManagerWrapper;

import java.util.Collections;
import java.util.List;

/**
 * Recents card menu entry for Layang: "Floating window" on a normal card,
 * "Fullscreen" on a Layang card.
 */
public final class YasLayangTaskShortcut {
    private static final String TAG = "YasLayangTaskShortcut";

    public static final TaskShortcutFactory FACTORY = new TaskShortcutFactory() {
        @Override
        public List<SystemShortcut> getShortcuts(RecentsViewContainer container,
                TaskContainer taskContainer) {
            final Task task = taskContainer.getTask();
            if (Layang.service() == null || task.key == null) {
                return null;
            }
            final boolean layang = YasLayangState.isLayang(task.key.id);
            return Collections.singletonList(new Item(container, taskContainer, layang));
        }
    };

    private YasLayangTaskShortcut() {}

    private static final class Item extends SystemShortcut<RecentsViewContainer> {
        private final TaskContainer mTaskContainer;
        private final boolean mLayang;

        Item(RecentsViewContainer container, TaskContainer taskContainer, boolean layang) {
            super(R.drawable.ic_yas_layang,
                    layang ? R.string.yas_layang_fullscreen : R.string.yas_layang_open,
                    container, taskContainer.getItemInfo(), taskContainer.getTaskView());
            mTaskContainer = taskContainer;
            mLayang = layang;
        }

        @Override
        public void onClick(View view) {
            dismissTaskMenuView();
            final int taskId = mTaskContainer.getTask().key.id;
            final Context context = view.getContext().getApplicationContext();
            final RecentsView rv = mTarget.getOverviewPanel();
            if (mLayang) {
                // Leave Layang first, then bring the task up like a normal card tap.
                THREAD_POOL_EXECUTOR.execute(() -> {
                    final ILayangManager service = Layang.service();
                    try {
                        if (service != null) {
                            service.toFullscreen(taskId);
                        }
                    } catch (Exception e) {
                        Log.w(TAG, "toFullscreen " + taskId, e);
                    }
                    MAIN_EXECUTOR.execute(() -> ActivityManagerWrapper.getInstance()
                            .startActivityFromRecents(taskId, ActivityOptions.makeBasic()));
                });
                return;
            }
            // Go home under the window, then float the task above it (§6.3).
            rv.finishRecentsAnimation(true /* toHome */, false /* shouldPip */, () -> {
                mTarget.returnToHomescreenAfterFreeformShortcut();
                THREAD_POOL_EXECUTOR.execute(() -> {
                    int result = Layang.RESULT_FAILED;
                    final ILayangManager service = Layang.service();
                    try {
                        if (service != null) {
                            result = service.openTask(taskId, new Bundle());
                        }
                    } catch (Exception e) {
                        Log.w(TAG, "openTask " + taskId, e);
                    }
                    if (result != Layang.RESULT_OK) {
                        final int message = result == Layang.RESULT_BLOCKED
                                ? R.string.yas_layang_blocked
                                : result == Layang.RESULT_DISABLED ? R.string.yas_layang_disabled
                                : R.string.yas_layang_failed;
                        MAIN_EXECUTOR.execute(() -> Toast.makeText(context, message,
                                Toast.LENGTH_SHORT).show());
                    }
                });
            });
        }
    }
}
