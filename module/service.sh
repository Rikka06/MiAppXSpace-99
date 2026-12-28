#!/system/bin/sh
# Modifications Copyright (c) 2026 RikkaX | https://github.com/Rikka06/MiAppXSpace-99
# PolyForm Noncommercial License 1.0.0 (noncommercial only; upstream isxlan0/MiAppRepeatedlyPass is MIT)
MODDIR=${0%/*}
REG_DIR="${MIAPP_REG_DIR:-/data/system/miapp_xspace}"
REG_LEGACY_DIR="${MIAPP_REG_LEGACY_DIR:-/data/system/miapp_instances}"
HOME_FILES_DIR="${MIAPP_HOME_FILES_DIR:-/data/user_de/0/com.miui.home/files}"
PACKAGES_XML="${MIAPP_PACKAGES_XML:-/data/system/packages.xml}"
INOTIFYD="${MIAPP_INOTIFYD:-/system/bin/inotifyd}"
CHCON="${MIAPP_CHCON:-/system/bin/chcon}"
if [ -n "$MIAPP_STAT" ]; then
  STAT="$MIAPP_STAT"
elif [ -x /system/bin/stat ]; then
  STAT=/system/bin/stat
else
  STAT=stat
fi
if [ -n "$MIAPP_LS" ]; then
  LS="$MIAPP_LS"
elif [ -x /system/bin/ls ]; then
  LS=/system/bin/ls
else
  LS=ls
fi

# Extract a validated SELinux context (must have at least 3 colon-separated fields).
# Under KSU ASH_STANDALONE=1, busybox stat -c '%C' prints literal "C" instead of failing.
selinux_context() {
  ctx="$("$STAT" -c '%C' "$1" 2>/dev/null)"
  case "$ctx" in
    *:*:*:*|*:*:*)
      case "$ctx" in
        *[[:space:]]*|*\?*) ctx= ;;
      esac
      ;;
    *) ctx= ;;
  esac
  if [ -z "$ctx" ]; then
    ctx="$("$LS" -Zd "$1" 2>/dev/null | sed -n 's/^\([^[:space:]:]*:[^[:space:]:]*:[^[:space:]]*\)[[:space:]].*/\1/p')"
  fi
  case "$ctx" in
    *:*:*) printf '%s\n' "$ctx" ;;
  esac
}

registry_dir() {
  if [ -d "$REG_LEGACY_DIR" ]; then printf '%s\n' "$REG_LEGACY_DIR"
  else printf '%s\n' "$REG_DIR"; fi
}

# Fast-publish clean UTF-8 custom-labels.tsv into com.miui.home (<20ms, no app_process).
sync_custom_labels() {
  reg_dir="$(registry_dir)"
  src_custom="$reg_dir/custom-labels.tsv"
  [ -f "$src_custom" ] || return 0
  [ -d "$HOME_FILES_DIR" ] || return 0
  sync_file="$reg_dir/titles.synced"
  dst_custom="$HOME_FILES_DIR/miapp-custom-labels.tsv"
  exec 8> "$MODDIR/custom-labels.lock"
  /system/bin/flock 8 8>&8 || { exec 8>&-; return 1; }
  rc=1
  for _try in 1 2 3; do
    src_stamp="$("$STAT" -c '%Y:%i:%s' "$src_custom" 2>/dev/null)"
    if [ -z "$src_stamp" ]; then rc=0; break; fi
    if [ -f "$dst_custom" ] && [ "$(cat "$sync_file" 2>/dev/null)" = "$src_stamp" ]; then
      rc=0; break
    fi
    owner_group="$("$STAT" -c '%u:%g' "$HOME_FILES_DIR" 2>/dev/null)"
    [ -n "$owner_group" ] || break
    ref_file="$HOME_FILES_DIR/miapp-owner-labels.tsv"
    [ -e "$ref_file" ] || ref_file="$HOME_FILES_DIR"
    label_ctx="$(selinux_context "$ref_file")"
    tmp_custom="$HOME_FILES_DIR/.miapp-custom-labels.tmp.$$"
    if ! (umask 077; cat "$src_custom" > "$tmp_custom") 2>/dev/null; then
      rm -f "$tmp_custom"; break
    fi
    after_stamp="$("$STAT" -c '%Y:%i:%s' "$src_custom" 2>/dev/null)"
    if [ "$after_stamp" != "$src_stamp" ]; then
      rm -f "$tmp_custom"; continue
    fi
    if ! chown "$owner_group" "$tmp_custom" 2>/dev/null || ! chmod 0600 "$tmp_custom" 2>/dev/null; then
      rm -f "$tmp_custom"; break
    fi
    if [ -n "$label_ctx" ]; then
      if ! "$CHCON" "$label_ctx" "$tmp_custom" 2>/dev/null; then
        rm -f "$tmp_custom"; break
      fi
    fi
    if ! mv -f "$tmp_custom" "$dst_custom" 2>/dev/null; then
      rm -f "$tmp_custom"; break
    fi
    tmp_sync="$reg_dir/.titles.synced.tmp.$$"
    if printf '%s\n' "$src_stamp" > "$tmp_sync" 2>/dev/null; then
      chown 0:1000 "$tmp_sync" 2>/dev/null || true
      chmod 0644 "$tmp_sync" 2>/dev/null || true
      reg_ctx="$(selinux_context "$reg_dir")"
      if [ -n "$reg_ctx" ]; then
        "$CHCON" "$reg_ctx" "$tmp_sync" 2>/dev/null || true
      fi
      if ! mv -f "$tmp_sync" "$sync_file" 2>/dev/null; then
        rm -f "$tmp_sync"; break
      fi
    else
      rm -f "$tmp_sync"; break
    fi
    rc=0
    break
  done
  exec 8>&-
  return "$rc"
}

# Invoked directly by inotifyd as: service.sh <events> <dir> <filename>
if [ "$#" -ge 2 ]; then
  [ "$3" = "custom-labels.tsv" ] || exit 0
  [ ! -f "$MODDIR/disable" ] && [ ! -f "$MODDIR/remove" ] || exit 0
  sync_custom_labels
  exit $?
fi

exec 9> "$MODDIR/service.lock"
/system/bin/flock -n 9 9>&9 || exit 0
. "$MODDIR/status-description.sh"
until [ "$(/system/bin/getprop sys.boot_completed)" = 1 ]; do sleep 2; done
"$MODDIR/bin/miapp" status > "$MODDIR/status.log" 2>&1

inotify_pid=
inotify_dir=
cleanup_inotifyd() {
  if [ -n "$inotify_pid" ]; then
    kill "$inotify_pid" 2>/dev/null || true
    inotify_pid=
  fi
}
trap 'cleanup_inotifyd' EXIT
trap 'cleanup_inotifyd; exit 0' HUP INT TERM
ensure_inotifyd() {
  [ -x "$INOTIFYD" ] && [ -x "$MODDIR/service.sh" ] || return 0
  watch_dir="$(registry_dir)"
  [ -d "$watch_dir" ] || return 0
  if [ -n "$inotify_pid" ]; then
    if [ "$inotify_dir" = "$watch_dir" ] && kill -0 "$inotify_pid" 2>/dev/null; then
      return 0
    fi
    cleanup_inotifyd
  fi
  "$INOTIFYD" "$MODDIR/service.sh" "$watch_dir:ny" 9>&- >/dev/null 2>&1 &
  inotify_pid=$!
  inotify_dir="$watch_dir"
}

# Regenerate owner labels only after package/locale changes; custom-labels.tsv is fast-synced.
spaces_booted=0
last_owner_key=
last_clones_key=
last_custom_key=
last_custom=
custom_ready=0
last_state=
custom_labels_state() {
  f="$(registry_dir)/clones.properties"
  if [ -f "$f" ]; then grep '^label\.' "$f" 2>/dev/null | sort; fi
}
sync_titles() {
  sync_custom_labels
  reg_dir="$(registry_dir)"
  clones_path="$reg_dir/clones.properties"
  custom_path="$reg_dir/custom-labels.tsv"
  owner_key="$("$STAT" -c '%Y:%i:%s' "$PACKAGES_XML" 2>/dev/null):$(getprop persist.sys.locale)"
  clones_key="$("$STAT" -c '%Y:%i:%s' "$clones_path" 2>/dev/null)"
  custom_key="$("$STAT" -c '%Y:%i:%s' "$custom_path" 2>/dev/null)"
  custom_by_backend=0
  if [ -n "$custom_key" ] && [ "$custom_key" != "$last_custom_key" ]; then
    custom_by_backend=1
  fi
  need_refresh=0
  if [ "$owner_key" != "$last_owner_key" ]; then
    need_refresh=1
  elif [ "$clones_key" != "$last_clones_key" ]; then
    if [ "$custom_by_backend" = 1 ]; then
      last_clones_key="$clones_key"
      last_custom_key="$custom_key"
      last_custom="$(custom_labels_state)"
      custom_ready=1
      return 0
    fi
    current_custom="$(custom_labels_state)"
    if [ "$current_custom" != "$last_custom" ] || [ ! -f "$custom_path" ]; then
      need_refresh=1
    else
      last_clones_key="$clones_key"
      return 0
    fi
  else
    if [ "$custom_by_backend" = 1 ]; then
      last_custom_key="$custom_key"
    fi
    return 0
  fi
  if [ "$need_refresh" = 1 ]; then
    current_custom="$(custom_labels_state)"
    if "$MODDIR/bin/miapp" refresh-titles > "$MODDIR/titles.log" 2>&1; then
      sync_custom_labels
      last_owner_key="$owner_key"
      last_clones_key="$clones_key"
      last_custom_key="$("$STAT" -c '%Y:%i:%s' "$custom_path" 2>/dev/null)"
      if [ "$custom_ready" = 1 ] && [ "$custom_by_backend" = 0 ] && [ "$current_custom" != "$last_custom" ]; then
        # Dispatch LauncherApps onPackageChanged for external clones.properties edits (ProfileBackend notifies directly).
        changed_targets="$(printf '%s\n%s\n' "$last_custom" "$current_custom" | sort | uniq -u | sed -n 's/^label\.\([0-9][0-9]*\)\.\([^=]*\)=.*/\2 \1/p' | sort -u)"
        printf '%s\n' "$changed_targets" | while IFS=' ' read -r pkg uid; do
          [ -n "$pkg" ] && [ -n "$uid" ] && "$MODDIR/bin/miapp" notify-label "$pkg" "$uid" >> "$MODDIR/titles.log" 2>&1 || true
        done
      fi
      last_custom="$current_custom"
      custom_ready=1
    fi
  fi
}
while [ -d "$MODDIR" ] && [ ! -f "$MODDIR/disable" ] && [ ! -f "$MODDIR/remove" ]; do
  ensure_inotifyd
  if ! /system/bin/timeout -k 2 12 "$MODDIR/bin/miapp" health "$MODDIR" > "$MODDIR/health.log" 2>&1; then
    miapp_description "状态检查失败或超时：查看 health.log"
  fi
  sync_titles
  # CLONE profiles cannot unlock before owner CE storage is unlocked during Direct Boot.
  if [ "$spaces_booted" = 0 ] && { [ "$(/system/bin/getprop sys.user.0.ce_available)" = true ] || [ "$(/system/bin/getprop ro.crypto.state)" != encrypted ]; }; then
    if "$MODDIR/bin/miapp" boot-spaces > "$MODDIR/boot-spaces.log" 2>&1; then
      spaces_booted=1
      # Reclaim legacy empty 900..998 spaces asynchronously after boot-spaces so the service loop never stalls.
      "$MODDIR/bin/miapp" prune-empty 9>&- > "$MODDIR/prune-empty.log" 2>&1 &
    fi
  fi
  # Per-user package state changes even when the shared APK is still installed.
  current_state=$("$STAT" -c '%n:%Y:%i:%s' /data/system/users/userlist.xml /data/system/users/*.xml /data/system/users/*/package-restrictions.xml /data/system/packages.xml 2>/dev/null)
  if [ "$current_state" != "$last_state" ]; then
    if "$MODDIR/bin/miapp" repair-launcher > "$MODDIR/launcher-repair.log" 2>&1; then
      last_state="$current_state"
    fi
  fi
  for _ in 1 2 3 4 5; do
    sleep 3
    [ -d "$MODDIR" ] && [ ! -f "$MODDIR/disable" ] && [ ! -f "$MODDIR/remove" ] || break
    ensure_inotifyd
    sync_titles
  done
done
if [ -d "$MODDIR" ]; then miapp_description "已禁用/待卸载：重启后生效"; fi
