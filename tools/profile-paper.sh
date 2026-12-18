#!/system/bin/sh
# From the repo on a computer with ADB, run: adb shell sh < tools/profile-paper.sh
# Use the same clock and wallpaper on each build. Leave Home still for 60 seconds
# before sampling, then repeat with an opaque app covering Home for 60 seconds.
# The first top sample may cover startup. Compare the remaining samples.
# All measurements stay on the terminal. This script does not change launcher state.

memory() {
    dumpsys meminfo "$1" | grep -E 'Java Heap:|Native Heap:|Graphics:|TOTAL PSS:|TOTAL RSS:|TOTAL SWAP PSS:'
}

vision() {
    worker=$(pidof "$1:vision")
    if [ -n "$worker" ]; then
        echo "Vision worker running (PID $worker)"
        memory "${worker%% *}"
    else
        echo 'Vision worker inactive'
    fi
}

for package in app.paper.launcher app.paper.launcher.debug app.atmos.launcher.preview; do
    pids=$(pidof "$package")
    pid=${pids%% *}
    if [ -z "$pid" ]; then
        echo "$package is not running"
        continue
    fi
    echo "=== $package (PID $pid) ==="
    echo 'Memory in KiB before sampling. Use TOTAL PSS for proportional RAM.'
    memory "$pid"
    vision "$package"
    echo 'CPU samples at two-second intervals. 100% represents one busy core.'
    top -b -d 2 -n 7 -p "$pid" | grep -E "^[[:space:]]*(PID|$pid)[[:space:]]"
    current=$(pidof "$package")
    if [ "${current%% *}" != "$pid" ]; then
        echo 'Process changed during sampling. Repeat the measurement.'
        continue
    fi
    echo 'Memory in KiB after sampling'
    memory "$pid"
    vision "$package"
done
