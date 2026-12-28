# MiApp XSpace (99-Slot Fork)

[中文](#中文) | [English](#english)

---

## 中文

二改自 [isxlan0/MiAppRepeatedlyPass](https://github.com/isxlan0/MiAppRepeatedlyPass)（`1.0.8`，MIT，Copyright (c) 2026 Xiao Lan）。额外应用分身槽位由 2 个扩为 99 个（`998..900`），加系统自带分身 `999` 共 100 个分身位（含主应用 `0` 共 101 份）。配套独立模块：[Rikka06/VpnCloneHook](https://github.com/Rikka06/VpnCloneHook)。

### 实测环境

仅在以下环境实测，多开应用至 **15 个**运行正常；其他机型、ROM 与满 99 槽位未测。

| 项目 | 版本 |
| :--- | :--- |
| 机型 | Xiaomi 15 (`24129PN74C` / `dada`) |
| 系统 | `OS4.0.0.6.XOCCNXM`（Android 17，SDK 37） |
| 内核 | `6.6.77-android15-8-gf9a1d4bd8353-abogki440974771-4k` |
| Root / 元模块 | KernelSU `4.2.1-r2` (`41068`) / NoMount `v2.4.0` (`875`) |
| Hook | LSPosed `v2.2.1` (`7912`, libxposed API 102) / Zygisk Next `1.5.2` (`864`) |

### 改动内容

- **扩容至 99 槽**：`CloneSlots.java`、`CloneRegistry.java` 扩为 `998..900`（`LIMIT=100`），去掉占用自动顺延；`ProfileHook.java`、`ProfileBackend.java`、`ProfileControl.java` 显式传 `userId`，模块入口拒绝 `999`，等 `CloneRegistry.write()` 落盘后返回；同步 `AppInfo.java`、`strings.xml`、`module/{customize.sh,module.prop,status-description.sh}` 文案与署名。
- **拆分 `999` 与 `998..900`**：`NativePages.java`、`StockClone.java` 拆分 `stock-instance` 与 `module-instances` 查询，应用分身列表改为从 slot 3（`998`）开始，系统分身 `999` 默认名去掉末尾 `2`；`ProfileBackend.java`、`SecurityUi.java` 解除模块分身存在时禁止删除 `999` 的限制；`ProfileHook.java` hook `isXSpaceActive()` 保障仅保留模块分身时重启路由正常；手机管家「应用管理」保留 `999` 显示。
- **自定义名称与长按「管理分身」**：支持在「个性设置 -> 系统分身名称」与二级「分身管理」自定义/恢复分身名称，保存后通过 MIUIX 弹窗询问是否重启桌面生效；`ShortcutRenameHooks.java` 仅对 `900..999` 分身在桌面长按菜单注入「管理分身」，点击直达「分身管理」页；弹窗与输入框全部统一为 MIUIX 原生控件。
- **选择弹窗滚动与空分身自动回收**：`SecurityUi.java` 改为可滚动列表支持最多 101 个实例同时展示与点击；`ProfileBackend.java`、`ProfileReset.java`、`AccountResetUi.java`、`LauncherCleanup.java`、`module/service.sh` 支持应用内删除与桌面/系统卸载后自动回收已空的 `900..998` 子用户（开机同步清理历史残留，修复 LSPosed 管理器空 `MiA...` 残留标签与 `launcher4x7.db` 残留图标）。
- **NoMount、Direct Boot 与健康校验**：`module/prepare-native.sh` 在检测到 NoMount `hyper_os` 规则时先 `nm module unload` 再读原厂库，退出时 `trap` 恢复；`dart_badge.cpp` 将 `miapp-native.status` 写入 DE 目录并增加重试；`service.sh` 延后 `boot-spaces` 至 CE 解锁后执行并修复 BusyBox `stat` SELinux 上下文问题；`ModuleHealth.java` 核对三个 `/system_ext/lib64/*.so` 实际 SHA-256 与 `miapp-native.status`。
- **原生修复**：`dart_badge.cpp` 修正 `cmp w16, #99`（`0x71018c1f` -> `0x71018e1f`）；`runtime_titles.cpp` 扩至 `900..999`（`999` 默认无后缀、`998..900` 为 `3..101`，支持 `miapp-custom-labels.tsv` 热重载）；`runtime_scan.cpp` 收窄至 `.apk`、`/libapp.so`、`/libapp_launcher.so` 并改用 `open` + `pread` 读 ELF 魔数，修复开机扫描 `libappfuse.so` 的 `SIGSEGV`。

### 分身编号

| 名称（示例） | `userId` | 类型 |
| :--- | :--- | :--- |
| 应用 | `0` | 主应用 |
| 应用 | `999` | 系统自带分身（默认无后缀，可自定义改名） |
| 应用 3 | `998` | 模块槽位 1 |
| ... | ... | ... |
| 应用 101 | `900` | 模块槽位 99 |

### 安装

前置：Magisk 或 KernelSU（KernelSU 需先装并重启激活支持系统文件映射的元模块，实测 NoMount `v2.4.0`）、支持 libxposed API 102 的 LSPosed + Zygisk。

1. 从 [Releases](https://github.com/Rikka06/MiAppXSpace-99/releases) 下载最新 `MiAppXSpace-1.0.9.zip` 并刷入（内含自动安装的 Hook APK）。
2. 在 LSPosed 启用 **MiApp XSpace**，勾选 `system`、`com.miui.home`、`com.miui.securitycore`、`com.miui.securitycenter`、`com.android.systemui`、`com.android.settings`。
3. 重启后在「应用设置 -> 应用双开」管理分身。
4. Android 17 下若主用户开代理应用时分身断网，另装 [VpnCloneHook](https://github.com/Rikka06/VpnCloneHook)。

Release ZIP 使用本地测试证书签名，与上游官方签名不同，不可直接互相覆盖。

### 有无元模块的区别

元模块仅负责把 3 个转发库（`libhyper_os_security_public.so`、`libhyper_os_bundle_public.so`、`libhyper_os_bundle_private.dylib.so`）映射进 `/system_ext/lib64/`；LSPosed Java Hook 不依赖它。

| 项目 | 有元模块 | 无元模块 |
| :--- | :--- | :--- |
| 创建、启动、独立数据 | 正常 | 正常 |
| 系统分身 `999` | 正常 | 正常 |
| `900..998` 图标角标 | 正常映射到 `999` 样式 | 异常（出现蓝色公文包等错位角标） |
| `900..998` 数字后缀 | Java 与原生层均生效 | `DisplayHooks.java` 链路仍正常；原生 `get_text` / `SseEncode` 链路缺后缀 |
| `Security_is_xspace_user_id` | 识别 `900..999` | 只认 `999`（桌面外调用点未逐一确认） |
| `miapp-native.status` | 正常生成 | 不生成（`ModuleHealth.java` 报错） |

### 卸载与残留

`uninstall.sh` 仅 `exit 0`。卸载模块会删除 `/data/adb/modules/miapp_xspace/`，重启后原生库恢复原厂（系统分区未修改），但以下会保留：
- `user 989..998` 分身用户及其数据（`999` 为系统分身）
- `io.github.isxlan0.miappxspace` APK 及 LSPosed 配置
- `/data/system/miapp_xspace/`（`clones.properties`、`hook.status`、`profile-control.lock`）
- `/data/user/0/com.miui.home/files/miapp-native.status`
- `/data/adb/miapp_xspace-prepare.log`
- `/data/system/package_cache/`、`/data/system/graphicsstats/`、`/data/misc/profiles/ref/` 下常规缓存

彻底清理顺序：删除不需要的 `989..998` 用户（`pm remove-user <id>`）-> 关闭并卸载 `io.github.isxlan0.miappxspace` -> 卸载 `miapp_xspace` -> 删除上述 3 处路径 -> 重启。

### 构建

Windows x64：Python 3.10+、JDK 17+（编译目标 Java 17）、Android SDK Build Tools `37.0.0`、`platforms/android-37.0/android.jar`、NDK `30.0.16248370`（仅装 `29.0.14206865` 时需覆盖脚本路径）。`prepare_dependencies.py` 从 Maven Central 下载 `libxposed 102.0.0` 并校验 SHA-256。

```powershell
python build.py
python ci/check_modern.py
python ci/verify_package.py
```

输出：`dist/bridge.apk`、`dist/MiAppXSpace-1.0.9.zip`。本地签名 `.local/signing.p12` 已被 `.gitignore` 忽略。

### 未完成项

- 左下角自定义数字原生角标未做（`libhyper_os_bundle_private.dylib.so` 的 40 字节 `RustBadgeResult` 结构未确认）。

### 来源与许可

- 上游：[isxlan0/MiAppRepeatedlyPass](https://github.com/isxlan0/MiAppRepeatedlyPass)（Copyright (c) 2026 Xiao Lan，MIT，见 [LICENSE-UPSTREAM-MIT](LICENSE-UPSTREAM-MIT)）。
- 依赖与参考：[libxposed/api](https://github.com/libxposed/api)、[LSPosed/LSPosed](https://github.com/LSPosed/LSPosed)、[tiann/KernelSU](https://github.com/tiann/KernelSU)、[maxsteeel/nomount](https://github.com/maxsteeel/nomount)、[topjohnwu/Magisk](https://github.com/topjohnwu/Magisk)、[AOSP](https://android.googlesource.com/platform/frameworks/base/)。
- 本仓库新增与修改部分采用 **PolyForm Noncommercial License 1.0.0**（Copyright (c) 2026 RikkaX，见 [LICENSE](LICENSE)）：允许非商业修改与分发，禁止商用。转发库基于设备自身 ROM 原件生成，仓库与 Release 不含 ROM 原件。
- 按现状提供，风险自担；禁止用于违法与商业用途。

---

## English

Fork of [isxlan0/MiAppRepeatedlyPass](https://github.com/isxlan0/MiAppRepeatedlyPass) (`1.0.8`, MIT, Copyright (c) 2026 Xiao Lan). Expands extra app-clone slots from 2 to 99 (`998..900`), giving 100 clone slots with stock `999` (101 instances including owner `0`). Companion standalone module: [Rikka06/VpnCloneHook](https://github.com/Rikka06/VpnCloneHook).

### Test Environment

Tested only on the environment below, up to **15 cloned apps** without issues. Other devices, ROMs, and filling all 99 slots are untested.

| Item | Version |
| :--- | :--- |
| Device | Xiaomi 15 (`24129PN74C` / `dada`) |
| OS | `OS4.0.0.6.XOCCNXM` (Android 17, SDK 37) |
| Kernel | `6.6.77-android15-8-gf9a1d4bd8353-abogki440974771-4k` |
| Root / Metamodule | KernelSU `4.2.1-r2` (`41068`) / NoMount `v2.4.0` (`875`) |
| Hook | LSPosed `v2.2.1` (`7912`, libxposed API 102) / Zygisk Next `1.5.2` (`864`) |

### Changes vs Upstream

- **99-slot expansion**: `CloneSlots.java` and `CloneRegistry.java` cover `998..900` (`LIMIT=100`) without auto-shifting; `ProfileHook.java`, `ProfileBackend.java`, and `ProfileControl.java` pass explicit `userId`, reject `999` in the module creation entry, and wait for `CloneRegistry.write()`; attribution and labels updated in `AppInfo.java`, `strings.xml`, and `module/{customize.sh,module.prop,status-description.sh}`.
- **Split `999` and `998..900`**: `NativePages.java` and `StockClone.java` separate `stock-instance` and `module-instances` queries, starting the app-clone list at slot 3 (`998`) and dropping the trailing `2` from stock `999`'s default label; `ProfileBackend.java` and `SecurityUi.java` allow deleting `999` while module clones exist; `ProfileHook.java` hooks `isXSpaceActive()` to preserve routing after reboot when only module clones exist; `ManagementHooks.java` keeps `999` visible.
- **Custom rename & long-press "Manage clone"**: Supports per-clone custom names across settings, chooser, app management, recents, and launcher with a MIUIX confirmation dialog offering to restart the launcher to apply desktop label changes; `ShortcutRenameHooks.java` adds a "管理分身" shortcut to `900..999` clone long-press menus (leaving owner `0` untouched) that jumps directly to the clone management page; all dialogs use native MIUIX components.
- **Scrollable chooser & empty-space auto-reclaim**: `SecurityUi.java` switches the login/share chooser to a scrollable list supporting up to 101 instances; `ProfileBackend.java`, `ProfileReset.java`, `AccountResetUi.java`, `LauncherCleanup.java`, and `module/service.sh` automatically reclaim empty `900..998` clone users on in-app deletion or external/desktop uninstall (plus post-boot cleanup), preventing ghost `MiA...` tabs in LSPosed Manager and stale `launcher4x7.db` icons.
- **NoMount, Direct Boot & health checks**: `module/prepare-native.sh` runs `nm module unload` before reading stock libraries when active NoMount `hyper_os` rules exist and restores `nm module load` in an exit `trap`; `dart_badge.cpp` writes `miapp-native.status` to DE storage with retry; `service.sh` defers `boot-spaces` until CE unlock and fixes BusyBox `stat` SELinux context handling; `ModuleHealth.java` checks actual `/system_ext/lib64/*.so` SHA-256 and `miapp-native.status`.
- **Native fixes**: `dart_badge.cpp` fixes `cmp w16, #99` (`0x71018c1f` -> `0x71018e1f`); `runtime_titles.cpp` covers `900..999` (`999` plain base name, `998..900` numbered `3..101`, hot-reloading `miapp-custom-labels.tsv`); `runtime_scan.cpp` limits scanning to `.apk`, `/libapp.so`, and `/libapp_launcher.so` using `open` + `pread` (fixes boot `SIGSEGV` on `libappfuse.so`).

### Slot Numbering

| Name (Example) | `userId` | Type |
| :--- | :--- | :--- |
| App | `0` | Owner app |
| App | `999` | Stock system clone (no default suffix; renameable) |
| App 3 | `998` | Module slot 1 |
| ... | ... | ... |
| App 101 | `900` | Module slot 99 |

### Installation

Requires Magisk or KernelSU (on KernelSU, install and activate a system-overlay metamodule first; tested with NoMount `v2.4.0`) and LSPosed + Zygisk supporting libxposed API 102.

1. Flash the latest `MiAppXSpace-1.0.9.zip` from [Releases](https://github.com/Rikka06/MiAppXSpace-99/releases) (bundles the Hook APK).
2. Enable **MiApp XSpace** in LSPosed for `system`, `com.miui.home`, `com.miui.securitycore`, `com.miui.securitycenter`, `com.android.systemui`, and `com.android.settings`.
3. Reboot and manage clones under Settings -> Apps -> Dual apps.
4. For Android 17 owner proxy connectivity in clones, install [VpnCloneHook](https://github.com/Rikka06/VpnCloneHook) separately.

The Release ZIP is signed with a local test key and cannot install directly over an upstream-signed build.

### With vs Without a Metamodule

The metamodule only maps the three generated wrapper libraries (`libhyper_os_security_public.so`, `libhyper_os_bundle_public.so`, `libhyper_os_bundle_private.dylib.so`) into `/system_ext/lib64/`. Java hooks do not depend on it.

| Feature | With Metamodule | Without Metamodule |
| :--- | :--- | :--- |
| Create, launch, isolated data | Working | Working |
| Stock clone `999` | Working | Working |
| `900..998` icon badges | Mapped to `999` style | Broken (e.g. work briefcase) |
| `900..998` numeric suffixes | Java + native active | `DisplayHooks.java` paths work; native `get_text` / `SseEncode` paths lose suffix |
| `Security_is_xspace_user_id` | Recognizes `900..999` | `999` only (other native callers unverified) |
| `miapp-native.status` | Generated | Missing (`ModuleHealth.java` reports error) |

### Uninstallation & Leftovers

`uninstall.sh` only runs `exit 0`. Uninstalling deletes `/data/adb/modules/miapp_xspace/` and restores stock libraries after reboot (system partitions are untouched), leaving: `user 989..998` and their data (`999` is stock), `io.github.isxlan0.miappxspace` APK and LSPosed config, `/data/system/miapp_xspace/`, `/data/user/0/com.miui.home/files/miapp-native.status`, `/data/adb/miapp_xspace-prepare.log`, and standard caches under `/data/system/package_cache/`, `/data/system/graphicsstats/`, and `/data/misc/profiles/ref/`.

Full cleanup order: remove unwanted `989..998` users (`pm remove-user <id>`) -> disable and uninstall `io.github.isxlan0.miappxspace` -> uninstall `miapp_xspace` -> delete the 3 paths above -> reboot.

### Build

Windows x64: Python 3.10+, JDK 17+ (targets Java 17), Android SDK Build Tools `37.0.0`, `platforms/android-37.0/android.jar`, NDK `30.0.16248370` (override path if only `29.0.14206865` is installed). `prepare_dependencies.py` fetches `libxposed 102.0.0` from Maven Central with SHA-256 checks.

```powershell
python build.py
python ci/check_modern.py
python ci/verify_package.py
```

Outputs: `dist/bridge.apk`, `dist/MiAppXSpace-1.0.9.zip`. `.local/signing.p12` is git-ignored.

### Pending

- Custom bottom-left native numeric badge rendering (`RustBadgeResult` 40-byte layout in `libhyper_os_bundle_private.dylib.so` is unconfirmed).

### Credits & License

- Upstream: [isxlan0/MiAppRepeatedlyPass](https://github.com/isxlan0/MiAppRepeatedlyPass) (Copyright (c) 2026 Xiao Lan, MIT — see [LICENSE-UPSTREAM-MIT](LICENSE-UPSTREAM-MIT)).
- References: [libxposed/api](https://github.com/libxposed/api), [LSPosed/LSPosed](https://github.com/LSPosed/LSPosed), [tiann/KernelSU](https://github.com/tiann/KernelSU), [maxsteeel/nomount](https://github.com/maxsteeel/nomount), [topjohnwu/Magisk](https://github.com/topjohnwu/Magisk), [AOSP](https://android.googlesource.com/platform/frameworks/base/).
- Additions and modifications in this fork use **PolyForm Noncommercial License 1.0.0** (Copyright (c) 2026 RikkaX — see [LICENSE](LICENSE)): noncommercial modification and redistribution permitted; commercial use prohibited. Wrapper libraries are generated from the device's own ROM; no ROM binaries are included.
- Provided as is, at your own risk. Illegal and commercial use prohibited.
