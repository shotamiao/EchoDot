# 在 Windows 上构建 EchoDot v0.16

项目源码使用 `VERSION` 的两段式版本号。Android 构建号见 `android/AndroidManifest.xml`。Windows 资源补两位零，Node.js 包补一位零。设备状态接口使用 `/v1/`。独立的[生活服务](life-sync/README.md)使用 `/api/space`，旧版接口为 `/api/sync`，不放入公开站点。

在解压后的仓库根目录打开 PowerShell。下面的命令只构建本地客户端，不发布服务。两端首次打开时地址和密钥均为空。

## 每项功能完成时

每完成一项独立功能，在提交 `main` 前运行一次。第一项参数是功能名称，后面每项是一条更新说明。

```powershell
node tools/feature-version.mjs "Android 功能名称" "简短说明用户能做什么"
node tools/feature-version.mjs --check
```

脚本把次版本号和 Android 构建号各加一，更新双端版本比较、源码中的版本标识、包元数据及 `CHANGELOG.md`。版本改动和对应功能一起提交。一次功能内的修正、文档更新和重试沿用同一版本。源码版本与安装包发布分开，不会自动构建、部署或上传。

## Windows Fluent 与 Android

Windows 使用 Python 3.12 x64、Node.js、MinGW-w64 的 gcc 和 windres。构建脚本生成唯一的 `release/Fluent/EchoDot.exe`，保留 v0.10 的预览版数据目录和配置。运行端无需 WebView2。详见 [Fluent 本地构建与测试](fluent/README.md)。

```powershell
.\windows\build.ps1
.\android\build.ps1 -Glass -Sdk "$env:ANDROID_HOME"
```

Android 保留原有原生 View 和系统 WebView。Android 构建仍会运行 `node studio/build.mjs`。历史发布包的复现说明以对应 Git 标签下的文档为准。

## 生活同步离线检查

在根目录运行以下命令。跨端及服务端读写检查使用 Python 的 lupa.lua51 在内存中执行同步服务的 Lua 脚本，无需数据库凭据。

```powershell
node --test tests/life-service.test.mjs tests/space.test.mjs
python -B tests/life_sql.py
python -B tests/sync_v08.py
python -B tests/life_exchange.py
New-Item -ItemType Directory -Force .build/wire-java
javac -encoding UTF-8 -d .build/wire-java android/src/LifeWire.java android/src/Space.java tests/SpaceClient.java
gcc -Os tests/space-client.c -o .build/space-client.exe -lbcrypt -lwinhttp
node tests/space-roundtrip.mjs
```

## 预览数据

Windows 沿用 `HKCU\Software\EchoDotPresencePreview` 和 `%LOCALAPPDATA%\EchoDotPresencePreview`。模型密钥、陪伴历史与记忆受当前用户 DPAPI 保护。Android 预览包名为 `me.echodot.presence.preview`，签名保存在忽略目录 `.local/device-power/`。旧版 `preview/package.mjs` 面向历史构建目录，不能用来分发新客户端。

## Android 8 及以上

需要 JDK 21、Android SDK Platform 36、Build Tools 36.0.0，并设置 `ANDROID_HOME` 指向 SDK 目录。

```powershell
.\android\build.ps1 -Sdk "$env:ANDROID_HOME"
```

生成 `release\EchoDot.apk`。构建脚本会验证签名和对齐。首次构建会在本机创建 `.local\android.p12` 和 `.local\android-password.txt`。请把两者保存在受保护的私有位置并单独备份，不能随源码或安装包分发。将来覆盖安装同一包名需要保留相同的签名，并更新 `AndroidManifest.xml` 中的版本号。

包名为 `me.echodot.presence`。安装后从设置页底部可进入项目。前台通知可以暂停同步。可选的应用名称分享需要系统使用情况访问权限，拒绝后仍可只报告在线。强制停止、深度休眠或厂商的后台限制可能延迟心跳。

### Android 试用包与单壳回归

从仓库根目录运行。试用身份为 `me.echodot.presence.trial`。使用已保留的 `.local\device-power` 签名对，缺少证书或密码文件会终止。若需指定原签名目录，可传入 `-SigningDirectory`。

```powershell
.\android\build.ps1 -Trial -Sdk "$env:ANDROID_HOME"
.\tests\android-offline.ps1 -Sdk "$env:ANDROID_HOME"
.\tests\android-shell.ps1 -Sdk "$env:ANDROID_HOME" -Robolectric "$env:ECHODOT_ROBOLECTRIC"
```

- 试用包在 `release\v<版本>\EchoDot-v<版本>-Android.apk`。用 SDK 的 apksigner 核对上次试用包与新包的证书 SHA-256 一致，并用 aapt2 核对应用 ID 不变、构建号递增。保留旧包及私有签名文件。
- 第二条命令独立构建无网络权限的 A01 测试包，并检查包内生活数据脚本。它与试用包的身份、证书和输出目录分开。
- 第三条命令直接读取第一条生成的试用包与编译产物。离线依赖目录根部需要 `android-all-instrumented-15-robolectric-12650502-i7.jar`，其 `lib` 目录需要 Robolectric 4.14.1、JUnit 4.13.2 及其运行依赖，包括解出的 AndroidX 测试类。截图输出到 `.build\shell-tests`，使用隔离测试数据。
- 聊天内容另用本机 Chromium 和 `playwright-core` 验证。设置 `BROWSER_PATH` 后依次运行 `node tests/android-companion.cjs`、`node tests/android-models.cjs` 和 `node tests/android-life.cjs`。这些测试使用本地模拟桥，不能代替手机系统 WebView 上的触控与键盘验收。

## 构建管理页和只读实时页

仓库已包含可单独打开的 `preview/index.html`。修改 `preview/src/`、`server/lib/devices.js` 或 `server/lib/statistics.js` 后，在仓库根目录执行以下命令重新生成页面。构建只使用本机文件和 Node.js 内置模块。

```powershell
node preview/build.mjs --live
```

本地管理页使用模拟数据，离线清单工具使用共享的清单校验规则。加 `--live` 同时生成 `server/public/devices.html`，这是只读实时页。详见[预览与配置说明](preview/REFERENCE.md)。

## 验证

```powershell
node --test tests/version.test.mjs server/tests/*.test.js worker/test.mjs
node --test tests/clients.mjs
```

第一组测试使用本地样本。第二组需要 Windows、MinGW-w64 和 JDK，会在 `.build` 下编译测试副本，使用随机测试密钥向本机临时 HTTP 服务发包。正式程序使用 HTTPS。Windows 控件测试使用隐藏窗口和空白配置，逐个核对 11 个复选框、保存与取消。

如已安装 Python 3 和 `lupa`，可以运行 `node --test server/tests/redis.local.mjs`。测试使用 Lua 5.1 在内存中执行实际的 Redis 状态转换脚本，核对应用和电量的独立过期时间、暂停、多设备隔离、私有时段和停止统计后的清理。无需数据库凭据。

可选的网页测试需要本机 Chrome 或设置 `BROWSER_PATH` 指向兼容的 Chromium 可执行文件。在仓库根目录执行下面的命令。测试拦截 HTTP 请求，不连接实际设备服务。

```powershell
npm.cmd install --prefix tests --no-save --package-lock=false --ignore-scripts playwright-core@1.66.1
node --test tests/example.test.mjs
npm.cmd --prefix preview/tests install --ignore-scripts
npm.cmd --prefix preview/tests test
```

最后两条命令用于管理页的测试，覆盖访客视角、应用名单、配置、手机触控、时间轴和统计解锁。仅查看页面时可跳过这些安装步骤。

构建版本包后可用 `node --test preview/tests/package.test.mjs` 校验压缩包、文件哈希和模拟设备到浏览器的完整流程。此项需要上述 Python、lupa、Chrome 和浏览器测试依赖。只在临时目录解压，不访问线上数据库。

`.build/`、`.local/`、`release/`、`.dev.vars*` 和 `.env*` 均不属于应提交的源码。打包前应再次检查待提交文件列表。

开发者 [shotamiao · EchoDot](https://github.com/shotamiao/EchoDot)
