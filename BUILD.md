# 在 Windows 上构建 EchoDot v0.10

项目版本记录在 `VERSION`。Android 显示版本为 `0.10`，构建号为 `14`。Windows 文件版本为 `0.10.0.0`。Node.js 包版本为 `0.10.0`。设备状态接口使用 `/v1/`。独立的[生活服务](life-sync/README.md)使用 `/api/space`，旧版接口为 `/api/sync`，不放入公开站点。

在解压后的仓库根目录打开 PowerShell。下面的命令只构建本地客户端，不发布服务。两端首次打开时地址和密钥均为空。

## 仅构建新版原生客户端

以下命令从仓库根目录执行。两端都使用多设备预览版的安装标识，单独输出到 `release/v0.10/`。普通构建也包含同一套界面。

```powershell
& { .\windows\build.ps1 -Glass }
& { .\android\build.ps1 -Glass -Sdk "$env:ANDROID_HOME" }
node --test tests/tools-v06.mjs tests/privacy-v05.mjs tests/client-history.mjs tests/clients.mjs tests/version.test.mjs
```

联机前的检查、统计口径和可选权限见 [原生客户端指南](CLIENTS.md)。使用 Windows 10 1607 及以上或 Windows 11 x64。界面使用系统 GDI+ 和原生控件，Android 使用原生 View 和 Canvas。

小铃手帐使用系统 WebView。Windows 需要 x64 Edge WebView2 运行时，Android 需保持 Android System WebView 更新。两端构建都会运行 `node studio/build.mjs`，也可单独运行生成内嵌页面和带虚构资料的离线预览 `release/v0.10/Studio-preview.html`。Windows 构建还需要 tar.exe，首次编译从 NuGet 获取 WebView2 SDK 1.0.2903.40 并核对 SHA-256。分发时保留 windows/WebView2-LICENSE.txt。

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

## 独立安装的版本包

```powershell
.\windows\build.ps1 -Preview
.\android\build.ps1 -Preview -Sdk "$env:ANDROID_HOME"
node preview/build.mjs --live --fleet
node preview/package.mjs
```

生成 `release/v0.10/`、`release/EchoDot-v0.10.zip` 及独立服务包 `release/EchoDot-v0.10-server.zip`。`-Preview` 保留多设备预览版使用的安装标识。Windows 程序使用独立配置 `HKCU\Software\EchoDotPresencePreview`，可直接运行。Android 独立版包名为 `me.echodot.presence.preview`，签名保存在忽略目录 `.local/device-power/`。两者都与原版分开保存配置，沿用多设备预览版配置。版本包里的服务首页直接显示同源接口的玻璃页。不同版本同时运行时请分配不同密钥。

下文的普通构建使用原始程序标识和配置位置。若本机已有旧版配置，普通 Windows 构建会沿用原配置。

## Windows 10 / 11 x64

需要 Node.js 24、MinGW-w64 的 `gcc` 和 `windres`。

```powershell
.\windows\build.ps1
```

生成 `release\EchoDot.exe`。可直接运行。如需开始菜单快捷方式，将 `windows\Install.cmd` 复制到生成的 EXE 同一目录再执行。程序安装在当前用户的 `%LOCALAPPDATA%\Programs\EchoDot`。关闭窗口会收起到托盘，右键可暂停同步或退出。开启登录启动后请保持 EXE 路径不变。

配置由 Windows 当前用户的 DPAPI 保护，保存在 `HKCU\Software\EchoDotPresence`。设置页底部和托盘菜单均有 GitHub 项目入口。

## Android 8 及以上

需要 JDK 21、Android SDK Platform 36、Build Tools 36.0.0，并设置 `ANDROID_HOME` 指向 SDK 目录。

```powershell
.\android\build.ps1 -Sdk "$env:ANDROID_HOME"
```

生成 `release\EchoDot.apk`。构建脚本会验证签名和对齐。首次构建会在本机创建 `.local\android.p12` 和 `.local\android-password.txt`。请把两者保存在受保护的私有位置并单独备份，不能随源码或安装包分发。将来覆盖安装同一包名需要保留相同的签名，并更新 `AndroidManifest.xml` 中的版本号。

包名为 `me.echodot.presence`。安装后从设置页底部可进入项目。前台通知可以暂停同步。可选的应用名称分享需要系统使用情况访问权限，拒绝后仍可只报告在线。强制停止、深度休眠或厂商的后台限制可能延迟心跳。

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
