#!/data/data/com.lmxlab/files/usr/bin/bash
# Stands in for `hermes` where nothing can answer from outside the phone: the few commands Lemux
# runs, with fake_hermes.py behind them. It has no model, reaches nothing and keeps no keys.
home=${HERMES_HOME:-$HOME/.hermes}
fake=$PREFIX/lib/hermes-agent/fake_hermes.py
pid=$home/practice-gateway.pid
echo "$(date +%T) hermes $1 $2" >> "$HOME/hermes-calls.log"
[ "$1" = -p ] && { [ "$2" = default ] || home=$home/profiles/$2; shift 2; }

answers() { curl -s -m 3 -o /dev/null http://127.0.0.1:8652/health; }
stop() {
    # Only the process this script started, in case the number has been handed to another since.
    [ -f "$pid" ] && tr '\0' ' ' < "/proc/$(cat "$pid")/cmdline" 2>/dev/null | grep -q fake_hermes.py && kill "$(cat "$pid")"
    rm -f "$pid"
}
start() {
    answers && return 0
    mkdir -p "$home"
    HERMES_HOME=$home nohup python3 "$fake" --phone 8652 > "$home/practice-gateway.log" 2>&1 < /dev/null &
    echo $! > "$pid"
    for _ in $(seq 120); do answers && return 0; sleep 0.5; done
    return 5
}

case "$1 $2" in
    --version*) echo "Practice Hermes (a stand-in for testing Lemux, not the real one)" ;;
    serve*) HERMES_HOME=$home exec python3 "$fake" --phone 8653 ;;
    "gateway ensure") start ;;
    "gateway restart") stop; sleep 1; start ;;
    "gateway stop") stop ;;
    "profile create") mkdir -p "$home/profiles/$3" && touch "$home/profiles/$3/.env" ;;
    "profile delete") case "$3" in ''|*/*|.*) exit 1 ;; esac; rm -rf "$home/profiles/$3" ;;
    *) echo "This is the practice Hermes. It only knows what Lemux's own screens ask for." ;;
esac
