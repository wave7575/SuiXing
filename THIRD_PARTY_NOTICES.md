# 第三方组件与授权状态

根目录 [MIT 许可证](LICENSE) 只适用于随行原创代码、文档和图形。第三方内容（包括引用的代码、许可文本及构建时下载的依赖）不因放在本仓库或随行 APK 内而改用该许可。本文件是来源记录，不是整个 APK 的分发许可。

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
| org.json:json | 20240303 | 仅 JVM 测试使用，不进入 APK；该版本 JAR 内的 POM 标注 Public Domain |

### 公式渲染和字体：源码与安装包的区别

- **源码树**：当前构建从锁定的 AAR 中读取 `res/values/values.xml`，仅在构建目录编译，不再将该资源复制到源码树。早期提交中的 `native/res/values/math.xml` 是同一份上游资源，不属于随行原创部分。
- **库的许可**：[0.2.0 的 POM](https://repo.maven.apache.org/maven2/ru/noties/jlatexmath-android/0.2.0/jlatexmath-android-0.2.0.pom) 标注 GPL 第 2 版。[TeXFormula.java 的文件头](native/assets/LICENSE-jlatexmath.txt) 标有 GPL 第 2 版或更高版本，并对独立模块提供链接例外；同一源码包的 `greek/GreekRegistration.java` 未列出该例外。不要推定例外覆盖整个库，也不要仅凭单个文件推定整个应用的许可。
- **本地调试包**：包含[GPL 第 2 版文本](native/assets/GPL-2.0.txt)、锁定的库源码压缩包和 AAR 的字体许可目录（Knuth、dsrom、OFL）。这不等于已经提供完整对应源码。AAR 中的 30 个 TTF 文件包含不同来源的版权信息，例如 BaKoMa 和 AMS；随包的三份许可文本不足以逐一确认所有字体的再分发条件。
- **发布 APK 前**：核对链接例外范围、依赖间许可兼容性、各字体的授权及保留名称，整理所需通知、与发行版本匹配的完整对应源码及构建脚本。无法确认的部分应先取得授权或替换。不要上传本地调试包。

### 外部工具和服务

Codex、Tailscale、JDK 和 Android SDK 由使用者自行安装，不随本仓库分发。项目名称仅用于描述互操作用途，不代表官方认可。
