<div align="right">
  <strong>English</strong> · <a href="README.zh-CN.md">简体中文</a>
</div>

<div align="center">
  <img src="docs/assets/icon.svg" alt="MFLGA" width="128">
  <h1>MFLGA</h1>
  <p><strong>Make <a href="https://fakeloc.cc/">Fake Location</a> Great Again</strong></p>
  <p>
    <a href="https://developer.android.com/about/versions/12"><img src="https://img.shields.io/badge/Android-API%2031%2B-2563EB?style=flat-square&logo=android&logoColor=white" alt="Android API 31+"></a>
    <img src="https://img.shields.io/badge/Java-17-F97316?style=flat-square&logo=openjdk&logoColor=white" alt="Java 17">
    <img src="https://img.shields.io/badge/Kotlin-7C3AED?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin">
    <img src="https://img.shields.io/badge/LibXposed-API%20102-0F766E?style=flat-square" alt="LibXposed API 102">
    <img src="https://img.shields.io/badge/KernelSU-module-334155?style=flat-square" alt="KernelSU module">
    <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-14B8A6?style=flat-square" alt="MIT License"></a>
  </p>
</div>

MFLGA is an Xposed integration for [Fake Location](https://fakeloc.cc/) that removes its app blacklist and attempts to mask selected baseline signals from third-party apps.

> **Disclaimer:** This project is for testing, education, and technical exchange only. Delete it within 24 hours of download. Keep it out of unlawful, noncompliant, or rights-infringing use. Users assume all responsibility for their use. The authors and contributors accept no liability for resulting direct or indirect consequences.

<p align="center">
  <img src="docs/assets/detector-en.webp" alt="MFLGA Detector in English" width="280">
  <img src="docs/assets/effect-en.webp" alt="MFLGA in use" width="280">
</p>

---

## Installation

MFLGA works with a licensed Fake Location installation. A Fake Location membership and the required professional identity test are prerequisites.

### Required

1. Download and install the MFLGA Xposed APK from [GitHub Releases](https://github.com/KARPED1EM/MFLGA/releases).
2. Enable MFLGA in the Xposed manager. Add System Framework, SettingsProvider, Fake Location, FL-XP, and the phone process to the scope.
3. Install the MFLGA KernelSU ZIP when `/data/fl` needs to be hidden.
4. Install [HMA-OSS](https://github.com/frknkrc44/HMA-OSS) or [Hide My Applist](https://github.com/dr-tsng/hide-my-applist) and hide Fake Location and FL-Xposed from target apps. Package visibility requires this step.
5. Reboot the device.

> MFLGA covers a basic signal set. Advanced software can inspect deeper system, environment, and behavior signals. Follow the [Fake Location compliance requirements](https://fakeloc.cc/).

### Optional: Detector

Detector is an optional observer for Fake Location installation state, Binder visibility, system settings, `/data/fl`, and location signals. Use it to review the result after the required setup.

## Components

| Component | Role |
| --- | --- |
| Xposed | Main module for Fake Location policy, baseline signals, and private Binder services |
| KernelSU | Optional module that hides `/data/fl` from ordinary app processes |
| Detector | Optional observer for reviewing the resulting signals |

## Tested environment

All current test evidence comes from this combination. Other devices, system builds, kernels, Xposed frameworks, modules, and application versions require separate validation.

| Item | Version | SHA-256 |
| --- | --- | --- |
| Device system | `PYB110_17.0.2.301(CN01)` | N/A |
| Kernel | `6.18.21-android17-5-g7fcbffcad3e1-ab16353812-4k` | N/A |
| KernelSU-Next | `v3.4.2` | `774a5511f7034a4930e881114e202319cbdc34c5aaaa5c7c6b6d2902364e4c58` |
| Vector | `v2.2 (3118-91e77e43-JingMatrix-Vector)` | `5237ab05720674d209db1e3597e15df5f3dd6717d196fa0f02b11fb9aab3ff47` (manager.apk) |
| HMA-OSS | `oss-179` | `f95d45cc2e286dd2f70b48e5ec96be1d8f74be9b2eae8d8587773b952568d90e` |
| Fake Location | `1.5.3 (1703)` | `87023a4e0866105689d01dab8b4ee00325F58D9C5E96C65442EA796362A94DC2` |
| FL-XP | `1.9 (10)` | `CA64E38E1390DF86260304865A20F576D0BD923099FFC9E9367CDCC3147177B4` |
