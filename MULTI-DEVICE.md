# EchoDot v0.4 多设备使用指南

建议先打开 **EchoDot.html**，展开设备卡片中的“设备详情”，再到时间轴下点“在线统计”。这里全是模拟数据，无需密钥，也不会连接真实服务。

独立版沿用 v0.3 的安装标识和本机配置，与原版客户端分开。全新安装时服务地址和密钥均为空。升级前请先停止旧客户端，已有分享设置可能继续生效，新增公开项默认全部关闭。

## 打开版本包

| 文件 | 用途 |
| --- | --- |
| [EchoDot.html](preview/index.html#fleet) | 四台虚构设备，右上角可以切换场景。按手机、电脑或在线筛选，点按时间轴比较同一时刻。 |
| [DeviceList.html](preview/device-list.html) | 本地编排真实设备，导出不含密钥的清单。 |
| EchoDot.exe | Windows 10 / 11 x64 托盘程序。可以直接运行，关闭窗口会收起到托盘。 |
| EchoDot.apk | Android 8 及以上，独立包名 `me.echodot.presence.preview`，安装后显示“EchoDot v0.4”。 |
| [server](server/) | 可独立部署的 Vercel 服务。打包版首页是只读玻璃状态页。 |

从源码构建时，用 [构建说明](BUILD.md) 的独立构建命令生成这些文件。源码目录里的离线页面对应 [状态页](preview/index.html#fleet) 和 [设备清单](preview/device-list.html)。两份本地页面不会上传设置。真实页面从同一站点的 `/v1/devices` 读取数据，公开内容取决于设备清单和客户端上报。

## 给第二台手机接入状态页

1. 打开 **DeviceList.html**。第一次使用默认的电脑和手机清单。以后先导入之前保存的 JSON，沿用原设备的标识和变量名。点击“＋ 手机”，取一个可以公开的名字，例如“备用手机”。
2. 调整顺序和每台设备的电量、耳机及“公开项与私有统计”开关。取消勾选会让服务端忽略相应读数。复制清单，并保存 JSON 以备下次修改。清单含你填写的公开别名，请自己保管。
3. 在 Vercel 项目中把清单设为 `ECHODOT_DEVICES` 的值。为每个变量名分别设置独立密钥。例如原有两台仍用 `WINDOWS_TOKEN`、`ANDROID_TOKEN`，新增手机使用 `ECHODOT_PHONE_2_TOKEN`。保留原设备的密钥即可继续使用。每个新增设备运行一次下面的命令，生成新的 24 位密钥。
4. 首次搭建时，把包内 `server` 作为 Vercel 项目根目录，框架选择 Other。准备一个独立的 Upstash Redis 数据库，配置 `UPSTASH_REDIS_REST_URL` 和 `UPSTASH_REDIS_REST_TOKEN`。数据库令牌只放在服务端。修改设备清单和环境变量后需要重新部署。
5. 各设备填写相同的 HTTPS 服务根地址和各自的密钥，点“保存并开始同步”。不要把同一个密钥分配给两台设备，也不要让原版和独立版同时使用同一密钥。两者会被当作同一台设备。
6. 只在希望公开的设备上勾选电量或蓝牙耳机。Android 12 及以上的耳机功能会申请附近设备权限。拒绝后仍能同步本机电量。页面上出现这台设备的别名后，可以拔下电源或断开耳机检查更新。

```powershell
node -e "console.log(require('node:crypto').randomBytes(18).toString('base64url'))"
```

不要把密钥写进别名、清单、链接、公开代码或截图。版本包使用通用服务代码。可以用独立测试项目和数据库，避免影响已有服务。清单中保留同一标识即可改名或轮换密钥。移除设备只会停止显示和接受上报，不删除先前的最后在线记录。不同的物理设备请使用新标识。

## 只给自己看的在线统计

未配置统计密钥时，服务只维护原有的在线状态、最后在线时间和最近 24 小时时段。设置 `ECHODOT_STATS_TOKEN` 后，从下一次成功心跳开始记录。不会从公开时间轴补录旧数据。

1. 在自己的终端执行下方命令，生成一份独立的 **43 位只读统计密钥**。把它保存在密码管理器和 Vercel 服务端的 `ECHODOT_STATS_TOKEN` 中。不要使用设备密钥或数据库令牌，也不要使用公开的环境变量前缀。
2. 在设备清单的“公开项与私有统计”下，可以取消“计入个人统计”。重新部署后，这台设备会立刻从统计结果中消失，下次成功上报还会清除它的统计记录。移除全局统计密钥后入口停止提供数据，各设备的统计记录也会在下一次上报时清除。
3. 完整版本包或独立服务包部署后，用自己的域名打开 `https://status.example.com/#owner`。直接部署源码仓库的 `server` 目录时，用 `https://status.example.com/devices.html#owner`。请在独立浏览器标签页打开。嵌入窗口只展示公开状态。网址里只加 `#owner`，不要放密钥。
4. 在时间轴下展开“在线统计”，粘贴统计密钥并解锁。普通访客看不到入口。知道入口也需要正确的密钥。统计页只读，每次解锁只取一次数据。收起、切到后台、离开页面、点击锁定或 5 分钟到期都会清空视图。再次解锁可获取最新统计。

```powershell
node -e "console.log(require('node:crypto').randomBytes(32).toString('base64url'))"
```

按北京时间统计含今天在内的近 7 天或 30 天。当天只计到读取时刻。点击柱子或热力格可查看当天时长，选择设备可查看单机图表。热力图始终保留 30 天，空心格表示尚无记录。有记录但全天离线则为 0。开始记录的第一天可能只有部分时段。

**在线合计**把多台设备同时在线的时间只算一次。**最长连续在线**允许跨午夜和设备接力，按所选范围裁剪。**设备占比**用每台在线时长除以各设备累计时长之和，重叠时会分别计入。心跳超时前仍算在线，图表不能用来推断实际用机时长。

服务仅按设备记录在线区间。应用名、屏幕、空闲、耳机和电量等快照不进入历史统计。公开页始终只提供最近 24 小时的时间轴和最后在线等公开信息。持续观察公开页的人仍可能自行记录变化。

## 控制每台设备的公开内容

Windows 与 Android 均有“公开范围”页。计入应用名、电量百分比和耳机总电量，Windows 提供 14 个开关，Android 提供 13 个。每项由客户端主动开启，服务端清单还可逐项禁止。离线模拟页中的设置只改变示例。两端的本机统计独立于网站个人统计，见[客户端说明](CLIENTS.md)。

| 项目 | 数据来源或条件 |
| --- | --- |
| 开机时长 | 系统启动以来的累计时间，包含休眠，和本次在线时长分开 |
| 屏幕、锁屏 | 分别开关。系统能区分时显示亮屏、熄屏或调暗。锁屏仍可在线 |
| 电脑空闲 | 当前 Windows 会话距上次输入的时长，不读取输入内容 |
| 充电、快充、低电量 | 逐项开关，可独立于电量百分比。低电量为 ≤ 20%。快充按电池净充入功率估算，Windows ≥ 45 W，Android ≥ 15 W，不能识别充电协议。没有可信数据就省略 |
| 左耳、右耳、充电盒 | 三个独立开关。仅展示硬件明确标识且能读取的部分。总电量无法拆分时不会猜测 |
| 最后同步 | 服务端最后一次成功接收该设备心跳或离线信号的时间。关闭后仍保留原来的离线时间和公开时间轴 |

## 如何读懂状态

- **电量**以设备最近一次成功上报为准。0% 是有效读数。无电池且系统确认接电的电脑显示“外接电源”。无法确认电量时不显示百分比。
- **耳机**只尝试读取已连接的蓝牙耳机。能识别耳机但无法获得数字时显示“耳机已连接”。系统没有识别为耳机时不显示该项。每台设备最多显示一组耳机读数，不传名称、地址或序列号。清单中关闭“耳机总开关”会同时禁止总电量和所有分项。
- **更新**采用心跳和系统事件。Windows 通常每分钟一次。Android 打开分享并解锁时约每分钟一次，锁屏后一般每 5 分钟一次。供电变化可能提前触发同步。网页可见时每 30 秒刷新，也可以手动刷新。深度休眠、网络和蓝牙驱动都会影响延迟。
- **过期**时会自动隐藏实时读数。Windows 最多保留 150 秒，Android 最多保留 420 秒。手机此时可能仍显示在线。主动暂停、关闭分享或断开耳机后，下次成功上报会清除相应数据。
- **隐私**方面，最后在线和 24 小时在线时段会公开。当前应用只传名称，锁屏后隐藏。应用名、电量、充电状态和耳机都不写入历史时间轴。网站嵌入组件继续使用仅含总体在线状态的 `/v1/status`。关闭显示或筛选卡片不能代替服务端隐私设置。

## 硬件支持范围

Windows 使用 [系统电源状态](https://learn.microsoft.com/en-us/windows/win32/api/winbase/ns-winbase-system_power_status) 和[已连接经典蓝牙设备](https://learn.microsoft.com/en-us/windows/win32/api/bluetoothapis/nf-bluetoothapis-bluetoothfindfirstdevice)的设备属性，纯 BLE、USB 和部分私有协议耳机可能没有电量数据。Android 使用[系统电池广播](https://developer.android.com/training/monitoring-device-state/battery-monitoring)、[蓝牙音频配置文件](https://developer.android.com/develop/connectivity/bluetooth/profiles)和[蓝牙连接权限](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions)。仅对已配对、已连接且音频身份匹配的 GATT 设备读取标准电池服务。部分 Android 系统还会推送耳机电量变化。无需定位或扫描周边设备。

开机时长和空闲时间使用 [GetTickCount64](https://learn.microsoft.com/en-us/windows/win32/api/sysinfoapi/nf-sysinfoapi-gettickcount64) 和 [GetLastInputInfo](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-getlastinputinfo)。功率估算取决于设备是否提供 [Windows 电池功率](https://learn.microsoft.com/en-us/windows/win32/power/battery-status-str)或 [Android 电流](https://developer.android.com/reference/android/os/BatteryManager)和电压。耳机分项参考 [Bluetooth Battery Service](https://www.bluetooth.com/wp-content/uploads/Files/Specification/HTML/BAS_v1.1/out/en/index-en.html) 和 [SIG 编号表](https://www.bluetooth.com/wp-content/uploads/Files/Specification/HTML/Assigned_Numbers/out/en/index-en.html)。厂商私有字段、未连接的耳机盒和不明确的部位不会显示。

开发者 [shotamiao · EchoDot](https://github.com/shotamiao/EchoDot)
