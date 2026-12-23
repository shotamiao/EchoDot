# EchoDot v0.10 · 仅在线状态服务

这是独立的 Cloudflare Worker 方案。它只保存每台设备最近一次在线上报的时间，默认对外只返回 `{"online":true}` 或 `{"online":false}`。它不提供应用名、电量、设备详情、最后在线时间、历史时间轴或个人统计。若需要这些信息，请改用 [完整服务](../server/README.md)。

v0.4 与完整服务共用 [设备清单校验](../server/lib/devices.js)。使用源码仓库时保留这份文件和相对目录。默认脚本仍为一台电脑和一台手机生成密钥。更多设备可按[清单说明](../server/README.md)在 Worker 环境添加 ECHODOT_DEVICES 字符串及每台设备各自的密钥变量。不要将它们写入公开配置。Worker 仅存在线时间，应用名、电量和耳机分享均应关闭。

## 本机验证

在本目录中使用 Node.js 24 运行下面的命令。

```powershell
npm.cmd ci
npm.cmd test
npm.cmd run smoke
npm.cmd run setup
```

`smoke` 使用本地临时 Worker 和随机测试值。`setup` 仅在缺少 `.dev.vars` 时生成本机设备密钥。请勿将它复制到网页或提交给 Git。每次更换密钥后需要重新部署并更新设备配置。

## 自行部署

1. 检查 `wrangler.toml` 的服务名，在自己账户中选择一个不会覆盖现有服务的名字。默认 `SHOW_DEVICES = false`。如果改成 `true`，汇总接口还会分别公开电脑和手机是否在线。
2. 在 Windows 中可以运行 `Deploy.cmd`。脚本会安装所需依赖、运行测试、请求登录 Cloudflare，并在确认后将 Worker 和设备密钥配置到你的账户。只想本地预览时无需运行。
3. 在两端填写同一个新服务的 HTTPS 根地址，各自配置对应的设备密钥。只需要在线状态，建议关闭应用名、电量、耳机和其他公开项。无需配置统计密钥。
4. 复制 [echodot.js](../web/echodot.js) 到静态网站根目录。用 [组件预览页](../web/demo.html) 检查新服务并生成嵌入代码。

该方案与完整服务独立。两端请使用同一种服务，避免把两台设备的在线状态分散在不同的后端。

开发者 [shotamiao · EchoDot](https://github.com/shotamiao/EchoDot)
