# MiApp XSpace (99-Slot Fork)

[中文](#中文) | [English](#english)

---

## 中文

基于开源项目 [isxlan0/MiAppRepeatedlyPass](https://github.com/isxlan0/MiAppRepeatedlyPass)（上游版本 `1.0.8`，MIT License，Copyright (c) 2026 Xiao Lan）二改的 Xiaomi / HyperOS 4 应用多分身模块。

本分支将模块额外提供的应用分身槽位从 **2 个**扩展到 **99 个**（`userId 998..900`），叠加系统自带分身（`userId 999`）后共支持 **100 个分身位**（连同主应用 `userId 0` 共 **101 份**），同时拆分系统分身与模块槽位的管理与状态查询，并适配 NoMount 元模块与 Android 17（HyperOS 4）运行环境。

配套独立 VPN 适配模块：[Rikka06/VpnCloneHook](https://github.com/Rikka06/VpnCloneHook)（纯 LSPosed API 102 模块，未合并进本仓库）。

### 重要测试范围声明

- 本项目**仅在作者本人的单一设备与系统版本上完成实测**，其他机型、芯片平台、HyperOS / Android 版本及 Root / 元模块组合均**未测试**，不保证可用性。
- 实测设备与环境：

| 项目 | 版本 / 信息 |
| :--- | :--- |
| 机型 / 代号 | Xiaomi 15 (`24129PN74C` / `dada`) |
| 系统版本 | `OS4.0.0.6.XOCCNXM`（Android 17，SDK 37） |
| 内核 | `6.6.77-android15-8-gf9a1d4bd8353-abogki440974771-4k` |
| Root 环境 | KernelSU `4.2.1-r2` (`41068`) |
| 元模块 | NoMount `v2.4.0` (`875`) |
| Hook 框架 | LSPosed `v2.2.1` (`7912`, libxposed API 102) + Zygisk Next `1.5.2` (`864`) |

- **多开数量实测**：作者在上述设备上实测多开应用至 **15 个应用**，运行无任何异常。`998..900` 其余槽位在代码层面已完成扩容与边界校验，但**尚未逐一实机创建满 99 个槽位压测**。

### 相对上游的主要改动

1. **分身槽位扩容至 99 个（含系统分身共 100 个）**
   - `CloneSlots.java` / `CloneRegistry.java`：槽位范围从 2 个扩展为 `998..900` 共 99 个模块槽位，`LIMIT` 提升至 `100`；移除占用后自动顺延逻辑。
   - `ProfileHook.java` / `ProfileBackend.java` / `ProfileControl.java`：显式传递目标 `userId`，模块创建入口拒绝 `999`；等待 `CloneRegistry.write()` 落盘完成后再返回并刷新界面。
   - `AppInfo.java` / `strings.xml` / `module/{customize.sh,module.prop,status-description.sh}`：同步界面与模块文案为 `100` 个分身位（1 个系统分身 + 99 个模块分身）。
2. **拆分系统分身（999）与应用分身列表（998..900）**
   - `NativePages.java` / `StockClone.java`：将状态查询拆分为 `stock-instance`（仅查 `999`）与 `module-instances`（仅查 `998..900`）；应用分身列表移除 slot 2，改为从 slot 3（`userId=998`）开始展示。
   - `ProfileBackend.java` / `SecurityUi.java`：解除此前在 `998..` 分身存在时阻止删除顶部系统分身 `999` 的限制；手机管家「应用管理」继续保留 `999` 显示（`ManagementHooks.java` 未改动）。
3. **NoMount 兼容与健康校验修复**
   - `module/prepare-native.sh`：检测到 NoMount 的 `hyper_os` 规则生效时，在挂载分区读取原厂库前先执行 `nm module unload`，并在退出时通过 `trap` 恢复 `nm module load`，避免把已注入的转发库误当原厂库二次提取。
   - `ModuleHealth.java`：不再仅依赖 `/proc/mounts` 判断挂载，改为实际读取 `/system_ext/lib64/` 下三个目标 `.so` 的 SHA-256 与原厂/生成记录比对，并核查 `/data/user/0/com.miui.home/files/miapp-native.status` 的存在性与状态，修复 NoMount 无挂载模式下误报状态的问题。
4. **原生角标、标题与崩溃修复**
   - `src/native/dart_badge.cpp`：修正 `prefer_clone_labels` 中 `cmp w16, #99` 的 ARM64 机器码（`0x71018c1f` -> `0x71018e1f`，原指令误用 `Rn=0` 即 `cmp w0, #99`）。
   - `src/native/runtime_titles.cpp`：将支持范围扩展至 `900..999`，标题数字后缀由单字符改为 `std::to_string(1001 - user)`，支持 `2..101` 多位编号。
   - `src/native/runtime_scan.cpp`：修复开机阶段扫描 `/system/lib64/libappfuse.so` 并直接解引用内存导致的 `SIGSEGV` 崩溃；收窄路径过滤至 `.apk`、`/libapp.so`、`/libapp_launcher.so`，并改用 `open` + `pread` 读取 ELF 魔数。
   - `ci/native_titles_test.cpp`：同步扩展测试范围至 `900..999`。

### 分身编号对照

| 显示名称（示例） | `userId` | 类型 |
| :--- | :--- | :--- |
| 应用 | `0` | 主应用 |
| 应用 2 | `999` | 系统自带分身 |
| 应用 3 | `998` | 模块提供槽位（第 1 个） |
| 应用 4 | `997` | 模块提供槽位（第 2 个） |
| ... | ... | ... |
| 应用 101 | `900` | 模块提供槽位（第 99 个） |

### 安装与使用

前置依赖：
1. **Root**：Magisk 或 KernelSU（本分支实测为 KernelSU `4.2.1-r2`）。
2. **Hook 框架**：支持 libxposed API 102 的 LSPosed + Zygisk（不支持 legacy 或 API 100/101）。
3. **系统文件映射**：Magisk 内置挂载，或支持系统文件映射的 KernelSU 元模块（本分支实测为 **NoMount `v2.4.0`**）。若使用 KernelSU，请先安装并重启启用元模块后再安装本模块。

安装步骤：
1. 从本仓库 [Releases](https://github.com/Rikka06/MiAppXSpace-99/releases) 下载 `MiAppXSpace-1.0.8.zip`（SHA-256 见 Release 说明）。
2. 在 KernelSU / Magisk 中安装该 ZIP（模块会自动安装内含的 Hook APK）。
3. 在 LSPosed 中启用 **MiApp XSpace**，并勾选作用域：
   - 系统框架（`system`）
   - 系统桌面（`com.miui.home`）
   - 安全核心组件（`com.miui.securitycore`）
   - 手机管家（`com.miui.securitycenter`）
   - SystemUI（`com.android.systemui`）
   - 设置（`com.android.settings`）
4. 重启设备后，在「应用设置 -> 应用双开」中创建与管理分身。
5. 如需在主用户开启代理应用时让分身正常联网（特别是 Android 17 上代理应用同时下发 loopback `HttpProxy` 导致的超时问题），请单独安装 [VpnCloneHook](https://github.com/Rikka06/VpnCloneHook)。

### 有无元模块的区别

元模块（如 NoMount / Hybrid Mount，或 Magisk 内置挂载）仅负责将模块生成的 3 个转发库（`libhyper_os_security_public.so`、`libhyper_os_bundle_public.so`、`libhyper_os_bundle_private.dylib.so`）映射进 `/system_ext/lib64/`；LSPosed 的 Java Hook 不依赖元模块。

| 功能 / 表现 | 安装元模块（推荐） | 未安装元模块 |
| :--- | :--- | :--- |
| 分身创建、启动、独立数据存储 | 正常 | 正常（由 Java Hook 完成） |
| 系统自带分身（`999`） | 正常 | 正常（原厂库本来支持 `999`） |
| `900..998` 图标角标（`bundle_badge.cpp`、`bundle_private_badge.cpp`、`dart_badge.cpp`） | 正常映射到 `999` 分身角标样式 | 异常（原厂 Rust/Dart 层只认 `999`，可能出现系统工作资料蓝色公文包等错位角标） |
| `900..998` 数字后缀（`3..101`） | Java 层与原生层同时生效 | 走 `DisplayHooks.java` 的 Java 接口（桌面入口、最近任务、设置、手机管家等）仍正常；绕过 Java 接口、直接走桌面 Rust/Dart 原生 `get_text` / `SseEncode`（`runtime_titles.cpp`）的路径会缺后缀或显示原名 |
| 原生 XSpace 识别（`Security_is_xspace_user_id`） | 识别 `900..999` | 只认 `999`（除桌面外还有哪些 HyperOS 原生组件直接调用 `libhyper_os_security_public.so` 未逐一确认） |
| 健康状态文件 `miapp-native.status` | 正常生成 | 不生成（本二改版的 `ModuleHealth.java` 会直接报异常） |

> 说明：未使用元模块不会损坏分身数据或导致分身打不开，主要影响原生层 XSpace 识别、桌面图标角标与原生路径的标题后缀。

### 注意事项

- Release 中提供的 `MiAppXSpace-1.0.8.zip` 使用本地测试证书签名，若设备此前已安装上游官方签名版本，可能因签名不一致无法覆盖安装；切勿在不备份数据的前提下强行卸载清数据。
- 模块在安装时与每次 OTA 后开机挂载前都会重新校验并生成转发库；若原生系统库校验失败或超时，当次启动会跳过挂载，并在下次开机重试。

### 卸载与数据残留说明

本模块的 `uninstall.sh` 仅执行 `exit 0`，**不会自动删除**分身用户、注册表或 Hook APK。

卸载后会自动移除 `/data/adb/modules/miapp_xspace/`，重启后系统原生库自动恢复原厂库（系统分区本身未被改写）；但以下内容会保留：
- 已创建的分身用户 `user 989..998` 及其中应用数据（`user 999` 为系统自带分身）
- 独立安装的 `io.github.isxlan0.miappxspace` APK 及 LSPosed 中的启用/作用域记录
- `/data/system/miapp_xspace/`（`clones.properties`、`hook.status`、`profile-control.lock`）
- `/data/user/0/com.miui.home/files/miapp-native.status`
- `/data/adb/miapp_xspace-prepare.log`
- 系统缓存目录中的常规残留（`/data/system/package_cache/`、`/data/system/graphicsstats/`、`/data/misc/profiles/ref/`）

如需彻底还原，请按以下顺序操作：
1. 备份需要保留的数据。
2. 删除不再需要的 `989..998` 分身应用/用户（或通过 `pm remove-user <id>`）。
3. 在 LSPosed 关闭并卸载 `io.github.isxlan0.miappxspace`。
4. 在 KernelSU / Magisk 卸载 `miapp_xspace`。
5. 手动删除 `/data/system/miapp_xspace`、`/data/user/0/com.miui.home/files/miapp-native.status`、`/data/adb/miapp_xspace-prepare.log`，最后重启设备。

### 从源码构建

当前构建脚本面向 **Windows x64**：
- Python 3.10+、JDK（JDK 17+，实测使用 JDK 25，编译目标为 Java 17）
- Android SDK：Build Tools `37.0.0`、`platforms/android-37.0/android.jar`、NDK `30.0.16248370`（仓库脚本默认指向 `30.0.16248370`；本机如仅安装 `29.0.14206865` 需自行在构建环境覆盖 NDK 路径）
- 依赖：`prepare_dependencies.py` 会从 Maven Central 拉取 `libxposed 102.0.0` 并校验 SHA-256

```powershell
python build.py
```

输出产物：`dist/bridge.apk`、`dist/MiAppXSpace-1.0.8.zip`。首次构建自动生成 `.local/signing.p12`（已在 `.gitignore` 中忽略，请勿提交）。

基础校验命令：

```powershell
python ci/check_modern.py
python ci/verify_package.py
```

### 已知限制与未完成项

- 原生桌面左下角自定义数字角标样式尚未实现（`libhyper_os_bundle_private.dylib.so` 的 40 字节 `RustBadgeResult` 结构尚未确认，未做盲改）。
- 模块槽位 `998..900` 尚未逐一实机创建满 99 个进行压力测试（目前实测多开至 15 个应用无异常）。
- 未测试其余机型、非 `OS4.0.0.6.XOCCNXM` 系统版本以及 Magisk / Hybrid Mount 环境。

### 来源与致谢

- 上游项目：[isxlan0/MiAppRepeatedlyPass](https://github.com/isxlan0/MiAppRepeatedlyPass)（Copyright (c) 2026 Xiao Lan，MIT License）
- [libxposed/api](https://github.com/libxposed/api)（API 102 Hook 接口）
- [LSPosed/LSPosed](https://github.com/LSPosed/LSPosed)（模块加载与作用域管理）
- [tiann/KernelSU](https://github.com/tiann/KernelSU)（模块运行环境）
- [maxsteeel/nomount](https://github.com/maxsteeel/nomount)（实测使用的 KernelSU 元模块）
- [topjohnwu/Magisk](https://github.com/topjohnwu/Magisk)（模块规范参考）
- [AOSP](https://android.googlesource.com/platform/frameworks/base/)（系统用户与 profile 管理参考）

安装和 OTA 后生成的三个转发库依赖设备自身 HyperOS ROM 提供的原始库，权利归相应权利人所有；本仓库及 Release 不附带这些 ROM 原件。

### 许可证

- **上游原始代码**：来自 `isxlan0/MiAppRepeatedlyPass` 的未修改部分继续遵守 **MIT License**，完整文本见 [LICENSE-UPSTREAM-MIT](LICENSE-UPSTREAM-MIT)（Copyright (c) 2026 Xiao Lan）。
- **本仓库新增与修改部分**：采用 **PolyForm Noncommercial License 1.0.0**（允许学习、研究、使用、修改及非商业目的再分发，**禁止商业用途**），完整文本见 [LICENSE](LICENSE)（Copyright (c) 2026 RikkaX）。
- 说明：PolyForm Noncommercial 1.0.0 属于源码可用非商用协议，而非 OSI 标准开源协议；衍生分发时请同时保留 `LICENSE`、`LICENSE-UPSTREAM-MIT` 及对应版权声明。

### 免责声明

1. 本项目仅用于 Android 系统分身机制、Xposed 技术与相关系统行为的学习、研究与实验，与小米、Google、Android 官方及任何第三方不存在关联、授权或背书关系。
2. 严禁将本项目及相关代码、文档、衍生作品或安装包用于任何非法活动、黑灰产、欺诈、作弊、绕过风控/授权/付费限制、侵犯第三方权益或任何商业用途。
3. 本项目按“现状”提供，不作任何明示或默示保证；使用可能造成分身数据丢失、应用异常、账号风险、系统不稳定或无法启动。请在操作前自行备份数据并自担全部风险。
4. 开发者与维护者不承诺提供技术支持、兼容性适配或数据恢复服务；任何非官方修改版、捆绑版或收费版均与本仓库无关。

---

## English

A Xiaomi / HyperOS 4 multi-clone module forked from [isxlan0/MiAppRepeatedlyPass](https://github.com/isxlan0/MiAppRepeatedlyPass) (upstream `1.0.8`, MIT License, Copyright (c) 2026 Xiao Lan).

This fork expands extra clone slots from **2** to **99** (`userId 998..900`), providing **100 clone slots** together with the stock system clone (`userId 999`) — **101 instances** including owner `0`. It also separates management and status queries for stock `999` vs module slots `998..900`, and adds NoMount metamodule compatibility and Android 17 (HyperOS 4) fixes.

Companion standalone VPN module: [Rikka06/VpnCloneHook](https://github.com/Rikka06/VpnCloneHook) (pure libxposed API 102 module, kept separate from this repository).

### Testing Scope Notice

- **Tested only on the author's single device and ROM build.** Other devices, SoCs, HyperOS / Android versions, and Root / metamodule setups are **untested** and not guaranteed to work.
- Test environment:

| Item | Version / Detail |
| :--- | :--- |
| Device / Codename | Xiaomi 15 (`24129PN74C` / `dada`) |
| ROM / OS | `OS4.0.0.6.XOCCNXM` (Android 17, SDK 37) |
| Kernel | `6.6.77-android15-8-gf9a1d4bd8353-abogki440974771-4k` |
| Root | KernelSU `4.2.1-r2` (`41068`) |
| Metamodule | NoMount `v2.4.0` (`875`) |
| Hook Framework | LSPosed `v2.2.1` (`7912`, libxposed API 102) + Zygisk Next `1.5.2` (`864`) |

- **Clone count tested:** Verified with up to **15 cloned apps** without issues on the device above. All `998..900` slots are expanded and bounds-checked in code, but filling all 99 slots has **not** been stress-tested on hardware.

### Key Changes vs Upstream

1. **Expanded to 99 extra slots (100 total clones with stock `999`)**
   - `CloneSlots.java` / `CloneRegistry.java`: Widened extra slots to `998..900` (99 slots), raised `LIMIT` to `100`, removed auto-shifting on occupied slots.
   - `ProfileHook.java` / `ProfileBackend.java` / `ProfileControl.java`: Passed explicit target `userId`, rejected `999` in the module clone creation entry, and returned only after `CloneRegistry.write()` completes.
   - `AppInfo.java` / `strings.xml` / `module/{customize.sh,module.prop,status-description.sh}`: Updated labels and descriptions to `100` clones (1 stock + 99 module).
2. **Separated stock clone (`999`) from app-clone list (`998..900`)**
   - `NativePages.java` / `StockClone.java`: Split state queries into `stock-instance` (`999` only) and `module-instances` (`998..900` only); removed slot 2 from the app-clone list so it starts at slot 3 (`userId=998`).
   - `ProfileBackend.java` / `SecurityUi.java`: Allowed deleting stock clone `999` independently while module clones exist; SecurityCenter app management still displays `999` (`ManagementHooks.java` unchanged).
3. **NoMount compatibility and health checks**
   - `module/prepare-native.sh`: When active NoMount `hyper_os` rules are detected, runs `nm module unload` before reading stock libraries from the partition and restores `nm module load` in an exit `trap`, preventing double-extraction of wrapper libraries.
   - `ModuleHealth.java`: Stopped relying solely on `/proc/mounts`; verifies actual SHA-256 of the three `/system_ext/lib64/*.so` libraries and checks `/data/user/0/com.miui.home/files/miapp-native.status` state to avoid false status reports under mountless NoMount.
4. **Native badge, title, and crash fixes**
   - `src/native/dart_badge.cpp`: Fixed the ARM64 instruction for `cmp w16, #99` in `prefer_clone_labels` (`0x71018c1f` -> `0x71018e1f`; original used `Rn=0`, comparing `w0`).
   - `src/native/runtime_titles.cpp`: Expanded range to `900..999` and formatted multi-digit suffixes via `std::to_string(1001 - user)` (`2..101`).
   - `src/native/runtime_scan.cpp`: Fixed a boot `SIGSEGV` caused by scanning `/system/lib64/libappfuse.so` and dereferencing memory directly; restricted matching to `.apk`, `/libapp.so`, `/libapp_launcher.so` and probed ELF magic using `open` + `pread`.
   - `ci/native_titles_test.cpp`: Extended test coverage to `900..999`.

### Slot Numbering

| Display Name (Example) | `userId` | Type |
| :--- | :--- | :--- |
| App | `0` | Owner app |
| App 2 | `999` | Stock system clone |
| App 3 | `998` | Module slot #1 |
| App 4 | `997` | Module slot #2 |
| ... | ... | ... |
| App 101 | `900` | Module slot #99 |

### Installation

Requirements:
1. **Root**: Magisk or KernelSU (tested with KernelSU `4.2.1-r2`).
2. **Hook framework**: LSPosed + Zygisk supporting libxposed API 102 (legacy and API 100/101 are unsupported).
3. **System file mapping**: Magisk built-in mounting, or a KernelSU metamodule supporting system overlays (tested with **NoMount `v2.4.0`**). On KernelSU, install and reboot with the metamodule active before installing this module.

Steps:
1. Download `MiAppXSpace-1.0.8.zip` from [Releases](https://github.com/Rikka06/MiAppXSpace-99/releases) (verify SHA-256 listed there).
2. Flash the ZIP in KernelSU / Magisk (the embedded Hook APK is installed automatically).
3. Enable **MiApp XSpace** in LSPosed with scopes: `system`, `com.miui.home`, `com.miui.securitycore`, `com.miui.securitycenter`, `com.android.systemui`, `com.android.settings`.
4. Reboot and manage clones under Settings -> Apps -> Dual apps.
5. If clones lose connectivity when an owner proxy app is enabled on Android 17 (e.g. loopback `HttpProxy` timeout), install [VpnCloneHook](https://github.com/Rikka06/VpnCloneHook) separately.

### With vs Without a Metamodule

A metamodule (NoMount / Hybrid Mount, or Magisk built-in mount) only maps the three generated wrapper libraries (`libhyper_os_security_public.so`, `libhyper_os_bundle_public.so`, `libhyper_os_bundle_private.dylib.so`) into `/system_ext/lib64/`. LSPosed Java hooks do not depend on it.

| Feature / Behavior | With Metamodule (Recommended) | Without Metamodule |
| :--- | :--- | :--- |
| Creating, launching, isolated app data | Working | Working (handled by Java hooks) |
| Stock system clone (`999`) | Working | Working (stock libs already handle `999`) |
| `900..998` icon badges (`bundle_badge.cpp`, `bundle_private_badge.cpp`, `dart_badge.cpp`) | Mapped to `999` clone badge style | Broken (stock Rust/Dart only recognizes `999`, showing misplaced badges such as the work briefcase) |
| `900..998` numeric suffixes (`3..101`) | Both Java and native paths active | Java paths in `DisplayHooks.java` (common launcher, recents, Settings, SecurityCenter) still work; native Rust/Dart `get_text` / `SseEncode` paths (`runtime_titles.cpp`) lose the suffix |
| Native XSpace check (`Security_is_xspace_user_id`) | Recognizes `900..999` | Recognizes `999` only (other HyperOS native callers outside the launcher are unverified) |
| Native health file `miapp-native.status` | Generated | Missing (`ModuleHealth.java` in this fork reports an error) |

### Notes

- The Release ZIP is signed with a local test key; it may not install over an upstream-signed build without mismatch. Do not uninstall and wipe data without backing up first.
- Native wrappers are re-validated at install time and after OTA updates before mounting; on failure or timeout, mounting is skipped for that boot and retried next boot.

### Uninstallation & Leftovers

`uninstall.sh` simply runs `exit 0` and does **not** remove clone profiles, registries, or the Hook APK. Uninstalling removes `/data/adb/modules/miapp_xspace/` (stock libraries are restored after reboot since system partitions are untouched), while leaving behind:
- Clone users `989..998` and their app data (`999` is the stock system clone)
- Installed APK `io.github.isxlan0.miappxspace` and its LSPosed config
- `/data/system/miapp_xspace/` (`clones.properties`, `hook.status`, `profile-control.lock`)
- `/data/user/0/com.miui.home/files/miapp-native.status`
- `/data/adb/miapp_xspace-prepare.log`
- Standard system caches under `/data/system/package_cache/`, `/data/system/graphicsstats/`, `/data/misc/profiles/ref/`

To remove completely: back up data -> remove unwanted `989..998` users (`pm remove-user <id>`) -> disable and uninstall `io.github.isxlan0.miappxspace` in LSPosed -> uninstall `miapp_xspace` in KernelSU/Magisk -> delete `/data/system/miapp_xspace`, `/data/user/0/com.miui.home/files/miapp-native.status`, `/data/adb/miapp_xspace-prepare.log` -> reboot.

### Build from Source

The build scripts target **Windows x64**:
- Python 3.10+, JDK 17+ (built with JDK 25 targeting Java 17)
- Android SDK: Build Tools `37.0.0`, `platforms/android-37.0/android.jar`, NDK `30.0.16248370` (default pinned in scripts; override if only `29.0.14206865` is installed)
- `prepare_dependencies.py` downloads `libxposed 102.0.0` from Maven Central with SHA-256 verification

```powershell
python build.py
python ci/check_modern.py
python ci/verify_package.py
```

Outputs: `dist/bridge.apk`, `dist/MiAppXSpace-1.0.8.zip`. Local signing keystore `.local/signing.p12` is git-ignored.

### Known Limitations

- Custom bottom-left minimalist numeric native badge rendering is not implemented (`RustBadgeResult` 40-byte struct layout in `libhyper_os_bundle_private.dylib.so` is unconfirmed).
- All 99 module slots (`998..900`) have not been filled on hardware (tested up to 15 cloned apps without issues).
- Other devices, non-`OS4.0.0.6.XOCCNXM` builds, and Magisk / Hybrid Mount setups are untested.

### Credits & Sources

- Upstream: [isxlan0/MiAppRepeatedlyPass](https://github.com/isxlan0/MiAppRepeatedlyPass) (Copyright (c) 2026 Xiao Lan, MIT License)
- [libxposed/api](https://github.com/libxposed/api), [LSPosed/LSPosed](https://github.com/LSPosed/LSPosed), [tiann/KernelSU](https://github.com/tiann/KernelSU), [maxsteeel/nomount](https://github.com/maxsteeel/nomount), [topjohnwu/Magisk](https://github.com/topjohnwu/Magisk), [AOSP](https://android.googlesource.com/platform/frameworks/base/)

Generated wrapper libraries rely on original libraries from the device's own HyperOS ROM; this repository and its Releases do not ship ROM binaries.

### License

- **Unmodified upstream code** from `isxlan0/MiAppRepeatedlyPass` remains under the **MIT License** ([LICENSE-UPSTREAM-MIT](LICENSE-UPSTREAM-MIT), Copyright (c) 2026 Xiao Lan).
- **Additions and modifications in this fork** are licensed under the **PolyForm Noncommercial License 1.0.0** ([LICENSE](LICENSE), Copyright (c) 2026 RikkaX): modifications and redistribution are permitted for noncommercial purposes only; commercial use is prohibited. PolyForm Noncommercial 1.0.0 is source-available, not an OSI-approved open source license.

### Disclaimer

1. For learning, research, and experimentation only. Not affiliated with or endorsed by Xiaomi, Google, Android, or any third party.
2. Illegal, abusive, fraudulent, anti-security, unauthorized, or commercial uses are strictly prohibited.
3. Provided "AS IS" without warranty of any kind. Back up your data and assume all risks including data loss, app malfunction, account issues, instability, or boot failure.
4. No guarantee of support, maintenance, or data recovery. Unofficial repackages or paid copies are unrelated to this repository.
