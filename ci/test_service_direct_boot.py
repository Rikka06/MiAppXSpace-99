# Modifications Copyright (c) 2026 RikkaX | https://github.com/Rikka06/MiAppXSpace-99
"""Verify service.sh Direct Boot deferral and fast custom-label publishing."""
from pathlib import Path
import os
import shlex
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
BASH = shutil.which('bash') if os.name != 'nt' else r'C:\Program Files\Git\bin\bash.exe'
INNER_POLL_LOOP = (
    'for _ in 1 2 3 4 5; do\n'
    '    sleep 3\n'
    '    [ -d "$MODDIR" ] && [ ! -f "$MODDIR/disable" ] && [ ! -f "$MODDIR/remove" ] || break\n'
    '    ensure_inotifyd\n'
    '    sync_titles\n'
    '  done'
)


def adapt_service(service_text):
    assert '\r' not in service_text, 'service.sh must keep LF line endings'
    assert INNER_POLL_LOOP in service_text, 'expected inner polling loop in service.sh'
    return (service_text
            .replace('/system/bin/flock', 'fake_flock')
            .replace('/system/bin/getprop', 'fake_getprop')
            .replace('/system/bin/timeout', 'fake_timeout')
            .replace('/system/bin/pidof', 'fake_pidof')
            .replace(INNER_POLL_LOOP, 'fake_sleep')
            .replace('sleep 2', 'fake_sleep'))


@unittest.skipUnless(BASH and Path(BASH).is_file(), 'POSIX shell unavailable')
class ServiceDirectBootTests(unittest.TestCase):
    def run_service(self, *, crypto_state, unlock_on_tick):
        with tempfile.TemporaryDirectory(prefix='miapp-service-') as folder:
            base = Path(folder).resolve()
            mod = base / 'mod'
            (mod / 'bin').mkdir(parents=True)
            (mod / 'module.prop').write_text('id=miapp_xspace\ndescription=old\n', encoding='utf-8')
            (mod / 'status-description.sh').write_text(
                (ROOT / 'module/status-description.sh').read_text(encoding='utf-8'),
                encoding='utf-8', newline='\n')
            events = base / 'events.log'
            tick_file = base / 'tick'
            tick_file.write_text('0\n', encoding='utf-8')
            service_text = (ROOT / 'module/service.sh').read_text(encoding='utf-8')
            self.assertNotIn('\r', service_text, 'service.sh must keep LF line endings')
            adapted = adapt_service(service_text)
            (mod / 'service.sh').write_text(adapted, encoding='utf-8', newline='\n')
            miapp = mod / 'bin/miapp'
            miapp.write_text(
                '#!/bin/sh\n'
                f'printf "%s\\n" "$1" >> {shlex.quote(events.as_posix())}\n'
                'exit 0\n',
                encoding='utf-8', newline='\n')
            harness = (
                f'export MIAPP_REG_DIR={shlex.quote((base / "reg").as_posix())}\n'
                f'export MIAPP_REG_LEGACY_DIR={shlex.quote((base / "legacy").as_posix())}\n'
                f'export MIAPP_HOME_FILES_DIR={shlex.quote((base / "home-missing").as_posix())}\n'
                f'export MIAPP_INOTIFYD={shlex.quote((base / "no-inotifyd").as_posix())}\n'
                'fake_flock() { return 0; }\n'
                'fake_timeout() { shift 3; "$@"; }\n'
                'fake_pidof() { printf "12345\\n"; }\n'
                'kill() { printf "kill:%s\\n" "$*" >> ' + shlex.quote(events.as_posix()) + '; }\n'
                'stat() { printf "1:1:1\\n"; }\n'
                'getprop() { fake_getprop "$@"; }\n'
                'fake_getprop() {\n'
                f'  t=$(cat {shlex.quote(tick_file.as_posix())})\n'
                '  case "$1" in\n'
                '    sys.boot_completed) printf "1\\n";;\n'
                f'    ro.crypto.state) printf "{crypto_state}\\n";;\n'
                '    sys.user.0.ce_available)\n'
                f'      if [ "$t" -ge {unlock_on_tick} ]; then printf "true\\n"; else printf "\\n"; fi;;\n'
                '    persist.sys.locale) printf "zh-CN\\n";;\n'
                '  esac\n'
                '}\n'
                'fake_sleep() {\n'
                f'  t=$(cat {shlex.quote(tick_file.as_posix())})\n'
                '  t=$((t + 1))\n'
                f'  printf "%s\\n" "$t" > {shlex.quote(tick_file.as_posix())}\n'
                f'  printf "tick:%s\\n" "$t" >> {shlex.quote(events.as_posix())}\n'
                f'  if [ "$t" -ge 3 ]; then touch {shlex.quote((mod / "disable").as_posix())}; fi\n'
                '}\n'
                'export -f fake_flock fake_timeout fake_pidof kill stat getprop fake_getprop fake_sleep\n'
                f'bash {shlex.quote((mod / "service.sh").as_posix())}\n'
                'sleep 0.2\n')
            runner = base / 'run.sh'
            runner.write_text(harness, encoding='utf-8', newline='\n')
            result = subprocess.run([BASH, str(runner)], cwd=base, capture_output=True, text=True,
                                    encoding='utf-8', errors='replace', timeout=30)
            self.assertEqual(result.returncode, 0, result.stderr + result.stdout)
            return events.read_text(encoding='utf-8').splitlines()

    def test_encrypted_defers_boot_spaces_until_ce_unlocked_and_runs_once(self):
        events = self.run_service(crypto_state='encrypted', unlock_on_tick=2)
        first_tick = events.index('tick:1')
        second_tick = events.index('tick:2')
        # Before CE unlock (tick 0 and tick 1), health/titles run, boot-spaces/prune-empty must NOT run.
        self.assertIn('health', events[:first_tick])
        self.assertIn('refresh-titles', events[:first_tick])
        self.assertNotIn('boot-spaces', events[:second_tick])
        self.assertNotIn('prune-empty', events[:second_tick])
        # After CE unlock (tick 2), boot-spaces and prune-empty each run once, in order.
        self.assertEqual(events.count('boot-spaces'), 1)
        self.assertEqual(events.count('prune-empty'), 1)
        self.assertGreater(events.index('boot-spaces'), second_tick)
        self.assertGreater(events.index('prune-empty'), events.index('boot-spaces'))

    def test_unencrypted_runs_boot_spaces_immediately_once(self):
        events = self.run_service(crypto_state='unencrypted', unlock_on_tick=99)
        first_tick = events.index('tick:1')
        self.assertIn('boot-spaces', events[:first_tick])
        self.assertEqual(events.count('boot-spaces'), 1)
        self.assertEqual(events.count('prune-empty'), 1)
        self.assertGreater(events.index('prune-empty'), events.index('boot-spaces'))

    def test_custom_label_changes_notify_without_killing_launcher(self):
        with tempfile.TemporaryDirectory(prefix='miapp-service-labels-') as folder:
            base = Path(folder).resolve()
            mod = base / 'mod'
            reg = base / 'reg'
            (mod / 'bin').mkdir(parents=True)
            reg.mkdir(parents=True)
            (mod / 'module.prop').write_text('id=miapp_xspace\ndescription=old\n', encoding='utf-8')
            (mod / 'status-description.sh').write_text(
                (ROOT / 'module/status-description.sh').read_text(encoding='utf-8'),
                encoding='utf-8', newline='\n')
            clones = reg / 'clones.properties'
            clones.write_text('space.998=1001\n', encoding='utf-8', newline='\n')
            events = base / 'events.log'
            tick_file = base / 'tick'
            tick_file.write_text('0\n', encoding='utf-8')
            service_text = (ROOT / 'module/service.sh').read_text(encoding='utf-8')
            for line in service_text.splitlines():
                if 'kill ' in line:
                    self.assertIn('inotify_pid', line, 'service.sh must only kill its own inotifyd child, never com.miui.home')
            self.assertNotIn('force-stop', service_text)
            adapted = adapt_service(service_text)
            (mod / 'service.sh').write_text(adapted, encoding='utf-8', newline='\n')
            miapp = mod / 'bin/miapp'
            miapp.write_text(
                '#!/bin/sh\n'
                f'printf "%s\\n" "$*" >> {shlex.quote(events.as_posix())}\n'
                'exit 0\n',
                encoding='utf-8', newline='\n')
            harness = (
                f'export MIAPP_REG_DIR={shlex.quote(reg.as_posix())}\n'
                f'export MIAPP_REG_LEGACY_DIR={shlex.quote((base / "missing-legacy").as_posix())}\n'
                f'export MIAPP_HOME_FILES_DIR={shlex.quote((base / "home-missing").as_posix())}\n'
                f'export MIAPP_INOTIFYD={shlex.quote((base / "no-inotifyd").as_posix())}\n'
                'fake_flock() { return 0; }\n'
                'fake_timeout() { shift 3; "$@"; }\n'
                'stat() {\n'
                '  if [ "$2" = "%Y:%i:%s" ] && [ "$3" = ' + shlex.quote((reg / "custom-labels.tsv").as_posix()) + ' ]; then return 1; fi\n'
                '  printf "%s\\n" "$(cat ' + shlex.quote(tick_file.as_posix()) + ')"\n'
                '}\n'
                'getprop() { fake_getprop "$@"; }\n'
                'fake_getprop() {\n'
                '  case "$1" in\n'
                '    sys.boot_completed) printf "1\\n";;\n'
                '    ro.crypto.state) printf "unencrypted\\n";;\n'
                '    persist.sys.locale) printf "zh-CN\\n";;\n'
                '  esac\n'
                '}\n'
                'fake_sleep() {\n'
                f'  t=$(cat {shlex.quote(tick_file.as_posix())})\n'
                '  t=$((t + 1))\n'
                f'  printf "%s\\n" "$t" > {shlex.quote(tick_file.as_posix())}\n'
                f'  printf "tick:%s\\n" "$t" >> {shlex.quote(events.as_posix())}\n'
                f'  if [ "$t" = 1 ]; then printf "space.998=1001\\nlabel.998.com.facebook.aura=Work\\n" > {shlex.quote(clones.as_posix())}; fi\n'
                f'  if [ "$t" = 2 ]; then printf "space.998=1001\\nlabel.998.com.facebook.aura=Play\\nlabel.999.com.tencent.mm=WX\\n" > {shlex.quote(clones.as_posix())}; fi\n'
                f'  if [ "$t" = 3 ]; then printf "space.998=1001\\n" > {shlex.quote(clones.as_posix())}; fi\n'
                f'  if [ "$t" -ge 4 ]; then touch {shlex.quote((mod / "disable").as_posix())}; fi\n'
                '}\n'
                'export -f fake_flock fake_timeout stat getprop fake_getprop fake_sleep\n'
                f'bash {shlex.quote((mod / "service.sh").as_posix())}\n')
            runner = base / 'run.sh'
            runner.write_text(harness, encoding='utf-8', newline='\n')
            result = subprocess.run([BASH, str(runner)], cwd=base, capture_output=True, text=True,
                                    encoding='utf-8', errors='replace', timeout=30)
            self.assertEqual(result.returncode, 0, result.stderr + result.stdout)
            lines = events.read_text(encoding='utf-8').splitlines()
            t1 = lines.index('tick:1')
            t2 = lines.index('tick:2')
            t3 = lines.index('tick:3')
            t4 = lines.index('tick:4')
            self.assertFalse(any(l.startswith('notify-label') for l in lines[:t1]), 'boot must not dispatch notify-label')
            self.assertIn('notify-label com.facebook.aura 998', lines[t1:t2])
            self.assertIn('notify-label com.facebook.aura 998', lines[t2:t3])
            self.assertIn('notify-label com.tencent.mm 999', lines[t2:t3])
            self.assertIn('notify-label com.facebook.aura 998', lines[t3:t4])
            self.assertIn('notify-label com.tencent.mm 999', lines[t3:t4])

    def test_fast_custom_labels_sync_avoids_refresh_titles_and_duplicate_notify(self):
        with tempfile.TemporaryDirectory(prefix='miapp-service-fast-') as folder:
            base = Path(folder).resolve()
            mod = base / 'mod'
            reg = base / 'reg'
            home_files = base / 'home_files'
            (mod / 'bin').mkdir(parents=True)
            reg.mkdir(parents=True)
            home_files.mkdir(parents=True)
            (mod / 'module.prop').write_text('id=miapp_xspace\ndescription=old\n', encoding='utf-8')
            (mod / 'status-description.sh').write_text(
                (ROOT / 'module/status-description.sh').read_text(encoding='utf-8'),
                encoding='utf-8', newline='\n')
            packages_xml = base / 'packages.xml'
            packages_xml.write_text('<packages/>\n', encoding='utf-8', newline='\n')
            owner_tsv = home_files / 'miapp-owner-labels.tsv'
            owner_tsv.write_text('com.facebook.aura\tMuse\n', encoding='utf-8', newline='\n')
            clones = reg / 'clones.properties'
            clones.write_text('space.997=1002\n', encoding='utf-8', newline='\n')
            src_custom = reg / 'custom-labels.tsv'
            src_custom.write_text('', encoding='utf-8', newline='\n')
            events = base / 'events.log'
            ops_log = base / 'ops.log'
            tick_file = base / 'tick'
            tick_file.write_text('0\n', encoding='utf-8')
            fake_chcon = base / 'fake_chcon'
            fake_chcon.write_text(
                '#!/bin/sh\n'
                f'printf "chcon:%s:%s\\n" "$1" "$(basename "$2")" >> {shlex.quote(ops_log.as_posix())}\n'
                'exit 0\n',
                encoding='utf-8', newline='\n')
            os.chmod(fake_chcon, 0o755)
            service_text = (ROOT / 'module/service.sh').read_text(encoding='utf-8')
            (mod / 'service.sh').write_text(adapt_service(service_text), encoding='utf-8', newline='\n')
            miapp = mod / 'bin/miapp'
            miapp.write_text(
                '#!/bin/sh\n'
                f'printf "%s\\n" "$*" >> {shlex.quote(events.as_posix())}\n'
                'exit 0\n',
                encoding='utf-8', newline='\n')
            harness = (
                f'export MIAPP_REG_DIR={shlex.quote(reg.as_posix())}\n'
                f'export MIAPP_REG_LEGACY_DIR={shlex.quote((base / "missing-legacy").as_posix())}\n'
                f'export MIAPP_HOME_FILES_DIR={shlex.quote(home_files.as_posix())}\n'
                f'export MIAPP_PACKAGES_XML={shlex.quote(packages_xml.as_posix())}\n'
                f'export MIAPP_INOTIFYD={shlex.quote((base / "no-inotifyd").as_posix())}\n'
                f'export MIAPP_CHCON={shlex.quote(fake_chcon.as_posix())}\n'
                'fake_flock() { return 0; }\n'
                'fake_timeout() { shift 3; "$@"; }\n'
                'chown() { printf "chown:%s:%s\\n" "$1" "$(basename "$2")" >> ' + shlex.quote(ops_log.as_posix()) + '; return 0; }\n'
                'chmod() { printf "chmod:%s:%s\\n" "$1" "$(basename "$2")" >> ' + shlex.quote(ops_log.as_posix()) + '; command chmod "$@"; }\n'
                'stat() {\n'
                '  if [ "$1" = "-c" ] && [ "$2" = "%u:%g" ]; then printf "10147:10147\\n"; return 0; fi\n'
                '  if [ "$1" = "-c" ] && [ "$2" = "%C" ]; then\n'
                f'    if [ "$3" = {shlex.quote(reg.as_posix())} ]; then printf "u:object_r:system_data_file:s0\\n"; return 0; fi\n'
                '    printf "u:object_r:app_data_file:s0:c512,c768\\n"; return 0\n'
                '  fi\n'
                '  command stat "$@"\n'
                '}\n'
                'getprop() { fake_getprop "$@"; }\n'
                'fake_getprop() {\n'
                '  case "$1" in\n'
                '    sys.boot_completed) printf "1\\n";;\n'
                '    ro.crypto.state) printf "unencrypted\\n";;\n'
                '    persist.sys.locale) printf "zh-CN\\n";;\n'
                '  esac\n'
                '}\n'
                'fake_sleep() {\n'
                f'  t=$(cat {shlex.quote(tick_file.as_posix())})\n'
                '  t=$((t + 1))\n'
                f'  printf "%s\\n" "$t" > {shlex.quote(tick_file.as_posix())}\n'
                f'  printf "tick:%s\\n" "$t" >> {shlex.quote(events.as_posix())}\n'
                f'  if [ "$t" = 1 ]; then\n'
                f'    printf "space.997=1002\\nlabel.997.com.facebook.aura=MUSE\\n" > {shlex.quote((reg / "clones.new").as_posix())}\n'
                f'    mv -f {shlex.quote((reg / "clones.new").as_posix())} {shlex.quote(clones.as_posix())}\n'
                f'    printf "997:com.facebook.aura\\tMUSE\\n" > {shlex.quote((reg / "custom.new").as_posix())}\n'
                f'    mv -f {shlex.quote((reg / "custom.new").as_posix())} {shlex.quote(src_custom.as_posix())}\n'
                f'  fi\n'
                f'  if [ "$t" = 2 ]; then\n'
                f'    printf "snapshot1:%s\\n" "$(cat {shlex.quote((home_files / "miapp-custom-labels.tsv").as_posix())})" >> {shlex.quote(ops_log.as_posix())}\n'
                f'    printf "synced1:%s\\n" "$(cat {shlex.quote((reg / "titles.synced").as_posix())})" >> {shlex.quote(ops_log.as_posix())}\n'
                f'    printf "space.997=1002\\n" > {shlex.quote((reg / "clones.new").as_posix())}\n'
                f'    mv -f {shlex.quote((reg / "clones.new").as_posix())} {shlex.quote(clones.as_posix())}\n'
                f'    : > {shlex.quote((reg / "custom.new").as_posix())}\n'
                f'    mv -f {shlex.quote((reg / "custom.new").as_posix())} {shlex.quote(src_custom.as_posix())}\n'
                f'  fi\n'
                f'  if [ "$t" -ge 3 ]; then touch {shlex.quote((mod / "disable").as_posix())}; fi\n'
                '}\n'
                'export -f fake_flock fake_timeout chown chmod stat getprop fake_getprop fake_sleep\n'
                f'bash {shlex.quote((mod / "service.sh").as_posix())}\n')
            runner = base / 'run.sh'
            runner.write_text(harness, encoding='utf-8', newline='\n')
            result = subprocess.run([BASH, str(runner)], cwd=base, capture_output=True, text=True,
                                    encoding='utf-8', errors='replace', timeout=30)
            self.assertEqual(result.returncode, 0, result.stderr + result.stdout)
            lines = events.read_text(encoding='utf-8').splitlines()
            ops = ops_log.read_text(encoding='utf-8').splitlines()
            # Boot runs refresh-titles once; backend renames via custom-labels.tsv must NOT rerun refresh-titles or notify-label.
            self.assertEqual(lines.count('refresh-titles'), 1, lines)
            self.assertFalse(any(l.startswith('notify-label') for l in lines), lines)
            # Tick 1 published MUSE; Tick 2 cleared custom labels to 0 bytes cleanly.
            self.assertIn('snapshot1:997:com.facebook.aura\tMUSE', ops)
            self.assertTrue(any(l.startswith('synced1:') and len(l.split(':')) == 4 for l in ops), ops)
            dst_custom = home_files / 'miapp-custom-labels.tsv'
            self.assertTrue(dst_custom.is_file())
            self.assertEqual(dst_custom.read_text(encoding='utf-8'), '')
            self.assertTrue((reg / 'titles.synced').read_text(encoding='utf-8').strip().endswith(':0'))
            self.assertTrue(any(l.startswith('chown:10147:10147:.miapp-custom-labels.tmp.') for l in ops), ops)
            self.assertTrue(any(l.startswith('chmod:0600:.miapp-custom-labels.tmp.') for l in ops), ops)
            self.assertTrue(any(l.startswith('chcon:u:object_r:app_data_file:s0:c512,c768:.miapp-custom-labels.tmp.') for l in ops), ops)
            self.assertTrue(any(l.startswith('chmod:0644:.titles.synced.tmp.') for l in ops), ops)
            self.assertTrue(any(l.startswith('chcon:u:object_r:system_data_file:s0:.titles.synced.tmp.') for l in ops), ops)

    def test_inotifyd_triggers_fast_sync_and_cleans_up_on_exit(self):
        with tempfile.TemporaryDirectory(prefix='miapp-service-inotify-') as folder:
            base = Path(folder).resolve()
            mod = base / 'mod'
            reg = base / 'reg'
            home_files = base / 'home_files'
            (mod / 'bin').mkdir(parents=True)
            reg.mkdir(parents=True)
            home_files.mkdir(parents=True)
            (mod / 'module.prop').write_text('id=miapp_xspace\ndescription=old\n', encoding='utf-8')
            (mod / 'status-description.sh').write_text(
                (ROOT / 'module/status-description.sh').read_text(encoding='utf-8'),
                encoding='utf-8', newline='\n')
            (base / 'packages.xml').write_text('<packages/>\n', encoding='utf-8', newline='\n')
            (home_files / 'miapp-owner-labels.tsv').write_text('com.facebook.aura\tMuse\n', encoding='utf-8', newline='\n')
            (reg / 'clones.properties').write_text('space.997=1002\n', encoding='utf-8', newline='\n')
            inotify_log = base / 'inotify.log'
            inotify_done = base / 'inotify.done'
            inotify_killed = base / 'inotify.killed'
            service_text = (ROOT / 'module/service.sh').read_text(encoding='utf-8')
            adapted = adapt_service(service_text).replace('#!/system/bin/sh', '#!/bin/sh', 1)
            service_sh = mod / 'service.sh'
            service_sh.write_text(adapted, encoding='utf-8', newline='\n')
            os.chmod(service_sh, 0o755)
            fake_inotifyd = base / 'fake_inotifyd'
            fake_inotifyd.write_text(
                '#!/bin/sh\n'
                'sleeper=\n'
                f'trap \'[ -n "$sleeper" ] && kill "$sleeper" 2>/dev/null || true; printf "killed\\n" > {shlex.quote(inotify_killed.as_posix())}; exit 0\' TERM INT HUP\n'
                f'printf "started:%s:%s\\n" "$1" "$2" >> {shlex.quote(inotify_log.as_posix())}\n'
                f'printf "997:com.facebook.aura\\tINSTANT\\n" > {shlex.quote((reg / "custom-labels.tsv").as_posix())}\n'
                # Non-custom file must be ignored; custom-labels.tsv must sync immediately.
                f'bash "$1" n {shlex.quote(reg.as_posix())} titles.synced\n'
                f'bash "$1" n {shlex.quote(reg.as_posix())} custom-labels.tsv\n'
                f'touch {shlex.quote(inotify_done.as_posix())}\n'
                'sleep 30 &\n'
                'sleeper=$!\n'
                'wait "$sleeper"\n',
                encoding='utf-8', newline='\n')
            os.chmod(fake_inotifyd, 0o755)
            miapp = mod / 'bin/miapp'
            miapp.write_text('#!/bin/sh\nexit 0\n', encoding='utf-8', newline='\n')
            harness = (
                f'export MIAPP_REG_DIR={shlex.quote(reg.as_posix())}\n'
                f'export MIAPP_REG_LEGACY_DIR={shlex.quote((base / "missing-legacy").as_posix())}\n'
                f'export MIAPP_HOME_FILES_DIR={shlex.quote(home_files.as_posix())}\n'
                f'export MIAPP_PACKAGES_XML={shlex.quote((base / "packages.xml").as_posix())}\n'
                f'export MIAPP_INOTIFYD={shlex.quote(fake_inotifyd.as_posix())}\n'
                'fake_flock() { return 0; }\n'
                'fake_timeout() { shift 3; "$@"; }\n'
                'chown() { return 0; }\n'
                'getprop() { fake_getprop "$@"; }\n'
                'fake_getprop() {\n'
                '  case "$1" in\n'
                '    sys.boot_completed) printf "1\\n";;\n'
                '    ro.crypto.state) printf "unencrypted\\n";;\n'
                '    persist.sys.locale) printf "zh-CN\\n";;\n'
                '  esac\n'
                '}\n'
                'fake_sleep() {\n'
                f'  for _i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20; do [ -f {shlex.quote(inotify_done.as_posix())} ] && break; sleep 0.1; done\n'
                f'  touch {shlex.quote((mod / "disable").as_posix())}\n'
                '}\n'
                'export -f fake_flock fake_timeout chown getprop fake_getprop fake_sleep\n'
                f'bash {shlex.quote(service_sh.as_posix())}\n'
                'sleep 0.2\n')
            runner = base / 'run.sh'
            runner.write_text(harness, encoding='utf-8', newline='\n')
            result = subprocess.run([BASH, str(runner)], cwd=base, capture_output=True, text=True,
                                    encoding='utf-8', errors='replace', timeout=30)
            self.assertEqual(result.returncode, 0, result.stderr + result.stdout)
            started = inotify_log.read_text(encoding='utf-8').strip()
            self.assertIn(f':{reg.as_posix()}:ny', started)
            self.assertEqual((home_files / 'miapp-custom-labels.tsv').read_text(encoding='utf-8'),
                             '997:com.facebook.aura\tINSTANT\n')
            self.assertTrue((reg / 'titles.synced').is_file())
            self.assertTrue(inotify_killed.is_file(), 'service.sh exit trap must terminate inotifyd child')

    def test_busybox_stat_literal_C_falls_back_to_ls_Zd_and_never_corrupts_selinux(self):
        with tempfile.TemporaryDirectory(prefix='miapp-service-selinux-') as folder:
            base = Path(folder).resolve()
            mod = base / 'mod'
            reg = base / 'reg'
            home_files = base / 'home_files'
            (mod / 'bin').mkdir(parents=True)
            reg.mkdir(parents=True)
            home_files.mkdir(parents=True)
            (mod / 'module.prop').write_text('id=miapp_xspace\ndescription=old\n', encoding='utf-8')
            (mod / 'status-description.sh').write_text(
                (ROOT / 'module/status-description.sh').read_text(encoding='utf-8'),
                encoding='utf-8', newline='\n')
            (home_files / 'miapp-owner-labels.tsv').write_text('com.facebook.aura\tMuse\n', encoding='utf-8', newline='\n')
            (reg / 'custom-labels.tsv').write_text('997:com.facebook.aura\tMUS\n', encoding='utf-8', newline='\n')
            ops_log = base / 'ops.log'
            fake_chcon = base / 'fake_chcon'
            fake_chcon.write_text(
                '#!/bin/sh\n'
                f'printf "chcon:%s:%s\\n" "$1" "$(basename "$2")" >> {shlex.quote(ops_log.as_posix())}\n'
                'exit 0\n',
                encoding='utf-8', newline='\n')
            os.chmod(fake_chcon, 0o755)
            service_text = (ROOT / 'module/service.sh').read_text(encoding='utf-8')
            self.assertIn('/system/bin/stat', service_text)
            service_sh = mod / 'service.sh'
            service_sh.write_text(adapt_service(service_text), encoding='utf-8', newline='\n')
            # Simulate KSU ASH_STANDALONE=1 busybox stat where `stat -c '%C'` prints literal "C"!
            harness = (
                f'export MIAPP_REG_DIR={shlex.quote(reg.as_posix())}\n'
                f'export MIAPP_REG_LEGACY_DIR={shlex.quote((base / "missing-legacy").as_posix())}\n'
                f'export MIAPP_HOME_FILES_DIR={shlex.quote(home_files.as_posix())}\n'
                f'export MIAPP_CHCON={shlex.quote(fake_chcon.as_posix())}\n'
                'export MIAPP_STAT=fake_busybox_stat\n'
                'export MIAPP_LS=fake_ls\n'
                'fake_flock() { return 0; }\n'
                'chown() { return 0; }\n'
                'fake_busybox_stat() {\n'
                '  if [ "$1" = "-c" ] && [ "$2" = "%C" ]; then printf "C\\n"; return 0; fi\n'
                '  if [ "$1" = "-c" ] && [ "$2" = "%u:%g" ]; then printf "10147:10147\\n"; return 0; fi\n'
                '  command stat "$@"\n'
                '}\n'
                'fake_ls() {\n'
                f'  if [ "$2" = {shlex.quote(reg.as_posix())} ]; then printf "u:object_r:system_data_file:s0 %s\\n" "$2"; return 0; fi\n'
                '  printf "u:object_r:app_data_file:s0:c512,c768 %s\\n" "$2"\n'
                '}\n'
                'export -f fake_flock chown fake_busybox_stat fake_ls\n'
                f'bash {shlex.quote(service_sh.as_posix())} n {shlex.quote(reg.as_posix())} custom-labels.tsv\n')
            runner = base / 'run.sh'
            runner.write_text(harness, encoding='utf-8', newline='\n')
            result = subprocess.run([BASH, str(runner)], cwd=base, capture_output=True, text=True,
                                    encoding='utf-8', errors='replace', timeout=30)
            self.assertEqual(result.returncode, 0, result.stderr + result.stdout)
            ops = ops_log.read_text(encoding='utf-8').splitlines()
            self.assertFalse(any(l.startswith('chcon:C:') for l in ops), f'must never pass literal C to chcon: {ops}')
            self.assertTrue(any(l.startswith('chcon:u:object_r:app_data_file:s0:c512,c768:.miapp-custom-labels.tmp.') for l in ops), ops)
            self.assertTrue(any(l.startswith('chcon:u:object_r:system_data_file:s0:.titles.synced.tmp.') for l in ops), ops)


if __name__ == '__main__':
    unittest.main()
