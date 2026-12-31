package com.zuki.browser;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * Lightweight pure-Java crash recorder and fallback viewer.
 * Captures uncaught exceptions synchronously to SharedPreferences so release/CodeAssist
 * builds show the exact copyable stack trace instead of closing silently.
 */
public final class CrashGuard {
    private static final String PREF_NAME = "zuki_crash";
    private static final String KEY_LAST_CRASH = "last_crash";
    private static final int MAX_TRACE_LEN = 12000;

    private static volatile boolean installed = false;
    private static Thread.UncaughtExceptionHandler previousHandler;

    private CrashGuard() {}

    public static synchronized void install(Context context) {
        if (installed) return;
        final Context appCtx = context.getApplicationContext();
        previousHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                saveCrash(appCtx, throwable);
            } catch (Throwable ignored) {
            }
            if (previousHandler != null) {
                previousHandler.uncaughtException(thread, throwable);
            } else {
                android.os.Process.killProcess(android.os.Process.myPid());
                System.exit(1);
            }
        });
        installed = true;
    }

    public static void saveCrash(Context context, Throwable error) {
        if (context == null || error == null) return;
        try {
            String report = formatCrash(error);
            SharedPreferences prefs = context.getApplicationContext()
                    .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            prefs.edit().putString(KEY_LAST_CRASH, report).commit();
        } catch (Throwable ignored) {
        }
    }

    public static String consumeLastCrash(Context context) {
        if (context == null) return null;
        try {
            SharedPreferences prefs = context.getApplicationContext()
                    .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            String trace = prefs.getString(KEY_LAST_CRASH, null);
            if (trace != null && !trace.isEmpty()) {
                prefs.edit().remove(KEY_LAST_CRASH).commit();
                return trace;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static String formatCrash(Throwable error) {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        pw.println("Zuki Browser Error Report");
        pw.println("Android SDK: " + Build.VERSION.SDK_INT + " (" + Build.VERSION.RELEASE + ")");
        pw.println("Device: " + Build.MANUFACTURER + " " + Build.MODEL);
        pw.println("---");
        error.printStackTrace(pw);
        pw.flush();
        String s = sw.toString();
        return s.length() > MAX_TRACE_LEN ? s.substring(0, MAX_TRACE_LEN) : s;
    }

    public static void showLastCrashIfAny(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        String trace = consumeLastCrash(activity);
        if (trace == null || trace.isEmpty()) return;

        try {
            ScrollView sv = new ScrollView(activity);
            TextView tv = new TextView(activity);
            tv.setText(trace);
            tv.setTypeface(Typeface.MONOSPACE);
            tv.setTextSize(11);
            tv.setTextColor(Color.parseColor("#FFFF5C75"));
            tv.setBackgroundColor(Color.parseColor("#FF121218"));
            int p = dp(activity, 12);
            tv.setPadding(p, p, p, p);
            tv.setTextIsSelectable(true);
            sv.addView(tv);

            new AlertDialog.Builder(activity)
                    .setTitle("Previous Crash Log")
                    .setView(sv)
                    .setPositiveButton("Copy Error", (d, w) -> copy(activity, trace))
                    .setNegativeButton("Close", null)
                    .show();
        } catch (Throwable ignored) {
        }
    }

    public static void showErrorFallbackView(Activity activity, Throwable error) {
        if (activity == null) return;
        final String trace = formatCrash(error);
        saveCrash(activity, error);

        try {
            LinearLayout root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackgroundColor(Color.parseColor("#FF0D0D12"));
            int pad = dp(activity, 16);
            root.setPadding(pad, dp(activity, 32), pad, pad);

            TextView title = new TextView(activity);
            title.setText("Zuki Browser caught a startup error");
            title.setTextSize(18);
            title.setTypeface(null, Typeface.BOLD);
            title.setTextColor(Color.parseColor("#FFFF5C75"));
            root.addView(title);

            TextView sub = new TextView(activity);
            sub.setText("Copy this log so it can be fixed:");
            sub.setTextSize(12);
            sub.setTextColor(Color.parseColor("#FF9C9CAE"));
            sub.setPadding(0, dp(activity, 6), 0, dp(activity, 12));
            root.addView(sub);

            ScrollView scroll = new ScrollView(activity);
            scroll.setBackgroundColor(Color.parseColor("#FF17171F"));
            TextView tv = new TextView(activity);
            tv.setText(trace);
            tv.setTypeface(Typeface.MONOSPACE);
            tv.setTextSize(11);
            tv.setTextColor(Color.WHITE);
            tv.setTextIsSelectable(true);
            int tp = dp(activity, 12);
            tv.setPadding(tp, tp, tp, tp);
            scroll.addView(tv);
            root.addView(scroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            LinearLayout bar = new LinearLayout(activity);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setGravity(Gravity.END);
            bar.setPadding(0, dp(activity, 12), 0, 0);

            Button copyBtn = new Button(activity);
            copyBtn.setText("Copy Error");
            copyBtn.setOnClickListener(v -> copy(activity, trace));
            bar.addView(copyBtn);

            Button closeBtn = new Button(activity);
            closeBtn.setText("Close");
            closeBtn.setOnClickListener(v -> activity.finish());
            bar.addView(closeBtn);

            root.addView(bar);
            activity.setContentView(root);
        } catch (Throwable ignored) {
        }
    }

    private static void copy(Context context, String text) {
        try {
            ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Zuki Crash Log", text));
                Toast.makeText(context, "Error copied", Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable ignored) {
        }
    }

    private static int dp(Context context, int v) {
        return Math.round(v * context.getResources().getDisplayMetrics().density);
    }
}
