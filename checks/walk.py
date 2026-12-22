#!/usr/bin/env python3
"""Goes through Lemux on an emulator the way someone new to it would, taking pictures.

    walk.py fresh LEMUX.apk            a first install, through everything
    walk.py update OLD.apk LEMUX.apk   the old version set up and used, then updated in place

Needs one emulator on adb with fake_hermes.py running next to it (checks.yml does both). With
ON_PHONE=1 the app's own stand-in answers instead (checks-32bit.yml).
"""
import os
import re
import sys
import time

from phone import PKG, adb, app, check, done, expect, key, launch, nodes, seen, sh, shot, tap, type_text, words

ON_PHONE = os.environ.get("ON_PHONE") == "1"
SLOW = int(os.environ.get("SLOW", "1"))  # stretches the waits that depend on the phone's speed
TERMUX = re.compile("termux", re.I)


def no_termux(where):
    said = [w for w in words() if TERMUX.search(w)]
    check(not said, "nobody says Termux on %s %s" % (where, said or ""))


def prepare():
    adb("root")
    time.sleep(4)  # adbd restarts, and drops whatever was forwarded before
    adb("wait-for-device")
    for port in () if ON_PHONE else (8652, 8653):
        adb("reverse", "tcp:%d" % port, "tcp:%d" % port, check=True)
    print(adb("reverse", "--list"))
    for s in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
        sh("settings put global %s 0" % s)
    sh("settings put global hide_error_dialogs 1")  # a slow emulator's launcher is not our problem
    adb("uninstall", PKG)
    sh("logcat -c; logcat -b crash -c")


def allow():
    """Android's own question about notifications."""
    b = seen(re.compile("^Allow$"), 3)
    if b:
        tap(b)


def sign_in():
    if not ON_PHONE:
        print("from the app:", app("usr/bin/curl -sS -m 5 http://127.0.0.1:8653/api/status"))
    tap("ChatGPT subscription", 30)
    expect("ABCD-1234", 20 * SLOW)
    shot("04-sign-in")
    expect("Pick a model", 30 * SLOW)
    tap("gpt-6.1-terra")


def composer():
    for t, d, b, n in nodes():
        if n.get("class") == "android.widget.EditText":
            return b


def say(text):
    tap(composer())
    type_text(text)
    tap("Send")


def shade():
    sh("cmd statusbar expand-notifications")
    time.sleep(2)


def notes():
    """What Lemux's notification says."""
    d = sh("dumpsys notification --noredact")
    return re.findall(r"android\.(?:title|text)=\S+ \((.*?)\)", "\n".join(d.split("NotificationRecord(")[1:] and [r for r in d.split("NotificationRecord(") if "pkg=" + PKG in r]))


def ticks():
    out = app("wc -l < home/ticks 2>/dev/null")
    return int(out) if out.isdigit() else 0


def fresh(apk):
    prepare()
    adb("install", "-g", apk, check=True, timeout=300)

    print("\n== a phone with no room")
    free = int(sh("stat -f -c '%a*%S' /data").split("*")[0]) * 4096
    leave = 300_000_000 if ON_PHONE else 400_000_000  # its Linux side is smaller
    sh("fallocate -l %d /data/local/tmp/fill" % (free - leave), timeout=300)
    launch()
    allow()
    expect("Not enough free storage", 20)
    shot("01-no-room")
    no_termux("the storage page")
    sh("rm -f /data/local/tmp/fill")
    tap("Try again")

    print("\n== first launch")
    began = time.time()
    time.sleep(2)
    shot("02-setting-up")
    no_termux("setup")
    # Says where it is while it waits, and doesn't sit out the clock once setup has given up.
    end = time.time() + 240 * SLOW
    while seen("ChatGPT subscription", 1) is None and time.time() < end:
        now = " | ".join(words())
        print("%4d s " % (time.time() - began), now[:400], flush=True)
        if "Try again" in now:
            print(app("cat usr/var/log/lemux-setup.log; ls -l usr/bin/bash; usr/bin/bash --version; ldconfig 2>&1"))
            tap("Show details", 3)
            print(" | ".join(words())[:3000])
            shot("02b-setup-failed")
            break
        time.sleep(15)
    expect("ChatGPT subscription", 5)
    print("setup took %d s here" % (time.time() - began))
    shot("03-provider")
    no_termux("the provider page")
    print(app("ls usr/etc/profile.d usr/var/lib/lmxlab; tail -3 usr/var/log/lemux-setup.log; ls -la usr/etc/termux/termux-bootstrap/second-stage; ls -l usr/etc/termux/chosen_mirrors"))
    check("99-get-hermes" not in app("ls usr/etc/profile.d"), "the old first-login prompt is gone")
    sign_in()

    # The real `hermes serve` writes this; ours can't reach the emulator's files.
    if not ON_PHONE:
        app("printf 'model:\\n  default: gpt-6.1-terra\\n  provider: openai-codex\\n' > home/.hermes/config.yaml")

    print("\n== home")
    expect("Is the backup script still running?", 30 * SLOW)
    time.sleep(1)
    shot("05-home")
    no_termux("home")
    tap(re.compile("^Thought for"))
    time.sleep(0.5)
    shot("06-thinking-open")
    tap(re.compile("^Thought for"))

    print("\n== how hard it thinks")
    tap(re.compile("^Thinking: "))
    expect("Extra high")
    shot("07-levels")
    tap("Always show thinking")
    tap("High")
    expect("Thinking: High")
    say("What is in my home folder?")
    time.sleep(1)
    shot("08-working")
    time.sleep(5)
    shot("09-using-a-tool")
    seen(re.compile("Nothing else is taking up room"), 20)
    time.sleep(2)
    shot("10-answered")

    print("\n== the drawer")
    app("mkdir -p home/.hermes/profiles/bob; echo > home/.hermes/profiles/bob/.env")
    tap("Agents and chats")
    expect("Bob")
    expect("Fix the greenhouse sensor")
    shot("11-drawer")
    no_termux("the drawer")
    tap(re.compile("^\\d+ more$"))
    tap("Search chats and agents")
    type_text("bread")
    time.sleep(0.5)
    shot("12-drawer-search")
    key("BACK")
    key("BACK")
    tap("Weekly parts order") if seen("Weekly parts order", 3) else None
    time.sleep(1)
    shot("13-another-agents-chat")
    key("BACK")
    key("BACK")
    w, h = map(int, re.findall(r"\d+", sh("wm size"))[-2:])
    sh("input swipe %d %d %d %d 160" % (w // 4, h // 2, w * 3 // 4, h // 2))
    time.sleep(0.8)
    expect("Terminal", why="a swipe opens the drawer")

    if os.environ.get("TERMINAL") == "0":
        key("BACK")
    else:
        terminal()
    inside()


def terminal():
    print("\n== the terminal")
    tap("Terminal")
    time.sleep(3)
    shot("14-terminal")
    no_termux("the terminal")
    type_text("ls / | head -3; echo $PREFIX; tput colors; pkg --version | head -1")
    key("ENTER")
    time.sleep(3)
    type_text("while sleep 1; do date >> ~/ticks; done &")
    key("ENTER")
    time.sleep(3)
    shot("15-terminal-used")
    print(" | ".join(words()))
    check(ticks() > 0, "a background program runs")
    tap("Terminals and options")
    shot("15b-terminal-menu")
    no_termux("the terminal's menu")
    key("BACK")
    type_text("clear; lemux; pkg help | head -30")
    key("ENTER")
    time.sleep(2)
    shot("15c-lemux-command")

    print("\n== off screen")
    key("HOME")
    time.sleep(2)
    n = ticks()
    task = re.search(r"taskId=(\d+)[^\n]*%s" % PKG, sh("am stack list")) or re.search(r"#(\d+)[^\n]*%s" % PKG, sh("dumpsys activity recents"))
    print("task", task and task.group(1), sh("am stack remove " + task.group(1)) if task else "")
    time.sleep(12)
    check(ticks() >= n + 8, "it keeps running with the app swiped away (%d then %d)" % (n, ticks()))
    print("notification:", notes())
    shade()
    shot("16-notification")
    no_termux("the notification")
    tap("Keep awake") if seen("Keep awake", 4) else None
    time.sleep(1.5)
    print("notification:", notes())
    shot("17-notification-awake")
    sh("cmd statusbar collapse")

    print("\n== back in")
    launch()
    expect("Agents and chats", 20)
    shot("18-back")
    sh("am start -a %s.app.TERMINAL -n %s/%s.app.TermuxActivity" % (PKG, PKG, PKG))
    time.sleep(3)
    shot("19-terminal-again")
    print(" | ".join(words()))
    key("BACK")
    time.sleep(1)
    key("BACK") if seen("Agents and chats", 3) is None else None


def inside():
    w, h = map(int, re.findall(r"\d+", sh("wm size"))[-2:])
    print("\n== sharing into it")
    sh("am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'a_recipe_from_the_browser' -n %s/%s.app.TermuxActivity" % (PKG, PKG))
    expect(re.compile("a_recipe_from_the_browser"), 10)
    shot("20-shared-text")

    print("\n== settings and the other pages")
    tap("Agents and chats")
    tap("Settings")
    time.sleep(1)
    shot("21-settings")
    no_termux("settings")
    sh("input swipe %d %d %d %d 200" % (w // 2, h * 3 // 4, w // 2, h // 5))
    time.sleep(1)
    shot("22-settings-more")
    no_termux("the rest of settings")
    key("BACK")

    print("\n== a crash")
    pid = sh("pidof " + PKG)
    sh("am crash " + PKG)
    time.sleep(3)
    check(sh("pidof " + PKG) != pid, "it did crash")
    sh("logcat -b crash -c")
    launch()
    time.sleep(1)
    shot("23-after-a-crash")
    no_termux("the crash page")
    print(" | ".join(words())[:600])
    tap(re.compile("^(Carry on|Continue|Open Lemux)$"))
    expect("Agents and chats", 20)

    print("\n== quit")
    key("HOME")
    shade()
    if seen("Quit", 4) is None and seen("Expand", 1):  # Android 11 folds a quiet notification up
        tap("Expand")
    if seen("Quit", 4) is None:
        shot("24-no-quit-button")
    tap("Quit")
    time.sleep(8)
    shot("24-quit")
    left = sh("ps -A -o USER,PID,ARGS | grep %s | grep -v grep" % PKG)
    print("processes after quit:", left or "none")
    n = ticks()
    time.sleep(4)
    check(ticks() == n, "the background program stopped too")
    check("gateway stop" in app("cat home/hermes-calls.log"), "Hermes was told to stop")
    print(app("cat home/hermes-calls.log"))
    print(sh("dumpsys shortcut %s | grep -i 'shortLabel\\|text=' | head" % PKG))
    done("fresh install")


def update(old, new):
    prepare()
    adb("install", "-g", old, check=True, timeout=300)
    launch()
    allow()
    b = seen(re.compile("^(Set up|Install|Get started|Install Hermes).*"), 40)
    shot("u1-old-first-launch")
    print(" | ".join(words())[:400])
    # 0.5 sets itself up; its button may be gone by now, with the sign-in page under it.
    if b and not seen("ChatGPT subscription", 3):
        tap(b)
    expect("ChatGPT subscription", 240)
    # 0.5 can't reach the stand-in here (Android blocks plain http for it), so sign it in by hand.
    app("echo '{\"providers\":{\"openai-codex\":{}}}' > home/.hermes/auth.json; "
        "printf 'model:\\n  default: gpt-6.1-terra\\n  provider: openai-codex\\n' > home/.hermes/config.yaml")
    sh("am force-stop " + PKG)
    launch()
    time.sleep(4)
    app("mkdir -p home/.hermes/profiles/bob; echo KEEP=me > home/.hermes/profiles/bob/.env; echo mine > home/mine.txt")
    # Text size and extra keys are Termux's own settings underneath; they should carry over.
    shot("u2-old-home")
    key("HOME")
    time.sleep(1)
    before = app("cat home/.hermes/.env home/.hermes/config.yaml shared_prefs/lemux.xml ../shared_prefs/lemux.xml")
    print(app("ls usr/etc/profile.d"))

    adb("install", "-r", "-g", new, check=True, timeout=300)
    launch()
    expect(re.compile("backup script"), 40, "straight to the main chat after the update")
    shot("u3-new-home")
    time.sleep(6)
    after = app("cat home/.hermes/.env home/.hermes/config.yaml shared_prefs/lemux.xml ../shared_prefs/lemux.xml")
    keys = re.findall(r"API_SERVER_KEY=\S+", before)
    check(bool(keys) and all(k in after for k in keys), "the same key")
    check("KEEP=me" in app("cat home/.hermes/profiles/bob/.env") and app("cat home/mine.txt") == "mine", "agents and files are still there")
    prof = app("ls usr/etc/profile.d; cat usr/var/lib/lmxlab/app-version")
    print(prof)
    check("99-get-hermes" not in prof and "01-termux" not in prof, "the old first-login scripts are gone")
    tap("Agents and chats")
    expect("Bob")
    tap("Terminal")
    time.sleep(3)
    shot("u4-new-terminal")
    no_termux("the terminal")
    print(" | ".join(words()))
    done("update")


if __name__ == "__main__":
    {"fresh": fresh, "update": update}[sys.argv[1]](*sys.argv[2:])
