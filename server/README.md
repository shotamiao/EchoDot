# EchoDot v0.3 · 多设备服务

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
| `WINDOWS_TOKEN` | 仅供 Windows 客户端上报的密钥 |
| `ANDROID_TOKEN` | 仅供 Android 客户端上报的另一份密钥 |
| `UPSTASH_REDIS_REST_URL` | 数据库 HTTPS 根地址 |
| `UPSTASH_REDIS_REST_TOKEN` | 数据库 REST 读写令牌，不能发给客户端 |

服务也支持 `KV_REST_API_URL` 和 `KV_REST_API_TOKEN`。这组变量优先，配置一组即可。客户端只填写自己的服务根地址和对应的设备密钥。

## 多台手机和电脑

不设置 ECHODOT_DEVICES 时沿用原版的两台设备。设置后，清单完整替代默认配置，保留的旧设备仍需出现在清单中。用[本地清单工具](../preview/device-list.html)创建，或参考 [devices.example.json](./devices.example.json)。把完整 JSON 数组写入环境变量 ECHODOT_DEVICES。按照每一行的 tokenEnv 配置独立的设备密钥。变量名可以放进清单，密钥值只保存在服务环境和对应客户端。

- 数组可含 1 到 32 台设备，按数组顺序展示。id 是稳定的公开记录标识，以小写字母开头，最多 32 个小写字母、数字、下划线或短横线。沿用 windows 和 android 可保留原来的在线记录。platform 选 windows 或 android。name 是公开别名，最多 24 个字符。
- tokenEnv 可选原有的两个变量名，或形如 ECHODOT_PHONE_2_TOKEN 的自定义设备变量。数组中不能重复使用标识、变量名或密钥值。配置不完整时接口返回 503，避免把其他设备误认为默认设备。
- sharePower 和 shareHeadset 分别控制是否接收和公开本机供电与耳机状态。缺省时允许设备选择，两个客户端的分享开关都默认关闭。将字段设为 false 后，重新部署的服务也会拒绝显示之前收到的这项读数。
- 设备只发密钥，服务端决定标识、别名和平台。请勿把手机型号、个人域名或蓝牙地址用作公开标识。

## 从示例切换到实时状态

部署后打开同域的 /devices.html 即可使用实时玻璃页。这是只读页面，浏览器可见时每 30 秒更新。不包含管理面板、密钥、虚构设备或自定义个人资料。用本地文件直接打开时不会连接网络。

[public/index.html](public/index.html) 的 `<html>` 标签上默认是 `data-source="demo"`。要展示自己的数据，改成 `data-source="live"` 并重新部署。实时页面只从同一 HTTPS 站点请求 `/v1/devices`。双击本地 HTML 始终是模拟数据。

**页面的演示开关只控制显示。** 两个 GET 接口始终公开，任何知道地址的人都可以直接访问。不要把演示模式当成访问控制。如果不想公开最后在线时间和时间轴，选用 [仅在线状态服务](../worker/README.md)。

## 接口和数据

| 请求 | 行为 |
| --- | --- |
| `GET /v1/status` | 只返回总体 `online`，允许跨域读取 |
| `GET /v1/devices` | 返回服务器时间和清单内各台设备的详情，浏览器默认限同源读取 |
| `POST /v1/heartbeat` | 使用 `Authorization: Bearer <设备密钥>`。请求体为空时只报告在线，开启分享时可发送 UTF-8 纯文本应用名 |
| `POST /v1/offline` | 使用同样的认证并留空请求体，通知服务器停止当前时段 |

成功写入返回 204。请求体无效返回 400，密钥无效返回 401，配置或存储不可用返回 503。不要在查询字符串里放密钥。

- 电脑约每分钟上报，150 秒后过期。Android 一般每 5 分钟上报，解锁并开启任意分享时约每分钟一次，900 秒后过期。
- 心跳可使用 X-EchoDot-Power 和 X-EchoDot-Headset 两个可选请求头。前者形如 82;charging，百分比取 0 到 100 的十进制整数，状态为 battery、charging、plugged、full 或 unknown。无电池的 Windows 电脑可单独发送 ac。耳机头仅允许 0 到 100 的整数或 connected。离线请求不得带这两个头。
- 详情中的 power 包含 percent 和 state。headset 的 percent 为空表示已连接但无法读取电量。未分享或已过期的整项为 null。powerUntil 为服务器指定的过期时间。只保存最近一次读数，最多 420 秒且不超过在线过期时间。任一字段缺失时，下次成功心跳会清除该字段。应用名、设备电量和耳机均不加入在线时段。
- 当前应用名在独立键中最多保留 105 秒。再次发送空心跳或主动离线成功后会清除。应用名不进入历史时段。
- `lastSeen` 是最后一次有效信号的服务器时间。`sessions` 是最近 24 小时的在线区间，单位为 Unix 毫秒。断网时会包含心跳等待过期的时间。已结束时段最多保留 1440 段。最后在线时间单独保留，长时间离线后仍可见。
- 部署和存储平台可能另行记录请求元数据。请按自己的需要检查平台日志设置和用量。

## 本地测试

在 `server/` 下运行 `npm test`，无需连接真实数据库。`tests/redis.integration.mjs` 仅供另行准备的隔离测试数据库使用，需要显式传入 `--isolated` 才会执行读写。

开发者 [shotamiao · EchoDot](https://github.com/shotamiao/EchoDot)
