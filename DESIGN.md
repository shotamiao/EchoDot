---
name: EchoDot Android
description: 回响 Android 主界面、生活列表与陪伴对话
colors:
  accent: "#006D65"
  accent-dark: "#72DCD0"
  base: "#F3F6F5"
  base-dark: "#101616"
  soft: "#FFFFFF"
  soft-dark: "#1C2525"
  ink: "#192322"
  ink-dark: "#F1F6F5"
  secondary: "#566563"
  secondary-dark: "#AFBFBC"
  quiet: "#D9F2EE"
  quiet-dark: "#183E3B"
  rule: "#E2E8E7"
  rule-dark: "#34403F"
  edge: "#D5DEDC"
  edge-dark: "#404C4A"
  warning: "#BB3026"
  warning-dark: "#FF8982"
  button-text: "#FFFFFF"
  button-text-dark: "#082724"
typography:
  date: { fontFamily: "sans", fontSize: "27sp", fontWeight: 700 }
  focus: { fontFamily: "sans", fontSize: "21sp", fontWeight: 700 }
  section: { fontFamily: "sans", fontSize: "18sp", fontWeight: 700 }
  menu: { fontFamily: "sans", fontSize: "16sp", fontWeight: 400 }
  detail: { fontFamily: "sans", fontSize: "14sp", fontWeight: 400 }
  tab: { fontFamily: "sans", fontSize: "12sp", fontWeight: 400 }
  message: { fontFamily: "system-ui, sans-serif", fontSize: "16px", lineHeight: 1.55 }
rounded:
  action: "15dp"
  group: "16dp"
  day: "22dp"
  fab: "28dp"
  composer: "25px"
spacing:
  icon-gap: "3dp"
  menu-gap: "14dp"
  inset: "16dp"
  touch: "48dp"
components:
  navigation:
    backgroundColor: "{colors.soft}"
    textColor: "{colors.secondary}"
    typography: "{typography.tab}"
  navigation-selected:
    backgroundColor: "{colors.quiet}"
    textColor: "{colors.accent}"
    rounded: "{rounded.group}"
  button-quick:
    backgroundColor: "{colors.accent}"
    textColor: "{colors.button-text}"
    rounded: "{rounded.fab}"
    size: "56dp"
  button-icon:
    textColor: "{colors.ink}"
    size: "{spacing.touch}"
    rounded: "{rounded.group}"
  button-save:
    backgroundColor: "{colors.accent}"
    textColor: "{colors.base}"
    rounded: "{rounded.action}"
    padding: "4dp 11dp"
  segment-selected:
    textColor: "{colors.accent}"
    backgroundColor: "{colors.soft}"
    rounded: "{rounded.group}"
  focus-card:
    backgroundColor: "{colors.soft}"
    textColor: "{colors.ink}"
    typography: "{typography.focus}"
    rounded: "{rounded.group}"
    padding: "{spacing.inset}"
  menu-group:
    backgroundColor: "{colors.soft}"
    textColor: "{colors.ink}"
    typography: "{typography.menu}"
    rounded: "{rounded.group}"
  composer:
    textColor: "{colors.ink}"
    rounded: "{rounded.composer}"
    padding: "12px 0 12px 16px"
---

# 回响 Android 私人生活界面

## Overview

**从今天的安排开始**

首页先让人看清日期和下一件事，再往下读当天的安排与记录。每页突出一项主要操作。中文标题直接说明内容，状态和时间放在标题旁或下方。

- 日期与周历上下排列，选中日清晰可见。
- 相关条目共用一组底色，分隔线从正文起笔处开始。
- 四个标签保留各自的页面，切换后能接着阅读或输入。

## Colors

浅色用深青，深色用浅青。带 `-dark` 的值用于深色主题。`accent` 标记选中日、主要操作和焦点，`quiet` 衬托当前标签。`ink` 写正文，`secondary` 写时间与说明，`warning` 标记警告。

窗口底色和强调色取自 [styles.xml](android/res/values/styles.xml)，其余原生颜色见 [Glass.java](android/src/Glass.java)。嵌入的对话使用 [mobile-chat.css](studio/mobile-chat.css) 里 `.pocket.in-shell` 的 `data-appearance` 规则，跟随应用选定的主题。

## Typography

原生界面用系统中文字体，字号随系统缩放。日期和下一项标题加粗，下一项标题最多两行。菜单用常规字重，底栏只加粗当前标签。对话使用系统字体和相对行高，保留多行消息的阅读间距。

## Layout

[MainActivity](android/src/MainActivity.java) 是唯一桌面启动入口，继承抽象基类 [LifeActivity](android/src/LifeActivity.java)。[HomeShell](android/src/HomeShell.java) 将内容和底栏居中，最大宽度 640 dp。标题固定，正文独立滚动。避开系统栏和屏幕开孔，软键盘弹出时隐藏底栏，收起时恢复。

参考 [Apple 日历](https://support.apple.com/zh-cn/guide/iphone/iphfd1054569/27/ios/27) 的日期层级和 [TimetableView](THIRD_PARTY.md#android-课程表) 的星期分组。沿用 Android 原生控件与返回手势。

## Elevation & Depth

页面用 `base` 作背景，分组和底栏用 `soft`，组内用 `rule` 分行。快记按钮浮在列表右下方，`elevation` 为 4 dp。列表底部预留 88 dp，最后一条可滚到按钮上方。

## Shapes

分组与底栏选中项使用相同圆角。快记按钮为圆形。主导航采用 [Lucide 线框图标](THIRD_PARTY.md)，24 × 24 视口，描边宽 1.8，端点与转角取圆形。原生按钮按下显示涟漪，键盘聚焦时显示强调色描边。

## Components

- **底栏** 按「今天、陪伴、生活、我的」等宽排列。每项高至少 58 dp，图标在文字上方。用 `GONE` 和 `VISIBLE` 切换已有页面，保留滚动位置。
- **今天** 顶栏可点日期、搜索和通知。周历下先显示进行中或下一项日程，再考虑待办，两者都没有时提供继续对话的入口。轻点右下角加号打开快记，长按选择新建类型。列表标题旁的加号只建待办。
- **陪伴** 首次进入时由 [CompanionPane](android/src/CompanionPane.java) 创建 WebView。普通切页保留会话和未发草稿。输入框用 `edge` 描边，聚焦时改用 `accent`。返回先处理对话内页面。
- **生活** 顶部分为计划、记录、工具。工具以单列列出课程表、账本和习惯打卡，详情沿用 `LibraryActivity` 与 `Glass`。
- **我的** 按状态与设备、隐私与安全、数据与备份、模型与偏好分组。菜单行高至少 52 dp。本机状态和设备组在页内打开，返回恢复「我的」。应用用量与预算仍由 `UsageActivity` 打开。

### 课程与账本

- 课程表按实际上课日分组。周数、单双周和具体日期一起出现，课程详情保留原时段。确认批量排课前把冲突排在前面，取消单节课写明日期与回收站。
- 课程中的作业与考试按实际日期排列，完成的作业和结束的考试收进历史。标明原记录入口，清楚区分解除关联和删除。
- 账本按月份组织，明细、分类和预算共享同一月份。收支用正负号标记，预算用进度条和文字描述余额、预警或超支。金额与分类只在账本页呈现。

## Do's and Don'ts

### Do

- **保留可读的状态文字。** 图标按钮提供朗读名称，触控区域至少 48 dp。在窄屏、大字号和深色模式下检查。
- **保留已填内容。** 当页可调整的值用原生选择器，改日期保留文字。返回时仅在有改动时确认放弃。
- **保留授权边界。** 沿用应用锁、模块锁和权限检查。在相关操作旁解释仅存本机、提醒权限与备份范围。

### Don't

- **避免只靠颜色或图标传达状态。** 选中、到期和超支都要能从文字或朗读中识别。
- **私人表单禁用自动填充和个性化输入学习。** 切页保留输入时，聊天内容和草稿不写入系统状态包。
