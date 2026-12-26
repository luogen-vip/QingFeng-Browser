package com.qingfeng.browser.features.packer

import com.qingfeng.browser.features.packer.BinaryXml.Attr
import com.qingfeng.browser.features.packer.BinaryXml.Element

/**
 * 生成可安装的 AndroidManifest.xml。
 *
 * 模板 APK 里的 DEX 固定在 com.qingfeng.packer.shell 包，因此组件名保持不变；
 * 只改 manifest 的 package、authorities、版本、应用名、权限和开关。Android 允许
 * 组件类名与 manifest package 不同，这样端内不需要重新编译 DEX。
 */
internal object PackManifest {

    private const val NAME = 0x01010003
    private const val LABEL = 0x01010001
    private const val ICON = 0x01010002
    private const val ROUND_ICON = 0x0101052c
    private const val THEME = 0x01010000
    private const val VERSION_CODE = 0x0101021b
    private const val VERSION_NAME = 0x0101021c
    private const val DEBUGGABLE = 0x0101000f
    private const val ALLOW_BACKUP = 0x01010280
    private const val SUPPORTS_RTL = 0x010103af
    private const val HARDWARE_ACCEL = 0x010102d3
    private const val LARGE_HEAP = 0x0101035a
    private const val CLEARTEXT = 0x010104ec
    private const val EXPORTED = 0x01010010
    private const val LAUNCH_MODE = 0x0101001d
    private const val CONFIG_CHANGES = 0x0101001f
    private const val SCREEN_ORIENTATION = 0x0101001e
    private const val WINDOW_SOFT_INPUT = 0x0101022b
    private const val RESIZEABLE = 0x010104f6
    private const val PICTURE_IN_PICTURE = 0x010104f7
    private const val AUTHORITIES = 0x01010018
    private const val GRANT_URI = 0x0101001b
    private const val RESOURCE = 0x01010025
    private const val MAX_SDK = 0x01010271
    private const val MIN_SDK = 0x0101020c
    private const val TARGET_SDK = 0x01010270
    private const val REQUIRED = 0x0101028e
    private const val MIME_TYPE = 0x01010026
    private const val SCHEME = 0x01010027

    private const val CONFIG_CHANGES_VALUE = 0x3FB4
    private const val SOFT_INPUT_ADJUST_RESIZE = 0x10

    data class Meta(
        val icon: Int = 0x7f080000,
        val roundIcon: Int = 0x7f080000,
        val theme: Int = 0x7f0a0000,
        val paths: Int = 0x7f0c0000,
        val widgetInfo: Int = 0x7f0c0001,
    )

    fun build(config: PackConfig, meta: Meta): ByteArray {
        val pkg = config.packageName.trim()
        val debug = config.buildType == "debug"
        val perms = linkedSetOf<String>()
        perms += "android.permission.INTERNET"
        perms += "android.permission.ACCESS_NETWORK_STATE"
        perms += config.permissions
        perms += config.customPermissions.filter { Regex("^[a-zA-Z0-9_.]+$").matches(it) }
        // 下载进度、下载完成、网页通知都依赖系统通知权限；即使用户关掉“网页通知”，
        // 只要下载开着也必须声明，否则 Android 13+ 无法请求通知权限。
        if (config.notifications || config.downloads) perms += "android.permission.POST_NOTIFICATIONS"
        if (config.downloads) perms += "android.permission.REQUEST_INSTALL_PACKAGES"
        // FileProvider / WebView 必需项
        perms += "android.permission.WAKE_LOCK"
        // 通知震动、生物识别属于普通权限，不弹运行时授权；缺失会导致桥接口存在但不生效。
        perms += "android.permission.VIBRATE"
        perms += "android.permission.USE_BIOMETRIC"

        val children = mutableListOf<Element>()
        children += Element(
            "uses-sdk",
            listOf(
                BinaryXml.int("minSdkVersion", MIN_SDK, 24),
                BinaryXml.int("targetSdkVersion", TARGET_SDK, 34),
            )
        )
        for (p in perms) {
            val def = PackPermissions.def(p)
            val attrs = mutableListOf(BinaryXml.string("name", NAME, p))
            if (def?.maxSdk != null) attrs += BinaryXml.int("maxSdkVersion", MAX_SDK, def.maxSdk)
            children += Element("uses-permission", attrs)
        }
        if (perms.any { it == "android.permission.CAMERA" }) {
            children += Element(
                "uses-feature",
                listOf(
                    BinaryXml.string("name", NAME, "android.hardware.camera"),
                    BinaryXml.bool("required", REQUIRED, false),
                )
            )
            children += Element(
                "uses-feature",
                listOf(
                    BinaryXml.string("name", NAME, "android.hardware.camera.autofocus"),
                    BinaryXml.bool("required", REQUIRED, false),
                )
            )
        }
        if (perms.any { it == "android.permission.RECORD_AUDIO" }) {
            children += Element(
                "uses-feature",
                listOf(
                    BinaryXml.string("name", NAME, "android.hardware.microphone"),
                    BinaryXml.bool("required", REQUIRED, false),
                )
            )
        }
        if (perms.any { it.contains("LOCATION") }) {
            children += Element(
                "uses-feature",
                listOf(
                    BinaryXml.string("name", NAME, "android.hardware.location.gps"),
                    BinaryXml.bool("required", REQUIRED, false),
                )
            )
        }

        val activityAttrs = mutableListOf(
            BinaryXml.string("name", NAME, "com.qingfeng.packer.shell.ShellActivity"),
            // 部分桌面/安装器只读取 launcher activity 的 label/icon；只在 application 上写
            // 会出现桌面显示类名或默认安卓图标。这里给启动 Activity 也明确写一份。
            BinaryXml.string("label", LABEL, config.appName.ifBlank { "网页应用" }),
            BinaryXml.ref("icon", ICON, meta.icon),
            BinaryXml.ref("roundIcon", ROUND_ICON, meta.roundIcon),
            BinaryXml.bool("exported", EXPORTED, true),
            BinaryXml.int("launchMode", LAUNCH_MODE, 1),
            BinaryXml.int("configChanges", CONFIG_CHANGES, CONFIG_CHANGES_VALUE),
            BinaryXml.bool("resizeableActivity", RESIZEABLE, true),
            BinaryXml.bool("supportsPictureInPicture", PICTURE_IN_PICTURE, false),
            BinaryXml.int("windowSoftInputMode", WINDOW_SOFT_INPUT, SOFT_INPUT_ADJUST_RESIZE),
        )
        orientationValue(config.orientation)?.let {
            activityAttrs += BinaryXml.int("screenOrientation", SCREEN_ORIENTATION, it)
        }
        val filters = mutableListOf(
            Element(
                "intent-filter",
                children = listOf(
                    Element("action", listOf(BinaryXml.string("name", NAME, "android.intent.action.MAIN"))),
                    Element(
                        "category",
                        listOf(BinaryXml.string("name", NAME, "android.intent.category.LAUNCHER"))
                    ),
                )
            )
        )
        if (config.receiveShare) {
            filters += Element(
                "intent-filter",
                children = listOf(
                    Element("action", listOf(BinaryXml.string("name", NAME, "android.intent.action.SEND"))),
                    Element("category", listOf(BinaryXml.string("name", NAME, "android.intent.category.DEFAULT"))),
                    Element("data", listOf(BinaryXml.string("mimeType", MIME_TYPE, "text/plain"))),
                )
            )
        }
        if (config.openFile) {
            filters += Element(
                "intent-filter",
                children = listOf(
                    Element("action", listOf(BinaryXml.string("name", NAME, "android.intent.action.VIEW"))),
                    Element("category", listOf(BinaryXml.string("name", NAME, "android.intent.category.DEFAULT"))),
                    Element("data", listOf(
                        BinaryXml.string("scheme", SCHEME, "content"),
                        BinaryXml.string("mimeType", MIME_TYPE, "*/*"),
                    )),
                    Element("data", listOf(
                        BinaryXml.string("scheme", SCHEME, "file"),
                        BinaryXml.string("mimeType", MIME_TYPE, "*/*"),
                    )),
                )
            )
        }
        val activity = Element("activity", activityAttrs, filters)

        val appChildren = mutableListOf<Element>()
        appChildren += activity
        if (config.widget && meta.widgetInfo != 0) {
            appChildren += Element(
                "receiver",
                listOf(
                    BinaryXml.string("name", NAME, "com.qingfeng.packer.shell.ShellWidgetProvider"),
                    BinaryXml.bool("exported", EXPORTED, true),
                    BinaryXml.string("label", LABEL, config.appName.ifBlank { "网页应用" }),
                ),
                listOf(
                    Element(
                        "intent-filter",
                        children = listOf(
                            Element(
                                "action",
                                listOf(BinaryXml.string("name", NAME, "android.appwidget.action.APPWIDGET_UPDATE"))
                            )
                        )
                    ),
                    Element(
                        "meta-data",
                        listOf(
                            BinaryXml.string("name", NAME, "android.appwidget.provider"),
                            BinaryXml.ref("resource", RESOURCE, meta.widgetInfo),
                        )
                    ),
                )
            )
        }
        appChildren += Element(
            "provider",
            listOf(
                BinaryXml.string("name", NAME, "androidx.core.content.FileProvider"),
                BinaryXml.string("authorities", AUTHORITIES, "$pkg.fileprovider"),
                BinaryXml.bool("exported", EXPORTED, false),
                BinaryXml.bool("grantUriPermissions", GRANT_URI, true),
            ),
            listOf(
                Element(
                    "meta-data",
                    listOf(
                        BinaryXml.string("name", NAME, "android.support.FILE_PROVIDER_PATHS"),
                        BinaryXml.ref("resource", RESOURCE, meta.paths),
                    )
                )
            )
        )

        val appAttrs = mutableListOf(
            BinaryXml.string("name", NAME, "com.qingfeng.packer.shell.ShellApp"),
            BinaryXml.string("label", LABEL, config.appName.ifBlank { "网页应用" }),
            BinaryXml.ref("icon", ICON, meta.icon),
            BinaryXml.ref("roundIcon", ROUND_ICON, meta.roundIcon),
            BinaryXml.ref("theme", THEME, meta.theme),
            BinaryXml.bool("allowBackup", ALLOW_BACKUP, false),
            BinaryXml.bool("supportsRtl", SUPPORTS_RTL, true),
            BinaryXml.bool("hardwareAccelerated", HARDWARE_ACCEL, true),
            BinaryXml.bool("largeHeap", LARGE_HEAP, true),
            BinaryXml.bool("usesCleartextTraffic", CLEARTEXT, config.allowHttp),
            BinaryXml.bool("debuggable", DEBUGGABLE, debug),
        )
        val application = Element("application", appAttrs, appChildren)

        val rootAttrs = mutableListOf(
            BinaryXml.raw("package", pkg),
            BinaryXml.int("versionCode", VERSION_CODE, config.versionCode.coerceIn(1, 2_100_000_000)),
            BinaryXml.string("versionName", VERSION_NAME, config.versionName.ifBlank { "1.0.0" }),
        )
        val rootChildren = mutableListOf(usesSdk(children))
        rootChildren.addAll(children)
        rootChildren.add(application)
        return BinaryXml.build(Element("manifest", rootAttrs, rootChildren))
    }

    private fun usesSdk(children: MutableList<Element>): Element {
        // children 里的第一个节点就是 uses-sdk；单独抽出来让根顺序更直观。
        return children.removeAt(0)
    }

    private fun orientationValue(v: String): Int? = when (v.lowercase()) {
        "portrait" -> 1
        "landscape" -> 0
        "sensor" -> 4
        "sensor_landscape" -> 6
        "sensor_portrait" -> 7
        "full_sensor" -> 10
        "user" -> 2
        else -> null
    }
}
