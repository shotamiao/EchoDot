# EchoDot v0.1 · 回响

**把电脑和手机的在线状态放在自己的网站上。** Windows 和 Android 各自向你的服务报到。任一设备仍在线，网站上的状态点就亮起。项目仍在开发中。

[离线示例](server/public/index.html) · [搭建服务](server/README.md) · [构建客户端](BUILD.md) · [嵌入组件](web/demo.html) · [仅显示在线状态](worker/README.md)

## 先看看效果

下载并解压源码，双击 `server/public/index.html`。点「切换示例」查看四种设备组合，点击每台设备的在线总时长可以展开具体时段。示例只使用模拟数据，不需要账号、域名或密钥。

| 功能 | Windows 电脑 | Android 手机 |
| --- | --- | --- |
| 运行方式 | 托盘程序，可选登录时启动 | 前台服务，通知栏可暂停 |
| 当前应用 | 默认关闭，按需开启 | 默认关闭，开启时还需授予使用情况访问权限 |
| 最后在线 | 显示最后一次有效上报时间 | 独立计算，电脑离线不影响手机 |
| 24 小时时间轴 | 仅包含在线时段 | 仅包含在线时段 |

## 连接自己的设备

1. 在自己的账户下部署 [完整服务](server/README.md)，为两台设备分别生成密钥。如果只想显示在线或离线，也可以部署 [Cloudflare Worker](worker/README.md)。
2. 按 [构建说明](BUILD.md) 生成 `EchoDot.exe` 和 `EchoDot.apk`，分别在电脑和手机上运行。
3. 两端填写同一个 HTTPS 根地址。`https://status.example.com` 仅为格式示例，不能用于同步。电脑使用 `WINDOWS_TOKEN`，手机使用 `ANDROID_TOKEN`。
4. 点击「保存并开始同步」。完整服务的示例页默认使用模拟数据。按部署说明启用实时显示后，再核对每台设备的状态。

## 在网站昵称旁显示状态

把 [echodot.js](web/echodot.js) 放在自己网站的根目录，将下面的地址换成你部署的服务。也可双击 `web/demo.html` 模拟上线与离线、预览自己的接口并复制代码。

```html
<script defer src="/echodot.js"></script>
<echodot-status endpoint="https://status.example.com" credit></echodot-status>
```

组件只请求汇总状态，不需要密钥。`credit` 会显示项目链接。使用支持设备明细的 Worker 时，还可以加上 `devices` 属性。查询失败时显示「状态未知」。

## 公开范围

- **在线表示服务最近收到心跳。** 锁屏时仍可能在线。设备休眠、断网或系统限制后台活动可能延迟更新。
- 完整服务的详情接口公开最后在线时间和最近 24 小时的在线时段。即使页面仍在演示模式，接入真实设备后接口也会返回真实数据。启用前请确认你愿意公开这些信息。
- 应用名分享可在每台设备上单独开启。客户端只取前台应用名称，不读取窗口标题、网页地址、聊天内容或截图。锁屏或关闭分享后，下次成功上报会清除名称。历史时段不保存应用名。
- 密钥只用于客户端和服务端。请勿将设备密钥、数据库凭据、签名文件或含密钥的截图放进仓库、网页和反馈记录。

开发者 [shotamiao · EchoDot](https://github.com/shotamiao/EchoDot)
