# EchoDot 开源来源与采用记录

## Windows Fluent 界面已使用的依赖

版本与许可标识取自本地安装包元数据。版本约束见 [requirements.txt](fluent/requirements.txt)。本表覆盖当前界面相关依赖，发布时再按实际分发文件核对声明与许可文本。

| 项目与版本 | 使用位置与方式 | 包内许可标识 |
| --- | --- | --- |
| [PyQt-Fluent-Widgets](https://github.com/zhiyiYo/PyQt-Fluent-Widgets) 1.11.3 | [窗口与侧栏](fluent/main.py)、[对话框和控件](fluent/widgets_echo.py)。直接调用库，定制布局与交互。 | GPLv3 |
| [PyQt5](https://www.riverbankcomputing.com/software/pyqt/) 5.15.11 | [主窗口](fluent/main.py) 与各页的 Qt 控件、事件和系统托盘。 | GPL v3 |
| [PyQt5-Frameless-Window](https://github.com/zhiyiYo/PyQt-Frameless-Window) 0.8.2 | Fluent 窗口依赖。 | GPLv3 |
| [PyQt5-Qt5](https://www.riverbankcomputing.com/software/pyqt/) 5.15.2 | Windows 本地 Qt 运行库。 | LGPL v3 |
| [PyQt5_sip](https://github.com/Python-SIP/sip) 12.17.0 | PyQt 绑定运行支持，主窗口退出时释放对象。 | BSD-2-Clause |

## 导航与首页采用记录

| 上游与许可 | 本地位置、修改与验证 |
| --- | --- |
| zhiyiYo / PyQt-Fluent-Widgets · [窗口导航](https://github.com/zhiyiYo/PyQt-Fluent-Widgets/blob/3c8299acf530a066bf7deb04529e35ba0c88cb9e/examples/window/fluent_window/demo.py#L45)、[非选中操作](https://github.com/zhiyiYo/PyQt-Fluent-Widgets/blob/3c8299acf530a066bf7deb04529e35ba0c88cb9e/examples/gallery/app/view/main_window.py#L95) · [GPLv3](licenses/PyQt-Fluent-Widgets.txt) | 2026-12-27 在 [main.py](fluent/main.py) 直接使用已安装的 FluentWindow、导航分组和返回栈。按示例改写快捷操作，点击快记聚焦首页。聊天使用库内 RoundMenu 与 ImageLabel。 |
| dongdongbh / Mindwtr · [splitQuickAddBulkLines](https://github.com/dongdongbh/Mindwtr/blob/658f65800619f8a293de0ff7cd66dcd474bd22f2/packages/core/src/quick-add.ts#L185) · [AGPL-3.0-only](licenses/Mindwtr.txt) | 2026-12-27 移植到 [life.py](fluent/life.py) 的 split_capture。TypeScript 改为 Python，保留换行归一、去空行和空段合并语义。EchoDot 增加逐条勾选、未选草稿、批量保存与撤销。 |

验证见 [Windows 源码冒烟测试](fluent/smoke.py)。上述上游网址固定到对应实现的提交，库的实际安装版本见上表。

## 陪伴管理界面采用记录

2026-12-27 更新。Windows 延用本机角色授权和加密查询。Android 记忆库的筛选逻辑由 EchoDot 实现。

| 来源与方式 | 本地位置与改动 |
| --- | --- |
| zhiyiYo / PyQt-Fluent-Widgets · [SearchLineEdit](https://github.com/zhiyiYo/PyQt-Fluent-Widgets/blob/3c8299acf530a066bf7deb04529e35ba0c88cb9e/qfluentwidgets/components/widgets/line_edit.py#L385) · [GPLv3](licenses/PyQt-Fluent-Widgets.txt) | [CompanionSheet](fluent/widgets_echo.py) 直接使用库的搜索框、头像、卡片与弹窗，统一标题与独立滚动区域。角色即时筛选，历史与记忆延迟查询，设置复用 SegmentedWidget。 |
| Chevey339 / Kelivo · [side_drawer.dart 的 _dateLabel 和 _groupByDate](https://github.com/Chevey339/kelivo/blob/2c9c19d3092f4b0cc5fd3f13006a44529a4a32c4/lib/features/home/widgets/side_drawer.dart#L1145-L1173) · [AGPL-3.0](licenses/Kelivo.txt) | 在 [chat_history.py](fluent/chat_history.py) 将 _dateLabel 从 Dart 移植为 Python，用本地日历日期计算今天、昨天、年内和跨年格式，补充时间缺失处理。分组仅参考上游，改为按已有分页顺序插入日期，搜索结果逐条标日期。跨年验证见 [test_roles.py](fluent/test_roles.py)。 |
| SillyTavern / SillyTavern · [searchFilter 与 applyFilters](https://github.com/SillyTavern/SillyTavern/blob/591f1ebe607ef8939317be695b4c6235b98ae4fc/public/scripts/filters.js#L318-L394) | 仅参考搜索和条件组合的交互。[角色管理](fluent/chat_roles.py) 按姓名和归档状态过滤，不检索角色私有内容，未复制上游代码。 |

## Android 持久会话与多角色

2026-12-27 更新。下列改动位于 [companion.js](studio/companion.js)，构建时由 [build.mjs](studio/build.mjs) 嵌入离线手帐。Android 的 [ChatVault](android/src/ChatVault.java) 和角色授权逻辑为本项目实现。验证见[模拟 WebView 测试](tests/android-companion.cjs)和[模型请求测试](tests/studio-provider.cjs)。

| 上游与采用方式 | 本地改动 |
| --- | --- |
| Sindre Sorhus / [escape-string-regexp v5.0.0](https://github.com/sindresorhus/escape-string-regexp/blob/ba9a4473850cb367936417e97f1f2191b7cc67dd/index.js) · [MIT](licenses/escape-string-regexp.txt) | 直接复用 [escapeStringRegexp](studio/escape-string-regexp.js)。只移除 ES 模块导出语法，保留转义逻辑并内嵌版权与许可声明。用于按字面量搜索和高亮，消息通过文本节点显示。 |
| Chevey339 / Kelivo · [日期标签和分组](https://github.com/Chevey339/kelivo/blob/2c9c19d3092f4b0cc5fd3f13006a44529a4a32c4/lib/features/home/widgets/side_drawer.dart#L1145-L1177)、[删除后的会话选择](https://github.com/Chevey339/kelivo/blob/2c9c19d3092f4b0cc5fd3f13006a44529a4a32c4/lib/features/home/widgets/side_drawer.dart#L896-L908) · [AGPL-3.0](licenses/Kelivo.txt) | 把 Dart 的日期标签与分组规则移植为 JavaScript，改用本地日历日判断昨天，按更新时间排序，置顶会话单列。参考删除后的选择逻辑，只回到同一角色下的会话。 |
| ChatGPTNextWeb / NextChat · [forkSession](https://github.com/ChatGPTNextWeb/NextChat/blob/1d3dc331512929a4b1d3e82354e72acce33b5c7a/app/store/chat.ts#L243-L257) | 仅参考新会话和复制消息使用新 ID 的设计。EchoDot 逐条选择分支起点前的普通对话，独立保存草稿，排除生活操作、收藏和发送授权。未复制上游代码。 |

## Android 模型收藏

2027-01-01 更新。参考 Chevey339 / Kelivo [model_selector_catalog.dart](https://github.com/Chevey339/kelivo/blob/2c9c19d3092f4b0cc5fd3f13006a44529a4a32c4/lib/features/model/widgets/model_selector_catalog.dart#L96-L146) 的服务标识与模型 ID 组合、独立于当前列表保留收藏的规则。[model-profiles.js](studio/model-profiles.js) 与 [ModelUsage](android/src/ModelUsage.java) 使用 EchoDot 的本机配置 ID，选择只回填表单，不改变活动模型。交互参考，无新增依赖。

## Android 模型用量与预算

2027-01-01 更新。[model-usage.js](studio/model-usage.js) 移植 Chevey339 / Kelivo 的 [estimateTokensFromBytes](https://github.com/Chevey339/kelivo/blob/2c9c19d3092f4b0cc5fd3f13006a44529a4a32c4/lib/core/utils/token_estimator.dart#L13-L19) 估算规则。按 UTF-8 字节数除以四向上取整，用于发送前的文本估算。[ModelUsage](android/src/ModelUsage.java) 参考 [UsageMeter](https://github.com/Chevey339/kelivo/blob/2c9c19d3092f4b0cc5fd3f13006a44529a4a32c4/lib/core/services/usage/usage_meter.dart) 区分估算与回执，在本机按角色、日期和连接汇总。费用只按回执和用户填写的单价计算。[AGPL-3.0 许可](licenses/Kelivo.txt)。

## Android 多模型与角色连接

2026-12-27 更新。验证见 [Android 交互](tests/android-models.cjs)、[配置迁移](tests/android_profiles.py)和[原生路由](tests/ProfileRoutesTest.java)。

| 上游与版本 | 采用范围和改动 |
| --- | --- |
| Chevey339 / Kelivo · [model_provider.dart](https://github.com/Chevey339/kelivo/blob/2c9c19d3092f4b0cc5fd3f13006a44529a4a32c4/lib/core/providers/model_provider.dart#L330-L366) 和 [assistant.dart](https://github.com/Chevey339/kelivo/blob/2c9c19d3092f4b0cc5fd3f13006a44529a4a32c4/lib/core/models/assistant.dart#L43-L47) · [AGPL-3.0](licenses/Kelivo.txt) | [model-profiles.js](studio/model-profiles.js) 从 Dart 移植 Gemini 模型名去前缀的正则，兼容 publishers/google/models/。参考能力过滤，列表明确声明生成方法时只接受 generateContent。参考助手模型为空时沿用全局的设计，角色只保存本机配置 ID。 |
| ChatGPTNextWeb / NextChat · [collectModelTable](https://github.com/ChatGPTNextWeb/NextChat/blob/1d3dc331512929a4b1d3e82354e72acce33b5c7a/app/utils/model.ts#L67-L75) | 仅参考按服务区分同名模型的逻辑。EchoDot 以独立配置 ID 区分同一模型的不同服务与账号，未复制上游代码。 |
| EchoDot 既有 [连接表单](https://github.com/shotamiao/EchoDot/blob/23053167c2cde5b952cebb5f1a4f859743e3573f/studio/connections.js)、[管理器](https://github.com/shotamiao/EchoDot/blob/23053167c2cde5b952cebb5f1a4f859743e3573f/studio/model-profiles.js) 与 [Windows 实现](windows/model-profiles.h) | 两端直接共用表单与管理器。Android 新增仅保存、搜索及角色选择。[ModelProfiles](android/src/ModelProfiles.java) 沿用旧密钥格式和全局连接表，[ProfileRoutes](android/src/ProfileRoutes.java) 校验预览版本及密钥适用地址。 |

## Android 单壳导航

2027-01-02 更新。

- **图标复用**　[Lucide Icons](https://github.com/lucide-icons/lucide/tree/3a60c05e8923a2a8467d197a3d1d8ab0adc75ae1/icons) 的 29 个 SVG 已转换为 [Android 矢量资源](android/res/drawable/)，原图标名在各 XML 文件注释中。统一使用 24 × 24 视口与 1.8 单位描边，由 [Glass.java](android/src/Glass.java) 按主题着色。保留 [ISC 与 MIT 许可及版权声明](licenses/Lucide.txt)，APK 中对应 `assets/licenses/Lucide.txt`。
- **项目实现**　[HomeShell.java](android/src/HomeShell.java) 管理固定四栏和输入法避让。[CompanionPane.java](android/src/CompanionPane.java) 从本项目原 JournalActivity 提取，保留本机聊天桥接与授权流程。未引入外部在线页面或运行时图标服务。

## Android 今天、快记与聊天

2026-12-28 更新。

- **代码移植**　[QuickCapture.java](android/src/QuickCapture.java) 将 Mindwtr 的 [splitQuickAddBulkLines](https://github.com/dongdongbh/Mindwtr/blob/658f65800619f8a293de0ff7cd66dcd474bd22f2/packages/core/src/quick-add.ts#L185-L192) 从 TypeScript 移植到 Java，保留换行归一、去空行及空段合并规则。许可见 [AGPL-3.0-only](licenses/Mindwtr.txt)。EchoDot 另实现了系统分享入口、逐条确认、批量排期与撤销保护。
- **交互参考**　[Google Jetchat](https://github.com/android/compose-samples/blob/924e1b5587f54f1a8b48c39aee0f30c2f503f97d/Jetchat/app/src/main/java/com/example/compose/jetchat/conversation/UserInput.kt#L130-L165) 的输入面板切换与返回、[Kelivo](https://github.com/Chevey339/kelivo/blob/8e4892710f0e66edcacf8a0844f99cc71c7ca11b/lib/features/home/widgets/chat_input_bar.dart#L4827-L4835) 的聊天工具入口用于设计 [mobile-chat.js](studio/mobile-chat.js)。[Material Components](https://github.com/material-components/material-components-android/blob/3271f491bca411ef2945b1187f0dba2bb32e89d0/lib/java/com/google/android/material/navigation/NavigationBarItemView.java#L624-L694) 的导航选中态用于设计 [HomeShell.java](android/src/HomeShell.java) 底栏。上述部分独立实现。
- **产品参考**　[iPhone 日历与提醒事项](https://support.apple.com/zh-cn/guide/iphone/iph14f1d32a5/27/ios/27) 的同一任务入口、[Mac 快速备忘录](https://support.apple.com/zh-cn/guide/notes/apdf028f7034/4.13/mac/27) 与[备忘录链接](https://support.apple.com/zh-cn/guide/notes/apde615d29c2/4.13/mac/27) 的摘录回访、[iPhone 信息](https://support.apple.com/zh-cn/guide/iphone/iphf9c9c01d3/ios) 的气泡和输入区。没有引入 Apple 代码、字体或图标资源。

## Android 本机应用用量

2026-12-29 将 WHPH 的 [deduplicateSessions](https://github.com/ahmet-cetinkaya/whph/blob/b82a7bb52062a645b303e313b512291c0f9012de/src/android/app/src/main/kotlin/me/ahmetcetinkaya/whph/AppUsageStatsHandler.kt#L330-L366) 从 Kotlin 移植到 [UsageSpan.java](android/src/UsageSpan.java)，见 [WHPH 的 GPLv3 许可](licenses/whph.txt)。保留排序和区间合并，取消一秒容差和调试日志。整机与各应用独立去重。

[UsageLedger.java](android/src/UsageLedger.java) 使用 Android [UsageStatsManager](https://developer.android.com/reference/android/app/usage/UsageStatsManager) 与 [UsageEvents.Event](https://developer.android.com/reference/android/app/usage/UsageEvents.Event) 实现本机采集和跨日汇总。[UsageActivity.java](android/src/UsageActivity.java) 的报告、应用分类和时间预算参考 [Apple 屏幕时间](https://support.apple.com/zh-cn/guide/iphone/iphbfa595995/27/ios/27) 的信息层级。界面和统计库由 EchoDot 实现，未引入 Apple 资源或 WHPH 的传输模块。

## Android 记忆中心

2026-12-31 更新。在 [memory-rules.js](studio/memory-rules.js) 中将 Chevey339 / Kelivo 的 [MemoryTokenizer](https://github.com/Chevey339/kelivo/blob/2c9c19d3092f4b0cc5fd3f13006a44529a4a32c4/lib/core/services/memory/memory_tokenizer.dart) 从 Dart 移植为 JavaScript，保留中日文相邻双字、英文及数字分词、停用词和按顺序去重最多 8 项的规则。改用正则分段，移除 SQL 转义。只计算本机推荐，不向模型发送候选项。[AGPL-3.0 许可](licenses/Kelivo.txt)。

[MemoryFormat](android/src/MemoryFormat.java)、[memory-exchange.js](studio/memory-exchange.js) 和 [memory-center.js](studio/memory-center.js) 沿用 EchoDot Windows [chat_memory_io.py](fluent/chat_memory_io.py) 和 [chat_memory.py](fluent/chat_memory.py) 的 JSON 字段、30/90 天淡出、标准化查重、否定词对比、同一事项和相似措辞候选逻辑。Android 通过 [MemoryShelf](android/src/MemoryShelf.java) 独立校验角色和共享权限。

## Android 主动关心

2026-12-31 更新。[care.js](studio/care.js) 与 [CareClock.java](android/src/CareClock.java) 移植 EchoDot Windows [chat_care.py](fluent/chat_care.py) 的日期范围识别、问候时间建议、停止指令、回复间隔、免打扰和限额规则。Android 复用 [LifeReminder](android/src/LifeReminder.java) 和通知中心，用本机编号关联日程和会话。沿用下文 Jetchat、Kelivo 的聊天工具交互参考，未引入新的第三方依赖。

## Android 陪伴方式与摘要

2026-12-31 更新。[conversation-style.js](studio/conversation-style.js) 复用 EchoDot [chat.py](fluent/chat.py) 的倾听与建议判断、偏好字段，以及 [chat_quiet.py](fluent/chat_quiet.py) 的独立指令判断。[thread-context.js](studio/thread-context.js) 把 [chat_context.py](fluent/chat_context.py) 的按句摘录、相邻字符匹配和上下文预算移植到 Android 端。只在本机检查候选问答，分开预览近期问答与摘要。更改引用后用会话版本排除依赖旧内容的回复。

导出使用已有 ChatVault、系统文件选择器和 RecordFiles 的空文件检查。沿用下文 Kelivo、Jetchat 和 NextChat 的交互参考，无新增第三方运行依赖。

## Android 本机账本

依据 [Actual Budget · util.ts](https://github.com/actualbudget/actual/blob/50436992c7a3cebabc1e4df4365b6daebf01dbfd/packages/loot-core/src/shared/util.ts#L448-L479) 的金额显示和[最小货币单位转换](https://github.com/actualbudget/actual/blob/50436992c7a3cebabc1e4df4365b6daebf01dbfd/packages/loot-core/src/shared/util.ts#L533-L547)改写 [LedgerStore](android/src/LedgerStore.java)。保留非整元小数，使用 Java BigDecimal 精确换算到分，输入超过两位小数时提示修改。原作者 James Long，[许可文本](licenses/ActualBudget.txt)已纳入 Android 打包脚本。账本界面、单独锁定、预算和回收站由 EchoDot 实现，未连接上游服务。待真机核对小额收支、预警临界值与跨月恢复。

## Android 课程表

从 [TimetableView · ScheduleSupport.splitSubjectWithDay](https://github.com/zfman/TimetableView/blob/dfaf1acd5c2fded7de1319bca45428c14964288c/AndroidTimetableView/TimetableView/src/com/zhuangfei/timetable/model/ScheduleSupport.java#L207-L219) 移植一周七天的课次分组，版权归壮飞，见 [MIT 许可](licenses/TimetableView.txt)。[CourseStore.split](android/src/CourseStore.java) 按本机日历实际日期和所选周过滤，使用类型安全列表，时间顺序由 SQL 保证。[学期与调课](android/src/CoursePlanner.java) 复用 EchoDot 现有日历、回收站和提醒。后续在手机核对周一跨年、双周末课、调课与撤销重复排课。

## Android 习惯与目标

2026-12-31 更新。[HabitSchedule.weeks](android/src/HabitSchedule.java) 从 React Activity Calendar [calendar.ts](https://github.com/grubersjoe/react-activity-calendar/blob/21a493f4a002ece18d5298ad0bfdb133abdc798e/src/lib/calendar.ts) 的 `fillHoles` 与 `groupByWeeks` 移植补齐日期、周首留空和按七天切分的逻辑。改用 Java LocalDate，周一为第一天，保留月末空位，按 EchoDot 当天规则查询状态。保留 [MIT 许可](licenses/react-activity-calendar.txt)，Copyright (c) 2021 Jonathan Gruber。

参考 Loop Habit Tracker [Entry.kt](https://github.com/iSoron/uhabits/blob/82c1ff287a8ac05321bfa95b61399fa8a2d1da5b/uhabits-core/src/commonMain/kotlin/org/isoron/uhabits/core/models/Entry.kt) 的完成、跳过和未记录状态，以及 [HistoryCard.kt](https://github.com/iSoron/uhabits/blob/82c1ff287a8ac05321bfa95b61399fa8a2d1da5b/uhabits-core/src/commonMain/kotlin/org/isoron/uhabits/core/ui/screens/habits/show/views/HistoryCard.kt) 的日历交互。未引入其代码或依赖。[HabitTracker](android/src/HabitTracker.java) 和 [GoalShelf](android/src/GoalShelf.java) 沿用 EchoDot 原生页面、生活条目和模块锁。

## Android 心情与回顾

2026-12-31 更新。[ReviewStore.Trend](android/src/ReviewStore.java) 将 Pixy 的 [getTagsDistributionData](https://github.com/mrzmyr/pixy-mood-tracker-app/blob/75687c9325af626a6844e3287d962e97535674db/src/features/statistics/tags-distribution.ts) 与 [getMoodAvgData](https://github.com/mrzmyr/pixy-mood-tracker-app/blob/75687c9325af626a6844e3287d962e97535674db/src/features/statistics/mood-avg.ts) 的标签计数、降序排列和按日分组逻辑改写为 Java。EchoDot 每日只保存一个手动分数，用 1–5 分的三个区间计数，跳过空日，只列出现最多的三个原因。未引入 React Native、Lodash 和示例数据。保留 [Pixy MIT 许可](licenses/pixy.txt)，Copyright (c) 2022 mrzmyr。

[MoodCalendar](android/src/MoodCalendar.java) 沿用下文 Calendar 的月格日期计算，绘制原生趋势图。日记恢复、私人时间线、日期标注、角色访问和聊天草稿通过 EchoDot 自有存储与模块锁实现。

## Android 收件箱和写作

2026-12-30 更新。参考 Markwon [CorePlugin](https://github.com/noties/Markwon/blob/2ea148c30a07f91ffa37c0aa36af1cf2670441af/markwon-core/src/main/java/io/noties/markwon/core/CorePlugin.java#L141-L171) 的块级分类及 [HeadingSpan](https://github.com/noties/Markwon/blob/2ea148c30a07f91ffa37c0aa36af1cf2670441af/markwon-core/src/main/java/io/noties/markwon/core/spans/HeadingSpan.java#L17-L57) 的分级标题样式。[NoteFormat.java](android/src/NoteFormat.java) 使用 Android 文本样式独立实现一组常用 Markdown 格式。未复制 Markwon 源码，未引入 HTML 解析器或远程图片加载。

[ShareInboxActivity.java](android/src/ShareInboxActivity.java) 复用 EchoDot 的模块锁、私有记录编辑器和 [EditorFiles.java](android/src/EditorFiles.java) 的临时副本流程。只传递本次授权的内容 URI 和限定长度的纯文本，不转发外部 Intent 或长期持有权限。

## Android 日历与空档

2026-12-30 将 Kizitonwose Calendar 的 [MonthData.kt](https://github.com/kizitonwose/Calendar/blob/c2711b3c7fdf027e9a6bad55be9a7d979a288699/data/src/main/java/com/kizitonwose/calendar/data/MonthData.kt#L47-L66) 月初补位、末行补齐和固定六行计算从 Kotlin 移植到 [AgendaMath.java](android/src/AgendaMath.java)，保留 [Kizito Nwose 的 MIT 许可](licenses/kizitonwose-calendar.txt)。周一作为一周起点，月视图补齐末行，年视图按六行对齐。

[PlannerCalendar.java](android/src/PlannerCalendar.java) 参考 [Example1Fragment.kt](https://github.com/kizitonwose/Calendar/blob/c2711b3c7fdf027e9a6bad55be9a7d979a288699/sample/src/main/java/com/kizitonwose/calendar/sample/view/Example1Fragment.kt#L90-L172) 按日期位置区分当前选中日、相邻月份与周视图。图标和视图用 EchoDot 的原生控件实现。日程占用合并复用本项目已有的 [UsageSpan.merge](android/src/UsageSpan.java)，其 WHPH 来源和许可见本机应用用量一节。

## Android 待办与专注

2026-12-30 从 [Super Productivity](https://github.com/super-productivity/super-productivity/tree/3672aca4446312f6b53fa31499ee909ea5ea7910) 移植两段 TypeScript 规则到 [TaskPlan.java](android/src/TaskPlan.java)，保留 [Johannes Millan 的 MIT 许可](licenses/super-productivity.txt)。

- [resolveDoneIntent](https://github.com/super-productivity/super-productivity/blob/3672aca4446312f6b53fa31499ee909ea5ea7910/src/app/features/tasks/task-bulk-action.util.ts#L39-L41) 用于判定混合选择时完成未完成项，全部完成时恢复。EchoDot 额外区分专注中的任务、无变化项和未满足前置条件的任务。
- [getCountdownDurationForTask](https://github.com/super-productivity/super-productivity/blob/3672aca4446312f6b53fa31499ee909ea5ea7910/src/app/features/focus-mode/focus-mode.model.ts#L116-L130) 用于计算推荐倒计时。剩余时间向上取整至分钟，最长为默认时长。沿用 EchoDot 的 SQLite 本机时长和系统单调时钟。
- [task.model.ts](https://github.com/super-productivity/super-productivity/blob/3672aca4446312f6b53fa31499ee909ea5ea7910/src/app/features/tasks/task.model.ts#L114-L151) 的安排日期与截止时间分开处理作为结构参考。优先级、依赖关系、跟进日、操作预览和撤销由 EchoDot 实现。

## Android 普通记录与附件

2026-12-30 更新。复用 EchoDot 的 Glass 控件、PrivateActivity 验证、LifeStore 事务与回收站。下列项目用于核对实现思路，未复制上游代码或引入依赖。

- [Android Storage Samples · ActionOpenDocument](https://github.com/android/storage-samples/blob/4aee388a401243a954300c677b91fa098a5daf4e/ActionOpenDocument/app/src/main/java/com/example/android/actionopendocument/MainActivity.kt#L86-L141) 参考系统文档选择器的打开条件和返回处理。[EditorFiles.java](android/src/EditorFiles.java) 只复制用户选择的内容，不长期持有来源 URI。
- [Joplin · Exporter Raw](https://github.com/laurent22/joplin/blob/56a8f32865a7c822a0bd2814d9f3a14fd353ef2c/packages/lib/services/interop/InteropService_Exporter_Raw.ts#L15-L53) 与 [Importer Raw](https://github.com/laurent22/joplin/blob/56a8f32865a7c822a0bd2814d9f3a14fd353ef2c/packages/lib/services/interop/InteropService_Importer_Raw.ts#L120-L180) 参考记录与资源分开保存、新旧编号映射和父级重建。[RecordPackage.java](android/src/RecordPackage.java) 和 [RecordExchange.java](android/src/RecordExchange.java) 实现 EchoDot 自己的格式，不能直接读取 Joplin 文件。

## Android 本机副本与模块锁

2026-12-30 更新。[LocalBackups.java](android/src/LocalBackups.java) 参考 [Aegis · VaultBackupManager](https://github.com/beemdevelopment/Aegis/blob/d5b5246efee1fa2c0cf2466e3df87a4f8b33a2f8/app/src/main/java/com/beemdevelopment/aegis/vault/VaultBackupManager.java#L147-L190) 的版本保留流程。先完成新副本，再从应用匹配的文件中按时间清理旧版本。EchoDot 分开保留手动、自动和恢复前副本，复用项目的 LifeWire、Android Keystore 和系统凭据界面。没有复制上游代码或引入新依赖。

## Android 通知中心与免打扰

2026-12-30 更新。[LifeReminder.java](android/src/LifeReminder.java) 参考 [Kai · HeartbeatManager.kt](https://github.com/SimonSchubert/Kai/blob/819eeb7c86a5e38a88b733e1b14899d9616457ca/composeApp/src/commonMain/kotlin/com/inspiredandroid/kai/data/HeartbeatManager.kt#L56-L70) 的开关、本地时间和触发时机判断。EchoDot 使用本机定时问候和跨午夜免打扰，不读取系统通知、短信或邮件。[NoticeCenter.java](android/src/NoticeCenter.java) 沿用项目的 Glass 配色、分段选择和分组列表。此处仅参考交互及逻辑，没有复制上游代码或资源。

## Android 搜索和应用锁

2026-12-29 更新。[LocalSearch.java](android/src/LocalSearch.java) 参考 Google [Now in Android · SearchViewModel](https://github.com/android/nowinandroid/blob/2982e63cb691ad49cd009aab43dc206fee6699c2/feature/search/impl/src/main/kotlin/com/google/samples/apps/nowinandroid/feature/search/impl/SearchViewModel.kt#L51-L83) 的最新查询优先、结果分组和减少加载闪烁的交互。使用 Java 任务取消和请求编号自行实现，未复制 Kotlin 代码，也未引入搜索历史或分析服务。

[PrivateActivity.java](android/src/PrivateActivity.java) 使用 Android 系统凭据验证。Android 11 起通过 [BiometricPrompt.Builder](https://developer.android.com/reference/android/hardware/biometrics/BiometricPrompt.Builder#setAllowedAuthenticators(int)) 指定设备凭据，旧系统使用 [KeyguardManager](https://developer.android.com/reference/android/app/KeyguardManager#createConfirmDeviceCredentialIntent(java.lang.CharSequence,java.lang.CharSequence)) 的系统确认页面。

## 其他交互与功能参考

以下项目用于设计对照，本次重构没有复制其源码。

- [LobeHub](https://github.com/lobehub/lobehub) 的话题分支交互。EchoDot 的本地分支选择与历史查询见 [chat_history.py](fluent/chat_history.py)。
- Waken-Wa 的[状态卡](https://github.com/Waken-Wa/waken-wa/blob/fa31c1613c6f5449505285fcd1d4440f70cc92eb/lib/status-card-render-shared.ts#L91)与 Reporter 的[设备上报](https://github.com/Waken-Wa/waken-wa-reporter/blob/97cba0f94affe39895a9c2685c814ccc4ec773d8/src-tauri/src/realtime_reporter/payload.rs#L94)用于对照已有个人网站的分享方式。本次客户端重构未修改公开网站。

## 已核对源码入口的候选项目

下表链接固定到查阅过的提交。当前只列复用机会，尚未将这些示例或函数移入 EchoDot。采用时按对应版本核对许可、依赖与数据流向。

| 功能 | 上游代码 | 接入时需要验证 |
| --- | --- | --- |
| 模型请求预览 | [kelivo · ContextAssemblyPreview](https://github.com/Chevey339/kelivo/blob/48053b2787bb70d5ded2ff844144421b93d9454c/lib/features/home/services/context_assembly.dart#L71) | 比较历史、记忆和工具分区。保留逐项授权。 |
| 主动关心 | [Kai · isHeartbeatDue](https://github.com/SimonSchubert/Kai/blob/819eeb7c86a5e38a88b733e1b14899d9616457ca/composeApp/src/commonMain/kotlin/com/inspiredandroid/kai/data/HeartbeatManager.kt#L56) | 对照触发和免打扰判断，保留本机已有的改期与拒绝逻辑。 |
| 长期记忆 | [Mem0 · search](https://github.com/mem0ai/mem0/blob/01e71093f862b7a76d83384433f7be3a955da06e/mem0/memory/main.py#L1393) | 比较检索过滤和召回。现有 [本机查重](fluent/chat_memory_io.py) 为自写规则。不得绕过角色授权或自动外发。 |

## 以后移植源码时

按模块记录上游仓库、固定提交和原文件链接、版权与许可文本、本地落点、移植或修改内容及验证用例。保留上游要求的文件头和声明，在发布包中附对应许可。只参考交互的项目单独注明，不列为已采用代码。
