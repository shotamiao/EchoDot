# 回响 EchoDot
<!-- impeccable:product-schema 1 -->

## 用户与用途
同一位用户在电脑与手机上查看今天，直接安排生活与工作，按需与小铃聊天。访客只能看到用户允许公开的状态。基本记录、待办与设备信息独立于 AI。默认不把聊天转成记录。

## Platform
adaptive

Windows 使用 Fluent Design，Android 使用原生 View。私人网页的今天、陪伴及独立访客状态页目前仅作静态稿。

## Stack
Windows 使用 PyQt5、PyQt-Fluent-Widgets 和 Win32 C 数据模块。Android 使用 Java 和系统 WebView。两端共享 SQLite 规则，沿用原生设备采集、独立同步协议、公开站和独立 Worker。

## 验收原则
默认看到今天，开机静默启动保持静默。记忆由用户控制，可更正、关闭和删除。只读、写入、发布和外部发送分别授权。支持键盘、大字号、屏幕阅读器、明暗主题和窄屏。角色沿用已有小铃，资料与设备身份按旧版兼容。
