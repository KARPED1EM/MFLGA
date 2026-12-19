<div align="right">
  <a href="README.md">English</a> · <strong>简体中文</strong>
</div>

<div align="center">
  <img src="docs/assets/icon.svg" alt="MFLGA" width="128">
  <h1>MFLGA</h1>
  <p><strong>让 <a href="https://fakeloc.cc/">Fake Location</a> 再次伟大</strong></p>
  <p>
    <a href="https://developer.android.com/about/versions/12"><img src="https://img.shields.io/badge/Android-API%2031%2B-2563EB?style=flat-square&logo=android&logoColor=white" alt="Android API 31+"></a>
    <img src="https://img.shields.io/badge/Java-17-F97316?style=flat-square&logo=openjdk&logoColor=white" alt="Java 17">
    <img src="https://img.shields.io/badge/Kotlin-7C3AED?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin">
    <img src="https://img.shields.io/badge/LibXposed-API%20102-0F766E?style=flat-square" alt="LibXposed API 102">
    <img src="https://img.shields.io/badge/KernelSU-module-334155?style=flat-square" alt="KernelSU module">
    <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-14B8A6?style=flat-square" alt="MIT License"></a>
  </p>
</div>

MFLGA 是 [Fake Location](https://fakeloc.cc/) 的 Xposed 集成工具：取消应用黑名单，并尝试隐藏部分基础信号，减少被第三方应用直接检测的可能。

> **免责声明**：本项目仅供测试、学习和技术交流，请于下载后 24 小时内删除。严禁将本项目用于任何违法、违规或侵害他人权益的行为。使用者应自行承担使用本项目产生的全部责任，作者和贡献者不对由此产生的任何直接或间接后果负责。

<p align="center">
  <img src="docs/assets/detector-zh.webp" alt="MFLGA Detector 简体中文界面" width="280">
  <img src="docs/assets/effect-zh.webp" alt="MFLGA 使用效果" width="280">
</p>

---

## 安装

开始前请注意：MFLGA 不是 Fake Location 破解版，不包含 Fake Location，也不提供会员或身份认证绕过能力。请先购买 Fake Location 会员，并通过其要求的专业人士身份测试。

### 必要步骤

1. 从 [GitHub Releases](https://github.com/KARPED1EM/MFLGA/releases) 下载并安装 MFLGA Xposed APK。
2. 在 Xposed 管理器中启用 MFLGA，将 System Framework、SettingsProvider、Fake Location、FL-XP 和电话进程加入作用域。
3. 如需隐藏 `/data/fl`，安装 MFLGA KernelSU ZIP；不需要时可以跳过。
4. MFLGA 不隐藏 Fake Location 的安装。请使用 [HMA-OSS](https://github.com/frknkrc44/HMA-OSS) 或 [Hide My Applist](https://github.com/dr-tsng/hide-my-applist)，同时将 Fake Location（FL）和 FL-Xposed（FL-XP）对目标应用隐藏。
5. 重启设备。

> MFLGA 只处理部分基础信号。专业软件仍可能通过更深层的系统、环境或行为信号识别虚拟定位，请严格遵守 [Fake Location 的合规使用限制](https://fakeloc.cc)。

### 可选：安装 Detector 验证

Detector 不是必需组件。安装后可以观察 Fake Location 的安装状态、Binder 可见性、系统设置、`/data/fl` 和定位信号，帮助确认隐藏步骤是否生效。

## 组件

| 组件 | 作用 |
| --- | --- |
| Xposed | 主模块，处理 Fake Location 策略、基础信号和私有 Binder 服务 |
| KernelSU | 可选模块，在普通应用进程中隐藏 `/data/fl` |
| Detector | 可选观测器，用于检查隐藏结果 |

## 已验证环境

以下是目前唯一完成过测试的组合。其它设备、系统、内核、Xposed 框架、模块或应用版本均不保证可以正常运行。

| 项目 | 版本 | SHA-256 |
| --- | --- | --- |
| 设备系统 | `PYB110_17.0.2.301(CN01)` | N/A |
| 内核 | `6.18.21-android17-5-g7fcbffcad3e1-ab16353812-4k` | N/A |
| KernelSU-Next | `v3.4.2` | `774a5511f7034a4930e881114e202319cbdc34c5aaaa5c7c6b6d2902364e4c58` |
| Vector | `v2.2 (3118-91e77e43-JingMatrix-Vector)` | `5237ab05720674d209db1e3597e15df5f3dd6717d196fa0f02b11fb9aab3ff47`（manager.apk） |
| HMA-OSS | `oss-179` | `f95d45cc2e286dd2f70b48e5ec96be1d8f74be9b2eae8d8587773b952568d90e` |
| Fake Location | `1.5.3 (1703)` | `87023a4e0866105689d01dab8b4ee00325f58d9c5e96c65442ea796362a94dc2` |
| FL-XP | `1.9 (10)` | `ca64e38e1390df86260304865a20f576d0bd923099ffc9e9367cdcc3147177b4` |
