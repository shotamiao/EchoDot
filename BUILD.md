# 在 Windows 上构建 EchoDot v0.1

当前项目版本为 `v0.1`。Android 显示版本为 `0.1`，内部构建号为 `3`。Windows 文件版本为 `0.1.0.0`，服务端和 Worker 的包版本为 `0.1.0`。接口路径中的 `/v1/` 表示协议版本，独立于项目版本。

在解压后的仓库根目录打开 PowerShell。下面的命令只构建本地客户端，不发布服务。两端首次打开时地址和密钥均为空。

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

## 验证

```powershell
node --test server/tests/*.test.js worker/test.mjs
node --test tests/clients.mjs
```

第一组测试使用本地样本。第二组需要 Windows、MinGW-w64 和 JDK，会在 `.build` 下编译测试副本，使用随机测试密钥向本机临时 HTTP 服务发包。正式程序使用 HTTPS。

可选的网页测试需要本机 Chrome 或设置 `BROWSER_PATH` 指向兼容的 Chromium 可执行文件。在仓库根目录执行下面的命令。测试拦截 HTTP 请求，不连接实际设备服务。

```powershell
npm.cmd install --prefix tests --no-save --package-lock=false --ignore-scripts playwright-core@1.66.1
node --test tests/example.test.mjs
```

`.build/`、`.local/`、`release/`、`.dev.vars*` 和 `.env*` 均不属于应提交的源码。打包前应再次检查待提交文件列表。

开发者 [shotamiao · EchoDot](https://github.com/shotamiao/EchoDot)
