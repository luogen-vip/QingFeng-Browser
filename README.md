# 青枫浏览器 (QingFeng Browser)

一款开源的 Android 浏览器，采用国产手机浏览器的界面风格：白底卡片、蓝色主色、底部面板与宫格工具菜单。界面控件全部自绘（Kotlin + Jetpack Compose 基础库），不使用任何 Material 组件。

## 内核说明

网页渲染使用 Android System WebView（Chromium 内核）。完整编译 Chromium 内核需要约 100GB 磁盘与数小时构建时间，无法在免费的 GitHub Actions 上完成，因此本项目采用「系统 Chromium 内核 + 自研外壳」的方案，这也是多数国产 Android 浏览器的做法。

## 功能一览

- **浏览**：地址栏搜索/网址、搜索引擎切换与自定义、联想词（本地历史 + 书签 + 网络建议）、前进/后退/刷新/停止、顶部进度条、HTTP/HTTPS 安全标识、双指缩放与强制缩放、网页文字大小、JavaScript 开关、省流量模式（不加载图片）、页内查找、长按菜单、电话/邮箱识别、自定义 alert/confirm/prompt、自定义错误页（无网络/超时/404/证书错误）、横竖屏、视频全屏与画中画悬浮窗、分享、保存 MHTML、导出 PDF、查看源码、下拉刷新（可关）、滚动自动隐藏工具栏、工具栏按钮自定义、手机/电脑模式、UA 设置、分屏视图、屏幕朗读
- **标签页**：新建/关闭、角标数量、卡片总览（滑动切换 + 宫格拖拽排序）、无痕标签组（完全隔离，关闭后清理相关 Cookie 与缓存）、退出策略、新链接打开方式、状态持久化（进程被清理后恢复）
- **首页**：空白页 / 快捷网站格子（增删、自动抓取图标）、搜索框位置、搜索历史、天气（Open-Meteo）、RSS 订阅（仅用户手动添加）
- **书签**：增删改、文件夹、移动、搜索、HTML 导入/导出
- **历史**：按日期分组、单条/按日/全部删除、搜索、退出自动清空
- **下载**：接管网页下载、确认弹窗、暂停/继续（断点续传）/取消、完成与失败通知、APK 一键安装、自定义目录、重名自动编号、长按保存图片、文件缩略图（APK 图标与版本、图片、视频帧、音频封面）、内置图片/音视频/文本/PDF/APK 预览
- **隐私安全**：清除浏览数据（分项 + 时间段）、第三方 Cookie 开关、按网站的定位/摄像头/麦克风/通知权限、证书错误拦截、恶意网址拦截、本地广告过滤（EasyList + EasyList China，可导入自定义规则，实时显示拦截数）、密码保存与自动填充（Android Keystore AES-GCM 加密）、表单信息自动填充
- **扩展**：用户脚本（Tampermonkey 风格，GM_* 接口）、AI 调试接口（局域网 TCP，JSON 行协议）
- **其它**：多语言（简体中文 / English）、深色模式、自定义字体、备份与恢复（zip，可选数据项，密码用口令加密）、个人资料、意见反馈、隐私政策与用户协议、通过 GitHub Releases 检查更新（自动提醒 + 手动检查）

## 构建

```bash
./gradlew assembleRelease
```

签名信息通过环境变量注入（`QF_STORE_FILE`、`QF_STORE_PASSWORD`、`QF_KEY_ALIAS`、`QF_KEY_PASSWORD`），GitHub Actions 工作流见 `.github/workflows/build.yml`。推送 `v*` 标签会自动构建并发布 Release。

过滤规则由 `tools/build_rules.py` 生成到 `app/src/main/assets/rules/`。

## 许可证

源码以 MIT 许可证发布，见 [LICENSE](LICENSE)。随包分发的规则数据与第三方组件见 [NOTICE.md](NOTICE.md)。
