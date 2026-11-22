/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.yasvara;

import android.app.yasvara.ILayangListener;
import android.app.yasvara.ILayangManager;
import android.app.yasvara.Layang;
import android.app.yasvara.LayangWindowInfo;
import android.util.ArraySet;
import android.util.Log;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * Which tasks are Layang windows right now, for the Recents card menu and
 * the "Floating" badge. Registers one listener with YasvaraLayangService on first use; the
 * service pushes the list on every change, so reading it never makes a binder call.
 */
public final class YasLayangState {
    private static final String TAG = "YasLayangState";

    /** Called on a binder thread whenever the set of Layang tasks changes. */
    public interface Callback {
        void onLayangTasksChanged();
    }

    private static volatile Set<Integer> sTasks = new ArraySet<>();
    private static final CopyOnWriteArraySet<Callback> sCallbacks = new CopyOnWriteArraySet<>();
    private static boolean sRegistered;

    private static final ILayangListener.Stub LISTENER = new ILayangListener.Stub() {
        @Override
        public void onWindowsChanged(List<LayangWindowInfo> windows) {
            final ArraySet<Integer> ids = new ArraySet<>();
            for (LayangWindowInfo w : windows) {
                ids.add(w.taskId);
            }
            if (!ids.equals(sTasks)) {
                sTasks = ids;
                for (Callback c : sCallbacks) {
                    c.onLayangTasksChanged();
                }
            }
        }

        @Override
        public void onAutoParked(int taskId) {}
    };

    private YasLayangState() {}

    /** Whether taskId is a Layang window. Never blocks after the first call. */
    public static boolean isLayang(int taskId) {
        ensureRegistered();
        return sTasks.contains(taskId);
    }

    public static void addCallback(Callback c) {
        ensureRegistered();
        sCallbacks.add(c);
    }

    public static void removeCallback(Callback c) {
        sCallbacks.remove(c);
    }

    private static synchronized void ensureRegistered() {
        if (sRegistered) {
            return;
        }
        final ILayangManager service = Layang.service();
        if (service == null) {
            return;
        }
        try {
            service.registerListener(LISTENER);
            sRegistered = true;
        } catch (Exception e) {
            Log.w(TAG, "registerListener failed", e);
        }
    }
}
