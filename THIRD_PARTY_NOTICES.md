# 第三方组件与授权状态

**原创部分尚未指定开源许可证。** 本文件记录来源，不授予额外权限。不要把上游的 MIT 声明当成本仓库整体许可。正式公开源码或分发 Android 包之前，应由维护者确认原创部分的授权方式、各组件兼容性及源码提供义务。

## Windows 网关

`codex-mobile/` 是 [Ike-li/codex-mobile](https://github.com/Ike-li/codex-mobile) 的运行时子集，包含服务入口、源模块、必要的共享前端模块和 npm 清单。Copyright (c) 2026 Ike-li，保留[上游 MIT 许可](codex-mobile/LICENSE)。不含完整 Web 客户端、安装器和开发脚本。运行时适配位于 `native/bridge/loader.mjs`，以两个上游文件的 SHA-256 固定输入，未将运行时替换直接写回上游文件。

npm 间接依赖的精确版本和分发包完整性信息见 [package-lock.json](codex-mobile/package-lock.json)。本仓库不打包 `node_modules`；如以后分发已安装网关，需另行核查这些包的许可与通知。

## Android 与测试依赖

下载坐标及校验值见 [Maven 锁文件](native/maven-lock.json)。构建脚本通过 Maven Central 获取依赖，本源码包不包含下载的 JAR、AAR 或字体二进制。Android 随包通知见 [NOTICE](native/assets/NOTICE.txt)。

| 组件 | 版本 | 用途 / 许可说明 |
| --- | --- | --- |
| ZXing Core | 3.5.3 | 扫码，Apache-2.0 |
| OkHttp / Okio | 3.14.9 / 1.17.2 | 网络，Apache-2.0 |
| Socket.IO / Engine.IO Java | 2.1.2 / 2.1.0 | 实时通信，MIT |
| CommonMark Java / GFM Tables | 0.22.0 | 文本与表格，BSD-2-Clause |
| JLaTeXMath Android | 0.2.0 | 公式，[上游包](https://repo.maven.apache.org/maven2/ru/noties/jlatexmath-android/0.2.0/)；见下文 |
| org.json:json | 20240303 | 仅 JVM 测试使用，不进入 APK；以对应版本源包许可为准 |

`native/res/values/math.xml` 来自该版本 JLaTeXMath Android AAR。其[部分源文件声明](native/assets/LICENSE-jlatexmath.txt)为 GPL 第 2 版或更高版本；保留 [GPL 第 2 版文本](native/assets/GPL-2.0.txt)。脚本会将该组件源代码压缩包和字体相关许可（包括 Knuth、dsrom、OFL 文本）放入本地调试 APK。**这不表示已经完成整个组合应用的许可审查或完整对应源码交付。** 发布前需核对整个库及所用字体的逐项条款、组合许可、完整构建源码和通知文件；不要只给原创代码套用宽松许可后直接发布二进制。

Codex、Tailscale、JDK 和 Android SDK 由使用者自行安装，不随本仓库分发。项目名称仅用于描述互操作用途，不代表官方认可。
