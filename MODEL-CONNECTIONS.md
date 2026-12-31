# 回响 EchoDot · 模型连接与多配置切换

## Android 陪伴

以下功能在 main 的开发版源码中，已发布的 v0.10 安装包不包含这些改动。

1. 在「陪伴 → API」新建命名配置。可选国内预设、自定义 OpenAI 兼容 HTTPS 接口、Anthropic 或 Gemini。核对实际地址，输入密钥。
2. 知道模型 ID 时可点「测试连接」，只发固定短句 `Reply OK`，可能计费。成功后自动获取模型列表。也可以单独获取和搜索模型，选择后再测试。列表只取本次响应。接口不支持标准列表路径或没有权限时，保留手填值。
3. 「保存为全局」设置默认连接。「仅保存」可留给某个角色单独使用。已有配置选中后可直接「切换使用」、编辑或确认删除。修改配置会影响绑定它的所有角色。若两个角色用同一服务的不同模型，请分别保存两个配置。
4. 点顶部角色名，在新建或编辑时选择「跟随全局」或指定配置。聊天页和发送预览会显示生效的配置和模型。切换连接保留草稿，需重新选择本次记忆。删除指定配置后，回到「编辑角色」重新选择。删除全局配置不影响其他仍有效的指定连接。

旧版单连接首次使用时自动保留为全局连接。密钥使用 Android Keystore 加密，不回填。编辑同一条配置且协议与地址均未变化时，可留空沿用密钥。角色只保存配置 ID，配置和密钥不参与生活记录备份或同步。预览后连接信息改变，需要重新核对后发送。

### 收藏模型

打开已保存的配置，可以从列表选择或手填模型 ID，再点「收藏模型」。收藏只保存在本机，按配置区分。点收藏列表可离线回填，确认保存后才会改变配置。在获取到的模型列表里，星号表示已收藏，可用性以本次实际测试为准。

删除连接、修改服务地址或协议并保存时，这套配置的收藏和单价都会移除。换一个模型 ID 会保留本连接的其他收藏。收藏读取失败时仍能编辑配置、手填或获取模型。

### 用量与预算

从「陪伴 → ＋ → 模型用量与预算」或角色菜单进入。每个角色可以分别设置每日和每月请求次数及费用预算，留空或填零表示不限。单价按当前连接和模型 ID 保存，单位为人民币每百万 Token。输入和输出分别填写，免费模型可以填零。更换服务协议或地址并保存会移除对应单价。

确认发送前会估算本次输入量。请求在发出前计数，取消、失败、临时聊天都计入次数。测试连接和获取列表计数独立于聊天预算，测试仍可能收费。统计只保存本机日期、角色与连接编号、模型 ID 和汇总数字，不保存聊天正文、密钥或地址。打开统计或发送聊天时清理上月以前的汇总。

费用按服务返回的输入、输出用量和当次单价估算。用量或价格缺失会单独标出。达到已知费用阈值后暂停下一次请求，单次回复仍可能超出预算。开启费用预算后须先填单价。估算无法覆盖缓存差价、思考、工具及供应商的其他计费差异，实际收费以服务商账单为准。

用量字段参考 [OpenAI Chat](https://developers.openai.com/api/reference/resources/chat)、[Claude 缓存统计](https://platform.claude.com/docs/en/build-with-claude/prompt-caching) 和 [Gemini GenerateContent](https://ai.google.dev/api/generate-content)。Gemini 连接使用包含 `{model}` 的地址模板，固定地址需与真实模型路径一致。

## Windows 预览版

解压后打开 EchoDot.exe，在「设置 → 模型连接」选择服务。若旧预览正在运行，先在托盘退出，避免重复启动唤起原版本。使用相同的 EchoDotPresencePreview 身份，不需要导入或重建生活库。

## 测试与获取模型

1. 打开「设置 → 模型连接」。已保存连接时，点「新建」可保留原配置。填写配置名称，选择国内服务、OpenAI 或自定义 HTTPS 接口，核对实际地址，再填对应密钥。
2. 已知模型 ID 时，点「测试连接」。程序发送一句固定的 `Reply OK`，不附带聊天记录、人格、记忆或生活资料。收到有效回复后显示耗时，并自动获取模型列表。测试会使用服务额度，可能计费。测试使用非流式请求，不能保证流式回复可用。
3. 不知道模型 ID 时，直接点「获取模型」，从返回列表选择或手填。此操作只向相同主机请求列表，不生成对话。切换到列表中的其他模型后，可以再次测试。
4. 点击「保存并使用」。仅测试或获取列表不会保存、切换或写入会话。打开设置、保存、切换都不会自动向供应商发送内容。

## 多个配置

- 配置可分别保存名称、服务地址、模型、密钥和流式偏好。未填写名称时取模型 ID，重名时请自行命名。可为同一个服务保存多条不同账户的配置。
- 陪伴页顶部可以直接切换已保存的兼容模型，保留草稿、会话与记忆。正在回复时，先停止或等待完成。在设置里选择其他配置，再点「切换使用」直接启用已保存内容，或修改后点「保存并使用」。
- 管理页选择一条配置，修改名称即可重命名。删除需要再次确认。删除当前配置后不会自动切到其他服务。下一次发送前请核对接收方和所选上下文，切换模型后仍可携带此前的对话内容。
- 陪伴和「生活 → 小铃手帐 → 小铃 → API」共用当前配置。手帐原有的 Anthropic 和 Gemini 原生连接只在手帐中管理。独立陪伴使用 Chat Completions 兼容格式。
- 首次打开会自动保留原有单条连接，上次选中的配置会随重启恢复。旧版只识别当前的一条，无法管理其他配置。配置名称、地址、模型 ID 和选项存放在本机生活库，密钥用 Windows DPAPI 加密，不回填。请勿在名称和地址中放入密钥。编辑同一配置时，协议和地址一致可留空沿用密钥，改到其他服务地址须重新输入。

## 列表与错误提示

兼容接口将末尾的 `/chat/completions` 换成 `/models`，其他自定义完整路径按同级 `models` 尝试。参考 [DeepSeek 模型列表](https://api-docs.deepseek.com/api/list-models/)。列表仅显示本次接口响应中可识别的 ID，不逐个调用、不翻页，不保证都支持聊天或已获授权。部分平台的列表需要专用路径或业务空间，例如 [百炼模型查询](https://help.aliyun.com/zh/model-studio/list-models)。这种情况下，可使用服务商控制台里的模型或接入点 ID。模型测试成功而列表读取失败时仍可保存。

- HTTP 401 或 403 时检查密钥、地域及权限。404 时核对模型或地址，列表接口也可能不存在。429 时检查频率或额度。
- 网络失败请核对 HTTPS、网络与服务状态。保存连接本身不会验证密钥。若流式对话失败，可以关闭流式回复后重试。

## 国内预设

下表是本次内置的可编辑起始值。服务商可调整模型、域名和权限，请以本人控制台为准。链接指向相应平台的调用文档。

| 服务 | 初始模型 ID | 适用范围 |
|---|---|---|
| [DeepSeek](https://api-docs.deepseek.com/zh-cn/quick_start/your_first_api_call/) | deepseek-flash | 可切换至 deepseek-v4-pro |
| [通义千问](https://help.aliyun.com/zh/model-studio/compatibility-of-openai-with-dashscope) | qwen-plus | 阿里云百炼北京地域通用域名，业务空间专属域名可用自定义 |
| [Kimi](https://platform.kimi.com/docs/get-api-key) | kimi-k3.1-pro | 月之暗面国内平台 |
| [智谱 GLM](https://docs.bigmodel.cn/cn/api/introduction) | glm-5.4 | BigModel 通用 API |
| [豆包](https://docs.volcengine.com/docs/ark/chat-api?lang=en) | doubao-seed-2-2-turbo-261215 | 火山方舟北京地域，也可填写接入点 ID |
| [腾讯混元](https://cloud.tencent.com/document/product/1823/131382) | hy3 | TokenHub 境内按量服务，套餐专属路径可用自定义 |
| [百度文心](https://cloud.baidu.com/doc/qianfan-api/s/wmwbl48n4) | ernie-4.5-turbo-128k | 百度千帆 v2 接口 |
| [硅基流动](https://docs.siliconflow.cn/docs/userguide/capabilities/stream-mode) | Qwen/Qwen2.5-72B-Instruct | 模型 ID 需保留组织前缀 |

## 自定义 · OpenAI 兼容

适用于 HTTPS、Bearer 密钥和 Chat Completions 格式的服务。以下地址仅演示路径拼接。

| 方式 | 输入 | 实际地址 |
|---|---|---|
| 基础地址 | `https://example.org` | `https://example.org/v1/chat/completions` |
| 基础地址 | `https://example.org/proxy/v1/` | `https://example.org/proxy/v1/chat/completions` |
| 完整请求地址 | `https://example.org/gateway/infer` | `https://example.org/gateway/infer` |

已有 /chat/completions 后缀不会重复追加。保存的是最终完整地址，重开时以完整地址显示。需要自定义域名或路径时，请先核实服务归属。地址不接受内嵌账号密码、查询参数或片段。密钥只填在密钥栏。未扩展到明文 HTTP、免密本地服务、自定义认证头或 Responses API。

## 验证范围

本机 SQLite 与 DPAPI 测试覆盖旧连接保留、同地址不同账户、改模型、跨地址拒绝复用密钥、重名回滚、删除和请求构造。Windows WebView2 以虚构密钥验证保存两条配置、切换、进程重启后恢复和不回填密钥。界面测试用模拟响应验证授权错误、列表解析与去重、列表失败后手动输入、保留草稿和切换后的发送确认。截图为模拟数据。未调用真实用户的服务或验证各家线上账户。

生成手帐和 Windows 资源后运行 `node tests/model-profiles.cjs`、`node tests/model-connections.cjs` 和 `powershell.exe -NoProfile -ExecutionPolicy Bypass -File tests/dashboard-check.ps1`。其他构建与回归命令见 [第二阶段说明](PHASE2-Windows.md)。
