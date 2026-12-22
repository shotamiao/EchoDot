# EchoDot v0.8 · 多设备服务

本目录含通用接口、独立测试和一个可替换的示例页。示例地址统一使用 `https://status.example.com`。准备好自己的服务之前，直接打开 [示例页](public/index.html) 即可离线体验。

## 在自己的账户下部署

1. 在 Vercel 里创建一个独立项目。把 [Root Directory](https://vercel.com/docs/builds/configure-a-build#root-directory) 设为 `server`，框架选 Other。只需要这个目录，可以关闭构建时包含根目录以外文件的选项。静态页面来自 `public/`，API 来自 `api/`。
2. 创建独立的 Upstash Redis 数据库。使用它的 [REST 地址和可写令牌](https://upstash.com/docs/redis/features/restapi)，将它们保存到项目服务端环境变量中。不要把令牌嵌入地址。
3. 在可信的本机终端为每台设备分别生成一份不同的密钥。每条命令生成一个随机的 24 字符值。只复制到对应的服务端变量和客户端，关闭录屏并避免分享终端输出。
4. 在需要的部署环境中配置下表变量。每个环境建议使用独立的凭据和数据库，避免将生产凭据提供给公开的预览构建。更新变量后按 [Vercel 环境变量说明](https://vercel.com/docs/environment-variables/managing-environment-variables) 重新部署。
5. 在没有设备连接时打开自己域名的 `/v1/status`，应得到 `{"online":false}`。返回 503 时先检查数据库配置。上报前确认你愿意公开设备信息。

```powershell
node -e "console.log(require('node:crypto').randomBytes(18).toString('base64url'))"
```

| 服务端变量 | 内容 |
| --- | --- |
| `ECHODOT_DEVICES` | 可选。设备清单，包含别名和密钥变量名，不含密钥值 |
| `ECHODOT_PEER_TOKEN` | 可选。单独生成的 43 位互联只读密钥，未配置时关闭私有互联 |
| `ECHODOT_STATS_TOKEN` | 可选。单独的 43 位只读统计密钥，未配置时关闭长期统计 |
| `WINDOWS_TOKEN` | 仅供 Windows 客户端上报的密钥 |
| `ANDROID_TOKEN` | 仅供 Android 客户端上报的另一份密钥 |
| `UPSTASH_REDIS_REST_URL` | 数据库 HTTPS 根地址 |
| `UPSTASH_REDIS_REST_TOKEN` | 数据库 REST 读写令牌，不能发给客户端 |

服务也支持 `KV_REST_API_URL` 和 `KV_REST_API_TOKEN`。这组变量优先，配置一组即可。客户端只填写自己的服务根地址和对应的设备密钥。

## 多台手机和电脑

不设置 ECHODOT_DEVICES 时沿用原版的两台设备。设置后，清单完整替代默认配置，保留的旧设备仍需出现在清单中。用[本地清单工具](../preview/device-list.html)创建，或参考 [devices.example.json](./devices.example.json)。把完整 JSON 数组写入环境变量 ECHODOT_DEVICES。按照每一行的 tokenEnv 配置独立的设备密钥。变量名可以放进清单，密钥值只保存在服务环境和对应客户端。

- 数组可含 1 到 32 台设备，按数组顺序展示。id 是稳定的公开记录标识，以小写字母开头，最多 32 个小写字母、数字、下划线或短横线。沿用 windows 和 android 可保留原来的在线记录。platform 选 windows 或 android。name 是公开别名，最多 24 个字符。
- tokenEnv 可选原有的两个变量名，或形如 ECHODOT_PHONE_2_TOKEN 的自定义设备变量。数组中不能重复使用标识、变量名或密钥值。配置不完整时接口返回 503，避免把其他设备误认为默认设备。
- `sharePower:false` 禁止接收和显示本机电量百分比及旧版供电字段。`shareHeadset:false` 同时禁止耳机总读数和左耳、右耳、充电盒。缺省时允许客户端自行选择，新增客户端公开项默认关闭。
- `hideDetails` 可以单独禁止 `uptime`、`screen`、`locked`、`idle`、`charge`、`fast`、`low`、`left`、`right`、`case`、`sync`、`app`、`away`、`peer`。例如 `"hideDetails":["locked","idle","sync"]`。禁止的字段在写入前移除，读取旧快照时也会过滤。v0.4 中充电、快充、低电量提示与百分比独立。希望完全不公开供电信息时，请同时禁止这三项和百分比。
- `trackStats:false` 把该设备从私有统计中排除，下次成功上报时清除本设备统计。保留原有公开 24 小时功能。请勿把统计专用变量 `ECHODOT_STATS_TOKEN` 当作设备变量。
- 设备只发密钥，服务端决定标识、别名和平台。请勿把手机型号、个人域名或蓝牙地址用作公开标识。

## 从示例切换到实时状态

部署后打开同域的 /devices.html 即可使用实时玻璃页。这是只读页面，浏览器可见时每 30 秒更新。不包含管理面板、密钥、虚构设备或自定义个人资料。用本地文件直接打开时不会连接网络。

[public/index.html](public/index.html) 的 `<html>` 标签上默认是 `data-source="demo"`。要展示自己的数据，改成 `data-source="live"` 并重新部署。实时页面只从同一 HTTPS 站点请求 `/v1/devices`。双击本地 HTML 始终是模拟数据。

**页面的演示开关只控制显示。** `/v1/status` 和 `/v1/devices` 两个接口始终公开，任何知道地址的人都可以直接访问。不要把演示模式当成访问控制。如果不想公开最后在线时间和时间轴，选用 [仅在线状态服务](../worker/README.md)。

## 私有设备互联

为 `ECHODOT_PEER_TOKEN` 单独执行一次下方统计章节的随机生成命令，切勿复用统计密钥或数据库令牌。手动读取快照只允许 `GET /v1/peers` 和请求头 `Authorization: Bearer <互联密钥>`，禁用查询参数、跨站浏览器访问和缓存。未配置时返回 404。返回文本首行是 ED5，之后每行用制表符分隔设备别名、平台、状态、电量摘要及快照显示秒数。无应用名和历史，也不能下发命令。

客户端可在现有心跳中发送 `X-EchoDot-Peer`。逗号分隔的七个字段依次是电量百分比、供电码、耳机总电量、左、右、盒、暂离位。缺失的百分比使用短横线。供电码 0 至 3 分别表示其他、充电中、已充满、接电。服务只在启用互联且清单允许时写入短期独立键，电脑最多 150 秒、手机最多 420 秒。离线或下一次不带该头的心跳会清空。清单禁止 `peer` 同时排除查看和写入。

公开暂离通过 `X-EchoDot-Away: 1` 声明，服务丢弃同次应用名。清单禁止 `away` 后不会公开暂离，私有互联由 `peer` 独立控制。公开应用名可由 `app` 禁止。服务日志中不要记录请求头和正文。

## v0.8 跨设备电量提醒

接收端开启提醒后，在已有设备心跳中附加 `X-EchoDot-Alerts`，值为独立互联密钥。服务器同时验证设备和互联权限，只在成功的心跳响应中通过 `X-EchoDot-Batteries` 返回其他设备的新鲜电量、充电状态、标识与别名。没有授权、密钥错误、离线、数据库附加查询失败时不返回此头。提醒检查最多增加一次批量读取，不改变设备的公开权限。请勿记录这些请求头或响应头。公开页面没有提醒查询入口。请勿在不受信任的代理上转发这些私有数据。

## 单独启用个人统计

默认关闭。用另一条命令在本机生成独立密钥，放入服务端的 `ECHODOT_STATS_TOKEN` 后重新部署。保存在自己的密码管理器中，不要写入前端、设备清单、查询字符串或浏览器书签。每台设备从启用后的首次成功心跳开始统计，不回填原有时间轴。

```powershell
node -e "console.log(require('node:crypto').randomBytes(32).toString('base64url'))"
```

使用源码时打开 `https://status.example.com/devices.html#owner`，使用打包服务时打开 `https://status.example.com/#owner`。换成自己的域名，并在独立标签页打开。嵌入其他网页的窗口里不会提供密钥输入框。展开时间轴下的“在线统计”，手动输入统计密钥。片段 `#owner` 仅切换入口显示，真正的权限检查在服务端。页面不保存密钥，不从 URL 或 Cookie 获取认证信息。收起、离开、切到后台或解锁后 5 分钟会清空显示。

`GET /v1/stats` 只接受 `Authorization: Bearer <统计密钥>`，不允许查询参数和跨站浏览器读取，响应标记为 `no-store`。未开启返回 404，缺少或错误的密钥返回 401，跨站访问返回 403。统计密钥不能上报设备状态，24 位设备密钥不能查看统计。密钥泄露后请立即换新并重新部署。

统计结果只含统计时间、北京日期、7 天和 30 天的每日时长、去重合计、最长连续在线及各设备的同类汇总，时长为毫秒。日期从早到晚，含今天。`null` 表示无记录，`0` 表示有记录但未在线。前端据此绘制热力图和设备占比。服务不向统计接口返回原始时段。

私有记录使用独立键，仅保存数值时间区间。心跳和暂停在同一条 Redis 脚本中更新，读取只做一次批量查询。以近 30 天为计算窗口，结束时段时裁剪旧区间，每台最多 4096 段，归档键从最近一次写入起 30 天过期。移除统计密钥后将停止读取，各台设备的下一条有效上报会删除其私有记录。长期未上报设备的旧键按过期时间清理。普通访客仍能自行观察并记录公开状态的变化。

## 接口和数据

| 请求 | 行为 |
| --- | --- |
| `GET /v1/status` | 只返回总体 `online`，允许跨域读取 |
| `GET /v1/devices` | 返回服务器时间和清单内各台设备的详情，浏览器默认限同源读取 |
| `GET /v1/peers` | 独立互联密钥，只读当前快照，默认关闭 |
| `GET /v1/stats` | 单独的统计密钥，返回个人在线统计，默认关闭 |
| `POST /v1/heartbeat` | 使用 `Authorization: Bearer <设备密钥>`。请求体为空时只报告在线，开启分享时可发送 UTF-8 纯文本应用名 |
| `POST /v1/offline` | 使用同样的认证并留空请求体，通知服务器停止当前时段 |

成功写入返回 204。请求体无效返回 400，密钥无效返回 401，配置或存储不可用返回 503。不要在查询字符串里放密钥。

- 电脑约每分钟上报，150 秒后过期。Android 一般每 5 分钟上报，解锁并开启任意分享时约每分钟一次，900 秒后过期。
- 心跳可使用 X-EchoDot-Power 和 X-EchoDot-Headset 两个可选请求头。前者形如 82;charging，百分比取 0 到 100 的十进制整数，状态为 battery、charging、plugged、full 或 unknown。无电池的 Windows 电脑可单独发送 ac。耳机头仅允许 0 到 100 的整数或 connected。离线请求不得带这两个头。
- v0.4 增加可选的 `X-EchoDot-Details` 头。例如 `v4;uptime=8640;screen=on;locked=0;idle=61;charge=charging;fast=1;left=0;right=70;case=28;sync=1`。未选项省略，全部关闭时为 `v4`。离线时只允许 `v4` 或 `v4;sync=1`。重复或未知字段、自由文本、无效值都会被拒绝。
- 开机和空闲以整秒计，空闲只适用于 Windows。屏幕取 `on/off/dim`，锁屏取 `1/0`。充电字段取 `charging/full/battery/plugged` 或 Windows 的 `ac`。快充、低电量及同步开启只用 `1`。三个耳机分项分别为 0 至 100。详细读数在 `details` 中，最后同步由服务端写入 `lastSync`。未公开或取不到的项为空或省略。收到锁屏或熄屏信号时忽略应用名。
- 详情中的 power 包含 percent 和 state。headset 的 percent 为空表示已连接但无法读取电量。未分享或已过期的整项为 null。powerUntil 为服务器指定的过期时间。只保存最近一次读数，最多 420 秒且不超过在线过期时间。任一字段缺失时，下次成功心跳会清除该字段。应用名、设备电量和耳机均不加入在线时段。
- 当前应用名在独立键中最多保留 105 秒。再次发送空心跳或主动离线成功后会清除。应用名不进入历史时段。
- v0.4 客户端在线时 `lastSeen` 为空，只有主动分享同步时间时才返回 `lastSync`。离线后 `lastSeen` 仍表示最后一次有效在线信号。未公开同步时，接口只给浏览器最长 45 秒的显示有效期，临近过期时按 5 秒分档。服务端仍按原始心跳判定在线。公开时段和状态变化仍有可能被外部观察。`sessions` 是最近 24 小时的在线区间，单位为 Unix 毫秒。断网时会包含心跳等待过期的时间。已结束时段最多保留 1440 段。最后在线时间单独保留，长时间离线后仍可见。
- 部署和存储平台可能另行记录请求元数据。请按自己的需要检查平台日志设置和用量。

## 本地测试

在 `server/` 下运行 `npm test`，无需连接真实数据库。`tests/redis.integration.mjs` 仅供另行准备的隔离测试数据库使用，需要显式传入 `--isolated` 才会执行读写。

开发者 [shotamiao · EchoDot](https://github.com/shotamiao/EchoDot)
