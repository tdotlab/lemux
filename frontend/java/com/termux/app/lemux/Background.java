package com.termux.app.lemux;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import com.termux.R;
import com.termux.app.TermuxActivity;
import com.termux.app.TermuxService;
import com.termux.shared.termux.TermuxConstants;
import com.termux.shared.termux.TermuxConstants.TERMUX_APP.TERMUX_SERVICE;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything Lemux runs with the screen off sits behind one foreground service (TermuxService) and
 * one notification. This says when that service is needed, what the notification reads, and what
 * Quit does. TermuxService calls in through the hooks patch-termux.py adds.
 */
public final class Background {

    private Background() {}

    /** The id is termux-app's: the channel keeps whatever the person set for it, only its name changes. */
    private static final String CHANNEL = TermuxConstants.TERMUX_APP_NOTIFICATION_CHANNEL_ID;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static TermuxService sService;
    private static boolean sAppOpen, sQuitting;

    public static void attach(TermuxService s) { sService = s; }
    public static void detach(TermuxService s) { if (sService == s) sService = null; }

    /** The activity exists. While it does, the service stays whatever else is going on. */
    static void appOpen(boolean open) {
        sAppOpen = open;
        if (open) sQuitting = false;
        refresh();
    }

    static boolean quitting() { return sQuitting; }

    /** True while something besides a terminal needs the service: the app itself, setup, or Hermes.
     *  Without this, closing the last terminal would leave Hermes unprotected in the background. */
    public static boolean wanted() {
        if (sQuitting) return false;
        Gateway.State s = Gateway.get().state();
        return sAppOpen || Setup.running() || s == Gateway.State.READY || s == Gateway.State.STARTING;
    }

    /** Redraws the notification, or lets the service go when nothing needs it. Any thread. */
    static void refresh() {
        MAIN.post(() -> { if (sService != null) sService.updateNotification(); });
    }

    public static void channel(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel c = new NotificationChannel(CHANNEL, "Running in the background", NotificationManager.IMPORTANCE_LOW);
        c.setDescription("Shown while Hermes, a terminal or a program is running.");
        c.setShowBadge(false);
        nm.createNotificationChannel(c);
        // Left behind by 0.5 and earlier.
        nm.deleteNotificationChannel(TermuxConstants.TERMUX_CRASH_REPORTS_NOTIFICATION_CHANNEL_ID);
        nm.deleteNotificationChannel(TermuxConstants.TERMUX_PLUGIN_COMMAND_ERRORS_NOTIFICATION_CHANNEL_ID);
    }

    public static Notification notification(Service s, int terminals, int programs, boolean awake) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(s, CHANNEL) : new Notification.Builder(s);
        b.setContentTitle(title(s))
            .setContentText(text(terminals, programs, awake))
            .setSmallIcon(R.drawable.ic_lemux_notification)
            .setColor(Ui.COLOURS[0])
            .setContentIntent(PendingIntent.getActivity(s, 0, TermuxActivity.newInstance(s), PendingIntent.FLAG_IMMUTABLE))
            .setShowWhen(false)
            .setOngoing(true);
        if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_LOW);
        if (sQuitting) return b.build();
        action(b, s, awake ? "Let it sleep" : "Keep awake",
            awake ? TERMUX_SERVICE.ACTION_WAKE_UNLOCK : TERMUX_SERVICE.ACTION_WAKE_LOCK);
        action(b, s, "Quit", TERMUX_SERVICE.ACTION_STOP_SERVICE);
        return b.build();
    }

    private static void action(Notification.Builder b, Service s, String label, String action) {
        Intent i = new Intent(s, TermuxService.class).setAction(action);
        b.addAction(new Notification.Action.Builder(R.drawable.ic_lemux_notification, label,
            PendingIntent.getService(s, 0, i, PendingIntent.FLAG_IMMUTABLE)).build());
    }

    static String title(Context ctx) {
        if (sQuitting) return "Closing Lemux";
        if (Setup.running()) return "Setting up Lemux";
        List<String> busy = new ArrayList<>();
        for (String id : Runs.workingAgents()) busy.add(Agents.get(ctx, id).name);
        if (busy.size() == 1) return busy.get(0) + " is working";
        if (busy.size() > 1) return busy.size() + " agents are working";
        switch (Gateway.get().state()) {
            case READY: return "Hermes is running";
            case STARTING: return "Starting Hermes";
            default: return "Lemux is running";
        }
    }

    static String text(int terminals, int programs, boolean awake) {
        if (sQuitting) return "Stopping Hermes and any open terminals";
        List<String> parts = new ArrayList<>();
        if (terminals > 0) parts.add(terminals == 1 ? "1 terminal open" : terminals + " terminals open");
        if (programs > 0) parts.add(programs == 1 ? "1 background program" : programs + " background programs");
        if (awake) parts.add("keeping the phone awake");
        if (parts.isEmpty()) return "Tap to open";
        StringBuilder sb = new StringBuilder();
        for (String p : parts) sb.append(sb.length() == 0 ? "" : " · ").append(p);
        return sb.substring(0, 1).toUpperCase(java.util.Locale.US) + sb.substring(1);
    }

    /** Quit from the notification: Hermes goes too, not only the terminals. The service calls this
     *  after it has ended the terminals; done lets it stop itself. */
    public static void quit(final TermuxService s, final Runnable done) {
        if (sQuitting) return;
        sQuitting = true;
        refresh();
        final Context app = s.getApplicationContext();
        new Thread(() -> {
            try {
                Backend.stop();
                Gateway.get().stop(app);
            } catch (Throwable e) {
                android.util.Log.e("Lemux", "quit", e);
            }
            MAIN.post(done);
        }, "lemux-quit").start();
    }
}
