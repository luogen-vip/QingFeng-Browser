package com.qingfeng.browser.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qingfeng.browser.ui.theme.colors

/**
 * 自绘线性图标（24x24 网格，描边风格）。所有图标均为本应用自绘，不依赖任何图标库。
 * 命名规则：Icon("name")。新增图标在 [Icons.paths] 中添加 SVG path 字符串即可。
 */
object Icons {
    val paths: Map<String, String> = mapOf(
        // 导航
        "back" to "M15 5 L8 12 L15 19",
        "forward" to "M9 5 L16 12 L9 19",
        "refresh" to "M20 12 A8 8 0 1 1 17.7 6.3 M18 3 L18 7.5 L13.5 7.5",
        "stop" to "M7 7 H17 V17 H7 Z",
        "close" to "M6 6 L18 18 M18 6 L6 18",
        "plus" to "M12 5 V19 M5 12 H19",
        "minus" to "M5 12 H19",
        "more" to "M12 5.5 A1.5 1.5 0 1 0 12 8.5 A1.5 1.5 0 1 0 12 5.5 M12 10.5 A1.5 1.5 0 1 0 12 13.5 A1.5 1.5 0 1 0 12 10.5 M12 15.5 A1.5 1.5 0 1 0 12 18.5 A1.5 1.5 0 1 0 12 15.5",
        "menu" to "M4 7 H20 M4 12 H20 M4 17 H20",
        "tabs" to "M7 7 H20 V20 H7 Z M4 16 V4 H16",
        "home" to "M4 11 L12 4 L20 11 M6 10 V20 H18 V10 M10 20 V14 H14 V20",
        "search" to "M10.5 4 A6.5 6.5 0 1 0 10.5 17 A6.5 6.5 0 1 0 10.5 4 M15.3 15.3 L20 20",
        "chevron_right" to "M9 5 L16 12 L9 19",
        "chevron_left" to "M15 5 L8 12 L15 19",
        "chevron_down" to "M5 9 L12 16 L19 9",
        "chevron_up" to "M5 15 L12 8 L19 15",
        "arrow_up" to "M12 20 V5 M5 12 L12 5 L19 12",
        "arrow_down" to "M12 4 V19 M5 12 L12 19 L19 12",
        "arrow_right" to "M4 12 H20 M13 5 L20 12 L13 19",
        "check" to "M4.5 12.5 L10 18 L19.5 6.5",
        "full" to "M4 12 L12 5 L20 12 M4 12 L12 19 L20 12",
        "expand_more" to "M6 9 L12 15 L18 9",
        "drag" to "M9 6 H15 M9 12 H15 M9 18 H15",
        // 安全
        "lock" to "M6 11 H18 V20 H6 Z M8.5 11 V8 A3.5 3.5 0 0 1 15.5 8 V11",
        "unlock" to "M6 11 H18 V20 H6 Z M8.5 11 V8 A3.5 3.5 0 0 1 15 6.6",
        "warning" to "M12 3.5 L21.5 20 H2.5 Z M12 9.5 V14 M12 17 V17.1",
        "shield" to "M12 3 L20 6 V12 C20 16.5 16.7 19.8 12 21.5 C7.3 19.8 4 16.5 4 12 V6 Z",
        "shield_check" to "M12 3 L20 6 V12 C20 16.5 16.7 19.8 12 21.5 C7.3 19.8 4 16.5 4 12 V6 Z M8.5 12 L11 14.5 L15.5 9.5",
        "key" to "M8 14 A4 4 0 1 0 8 6 A4 4 0 1 0 8 14 M11 13 L20 22 M17 19 L19.5 16.5 M14.5 16.5 L17 14",
        "incognito" to "M4 13 L6.5 5.5 C7 4.2 8 3.5 9.3 3.5 H14.7 C16 3.5 17 4.2 17.5 5.5 L20 13 M2.5 13 H21.5 V15.5 H2.5 Z M4.5 17.5 C5.5 19 7 20 9 20 C11 20 11.4 17.5 12 17.5 C12.6 17.5 13 20 15 20 C17 20 18.5 19 19.5 17.5",
        "eye" to "M2.5 12 C5 7.5 8.3 5.5 12 5.5 C15.7 5.5 19 7.5 21.5 12 C19 16.5 15.7 18.5 12 18.5 C8.3 18.5 5 16.5 2.5 12 Z M12 8.5 A3.5 3.5 0 1 0 12 15.5 A3.5 3.5 0 1 0 12 8.5",
        "eye_off" to "M2.5 12 C5 7.5 8.3 5.5 12 5.5 C15.7 5.5 19 7.5 21.5 12 M4 17 C6.2 18.2 9 18.5 12 18.5 C15.7 18.5 19 16.5 21.5 12 M4 4 L20 20",
        "globe" to "M12 3 A9 9 0 1 0 12 21 A9 9 0 1 0 12 3 M3 12 H21 M12 3 C8.5 7 8.5 17 12 21 M12 3 C15.5 7 15.5 17 12 21",
        "adblock" to "M4.5 4.5 L19.5 19.5 M9.5 5 H18 L16.5 12.5 M14.5 16 L15 19 H9 L10 14 H6.5 L8 8 M7 9 L5.5 15 H10.5",
        "camera" to "M3 8 A2 2 0 0 1 5 6 H8 L10 4 H14 L16 6 H19 A2 2 0 0 1 21 8 V18 A2 2 0 0 1 19 20 H5 A2 2 0 0 1 3 18 Z M12 9.5 A3.5 3.5 0 1 0 12 16.5 A3.5 3.5 0 1 0 12 9.5",
        "mic" to "M12 3 A3 3 0 0 1 15 6 V12 A3 3 0 0 1 9 12 V6 A3 3 0 0 1 12 3 M5.5 11.5 A6.5 6.5 0 0 0 18.5 11.5 M12 18 V21.5 M9 21.5 H15",
        "location" to "M12 2.5 A7 7 0 0 1 19 9.5 C19 14.5 12 21.5 12 21.5 C12 21.5 5 14.5 5 9.5 A7 7 0 0 1 12 2.5 M12 7 A2.5 2.5 0 1 0 12 12 A2.5 2.5 0 1 0 12 7",
        "notification" to "M6 9 A6 6 0 0 1 18 9 V15 L20 17.5 H4 L6 15 Z M10 20.5 A2.2 2.2 0 0 0 14 20.5",
        "cookie" to "M12 3 A9 9 0 1 0 21 12 A3 3 0 0 1 18 9 A3 3 0 0 1 15 6 A3 3 0 0 1 12 3 M8 11 H8.1 M12 15 H12.1 M15.5 16.5 H15.6",
        "trash" to "M4.5 7 H19.5 M9 7 V4.5 H15 V7 M6.5 7 L7.5 20 H16.5 L17.5 7 M10 11 V16 M14 11 V16",
        "clear" to "M5 5 L19 19 M19 5 L5 19",
        "broom" to "M14 4 L20 10 M13 5 L9 9 L15 15 L19 11 M9 9 L4 20 L15 15",
        "logout" to "M10 4 H5 V20 H10 M14 8 L18 12 L14 16 M9 12 H18",
        "reset" to "M4 12 A8 8 0 1 0 6.3 6.3 M4 4 V9 H9",
        // 书签 / 历史 / 下载
        "bookmark" to "M6 3.5 H18 V21 L12 16.5 L6 21 Z",
        "bookmark_filled" to "M6 3.5 H18 V21 L12 16.5 L6 21 Z",
        "star" to "M12 3.5 L14.7 9.3 L21 10.2 L16.5 14.7 L17.6 21 L12 18 L6.4 21 L7.5 14.7 L3 10.2 L9.3 9.3 Z",
        "star_filled" to "M12 3.5 L14.7 9.3 L21 10.2 L16.5 14.7 L17.6 21 L12 18 L6.4 21 L7.5 14.7 L3 10.2 L9.3 9.3 Z",
        "history" to "M4.5 12 A7.5 7.5 0 1 0 6.5 6.8 M4 4 V9 H9 M12 7.5 V12 L15.5 14",
        "download" to "M12 3.5 V15 M7 10 L12 15 L17 10 M4.5 19.5 H19.5",
        "upload" to "M12 15.5 V4 M7 9 L12 4 L17 9 M4.5 19.5 H19.5",
        "download_done" to "M4.5 12.5 L9.5 17.5 L19.5 6.5 M5 20 H19",
        "pause" to "M8 5 V19 M16 5 V19",
        "play" to "M7 4.5 L19 12 L7 19.5 Z",
        "resume" to "M8 5 V19 M11 4.5 L19 12 L11 19.5 Z",
        "folder" to "M3 6 A1.5 1.5 0 0 1 4.5 4.5 H9 L11 7 H19.5 A1.5 1.5 0 0 1 21 8.5 V18 A1.5 1.5 0 0 1 19.5 19.5 H4.5 A1.5 1.5 0 0 1 3 18 Z",
        "folder_plus" to "M3 6 A1.5 1.5 0 0 1 4.5 4.5 H9 L11 7 H19.5 A1.5 1.5 0 0 1 21 8.5 V18 A1.5 1.5 0 0 1 19.5 19.5 H4.5 A1.5 1.5 0 0 1 3 18 Z M12 10.5 V16.5 M9 13.5 H15",
        "import" to "M12 3 V14 M8 10.5 L12 14 L16 10.5 M4 17 V20 H20 V17",
        "export" to "M12 14 V3 M8 6.5 L12 3 L16 6.5 M4 17 V20 H20 V17",
        "share" to "M12 3 V14 M8.5 6.5 L12 3 L15.5 6.5 M6 11 H5 A1 1 0 0 0 4 12 V19.5 A1 1 0 0 0 5 20.5 H19 A1 1 0 0 0 20 19.5 V12 A1 1 0 0 0 19 11 H18",
        "edit" to "M4 20 H8 L19.5 8.5 A1.8 1.8 0 0 0 17 6 L4 17 Z M14.5 8 L17 10.5",
        "copy" to "M9 8 H20 V20 H9 Z M5 16 H4 V4 H16 V5",
        "rename" to "M4 20 H8 L19.5 8.5 A1.8 1.8 0 0 0 17 6 L4 17 Z M14.5 8 L17 10.5",
        "file" to "M6 3 H14 L19 8 V21 H6 Z M14 3 V8 H19",
        "file_text" to "M6 3 H14 L19 8 V21 H6 Z M14 3 V8 H19 M9 12.5 H16 M9 16 H16",
        "apk" to "M7 9 A5 5 0 0 1 17 9 V18 H7 Z M9.5 5.5 L8.5 3.5 M14.5 5.5 L15.5 3.5 M10 13 V13.1 M14 13 V13.1 M9 21.5 L10 18 M15 21.5 L14 18 M4 12 L7 11 M20 12 L17 11",
        "image" to "M3.5 5 H20.5 V19 H3.5 Z M3.5 16 L9 10.5 L13 14.5 L16 11.5 L20.5 16 M15.5 8.2 A1.3 1.3 0 1 0 15.5 10.8 A1.3 1.3 0 1 0 15.5 8.2",
        "video" to "M3.5 6 H15 V18 H3.5 Z M15 10.5 L20.5 7 V17 L15 13.5 M8 9.5 L12 12 L8 14.5 Z",
        "audio" to "M9 18 A3 3 0 1 0 9 12 A3 3 0 1 0 9 18 M9 18 V5.5 L20 3 V15.5 M20 18 A3 3 0 1 0 20 12 A3 3 0 1 0 20 18",
        "music" to "M9 18.5 A2.8 2.8 0 1 0 9 12.9 A2.8 2.8 0 1 0 9 18.5 M9 18.5 V5 L20 3.5 V16 M20 19 A2.8 2.8 0 1 0 20 13.4 A2.8 2.8 0 1 0 20 19",
        "pdf" to "M6 3 H14 L19 8 V21 H6 Z M14 3 V8 H19 M9 12 H15 M9 16 H15",
        "zip" to "M6 3 H18 V21 H6 Z M10 3 V5 H12 V7 H10 V9 H12 V11 H10 V13 H12 V15 H11 V17",
        "doc" to "M6 3 H14 L19 8 V21 H6 Z M14 3 V8 H19 M9 12 H16 M9 15.5 H16",
        "xls" to "M3.5 5 H20.5 V19 H3.5 Z M3.5 10 H20.5 M3.5 14.5 H20.5 M10 5 V19 M15.5 5 V19",
        "ppt" to "M3.5 4 H20.5 V16 H3.5 Z M12 16 V20 M8 20 H16 M8 7.5 H16 M8 10 H13",
        "html" to "M9 7 L4 12 L9 17 M15 7 L20 12 L15 17 M13.5 5 L10.5 19",
        "unknown" to "M6 3 H14 L19 8 V21 H6 Z M14 3 V8 H19 M9.5 12 H14.5 M9.5 15.5 H14.5",
        // 工具
        "settings" to "M12 9 A3 3 0 1 0 12 15 A3 3 0 1 0 12 9 M12 2.8 L13 5.3 L15.8 4.6 L17.3 7 L16 9.5 L18.5 11 L17.3 13.6 L15 13 L13.5 15.5 L10.5 15.5 L9 13 L6.7 13.6 L5.5 11 L8 9.5 L6.7 7 L8.2 4.6 L11 5.3 Z",
        "find" to "M10.5 4 A6.5 6.5 0 1 0 10.5 17 A6.5 6.5 0 1 0 10.5 4 M15.3 15.3 L20 20 M7.5 10.5 H13.5 M7.5 13.5 H11",
        "text_size" to "M3.5 18 L9 5.5 L14.5 18 M5.5 14 H12.5 M16 9 L19.5 16.5 L23 9 M17.2 12.5 H21.8",
        "zoom_in" to "M10.5 4 A6.5 6.5 0 1 0 10.5 17 A6.5 6.5 0 1 0 10.5 4 M15.3 15.3 L20 20 M10.5 8 V13 M8 10.5 H13",
        "zoom_out" to "M10.5 4 A6.5 6.5 0 1 0 10.5 17 A6.5 6.5 0 1 0 10.5 4 M15.3 15.3 L20 20 M8 10.5 H13",
        "print" to "M7 8 V3.5 H17 V8 M5 8 H19 A2 2 0 0 1 21 10 V16 H3 V10 A2 2 0 0 1 5 8 M7 14 H17 V20.5 H7 Z M18 11 H18.1",
        "code" to "M9 7 L4 12 L9 17 M15 7 L20 12 L15 17",
        "desktop" to "M3 4.5 H21 V16.5 H3 Z M9 20 H15 M12 16.5 V20",
        "mobile" to "M7 2.5 H17 V21.5 H7 Z M10.5 18.5 H13.5",
        "tablet" to "M5 3.5 H19 V20.5 H5 Z M11 18 H13",
        "rss" to "M5 11 A8 8 0 0 1 13 19 M5 5 A14 14 0 0 1 19 19 M6 17.5 A1 1 0 1 0 6 19.5 A1 1 0 1 0 6 17.5",
        "split" to "M3.5 4.5 H20.5 V19.5 H3.5 Z M12 4.5 V19.5",
        "swap" to "M4 8 H19 M16 4.5 L19.5 8 L16 11.5 M20 16 H5 M8 12.5 L4.5 16 L8 19.5",
        "user" to "M12 4 A4 4 0 1 0 12 12 A4 4 0 1 0 12 4 M4.5 21 C4.5 16.5 8 14.5 12 14.5 C16 14.5 19.5 16.5 19.5 21",
        "feedback" to "M4 4.5 H20 V17 H12 L7 21 V17 H4 Z M8 9 H16 M8 12.5 H13",
        "info" to "M12 3 A9 9 0 1 0 12 21 A9 9 0 1 0 12 3 M12 11 V16.5 M12 7.5 V7.6",
        "help" to "M12 3 A9 9 0 1 0 12 21 A9 9 0 1 0 12 3 M9.5 9.5 A2.5 2.5 0 1 1 12.5 12 C12 12.3 12 12.7 12 13.5 M12 16.5 V16.6",
        "github" to "M12 2.5 A9.5 9.5 0 0 0 9 21 C9.3 20.6 9.5 20 9.5 19.3 V16.7 C6.8 17.3 6.2 15.5 6.2 15.5 C5.8 14.3 5.1 14 5.1 14 C4.1 13.3 5.2 13.3 5.2 13.3 C6.3 13.4 6.9 14.5 6.9 14.5 C7.9 16.2 9.4 15.7 10 15.4 C10.1 14.7 10.4 14.2 10.7 13.9 C8.5 13.7 6.2 12.8 6.2 9.1 C6.2 8 6.6 7.1 7.3 6.5 C7.2 6.2 6.8 5.1 7.4 3.7 C7.4 3.7 8.3 3.4 10 4.6 C10.7 4.4 11.4 4.3 12.1 4.3 C12.8 4.3 13.5 4.4 14.2 4.6 C15.9 3.4 16.8 3.7 16.8 3.7 C17.4 5.1 17 6.2 16.9 6.5 C17.6 7.1 18 8 18 9.1 C18 12.8 15.7 13.7 13.5 13.9 C13.9 14.2 14.2 14.9 14.2 15.9 V19.3 C14.2 20 14.4 20.6 14.7 21",
        "mail" to "M3 5 H21 V19 H3 Z M3 6 L12 13 L21 6",
        "phone" to "M7 3.5 H10 L11.5 8.5 L9.5 10 A12 12 0 0 0 14 14.5 L15.5 12.5 L20.5 14 V17 A2 2 0 0 1 18.5 19.5 C10.5 19.5 4.5 13.5 4.5 5 A2 2 0 0 1 7 3.5",
        "link" to "M10 14 A4 4 0 0 1 10 8.5 L13 5.5 A4 4 0 0 1 18.5 11 L17 12.5 M14 10 A4 4 0 0 1 14 15.5 L11 18.5 A4 4 0 0 1 5.5 13 L7 11.5",
        "select" to "M4 6 L9.5 19 L12.5 12.5 L19 10 Z",
        "select_all" to "M3.5 7.5 V4.5 H6.5 M17.5 4.5 H20.5 V7.5 M20.5 16.5 V19.5 H17.5 M6.5 19.5 H3.5 V16.5 M8 12 L11 15 L16.5 9",
        "sort" to "M7 5 V19 M4 16 L7 19 L10 16 M16 19 V5 M13 8 L16 5 L19 8",
        "filter" to "M3.5 5.5 H20.5 L14 12.5 V19.5 L10 17.5 V12.5 Z",
        "fullscreen" to "M4 9 V4 H9 M15 4 H20 V9 M20 15 V20 H15 M9 20 H4 V15",
        "exit_fullscreen" to "M9 4 V9 H4 M20 9 H15 V4 M15 20 V15 H20 M4 15 H9 V20",
        "pip" to "M2.5 5 H21.5 V19 H2.5 Z M12 11 H19 V16.5 H12 Z",
        "font" to "M5 19 L11 5 H13 L19 19 M7.5 14.5 H16.5 M9.5 21.5 H14.5",
        "language" to "M3.5 5.5 H12.5 M8 3.5 V5.5 M10.5 5.5 C9.8 10 7 13.5 3.5 15.5 M6 9 C7.3 11.7 9.5 13.8 12.5 15 M13 21 L17.5 10 L22 21 M14.7 17 H20.3",
        "moon" to "M20 14.5 A8.5 8.5 0 0 1 9.5 4 A8.5 8.5 0 1 0 20 14.5",
        "sun" to "M12 7 A5 5 0 1 0 12 17 A5 5 0 1 0 12 7 M12 2 V4 M12 20 V22 M2 12 H4 M20 12 H22 M4.9 4.9 L6.3 6.3 M17.7 17.7 L19.1 19.1 M4.9 19.1 L6.3 17.7 M17.7 6.3 L19.1 4.9",
        "cloud" to "M7 18.5 A4 4 0 0 1 7 10.5 A5.5 5.5 0 0 1 17.3 11.8 A3.4 3.4 0 0 1 17 18.5 Z",
        "rain" to "M7 15.5 A4 4 0 0 1 7 7.5 A5.5 5.5 0 0 1 17.3 8.8 A3.4 3.4 0 0 1 17 15.5 Z M8 18.5 L7 21 M12 18.5 L11 21 M16 18.5 L15 21",
        "snow" to "M7 15 A4 4 0 0 1 7 7 A5.5 5.5 0 0 1 17.3 8.3 A3.4 3.4 0 0 1 17 15 Z M9 18 L9.1 18.1 M13 19 L13.1 19.1 M11 21 L11.1 21.1 M16 17.5 L16.1 17.6",
        "thunder" to "M7 14 A4 4 0 0 1 7 6 A5.5 5.5 0 0 1 17.3 7.3 A3.4 3.4 0 0 1 17 14 Z M12.5 13 L10 17.5 H13 L11.5 21.5",
        "fog" to "M7 13 A4 4 0 0 1 7 5 A5.5 5.5 0 0 1 17.3 6.3 A3.4 3.4 0 0 1 17 13 Z M4.5 17 H19.5 M7 20.5 H17",
        "volume" to "M4 9.5 H8 L13 5 V19 L8 14.5 H4 Z M16.5 9 A4 4 0 0 1 16.5 15 M19 6.5 A8 8 0 0 1 19 17.5",
        "mute" to "M4 9.5 H8 L13 5 V19 L8 14.5 H4 Z M16.5 9.5 L21 14 M21 9.5 L16.5 14",
        "skip_next" to "M6 5 L16.5 12 L6 19 Z M18.5 5 V19",
        "skip_previous" to "M18 5 L7.5 12 L18 19 Z M5.5 5 V19",
        "clock" to "M12 3.5 A8.5 8.5 0 1 0 12 20.5 A8.5 8.5 0 1 0 12 3.5 M12 7 V12 L15.5 14",
        "wifi" to "M2.5 9 A14 14 0 0 1 21.5 9 M5.8 12.5 A9.5 9.5 0 0 1 18.2 12.5 M9.2 16 A5 5 0 0 1 14.8 16 M12 19 H12.1",
        "data" to "M4 20 V13 H8 V20 M10 20 V8 H14 V20 M16 20 V4 H20 V20 M2.5 20 H21.5",
        "backup" to "M4 7 A2 2 0 0 1 6 5 H9 L11 7.5 H18 A2 2 0 0 1 20 9.5 V18 A2 2 0 0 1 18 20 H6 A2 2 0 0 1 4 18 Z M12 10.5 V15.5 M9.5 13 H14.5",
        "script" to "M5 4 H15 L19 8 V20 H5 Z M15 4 V8 H19 M9 13 L11 15 L15.5 10.5",
        "storage" to "M3.5 6 A1.5 1.5 0 0 1 5 4.5 H19 A1.5 1.5 0 0 1 20.5 6 V12 H3.5 Z M3.5 12 H20.5 V18 A1.5 1.5 0 0 1 19 19.5 H5 A1.5 1.5 0 0 1 3.5 18 Z M6.5 8.2 H6.6 M6.5 15.8 H6.6",
        "permission" to "M12 3 L19 6 V11.5 C19 15.6 16.2 18.6 12 20.2 C7.8 18.6 5 15.6 5 11.5 V6 Z M12 9 A2 2 0 1 0 12 13 A2 2 0 1 0 12 9 M12 13 V16",
        "update" to "M12 4 V16 M7 11 L12 16 L17 11 M5 20 H19",
        "bug" to "M12 7 C9.5 7 8 9 8 12 V16 C8 18 9.5 20 12 20 C14.5 20 16 18 16 16 V12 C16 9 14.5 7 12 7 M9 4 L10.5 7 M15 4 L13.5 7 M8 12 H4 M8 16 L4.5 19 M16 12 H20 M16 16 L19.5 19 M12 10 V17",
        "grid" to "M4 4 H10 V10 H4 Z M14 4 H20 V10 H14 Z M4 14 H10 V20 H4 Z M14 14 H20 V20 H14 Z",
        "list" to "M8 6.5 H20.5 M8 12 H20.5 M8 17.5 H20.5 M3.5 6.5 H3.6 M3.5 12 H3.6 M3.5 17.5 H3.6",
        "pin" to "M9 4 H15 L14 10 L17.5 13 V15 H13 V20 L12 21.5 L11 20 V15 H6.5 V13 L10 10 Z",
        "toolbar_top" to "M3.5 4 H20.5 V8 H3.5 Z M3.5 11 H20.5 V20 H3.5 Z",
        "toolbar_bottom" to "M3.5 4 H20.5 V13 H3.5 Z M3.5 16 H20.5 V20 H3.5 Z",
        "toolbar_center" to "M3.5 4 H20.5 V9 H3.5 Z M3.5 11.5 H20.5 V16.5 H3.5 Z M3.5 18.5 H20.5 V20 H3.5 Z",
        "open_in_new" to "M14 4 H20 V10 M20 4 L11 13 M19 14 V19.5 H4.5 V5 H10",
        "robot" to "M9 3.5 V7 M15 3.5 V7 M5 7 H19 A2 2 0 0 1 21 9 V18 A2 2 0 0 1 19 20 H5 A2 2 0 0 1 3 18 V9 A2 2 0 0 1 5 7 Z M8.5 11.5 V12 M15.5 11.5 V12 M9 15.5 H15",
        "cloud_off" to "M7 18.5 A4 4 0 0 1 7 10.5 A5.5 5.5 0 0 1 17.3 11.8 A3.4 3.4 0 0 1 17 18.5 Z M3.5 4 L20.5 21",
        "lightning" to "M13 2.5 L5 13.5 H11.5 L10.5 21.5 L19 10.5 H12.5 Z",
        "quote" to "M5 11 H10 V17 H4.5 V11 C4.5 7.5 6 5.5 9 4.5 M14 11 H19 V17 H13.5 V11 C13.5 7.5 15 5.5 18 4.5",
        "wallpaper" to "M4 4.5 H20 V19.5 H4 Z M4 16 L9 11 L13 15 L16 12 L20 16",
        "number" to "M5 4 H19 V20 H5 Z M9 8.5 V15.5 M12 8.5 V15.5 M8.2 11 H12.8",
        "timer" to "M12 4.5 A8 8 0 1 0 12 20.5 A8 8 0 1 0 12 4.5 M12 9 V12.5 L14.5 14 M9.5 2.5 H14.5",
    )

    /** 需要实心填充的图标 */
    val filled: Set<String> = setOf("star_filled", "bookmark_filled", "more", "play", "resume")

    /** 各功能模块在初始化时追加的图标 */
    val extra = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun get(name: String): String? = paths[name] ?: extra[name]
}

/** 绘制一个自绘图标。 */
@Composable
fun Icon(
    name: String,
    modifier: Modifier = Modifier,
    tint: Color = colors().icon,
    size: Dp = 22.dp,
    strokeWidth: Dp = 1.9.dp,
    contentDescription: String? = null,
) {
    val d = Icons.get(name)
    if (d == null) return
    val path: Path? = remember(d) {
        try {
            PathParser().parsePathString(d).toPath()
        } catch (_: Exception) {
            null
        }
    }
    val fill = name in Icons.filled
    val m = if (contentDescription != null) {
        modifier.size(size).semantics { this.contentDescription = contentDescription }
    } else modifier.size(size)
    Canvas(m) {
        if (path == null) return@Canvas
        val scale = this.size.width / 24f
        withTransform({
            scale(scale, scale, pivot = Offset.Zero)
        }) {
            if (fill) {
                drawPath(path, color = tint)
            } else {
                drawPath(
                    path,
                    color = tint,
                    style = Stroke(width = strokeWidth.toPx() / scale, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
    }
}
