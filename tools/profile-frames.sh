#!/system/bin/sh
# Open the build to measure and let it settle. Run from a computer with ADB:
#   adb shell sh < tools/profile-frames.sh
#   adb shell sh -s app.paper.launcher.performance < tools/profile-frames.sh
# Keep the same wallpaper, clock, power and refresh settings. During each run,
# repeat the same sequence of drawer opens, scrolls, closes and Station swipes.
# This resets only the target process's gfxinfo counters. No input is injected.

package=${1:-app.paper.launcher}
pid=$(pidof "$package")
if [ -z "$pid" ]; then
    echo "Open $package first." >&2
    exit 1
fi

echo "Measuring $package on $(getprop ro.product.model), Android $(getprop ro.build.version.release)"
dumpsys gfxinfo "$pid" reset >/dev/null || exit 1
echo 'Use the launcher now for 30 seconds.'
sleep 30
if [ "$(pidof "$package")" != "$pid" ]; then
    echo 'Process changed during sampling. Repeat the measurement.' >&2
    exit 1
fi

# Compare rates against total frames, since a smoother build may render more frames.
dumpsys gfxinfo "$pid" | grep -iE 'Total frames rendered|Janky frames|percentile:|Number (Missed Vsync|Slow Draw|Frame deadline missed|Slow UI thread|Slow bitmap uploads|High input latency)'
