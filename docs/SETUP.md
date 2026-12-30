# 随行 · 从源码到第一次对话

[返回首页](../README.md) · [编译 APK](#preview) · [连接电脑](#connect) · [双端实测](#demo) · [排队与撤销](#queue) · [排查问题](#faq)

只想试读表格和公式？完成第一节就可以停下。想发消息给电脑上的项目？还要启动 Windows 网关并批准手机。排队是可选功能，首次使用不需要开启。

<a id="preview"></a>

## 从源码构建，先离线试用

在仓库首页选择 **Code → Download ZIP** 并解压，或用 Git 克隆仓库。ZIP 是源码，不是手机安装包。打开解压后的文件夹，找到与 `setup.ps1` 同级的 `suixing.mjs`，在这里打开终端。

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

### 构建与安装

```powershell
pwsh -NoProfile -File ./setup.ps1
pwsh -NoProfile -File ./test.ps1
pwsh -NoProfile -File ./build.ps1
```

每一步成功后再执行下一步。首次安装需要访问 npm 和 Maven Central。脚本使用 npm 锁文件和 Maven SHA-256 清单，不需要 Android Studio 或 Gradle。测试使用生成的数据、模拟传输和临时回环端口，不要求真实 Codex、Tailscale 或 API Key。

构建成功会输出 `native/build/Suixing-debug.apk` 和 SHA-256。把**自己构建的文件**传到手机安装，打开「随行 Beta」→「离线预览排版」。这是静态示例，不会连接你的电脑。已配对的手机可从「设置 → 排版预览」进入。

包名 `org.suixing.pocket`。本地调试签名保存在 `.local/debug.p12`，换一个目录重新生成的签名不能直接覆盖旧安装；不要将它作为正式发布密钥。

<a id="connect"></a>

## 连接电脑

> 首次只用不含隐私的测试目录。批准设备意味着它可以通过本机代理执行任务，不只是阅读历史。请先看[安全边界](../SECURITY.md)。不要把整个用户目录、盘符根目录、随行安装目录或 Codex 数据目录作为工作区。

### 1. 准备私网入口

在电脑和手机上登录自己的 Tailscale 网络，确认手机能访问电脑。在 Windows 管理员终端检查现有转发和端口占用：

```powershell
tailscale serve status
Get-NetTCPConnection -State Listen | Where-Object LocalPort -eq 32190
```

**如果已有 Serve 站点、端口被占用或检查报错，先停在这里。** 当前版本需要独占该主机默认 HTTPS 根路径和本地端口 `32190`。仅当第一条命令显示尚未配置 Serve，第二条正常执行且没有输出时，才按 [Tailscale Serve 文档](https://tailscale.com/docs/reference/examples/serve) 设置私网转发：

```powershell
tailscale serve --bg http://127.0.0.1:32190
tailscale serve status
```

首次使用可能需要按提示启用 HTTPS。

**检查结果：** `tailscale serve status` 应显示私网 HTTPS 根路径转发到 `http://127.0.0.1:32190`。记下自己的 `https://机器名.网络名.ts.net`，不带末尾斜杠。不要使用 Funnel 或对公网开放端口。`--bg` 只让转发常驻，**不会**让随行网关常驻。

### 2. 初始化并启动网关

回到普通权限的 PowerShell，在仓库根目录执行。请先替换 `init` 的三个参数：

1. **私网地址**：上一步得到的 HTTPS 地址，不含路径、端口或末尾斜杠。
2. **可执行文件**：同一 Windows 账号下已能正常使用的 `codex.exe` 绝对路径，不要填 `.cmd` 包装器。
3. **工作区**：已存在、与随行目录分开的测试项目绝对路径。可在后面追加其他项目路径。

```powershell
node suixing.mjs init 'https://pc.demo.ts.net' 'D:\Tools\codex.exe' 'D:\Projects\Sample'
```

**检查结果：** 首次执行 `init` 后应看到「已生成本机配置」。它会创建 `.local/config.json` 和注册凭据，不覆盖已有配置。若初始化报错，请先排查，不要继续启动。

```powershell
node suixing.mjs start
```

`start` 在前台运行，**保持这个窗口打开**。以后只需运行 `node suixing.mjs start`，停止按 `Ctrl+C`。修改项目列表时先停网关，更新本机配置里的 `dirs` 数组，再重启。

### 3. 扫码并批准设备

在随行根目录打开第二个私人终端，运行：

```powershell
node suixing.mjs pair
```

手机选择「扫码配对」，核对完整主机地址后确认。根据手机上显示的命令，在 **5 分钟内** 用电脑批准这台设备。下方 `12ab34cd` 仅为示例，要换成手机上的 8 位编号。

```powershell
node suixing.mjs approve 12ab34cd
node suixing.mjs devices
```

**检查结果：** `devices` 列出已批准设备的编号末八位，手机显示刚才配置的工作区。关闭扫码窗口，保留运行 `start` 的窗口。重新打开随行，确认无需再次扫码。

> **5 分钟限制的是待批准请求，不是二维码。** 二维码包含长期注册凭据。请勿截图、转发或在共享屏幕时展示。

<a id="demo"></a>

## 亲手验证：手机发问，电脑读文件

在**已配对、没有私人内容的测试工作区**做这个小实验。它会发送模型请求，可能产生费用。不要使用真实密码、随机密钥或其他秘密。

1. **电脑准备一道题。** 用记事本在测试项目根目录新建 `suixing-demo.txt`（已有同名文件就换个名字，并同步修改下面的提示）。随手写一句没有隐私的短句，保存。别把这句话发到聊天里。
2. **手机发出任务。** 在随行中选中同一个工作区，新建会话，发送下方提示。注意观察工具记录和逐步出现的回复；如果有审批请求，先核对操作内容。
3. **对照两块屏幕。** 看手机上返回的句子是否与电脑文件一致。再在电脑上打开同一条会话，核对提问和回答。必要时刷新会话列表；如果手机仍持有原会话，等回复结束后先归还电脑。不要因暂时少一个气泡而重复提交。

```text
请只读取当前项目根目录下的 suixing-demo.txt，原样回复第一行。
如果读不到，请说明原因，不要猜，也不要修改文件。
```

想测试从电脑发起、手机接着问？先在电脑的测试项目新建会话，等回复结束，再在手机里找到它，发送上面的提示。原会话接续有[版本限制](#faq)，电脑仍占用时还需要[单独授权排队](#queue)。新建独立分支不算同一会话。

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
| 历史图片加载慢或不显示 | 首次读取或缓存未命中时，手机需从电脑取图。查看「设置 → 读取诊断」里的图片命中、请求次数和最近读图耗时。同名文件被替换后，点会话顶部刷新。工作区图片上限为每张 6 MiB；已移走的文件或外部链接可能无法显示。 |
| 没有接续或排队入口 | 当前只对版本字符串 **`codex-cli 0.163.0-alpha.11.2`** 开启实验功能。其他版本的基本功能也需实测。不要为了排队强行降级，先尝试新会话或独立分支。 |
| 桌面未显示某个气泡 | 两端渲染不保证完全一致。请以执行记录和回执为准，避免重复提交。 |
| `Gateway source mismatch` | 用 Git 恢复匹配的上游版本及 LF 换行；不要绕过加载校验。 |
