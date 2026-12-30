![随行 Suixing：在手机上，接着电脑里的项目聊。右侧为界面示意，并非实机截图。](docs/cover.svg)

# 随行 · Suixing

**个人自托管的 Android 原生客户端，用来查看和接续 Windows 电脑上的 Codex 会话。**

例如，电脑还在跑一个项目，你想在路上看进度、读上一轮的表格，或接着追问一句。随行通过你的私网连接电脑，手机端不需要填写模型 API Key。电脑仍负责运行任务，模型请求继续使用电脑上的配置。

**2.1-beta4 · 非官方个人项目，与 OpenAI、Tailscale 无隶属关系。** 不是独立的 ChatGPT 客户端，也不是公共聊天服务。电脑关机或网关退出时，无法提交新消息。目前提供源码和本地调试构建说明，不提供正式 APK。

[只看排版](#preview) · [连接电脑](#connect) · [排队与撤销](#queue) · [常见问题](#faq) · [安全说明](SECURITY.md)

## 能做什么

- **找回上下文**：按工作区浏览会话，先读最近内容，再往上翻；支持本地缓存、增量同步、图片按需加载。
- **在小屏阅读**：原生 Java 界面，支持 Markdown、表格、数学公式、代码和工具记录折叠；可切换截图权限。
- **继续处理任务**：可新建对话、创建独立分支、重命名、归档和恢复。归档不是永久删除。
- **原会话接续（实验）**：支持的版本可以尝试接续空闲会话；电脑占用时可在单独授权后提交纯文字队列，不模拟键鼠输入。

### 手机怎么连接电脑？

![随行连接图：Android 客户端通过私网 HTTPS 和 WebSocket 连接 Tailscale Serve，转发到 Windows 本地网关。网关通过 stdio 调用 Codex app-server，并只读访问会话索引与记录。](docs/architecture.svg)

手机只需配对，不用远程操作桌面。**读取历史**和**发送任务**是两条不同的路径：前者只读，后者可以在电脑上执行操作。请只批准自己的设备。

<a id="preview"></a>
## 从源码构建，先离线试用

以下命令在 **Windows 的 PowerShell 7.2+** 中执行，当前目录为包含 `suixing.mjs` 的仓库根目录。建议放在不参与云同步的短路径下。无需管理员权限构建。

| 用途 | 环境 |
| --- | --- |
| 安装依赖、自动测试 | Node.js 24.19.x、npm、JDK 17（设置 `JAVA_HOME`）、`curl.exe` |
| 构建 APK | 设置 `ANDROID_HOME` 指向 Android SDK，安装 Platform 35 和 Build-Tools 35.0.0 |
| 仅体验排版 | Android 8.0+（API 26），不需要电脑在线、相机权限或模型账号 |
| 真机联网 | 同一私网中的 Tailscale、可用的本地 `codex.exe`、后置摄像头、独立测试项目目录 |

如已安装 Android SDK Command-line Tools，可用 SDK Manager 补齐构建工具：

```powershell
& "$env:ANDROID_HOME\cmdline-tools\latest\bin\sdkmanager.bat" 'platforms;android-35' 'build-tools;35.0.0'
```

```powershell
pwsh -NoProfile -File ./setup.ps1
pwsh -NoProfile -File ./test.ps1
pwsh -NoProfile -File ./build.ps1
```

每一步成功后再执行下一步。首次安装需要访问 npm 和 Maven Central。脚本使用 npm 锁文件和 Maven SHA-256 清单，不需要 Android Studio 或 Gradle。测试使用生成的数据、模拟传输和临时回环端口，不要求真实 Codex、Tailscale 或 API Key。

构建成功会输出 `native/build/Suixing-debug.apk` 和 SHA-256。把**自己构建的文件**传到手机安装，打开「随行 Beta」→「离线预览排版」。这是静态示例，不会连接你的电脑。包名 `org.suixing.pocket`。本地调试签名保存在 `.local/debug.p12`，换一个目录重新生成的签名不能直接覆盖旧安装；不要将它作为正式发布密钥。

<a id="connect"></a>
## 连接电脑

> 首次只用不含隐私的测试目录。批准设备意味着它可以通过本机代理执行任务，不只是阅读历史。请先看[安全边界](SECURITY.md)。不要把整个用户目录、盘符根目录、随行安装目录或 Codex 数据目录作为工作区。

### 1. 准备私网入口

在电脑和手机上登录自己的 Tailscale 网络，确认手机能访问电脑。用 Windows 管理员终端查看现有转发：

```powershell
tailscale serve status
```

**如果已有 Serve 站点或另一套随行服务，先停在这里，不要覆盖它。** 当前版本需要独占该主机默认 HTTPS 根路径和本地端口 32190。仅在新环境、入口和端口均空闲时，按 [Tailscale Serve 文档](https://tailscale.com/docs/reference/examples/serve) 设置私网转发：

```powershell
tailscale serve --bg http://127.0.0.1:32190
tailscale serve status
```

首次使用可能需要按提示启用 HTTPS。记下自己的 `https://机器名.网络名.ts.net`，不带末尾斜杠。不要使用 Funnel 或对公网开放端口。`--bg` 只让转发常驻，**不会**让随行网关常驻。

### 2. 初始化并启动网关

回到普通权限的 PowerShell，将下列三个示例值全部替换为自己的值。`codex.exe` 应已能在同一 Windows 账号下正常工作；不要填 `.cmd` 包装器。第三项是已经存在、与随行目录分开的项目文件夹，后面可以追加更多项目绝对路径。

```powershell
node suixing.mjs init 'https://pc.demo.ts.net' 'D:\Tools\codex.exe' 'D:\Projects\Sample'
node suixing.mjs start
```

`init` 只运行一次，生成独立的 `.local/config.json` 和注册凭据，不覆盖已有配置。`start` 前台运行，**保持这个窗口打开**。以后重启只运行 `node suixing.mjs start`，停止按 `Ctrl+C`。修改项目列表时先停网关，维护本机配置里的 `dirs` 数组，再重启。

### 3. 扫码并核对

在随行根目录打开第二个私人终端，运行：

```powershell
node suixing.mjs pair
```

手机选择「扫码配对」，核对完整主机地址后确认。根据手机上显示的命令，在 **5 分钟内** 用电脑批准这台设备。下方 `12ab34cd` 仅为示例，要换成手机上的 8 位编号。

```powershell
node suixing.mjs approve 12ab34cd
node suixing.mjs devices
```

看到工作区后，建议先在测试项目新建对话，再重开应用检查配对是否保存。**5 分钟限制的是待批准请求，不是二维码**；二维码包含长期注册凭据，切勿截图分享。扫码窗口可以关闭，运行 `start` 的窗口不能关闭。

<a id="queue"></a>
## 排队与撤销

电脑端的排队权限默认关闭。手机设置里的「一键排队」只控制是否再次询问，不能替代电脑授权。同一时间只给一台已批准设备授权，新授权替换旧的；重新配对后需要重新授权。

| 在随行根目录执行 | 效果 |
| --- | --- |
| `node suixing.mjs devices` | 列出已批准设备的编号末八位，与手机设置核对 |
| `node suixing.mjs queue 12ab34cd 2h` | 临时允许该设备排队两小时，建议先用这个 |
| `node suixing.mjs queue 12ab34cd always` | 持续授权，直至关闭、撤销或授权被替换 |
| `node suixing.mjs queue off` | 关闭后续排队，不会撤销已提交内容或禁止常规发送 |
| `node suixing.mjs revoke 12ab34cd` | 撤销指定设备的信任，同时关闭排队 |

排队只接受纯文字（最多 4000 个 UTF-16 单元），已有队列时可能拒绝。**已排队不等于已执行**。桌面任务沿用桌面会话权限，审批和停止请在电脑处理。超时或状态未知时先刷新、核对历史，不要反复点击发送。

<a id="faq"></a>
## 兼容范围与常见问题

| 现象 | 先检查什么 |
| --- | --- |
| 扫码卡住或断开 | 检查主机在线、`start` 进程、Serve 指向及手机 VPN。若其他 VPN 占用了通道，请先切回 Tailscale。二维码显示不全可放大终端窗口或缩小字号。 |
| 浏览器访问没有聊天页面 | 该仓库只提供原生客户端与网关，不包含上游 Web UI，也不提供 APK 下载服务。 |
| 历史慢或不完整 | 首次打开长记录需要读取磁盘。快速历史依赖 `CODEX_HOME`（默认 `~/.codex`）下的 `state_5.sqlite` 和 `sessions` 格式；确认账号、目录及 CLI 版本一致，不要手工改数据库。 |
| 图片不显示 | 只处理受支持的内嵌或工作区内图片；文件移动、过大或外部 URL 都可能无法显示。 |
| 没有接续或排队入口 | 当前只对版本字符串 **`codex-cli 0.163.0-alpha.11.2`** 开启实验功能。其他版本的基本功能也需实测。不要为了排队强行降级，先尝试新会话或独立分支。 |
| 桌面未显示某个气泡 | 两端渲染不保证完全一致。请以执行记录和回执为准，避免重复提交。 |
| `Gateway source mismatch` | 用 Git 恢复匹配的上游版本及 LF 换行；不要绕过加载校验。 |

## 开发与发布

- `native/src`：Android 原生界面、扫码、连接、排版与缓存；`native/tests`：Java 与 Node.js 测试。
- `native/bridge`：历史投影、会话交接、队列和运行时适配器。只适配指定版本，不修改 Codex 安装文件。
- `codex-mobile`：保留上游授权的网关运行时子集；不包含它的开发脚本和完整前端。请使用本仓库根目录脚本，不要直接运行上游 `npm start`。
- [发布检查表](docs/RELEASE.md) · [安全与隐私](SECURITY.md) · [第三方组件和许可状态](THIRD_PARTY_NOTICES.md)

## 授权与声明

随行的原创代码、文档和图形采用 [MIT 许可证](LICENSE)。感谢 [Ike-li/codex-mobile](https://github.com/Ike-li/codex-mobile) 提供网关基础。第三方代码、组件和字体保留各自许可，**不能把整个 APK 当作纯 MIT 软件分发**。详见[第三方说明](THIRD_PARTY_NOTICES.md)。

随行是独立开发的非官方项目，与 OpenAI、Tailscale 无隶属关系，未获两家公司赞助或背书。文中的产品名称和商标归各自权利人所有，仅用于说明兼容性和配置方法。

随行不提供模型服务、API 密钥或私网服务。请自行配置相关服务，遵守各自的使用条款，并留意实际使用产生的费用。
