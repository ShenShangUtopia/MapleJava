# 枫叶 Java · MapleJava

> **手机上的整个 Java 版 Minecraft** — 下载即玩，驱动、渲染器、版本、联机，全都交给启动器。

[![Release](https://img.shields.io/github/v/release/ShenShangUtopia/MapleJava?style=flat-square&color=ffffff&labelColor=141928)](https://github.com/ShenShangUtopia/MapleJava/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-141928.svg?style=flat-square)](LICENSE)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20arm64--v8a-141928.svg?style=flat-square)](https://shenshangutopia.github.io/MapleJava/)

![枫叶 Java 0.7.0](docs/assets/hero-preview.png)

---

## 立即下载（v0.7.0 正式版）

- **一键下载页（推荐，手机直开）**：[https://shenshangutopia.github.io/MapleJava/](https://shenshangutopia.github.io/MapleJava/)
- **国内高速镜像 1（免代理）**：[MapleJava-0.7.0-arm64.apk（160 MB）](https://ghfast.top/https://github.com/ShenShangUtopia/MapleJava/releases/download/v0.7.0/MapleJava-0.7.0-arm64.apk)
- **国内高速镜像 2（备用）**：[MapleJava-0.7.0-arm64.apk（160 MB）](https://gh-proxy.com/https://github.com/ShenShangUtopia/MapleJava/releases/download/v0.7.0/MapleJava-0.7.0-arm64.apk)
- **GitHub Releases 官方直链**：[MapleJava-0.7.0-arm64.apk](https://github.com/ShenShangUtopia/MapleJava/releases/download/v0.7.0/MapleJava-0.7.0-arm64.apk)
- **46 秒宣传视频**：[MapleJava-0.7.0-Promo.mp4](https://github.com/ShenShangUtopia/MapleJava/releases/download/v0.7.0/MapleJava-0.7.0-Promo.mp4)

**安装包校验（SHA-256）**：
```text
59349d406bd8ada2843e361f2aee3c89757b559b7ba384b9d2bfce28d9aef88a  MapleJava-0.7.0-arm64.apk
```

> **重要提示**：0.7.0 起采用独立正式发布证书。若你此前安装过 0.6.x 测试版，请先在旧版「存档管理」导出存档并备份控制布局，再卸载旧版安装正式版。适用于 **Android 8.0+ / arm64-v8a（64 位 ARM）** 设备。

---

## 核心特性

1. **极简深色竖屏首页，一键开玩**
   空游戏库点击「开始游戏」自动准备运行环境并推荐下载原版（默认 `1.21.1`，旧 GLES 2 设备自动推荐 `1.12.2`）；下载与启动进度内嵌枫叶页面，随时可取消返回。
2. **自动适配驱动与画面，报错说人话**
   自动匹配 Java、内存与画面引擎；自定义 Vulkan 驱动（如 Adreno 720）不可用时自动回落至系统 Vulkan 驱动；启动/下载出错时给出中文原因、可执行修复或重试入口与一键复制日志。
3. **基岩版风格触屏操作**
   内置「基岩·触摸点击」（轻点放置、按住挖掘、拖动转视角、精准快捷栏切格）与「基岩·准星按键」两套布局，游戏内支持缩放与自定义布局编辑。
4. **离线与正版无缝联机**
   支持正版房主一键切同名离线身份开房、粘贴聊天邀请码自动清洗识别、自动检测局域网端口、断线一键重连与中文失败原因提示。

---

## 从源码构建

环境要求：JDK 17 / 21、Android SDK Platform 35、NDK 27、CMake 3.22+。

在项目根目录创建 `local.properties` 指定本机 `sdk.dir`，然后执行：

```bash
./gradlew :FCL:assembleFordebug -Darch=arm64 --no-daemon
```

> 源码仓库不包含任何签名私钥、测试存档或微软 OAuth 凭据。

---

## 开源许可与上游致谢

本项目基于 [Fold Craft Launcher (FCL)](https://github.com/FCL-Team/FoldCraftLauncher) 修改与定制，延续上游 **GNU General Public License v3.0 (GPL-3.0)** 开源协议，完整许可文本见 [LICENSE](LICENSE)。

感谢上游与开源社区项目：[FCL-Team](https://github.com/FCL-Team/FoldCraftLauncher)、[HMCL](https://github.com/HMCL-dev/HMCL)、[PojavLauncher](https://github.com/PojavLauncherTeam/PojavLauncher)、[Boat](https://github.com/AOF-Dev/Boat) 及相关渲染器/模组生态维护者。

> 免责声明：枫叶 Java 是第三方开源 Minecraft Java 版启动器，与 Mojang AB、Microsoft、网易或 FCL 官方无隶属关系。应用不包含任何游戏客户端、账号或整合包文件，请支持正版并遵守相关许可。
