#!/system/bin/sh
# Modifications Copyright (c) 2026 RikkaX | https://github.com/Rikka06/MiAppXSpace-99
# PolyForm Noncommercial License 1.0.0 (noncommercial only; upstream isxlan0/MiAppRepeatedlyPass is MIT)
# Plain UTF-8 for manager display. Keep properties other than description intact.
miapp_description() {
  description="[$1] 额外增加系统分身数量，最多支持 100 个分身（系统 1 个 + 模块 99 个）| by RikkaX | GitHub: Rikka06/MiAppXSpace-99"
  { while IFS= read -r line || [ -n "$line" ]; do
      case "$line" in description=*) printf 'description=%s\n' "$description";; *) printf '%s\n' "$line";; esac
    done < "$MODDIR/module.prop"
  } > "$MODDIR/module.prop.health.tmp" && chmod 0644 "$MODDIR/module.prop.health.tmp" && mv -f "$MODDIR/module.prop.health.tmp" "$MODDIR/module.prop"
}
miapp_native_status() {
  { printf 'boot=%s\n' "$(cat /proc/sys/kernel/random/boot_id)"; printf 'state=%s\ndetail=%s\n' "$1" "$2";
  } > "$MODDIR/native-boot.status.tmp" && mv -f "$MODDIR/native-boot.status.tmp" "$MODDIR/native-boot.status"
}
