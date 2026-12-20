# EchoDot v0.1 · 完整服务示例

本目录含通用接口、独立测试和一个可替换的示例页。示例地址统一使用 `https://status.example.com`。准备好自己的服务之前，直接打开 [示例页](public/index.html) 即可离线体验。

## 在自己的账户下部署

1. 在 Vercel 里创建一个独立项目。把 [Root Directory](https://vercel.com/docs/builds/configure-a-build#root-directory) 设为 `server`，框架选 Other。只需要这个目录，可以关闭构建时包含根目录以外文件的选项。静态页面来自 `public/`，API 来自 `api/`。
2. 创建独立的 Upstash Redis 数据库。使用它的 [REST 地址和可写令牌](https://upstash.com/docs/redis/features/restapi)，将它们保存到项目服务端环境变量中。不要把令牌嵌入地址。
3. 在可信的本机终端分别生成两次不同的设备密钥。每条命令生成一个随机的 24 字符值。只复制到对应的服务端变量和客户端，关闭录屏并避免分享终端输出。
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

## 从示例切换到实时状态

[public/index.html](public/index.html) 的 `<html>` 标签上默认是 `data-source="demo"`。要展示自己的数据，改成 `data-source="live"` 并重新部署。实时页面只从同一 HTTPS 站点请求 `/v1/devices`。双击本地 HTML 始终是模拟数据。

**页面的演示开关只控制显示。** 两个 GET 接口始终公开，任何知道地址的人都可以直接访问。不要把演示模式当成访问控制。如果不想公开最后在线时间和时间轴，选用 [仅在线状态服务](../worker/README.md)。

## 接口和数据

| 请求 | 行为 |
| --- | --- |
| `GET /v1/status` | 只返回总体 `online`，允许跨域读取 |
| `GET /v1/devices` | 返回服务器时间和两台设备的详情，浏览器默认限同源读取 |
| `POST /v1/heartbeat` | 使用 `Authorization: Bearer <设备密钥>`。请求体为空时只报告在线，开启分享时可发送 UTF-8 纯文本应用名 |
| `POST /v1/offline` | 使用同样的认证并留空请求体，通知服务器停止当前时段 |

成功写入返回 204。请求体无效返回 400，密钥无效返回 401，配置或存储不可用返回 503。不要在查询字符串里放密钥。

- 电脑约每分钟上报，150 秒后过期。Android 一般每 5 分钟上报，解锁并分享应用名时约每分钟一次，900 秒后过期。
- 当前应用名在独立键中最多保留 105 秒。再次发送空心跳或主动离线成功后会清除。应用名不进入历史时段。
- `lastSeen` 是最后一次有效信号的服务器时间。`sessions` 是最近 24 小时的在线区间，单位为 Unix 毫秒。断网时会包含心跳等待过期的时间。已结束时段最多保留 1440 段。最后在线时间单独保留，长时间离线后仍可见。
- 部署和存储平台可能另行记录请求元数据。请按自己的需要检查平台日志设置和用量。

## 本地测试

在 `server/` 下运行 `npm test`，无需连接真实数据库。`tests/redis.integration.mjs` 仅供另行准备的隔离测试数据库使用，需要显式传入 `--isolated` 才会执行读写。

开发者 [shotamiao · EchoDot](https://github.com/shotamiao/EchoDot)
