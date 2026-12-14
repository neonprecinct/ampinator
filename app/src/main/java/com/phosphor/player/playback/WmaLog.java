// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * In-process PhosphorWma lines. Release builds cannot read logcat, so the
 * diagnostics screen copies this buffer instead.
 */
public final class WmaLog {
    private static final int CAP = 50;
    private static final ArrayDeque<String> LINES = new ArrayDeque<>();

    private WmaLog() {}

    public static void i(String message) {
        android.util.Log.i("PhosphorWma", message);
        append(message);
    }

    public static void e(String message) {
        android.util.Log.e("PhosphorWma", message);
        append(message);
    }

    public static void append(String message) {
        String line = message == null ? "" : message;
        synchronized (LINES) {
            if (LINES.size() == CAP) LINES.removeFirst();
            LINES.addLast(line);
        }
    }

    public static List<String> recent() {
        synchronized (LINES) {
            return new ArrayList<>(LINES);
        }
    }
}
