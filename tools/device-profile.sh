#!/usr/bin/env bash
set -euo pipefail

serial=""
if [ "${1:-}" = "-s" ]; then serial="$2"; shift 2; fi
cmd="${1:-status}"; target="${2:-}"
adb=(adb); [ -n "$serial" ] && adb=(adb -s "$serial")
root="${HL_ROOT:-}"   # empty: use the hlprofile app (PServerBinder)
remote=/data/local/tmp/hl-profile.sh

profile() {
    case "$device" in
        rp5) profile_rp5 "$1" ;;
        odin2mini) profile_odin2mini "$1" ;;
        *) echo "no profiles for this device (ro.board.platform '$board'): kona (RP5) or kalama (Odin 2 Mini)" >&2; exit 1 ;;
    esac
}

profile_rp5() {
    case "$1" in
        sd665)  echo "4:0-7:1171200:825600:844800:305000000" ;;
        sd680)  echo "4:0-7:1612800:1382400:1401600:305000000" ;;
        sd480p) echo "4:0-5:1804800:1766400:0:305000000" ;;
        sd695)  echo "4:0-5:1708800:2054400:0:400000000" ;;
        *) echo "unknown profile '$1' (sd665, sd680, sd480p, sd695)" >&2; exit 1 ;;
    esac
}

profile_odin2mini() {
    case "$1" in
        sd480p) echo "3:0-4:1459200:1785600:0:124800000" ;;
        *) echo "unknown profile '$1' for the Odin 2 Mini (sd480p)" >&2; exit 1 ;;
    esac
}

device_script() {
cat <<'EOF'
set -u
C=/sys/devices/system/cpu
G=/sys/class/kgsl/kgsl-3d0
SAVE=/data/local/tmp/hl-profile.orig
w() { # write a value, and say so when it did not stick
    [ -e "$1" ] || { echo "missing: $1"; return 0; }
    echo "$2" > "$1" 2>/dev/null || { echo "could not write $2 to $1"; return 0; }
    got=$(cat "$1" 2>/dev/null); [ "$got" = "$2" ] || echo "note: $1 = $got (wanted $2)"
}
in_list() { # in_list N "0-5": is cpu N inside the range?
    lo=${2%-*}; hi=${2#*-}; [ "$1" -ge "$lo" ] && [ "$1" -le "$hi" ]
}
LOG=/data/local/tmp/hl-profile.log
if [ "$1" = limit ] || [ "$1" = restore ]; then
    exec > $LOG 2>&1
    chmod 644 $LOG
fi
case "$1" in
status)
    for n in 0 1 2 3 4 5 6 7; do
        printf "cpu%s online=%s cur=%s\n" $n "$(cat $C/cpu$n/online 2>/dev/null || echo 1)" "$(cat $C/cpu$n/cpufreq/scaling_cur_freq 2>/dev/null || echo -)"
    done
    for p in $C/cpufreq/policy*; do echo "$(basename $p) max=$(cat $p/scaling_max_freq 2>/dev/null || echo '?') min=$(cat $p/scaling_min_freq 2>/dev/null || echo '?')"; done
    echo "gpu $(cat $G/gpu_model 2>/dev/null) cur=$(cat $G/gpuclk) max=$(cat $G/max_gpuclk) busy=$(cat $G/gpu_busy_percentage 2>/dev/null)"
    echo "gpu temp=$(cat $G/temp 2>/dev/null)"
    for z in /sys/class/thermal/thermal_zone*; do t=$(cat $z/type 2>/dev/null); case "$t" in cpu*|gpu*) echo "$t $(cat $z/temp)";; esac; done 2>/dev/null | head -12
    [ -f $SAVE ] && echo "profile active (originals saved in $SAVE)" || echo "no profile active"
    ;;
limit)
    IFS=':' read MID ON P0 P4 P7 GPU <<PROF
$2
PROF
    if [ ! -f $SAVE ]; then
        { for p in $C/cpufreq/policy*; do echo "$p/scaling_max_freq $(cat $p/scaling_max_freq)"; echo "$p/scaling_min_freq $(cat $p/scaling_min_freq)"; done
          echo "$G/max_gpuclk $(cat $G/max_gpuclk)"
          [ -e $G/devfreq/max_freq ] && echo "$G/devfreq/max_freq $(cat $G/devfreq/max_freq)"
          for n in $MID 7; do [ -e $C/cpu$n/core_ctl/min_cpus ] && echo "$C/cpu$n/core_ctl/min_cpus $(cat $C/cpu$n/core_ctl/min_cpus)"; done
          [ -e /proc/sys/kernel/sched_boost ] && echo "/proc/sys/kernel/sched_boost $(cat /proc/sys/kernel/sched_boost)"
          for prm in cpu_min_freq cpu_max_freq; do
              [ -e /sys/module/msm_performance/parameters/$prm ] && for pair in $(cat /sys/module/msm_performance/parameters/$prm); do
                  echo "/sys/module/msm_performance/parameters/$prm $pair"; done
          done
        } > $SAVE
    fi
    [ -e /proc/sys/kernel/sched_boost ] && w /proc/sys/kernel/sched_boost 0
    if [ "${3:-0}" = 1 ]; then
        for svc in vendor.perfservice perf-hal-2-2; do
            [ "$(getprop init.svc.$svc)" = running ] && { stop $svc 2>/dev/null; echo "stopped $svc: $(getprop init.svc.$svc)"; echo "$svc" >> /data/local/tmp/hl-profile.stopped; }
        done
        sleep 1
    fi
    for n in $MID 7; do [ -e $C/cpu$n/core_ctl/min_cpus ] && w $C/cpu$n/core_ctl/min_cpus 0; done
    for n in 1 2 3 4 5 6 7; do
        if in_list $n "$ON"; then w $C/cpu$n/online 1; else w $C/cpu$n/online 0; fi
    done
    capf() { [ -e $C/cpufreq/$1 ] || return 0
             w $C/cpufreq/$1/scaling_min_freq "$(cat $C/cpufreq/$1/cpuinfo_min_freq)"
             w $C/cpufreq/$1/scaling_max_freq "$2"; }
    M=/sys/module/msm_performance/parameters
    if [ -e $M/cpu_min_freq ]; then
        for n in 0 1 2 3 4 5 6 7; do
            if [ $n -lt $MID ]; then f=$P0; elif [ $n = 7 ]; then f=$P7; else f=$P4; fi
            [ "$f" = 0 ] && continue
            echo "$n:$(cat $C/cpu$n/cpufreq/cpuinfo_min_freq 2>/dev/null || echo 0)" > $M/cpu_min_freq 2>/dev/null
            echo "$n:$f" > $M/cpu_max_freq 2>/dev/null
        done
        echo "msm_performance min: $(cat $M/cpu_min_freq)"
        echo "msm_performance max: $(cat $M/cpu_max_freq)"
    fi
    capf policy0 "$P0"
    [ "$P4" != 0 ] && capf policy$MID "$P4"
    [ "$P7" != 0 ] && [ "$(cat $C/cpu7/online)" = 1 ] && capf policy7 "$P7"
    w $G/max_gpuclk "$GPU"
    [ -e $G/devfreq/max_freq ] && w $G/devfreq/max_freq "$GPU"
    if [ -e $G/max_pwrlevel ] && [ -e $G/freq_table_mhz ]; then
        i=0; lvl=""
        for mhz in $(cat $G/freq_table_mhz); do [ $((mhz * 1000000)) -le "$GPU" ] && [ -z "$lvl" ] && lvl=$i; i=$((i + 1)); done
        [ -n "$lvl" ] && w $G/max_pwrlevel "$lvl"
    fi
    sleep 2
    echo "profile applied: online=$ON policy0=$P0 policy$MID=$P4 policy7=$P7 gpu=$GPU"
    echo "after 2 s (as root):"
    for p in $C/cpufreq/policy*; do [ -e $p/scaling_max_freq ] && echo "  $(basename $p) max=$(cat $p/scaling_max_freq) min=$(cat $p/scaling_min_freq) cur=$(cat $p/scaling_cur_freq)"; done
    echo "  gpu max=$(cat $G/max_gpuclk) cur=$(cat $G/gpuclk) max_pwrlevel=$(cat $G/max_pwrlevel 2>/dev/null)"
    echo "  sched_boost=$(cat /proc/sys/kernel/sched_boost 2>/dev/null)"
    [ -e $M/cpu_max_freq ] && echo "  msm_performance min: $(cat $M/cpu_min_freq)" && echo "  msm_performance max: $(cat $M/cpu_max_freq)"
    ;;
restore)
    for n in 1 2 3 4 5 6 7; do w $C/cpu$n/online 1; done
    [ -e $G/max_pwrlevel ] && w $G/max_pwrlevel 0
    if [ -f /data/local/tmp/hl-profile.stopped ]; then
        for svc in $(cat /data/local/tmp/hl-profile.stopped); do start $svc 2>/dev/null; echo "started $svc: $(getprop init.svc.$svc)"; done
        rm -f /data/local/tmp/hl-profile.stopped
    fi
    if [ -f $SAVE ]; then
        while read f v; do case "$f" in */msm_performance/*) echo "$v" > "$f" 2>/dev/null ;; esac; done < $SAVE
        while read f v; do case "$f" in */msm_performance/*) ;; *) w "$f" "$v" ;; esac; done < $SAVE
        rm -f $SAVE
        echo "restored"
    else
        echo "all cores on; no saved values (no profile was active)"
    fi
    ;;
list)
    getprop ro.product.model; getprop ro.board.platform
    for p in $C/cpufreq/policy*; do echo "$p: cpus $(cat $p/related_cpus) | $(cat $p/scaling_available_frequencies)"; done
    echo "gpu $(cat $G/gpu_model 2>/dev/null): $(cat $G/gpu_available_frequencies)"
    ls -d $C/cpu*/core_ctl 2>/dev/null
    ;;
esac
EOF
}

board=$("${adb[@]}" shell getprop ro.board.platform 2>/dev/null | tr -d '\r')
case "$board" in kona) device=rp5 ;; kalama) device=odin2mini ;; *) device="" ;; esac

case "$cmd" in
    list|status|restore) arg="" ;;
    limit) [ -n "$target" ] || { echo "usage: $0 [-s SERIAL] limit sd665|sd680|sd480p|sd695" >&2; exit 1; }
           arg="$(profile "$target")" ;;
    *) echo "usage: $0 [-s SERIAL] list|status|limit <profile>|restore" >&2; exit 1 ;;
esac

as_root() { # as_root <args for the device script>
    tmp=$(mktemp); device_script > "$tmp"
    "${adb[@]}" push -q "$tmp" "$remote" >/dev/null; rm -f "$tmp"
    if [ -n "$root" ]; then
        "${adb[@]}" shell "$root 'sh $remote $*'" 2>&1 | tr -d '\r'
    else
        "${adb[@]}" shell "am broadcast --include-stopped-packages -n com.dfdx047.hlprofile/.Run --es cmd 'sh $remote $*'" 2>&1 \
            | tr -d '\r' | awk '
                /^Broadcast completed:/ { on = 1; sub(/^Broadcast completed: result=[-0-9]+, data="/, ""); }
                on { print }' | sed '$ s/"$//'
    fi
}

uid_check() {
    if [ -n "$root" ]; then
        uid=$("${adb[@]}" shell "$root 'id -u'" 2>/dev/null | tr -d '\r')
    else
        res=$("${adb[@]}" shell "am broadcast --include-stopped-packages -n com.dfdx047.hlprofile/.Run --es cmd 'id -u'" 2>&1 | tr -d '\r' | grep '^Broadcast completed' || true)
        uid=$(echo "$res" | sed -n 's/.*data="\([0-9]*\).*/\1/p')
        [ -n "$res" ] || { echo "no answer from the hlprofile app: install it (adb install hlprofile-debug.apk)" >&2; exit 1; }
        case "$res" in *result=0,*) ;; *) echo "hlprofile: $res" >&2; exit 1 ;; esac
    fi
    [ "$uid" = 0 ] || { echo "not root (uid '$uid'). AYN/Retroid: install the hlprofile app and leave HL_ROOT empty; other devices: HL_ROOT=\"su -c\"" >&2; exit 1; }
}

if [ "$cmd" = limit ] || [ "$cmd" = restore ]; then
    uid_check
    as_root "$cmd" "${arg:-x}" "${HL_STOP_PERF:-0}" >/dev/null
    "${adb[@]}" shell "cat /data/local/tmp/hl-profile.log" 2>/dev/null | tr -d '\r' || echo "(no log from the device)"
else
    tmp=$(mktemp); device_script > "$tmp"
    "${adb[@]}" push -q "$tmp" "$remote" >/dev/null; rm -f "$tmp"
    "${adb[@]}" shell "sh $remote $cmd"
fi
