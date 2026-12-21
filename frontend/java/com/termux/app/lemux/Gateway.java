package com.termux.app.lemux;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;

/** The Hermes gateway that serves Lemux's API on 127.0.0.1:8652. One per app process. */
final class Gateway {

    enum State { STOPPED, STARTING, READY, FAILED }

    interface Listener { void gateway(State state, String detail); }

    private static final Gateway G = new Gateway();
    static Gateway get() { return G; }

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final ArrayList<Listener> mListeners = new ArrayList<>();
    private final StringBuilder mLog = new StringBuilder();
    private volatile State mState = State.STOPPED;
    private volatile String mDetail = "";
    private boolean mBusy;
    private boolean mRestartPending;

    State state() { return mState; }
    String detail() { return mDetail; }
    boolean ready() { return mState == State.READY; }

    String log() { synchronized (mLog) { return mLog.toString(); } }

    private void log(String s) {
        synchronized (mLog) {
            mLog.append(s).append('\n');
            if (mLog.length() > 24_000) mLog.delete(0, mLog.length() - 16_000);
        }
    }

    void listen(Listener l) { if (!mListeners.contains(l)) mListeners.add(l); }
    void unlisten(Listener l) { mListeners.remove(l); }

    private void set(final State s, final String detail) {
        boolean changed = mState != s;
        mState = s;
        if (changed) Background.refresh();
        mDetail = detail == null ? "" : detail;
        mMain.post(() -> {
            for (Listener l : new ArrayList<>(mListeners)) l.gateway(mState, mDetail);
        });
    }

    /** Makes sure the gateway answers with our key. restart forces a fresh start (after a new
     *  provider key, or when the user asks). Safe to call often. */
    synchronized void ensure(final Context ctx, final boolean restart) {
        if (mBusy) {
            if (restart) mRestartPending = true;
            return;
        }
        mBusy = true;
        final Context app = ctx.getApplicationContext();
        set(State.STARTING, restart ? "Restarting Hermes" : "Starting Hermes");
        new Thread(() -> {
            boolean rerun = false;
            try {
                run(app, restart);
            } catch (Throwable e) {
                // Never take the app down from here: report it on the card instead.
                log(String.valueOf(e));
                set(State.FAILED, "Lemux hit a bug starting Hermes: " + e);
            } finally {
                synchronized (Gateway.this) {
                    mBusy = false;
                    if (mRestartPending) {
                        mRestartPending = false;
                        rerun = true;
                    }
                }
            }
            if (rerun) ensure(app, true);
        }, "lemux-gateway").start();
    }

    /** Quit: ends the gateway itself, not only our view of it. Blocks; any worker thread. */
    void stop(Context app) {
        if (Lemux.installed() && Hermes.listening()) {
            log("$ hermes gateway stop -y");
            Lemux.run(app, "hermes gateway stop -y </dev/null", this::log, 40_000);
        }
        set(State.STOPPED, "");
    }

    private void run(Context app, boolean restart) {
        if (!Lemux.installed()) { set(State.FAILED, "Hermes isn't installed yet."); return; }
        boolean changed = Lemux.ensureApiConfig();
        if (!restart && !changed && Hermes.healthy()) { set(State.READY, ""); return; }
        String cmd;
        if ((restart || changed) && Hermes.listening()) {
            // Something holds the port with old settings (or the user asked): replace it.
            cmd = "hermes gateway restart --detach -y || hermes gateway ensure --timeout 90";
        } else {
            cmd = "hermes gateway ensure --timeout 90";
        }
        log("$ " + cmd);
        int code = Lemux.run(app, cmd + " </dev/null", this::log, 150_000);
        log("exit " + code);
        // Ensure returning is not the same as answering: wait for the API itself.
        for (int i = 0; i < 120; i++) {
            if (Hermes.healthy()) { set(State.READY, ""); return; }
            if (i == 0) set(State.STARTING, "Waiting for Hermes to answer");
            try { Thread.sleep(350); } catch (InterruptedException e) { break; }
        }
        String why;
        switch (code) {
            case 3: why = "This Hermes is too old or too new for Lemux."; break;
            case 4: why = "Hermes refused the profile or key."; break;
            case 5: why = "Hermes took too long to start."; break;
            case 6: why = "Hermes is updating. Try again in a minute."; break;
            case 7: why = "Another copy of Hermes holds the gateway."; break;
            default: why = "Hermes didn't answer on port " + Lemux.PORT + ".";
        }
        String tail = Agents.last(log().trim(), 3);
        set(State.FAILED, tail.isEmpty() ? why : why + "\n" + tail);
    }
}
