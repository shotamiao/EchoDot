# EchoDot · 多设备电量和在线状态预览

Windows、Android 与独立设备服务端使用同一套设备协议。本版只作本地交付，未发布、未连接正式站，未配置域名、证书或真实密码。两端预留的服务地址为 `https://devices.shotamiao.online`。地址由本版选定，启用前需确认该子域名由站主管理并已连接本服务。未部署时新入口无法跨网登录。不要使用正式站管理密码或私人生活空间密码试登。

## 客户端

- Windows 退出托盘中的旧预览，解压后运行 EchoDot.exe，在「今天 → 我的设备 → 多设备同步」加入。沿用原 Windows 预览身份。旧版互联保留。
- Android 打开「互联 → 多设备同步」。此包为独立预览标识 me.echodot.presence.preview，使用本次构建的预览签名，未使用正式签名。与其他签名的同包名预览版不能直接覆盖安装，请保留原资料。未将 Windows 生活仪表盘移植到手机。
- 在已经启用的设备组，每台设备输入同一个密码一次。首次加入即共享设备类型、编号、在线状态、电量与供电信息，设备列表最多 32 台。每台设备生成独立的登录身份，保存在 Windows DPAPI 或 Android Keystore 保护的本地存储。无需手输地址、设备密钥或互联只读密钥。新入口不启用公开上报、生活同步或 AI 服务。
- Windows 仪表盘分开显示本机联网状态和其他设备最近上报的状态。点设备行设置提醒，或进入「多设备同步」查看全部设备。Android 在「互联」查看设备和修改规则。无有效读数时显示未知或隐藏电量。电脑超过约 150 秒、手机和平板超过约 420 秒未上报视为离线，离线不代表关机。
- Windows 运行时每 90 秒左右同步一次。Android 前台约每 90 秒同步，后台需手动开启「后台保持设备同步」，复用前台服务，通常约 5 分钟一轮。系统限制、网络及省电策略可能延迟更新。隐身时暂停设备状态上报。退出同步会清除本机身份，若网络中断需站主手动移除远端旧编号。

## 自定义提醒

1. 点要监测的设备，例如「手机 2」。设定 1 到 100 的整数百分比，填写不超过 80 字的单行文案，留空时使用「请及时充电」。Windows 可取消勾选来关闭，Android 设为 0 关闭。规则按设备同步，同组任一已登录设备可以修改。新设备默认不开提醒。
2. 在接收端勾选「接收其他设备的低电量弹窗」或「在这台电脑弹窗提醒其他设备的低电量」。接收开关是本机设置，默认关闭。Android 需授予系统通知权限，允许「多设备低电量」通知渠道弹出。Windows 通过托盘系统通知弹出。系统免打扰或锁屏可能抑制提醒。
3. 例如给手机设置 25% 和「该给手机充电啦」。手机在未接电、在线且电量低于 25% 时，其他开启接收的设备在下次同步时提示名称、百分比和文案。25% 本身不会触发。回升 5 个百分点至 30% 后重新允许提醒，最高恢复点 100%。不提醒本机自身。去重状态保存在运行内存，重新启动后可能再次提醒。旧版互联开关独立，如两套都开启可能重复提示。

## 服务端预览

独立服务包使用 Node.js 24 内置 SQLite，单进程运行，需要可长期保存的磁盘和 HTTPS 反向代理。没有新增付费服务，也不复用正式站或私人生活数据库。服务端包中的 life-sync 文件仅用于复用原有认证与签名校验模块，服务不提供生活同步接口。请勿将此包直接覆盖到现有 Vercel 项目，临时文件系统不适合存放这里的 SQLite 数据库。

未来确认发布后，在独立主机上解压进入服务包根目录。设置环境变量 `ECHODOT_DEVICE_DB` 为独立可写的持久化文件绝对路径，不设置时默认在当前目录生成 echodot-devices.sqlite。数据库包含设备公钥、登录验证材料、最新读数、上报时间、阈值和文案，请限制到服务账户访问。文案对同组设备和服务端可见，勿填写隐私内容。

- 首次在交互终端运行 `node device-sync/server.mjs init`，隐藏输入同一个强密码两次。使用 20 至 128 位独立密码，至少 10 种不同字符，避免简单重复、连续序列和首尾空格。无需在源代码中设置密码。重复初始化不会覆盖已有数据库。
- 运行 `node device-sync/server.mjs serve`，只监听 127.0.0.1 的 8791 端口。将预留的 HTTPS 域名下 POST /api/space 反向代理至此端口，保留 Authorization 和请求正文，不记录凭据、请求体或响应体。需配置可信证书，禁止跳转。调整主机名时须在初始化前同时修改 relay.mjs、windows/fleet.h 和 android/src/Fleet.java 并重新构建。
- `node device-sync/server.mjs list` 列出编号，`node device-sync/server.mjs revoke 2` 撤销编号 2。知晓密码的设备仍可重新加入。不要把数据库及其日志随包分发。
- 仅用一组设备密码管理本人的设备。设备服务不提供公共注册、公开页面或访客读取。服务端接收的是登录证明及后续签名请求。

## 验证与构建

在完整源码目录运行 `node --test tests/device-sync.mjs`。Windows GCC 与 JDK 21 已就绪时，可在 PowerShell 中执行以下跨端验证，使用隔离的模拟读数和测试密码，不对外联网。

```powershell
New-Item -ItemType Directory -Path .build -Force
gcc -O2 tests/fleet-client.c -o .build/fleet-client.exe -lwinhttp -lbcrypt
javac -encoding UTF-8 -d .build/fleet-java android/src/LifeWire.java android/src/Space.java android/src/FleetData.java tests/FleetClient.java
node tests/fleet-roundtrip.mjs
```

Windows 使用 windows/build.ps1 -Preview。Android 使用 android/build.ps1 -Preview -Sdk 并指定 SDK 目录。界面测试为 `node tests/fleet-ui.cjs`，使用模拟数据。已验证两端认证、同组读数、规则同步、离线过期、通知判定、打包与 APK 签名。尚未验证公网域名、实体手机后台调度及真实系统弹窗。
