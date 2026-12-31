<p align="center">
  <h1 align="center">OpenLinux</h1>
  <p align="center"><b>在安卓手机上跑真正的 ARM64 Linux 发行版 —— 无需 Root、无需解锁、不是虚拟机。</b></p>
  <p align="center">
    <img alt="Platform" src="https://img.shields.io/badge/platform-Android%2012%2B-3DDC84?logo=android&logoColor=white">
    <img alt="Arch" src="https://img.shields.io/badge/arch-arm64--v8a-orange">
    <img alt="Version" src="https://img.shields.io/badge/version-1.3.8-blue">
    <img alt="License" src="https://img.shields.io/badge/license-AGPL--3.0-blueviolet">
  </p>
  <p align="center">
    <a href="#功能亮点">功能亮点</a> ·
    <a href="#截图">截图</a> ·
    <a href="#快速开始">快速开始</a> ·
    <a href="#工作原理">工作原理</a> ·
    <a href="docs/building.md">构建文档</a> ·
    <a href="README.md">English</a>
  </p>
</p>

---

**OpenLinux** 是一款完全原生实现的 Android 应用（Kotlin + Jetpack Compose），把 Ubuntu、Debian、Alpine Linux、Arch Linux ARM 等官方 ARM64 根文件系统直接装进手机：应用从各发行版**官方网站**下载镜像、校验完整性、解压到应用私有目录，再通过 PRoot 运行时在手机 CPU 上原生执行 Linux 程序。

装好就是一个完整的 Linux 系统：**真实终端** + **内置图形桌面**（任务栏、开始菜单、xterm 窗口），不需要 Root、不需要解锁 Bootloader、不需要 Termux，也不需要另装 VNC 客户端。打开应用点两下，几分钟后就能在手机上敲 `apt`、跑 Python、开桌面。

> 内核说明：OpenLinux 与所有容器共用手机自身的 Android 内核（PRoot 在用户态模拟 chroot，不提供独立内核），这是此类方案的固有特性，详见[已知限制](#已知限制)。

## 截图

| 主界面 | 容器详情 | 内置桌面 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/home.png" width="260"> | <img src="docs/screenshots/container.png" width="260"> | <img src="docs/screenshots/desktop.png" width="260"> |

## 功能亮点

- **一键安装官方 ARM64 镜像** —— 内置 Ubuntu 24.04 / 26.04 / 22.04 LTS、Ubuntu 24.04 Base、Debian 13 / 12、Alpine 3.25、Arch Linux ARM。镜像全部来自各发行版**官方域名**（`cloud-images.ubuntu.com`、`cdimage.ubuntu.com`、`cloud.debian.org`、`dl-cdn.alpinelinux.org`、`os.archlinuxarm.org`），支持断点续传，下载后校验 gzip/xz 校验和与 tar 结构，损坏自动重下。每个镜像卡片都标出官方源域名，并可一键打开官网目录核对。
- **自定义 rootfs** —— 粘贴任意 `.tar.gz` / `.tar.xz` / `.tar` 直链，或从手机文件选择器导入压缩包；解压后自动识别发行版家族（apt / apk / pacman）与登录 shell（bash / ash）。
- **真正的终端** —— 自研 JNI PTY 库（`forkpty` + 窗口尺寸同步 + 进程组清理）与自研终端模拟器（256 色 / 真彩色、备用屏幕、回滚缓冲、CSI/OSC 转义序列），支持 Ctrl/Alt 粘滞键、附加按键行、剪贴板粘贴/复制、可调字号；前台服务保活，切到别的应用 shell 也不会断。
- **内置 Linux 桌面** —— Xvfb + x11vnc + JWM 窗口管理器（带任务栏和开始菜单，无 JWM 时回退 Openbox）+ xterm，通过**自研 RFB 3.8 VNC 客户端**直接画在应用里：触屏当触控板、长按右键、双指滚轮、带 Ctrl/Alt 的屏幕键盘，所有功能开箱即用。
  **Ubuntu 24.04 / 26.04 与 Debian 13 的 159 个桌面组件包已打进 APK，首次打开桌面离线安装，不耗流量**；其他发行版在 Wi-Fi 下联网安装一次。
- **多账户、多容器** —— 每个账户独立保存容器、偏好设置、镜像缓存与共享文件夹（`files/accounts/<账户>/…`），账户名可修改、账户间可切换；每个容器有独立 rootfs，删除一个不影响其他；容器支持**重命名**（详情 → 重命名）。新建容器时可选择**面板版**（终端 + 桌面）或**普通版**（仅终端，更省空间）。
- **严格仅 Wi-Fi 下载** —— 镜像、自定义 URL 和在线桌面安装只允许在 Wi-Fi（含手机热点、以太网）下进行；检测到移动数据立即暂停/中断，下载中途从 Wi-Fi 切到移动数据也会立刻停止，没有绕过开关。压缩包校验通过后保留在缓存，复用同一镜像再建容器不重复下载。
- **联网即用** —— 启动前自动读取手机当前网络的 DNS，写入容器内 `/etc/resolv.conf`、`/etc/hostname`、`/etc/hosts`；容器内 `/sdcard` 直接映射到该账户的共享文件夹，无需存储权限。
- **首次启动引导与中英双语界面** —— 首次打开先看一页说明（镜像来源、私有存储、桌面组件、安卓限制），之后可在「设置 → 启动引导与重要说明」重新查看；界面跟随系统语言自动切换中/英文。
- **完全离线可用的桌面组件** —— 打包时按 Ubuntu 24.04 (noble) arm64 官方索引解析 `xvfb x11vnc xterm jwm` 的完整依赖闭包，从 `ports.ubuntu.com` 下载并校验每个 `.deb`，运行时只安装容器里尚未安装的包，绝不降级发行版自带的 libc/dpkg。

## 支持的镜像

| 镜像 | 发行版 | 包管理器 | Shell | 官方来源 |
| --- | --- | --- | --- | --- |
| `ubuntu-2404` | Ubuntu 24.04.5 LTS | apt | /bin/bash | cloud-images.ubuntu.com 服务器云镜像根文件系统（约 200 MB） |
| `ubuntu-2604` | Ubuntu 26.04.1 LTS | apt | /bin/bash | cloud-images.ubuntu.com（约 230 MB） |
| `ubuntu-2204` | Ubuntu 22.04.5 LTS | apt | /bin/bash | cloud-images.ubuntu.com（约 386 MB） |
| `ubuntu-2404-base` | Ubuntu 24.04.5 Base | apt | /bin/bash | cdimage.ubuntu.com（最小化，约 29 MB） |
| `debian-13` | Debian 13 Trixie | apt | /bin/bash | cloud.debian.org（约 205 MB） |
| `debian-12` | Debian 12 Bookworm | apt | /bin/bash | cloud.debian.org（约 198 MB） |
| `alpine-325` | Alpine Linux 3.25.1 | apk | /bin/ash | dl-cdn.alpinelinux.org minirootfs（约 4 MB） |
| `archarm` | Arch Linux ARM | pacman | /bin/bash | os.archlinuxarm.org |
| 自定义 URL / 本地文件 | 任意 AArch64 用户态 | 自动识别 | 自动识别 | 用户提供的 `.tar` / `.tar.gz` / `.tar.xz` |

## 快速开始

### 直接安装（推荐）

从 [Releases](../../releases/latest) 下载 `openlinux.apk`，或自行构建（见下文）后安装：

```sh
adb install -r build/openlinux.apk
```

要求：**ARM64（arm64-v8a）** 的 Android 手机或平板，**Android 12（API 31）及以上**。APK 仅包含 arm64 原生代码，x86/x86_64 模拟器无法运行容器。

### 使用方法

1. **新建容器** → 分步向导：来源（官方镜像 / URL / 导入）→ 选择镜像 → 版本（面板版 / 普通版）→ 账户（可设置账户名称，或新建账户）→ 名称 → 确认。可以离开进度页，下载与解压会在后台继续。
2. 就绪后点 **终端** 进入 Linux root shell，或点 **桌面**。
3. **桌面**（仅面板版）：首次打开自动安装 Xvfb、x11vnc、JWM（回退 Openbox）和 xterm —— Ubuntu 24.04/26.04 与 Debian 13 用 APK 内置离线包，不耗流量；其他发行版在 Wi-Fi 下在线安装一次 —— 随后自动启动并连接。
4. 点按容器卡片查看详情（发行版、包管理器、shell、架构、运行时、内核、占用空间、创建时间、镜像来源、共享文件夹），可「详细信息 → 重命名」或删除容器。
5. 右上角账户图标 / 齿轮进入设置：账户与版本、仅 Wi-Fi 下载状态、保留压缩包、桌面分辨率、终端字号、存储统计、清空镜像缓存、停止全部容器。

## 工作原理

| 部分 | 说明 |
| --- | --- |
| 运行时 | PRoot 5.1.107.106（Termux arm64 构建），经原地补丁改写 RUNPATH 与依赖名，放进 Android `nativeLibraryDir` 直接加载 |
| Linux 程序 | 普通 AArch64 进程，由手机 CPU 原生执行；PRoot 基于 ptrace 在用户态模拟 `chroot`、绑定挂载和 uid 0 |
| 终端 | 自研 JNI 库 `libolpty.so`（`forkpty` / `TIOCSWINSZ` / 进程组清理）+ 自研终端模拟器 `openlinux.Term` |
| 镜像 | 官方 ARM64 rootfs 压缩包（gzip/xz 校验 + tar 结构校验）→ `files/accounts/<账户>/containers/<id>/rootfs` |
| 桌面 | Xvfb `:1`（`-ac`）+ 仅监听 `127.0.0.1:5901` 的 x11vnc（`-noshm`）+ JWM（任务栏/开始菜单，回退 Openbox）+ xterm；Ubuntu 24.04+/Debian 13 使用内置离线组件包；自研 RFB 3.8 客户端显示 |
| 后台 | 前台服务 + 通知栏「全部停止」，切换应用时容器继续运行 |

没有外部 VNC 应用、没有 Termux 依赖、没有守护进程，每个容器就是应用进程里一棵由 PRoot 跟踪的普通进程树。完整细节见 [docs/how-it-works.md](docs/how-it-works.md)。

## 目录结构

```
app/        Android 应用（Kotlin + Jetpack Compose Material 3，minSdk 31，targetSdk 34）
  src/main/kotlin/org/openlinux/app/        Live、Store、Rootfs、Session、RfbClient、Desktop、Home …
  src/main/kotlin/org/openlinux/app/ui/     ContainersPage、CreatePage、JobPage、ContainerPage、
                                            TerminalPage、DesktopPage、SettingsPage、AboutPage
shared/     Kotlin Multiplatform 模块（镜像目录、PRoot 参数、设置、终端模拟器等，含单元测试）
native/     JNI PTY 辅助库 pty.cc 及构建脚本 → libolpty.so
runtime/    fetch.sh + patch_proot.py：PRoot、loader、libtalloc、libandroid-shmem
overlay/    覆盖到每个 rootfs 的辅助文件（/etc/openlinux-release、/etc/profile.d、openlinux-info）
tools/      env.sh、pack.py/pack.sh（把 overlay 打成 build/assets/overlay.pack）、
            desktop_payload.py/desktop.sh（构建内置桌面组件包 build/assets/desktop-apt.pack）
docs/       building.md、how-it-works.md、screenshots/
build.sh    一键构建 → build/openlinux.apk
```

## 构建

```sh
./build.sh all
```

会依次：下载固定版本的 PRoot 包并校验 SHA-256 → 用 NDK 编译 `libolpty.so` → 打包 overlay → 解析 Ubuntu 24.04 arm64 官方索引并构建 159 个 `.deb` 的内置桌面组件包 → 运行 shared 模块单元测试 → 生成签名 APK 到 `build/openlinux.apk`（约 96 MB）。环境要求（JDK 17/21、Android SDK 34、NDK r27+、Python 3.9+、Git Bash 可用）与签名变量见 [docs/building.md](docs/building.md)。

```sh
./gradlew :shared:jvmTest     # 只跑单元测试
VARIANT=debug ./build.sh      # 构建 debug APK → build/openlinux-debug.apk
```

## 已知限制

- **内核是手机自己的 Android 内核，不是独立内核** —— PRoot 只是用户态模拟 chroot，所有容器共用手机内核（容器里 `uname -r` 显示的就是安卓内核版本，测试机为 4.19.191+；安装新版 Ubuntu 不会改变内核；镜像包里也不含内核，`/boot` 为空是正常的）。PRoot 不是内核：不支持内核模块、Docker 和真正的命名空间，部分强依赖特定内核特性的程序可能异常；除系统调用密集的路径外性能接近原生。要运行独立内核只能做整机虚拟机（QEMU 纯软件模拟），测试机没有 `/dev/kvm` 和 Android 虚拟化框架（AVF/pKVM），模拟会非常慢，本应用未实现该模式。
- 本版本仅支持 ARM64。
- 桌面仅在内置 VNC 客户端连接期间保持运行；关闭桌面页或在另一个容器启动桌面会停止前一个桌面。
- 预置桌面组件按 Ubuntu 24.04（glibc 2.39）构建，用于 Ubuntu 24.04/26.04 与 Debian 13；若无法运行会自动回退到在线安装。
- 桌面可用存储大致为：Ubuntu / Debian 完整镜像约 1 GB，Alpine 几 MB，Arch Linux ARM 约 3 GB，桌面组件约 310 MB。

## 常见问题

### 为什么镜像只有 200 MB，而不是官网的 3.9 GB？

`ubuntu.com/download/desktop` 上 ARM64 的 3.9 GB 文件是桌面**安装 ISO**（`ubuntu-26.04.1-desktop-arm64.iso`，4.15 GB）：里面是给电脑用的内核、安装器和整套桌面 squashfs。安卓上的 PRoot 用的是手机自己的内核，不能启动 ISO，也不能启动里面的内核。OpenLinux 下载的是 Ubuntu 官方云镜像（`cloud-images.ubuntu.com`）里的**根文件系统** `root.tar.xz`：24.04 为 200.5 MB 压缩包，解压后 1068.9 MB（47,185 个文件），已经包含 apt、bash、Python、SSH、dpkg 数据库等完整服务器系统。因为不含内核和安装器，压缩包才约 200 MB。Debian 同理使用 `cloud.debian.org` 的官方云镜像根文件系统（约 205 MB）。

### 容器里 `uname -r` 为什么是 4.19.191+？`/boot` 为什么是空的？

PRoot 不模拟 CPU、不加载内核，Linux 程序直接运行在手机的 Android 内核上，所以 `uname` 永远由手机内核回答，下载的根文件系统里也不会有内核文件（`/boot` 为空）。这是 PRoot 方案的固有特性，不是 Ubuntu 没装完整；即使 `apt install linux-image-generic` 也只是把文件放进 `/boot`，没有程序能启动它。

### 桌面要联网吗？会不会偷跑流量？

Ubuntu 24.04/26.04 与 Debian 13 的桌面组件已预置在 APK 里，离线安装，不耗任何流量；其他发行版首次打开桌面会在 Wi-Fi 下在线安装一次。所有下载（镜像、URL、在线桌面）都被严格限制在 Wi-Fi / 以太网下，移动数据下直接拦截。

## 更新记录

- **1.3.8**：修复在桌面里点按/拖动导致应用崩溃的问题（`NetworkOnMainThreadException`：RfbClient 的鼠标/滚轮/键盘消息改由独立后台线程发送）。已在 HONOR LLY-AN00 上验证点按、拖动、右键、滚轮、软键盘、停止后重新启动桌面均正常。
- **1.3.7**：修复内置桌面：离线组件包改为解压到 `/opt/openlinux-desktop`（之前解压到根目录导致 `dpkg` 找不到 `.deb`）；Xvfb 增加 `-ac` 并清理残留的 `/tmp/.X11-unix/X1`；x11vnc 增加 `-noshm`（安卓 seccomp 拒绝 `shmget`，导致 x11vnc 退出）；RFB 客户端握手补上 `flush()` 并增加超时。已在 HONOR LLY-AN00 上验证 Ubuntu 24.04 桌面可启动（JWM 任务栏 + xterm）。
- **1.3.2**：容器详情新增「重命名」；核实所有内置镜像与 apt 源均来自发行版官方域名。
- **1.3.1**：在容器详情、关于页、引导页与首页标签中明确标注“共用手机 Android 内核（PRoot 不提供独立内核）”，并显示实际内核版本；Ubuntu 26.04.1 LTS 官方镜像已在 HONOR LLY-AN00 上验证可创建、可启动终端、apt 3.2.2 可用。
- **1.3.0**：强制仅 Wi-Fi 下载（移动数据无法绕过，下载中途切换网络立即停止）、压缩包下载后校验与损坏自动重下、多账户与按账户隔离的数据目录（旧版数据自动迁移到默认账户）、账户名称设置、面板版/普通版选择。
- **1.2.0**：官方完整镜像与六步新建向导；每个镜像卡片显示官方源域名与官网核对入口。已在 HONOR LLY-AN00（Android 14，arm64）上验证安装、新建向导、创建 Ubuntu 24.04.5 容器与 PRoot 终端。
- **1.1.0**：强制仅 Wi-Fi 下载、预置离线桌面组件（任务栏与开始菜单）、首次启动引导。
- **1.0.0**：首个版本（PRoot 运行时、终端、多容器）。

## 许可协议

OpenLinux 本体以 GNU Affero 通用公共许可证 v3.0 发布（见 `LICENSE`）。内置第三方组件遵循各自协议：PRoot（GPL-2.0-or-later，Termux 构建）、libtalloc（LGPL-3.0-or-later）、libandroid-shmem（Apache-2.0 / BSD-2-Clause）、Apache Commons Compress（Apache-2.0）、XZ for Java（Public Domain / 0BSD）、Jetpack Compose 与 Kotlin（Apache-2.0）。各 Linux 发行版的 rootfs 下载自官方服务器，遵循其各自许可协议。
