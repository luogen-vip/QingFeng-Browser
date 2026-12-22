package com.qingfeng.browser.features.packer

data class PackPermissionDef(
    val name: String,
    val label: String,
    val desc: String,
    val group: String,
    val dangerous: Boolean = false,
    val maxSdk: Int? = null,
)

object PackPermissions {
    val all: List<PackPermissionDef> = listOf(
        PackPermissionDef("android.permission.INTERNET", "访问网络", "加载网页、接口请求，打包应用必选", "网络"),
        PackPermissionDef("android.permission.ACCESS_NETWORK_STATE", "读取网络状态", "判断当前是 Wi-Fi 还是移动数据", "网络"),
        PackPermissionDef("android.permission.ACCESS_WIFI_STATE", "读取 Wi-Fi 状态", "读取 Wi-Fi 名称与连接状态", "网络"),
        PackPermissionDef("android.permission.CHANGE_WIFI_STATE", "切换 Wi-Fi", "允许网页开关 Wi-Fi 或修改网络", "网络"),

        PackPermissionDef("android.permission.CAMERA", "相机", "拍照、扫码、网页视频通话", "相机与麦克风", true),
        PackPermissionDef("android.permission.RECORD_AUDIO", "麦克风", "录音、语音消息、网页音频通话", "相机与麦克风", true),
        PackPermissionDef("android.permission.MODIFY_AUDIO_SETTINGS", "音频设置", "调整音量与音频输出", "相机与麦克风"),
        PackPermissionDef("android.permission.FLASHLIGHT", "闪光灯", "控制手机补光灯", "相机与麦克风"),

        PackPermissionDef("android.permission.ACCESS_FINE_LOCATION", "精确位置", "GPS 定位、附近服务", "定位", true),
        PackPermissionDef("android.permission.ACCESS_COARSE_LOCATION", "大致位置", "基站/Wi-Fi 粗略定位", "定位", true),
        PackPermissionDef("android.permission.ACCESS_BACKGROUND_LOCATION", "后台位置", "应用退到后台仍可定位（Android 10+）", "定位", true),

        PackPermissionDef("android.permission.READ_MEDIA_IMAGES", "读取照片", "选择、上传相册图片（Android 13+）", "存储与相册", true),
        PackPermissionDef("android.permission.READ_MEDIA_VIDEO", "读取视频", "选择、上传相册视频（Android 13+）", "存储与相册", true),
        PackPermissionDef("android.permission.READ_MEDIA_AUDIO", "读取音频", "选择、上传本地音乐（Android 13+）", "存储与相册", true),
        PackPermissionDef("android.permission.READ_EXTERNAL_STORAGE", "读取存储", "兼容 Android 12 及以下的文件读取", "存储与相册", true, 32),
        PackPermissionDef("android.permission.WRITE_EXTERNAL_STORAGE", "写入存储", "兼容 Android 9 及以下保存图片/文件", "存储与相册", true, 28),
        PackPermissionDef("android.permission.MANAGE_EXTERNAL_STORAGE", "管理全部文件", "访问所有文件（需要应用商店特殊审核）", "存储与相册", true),

        PackPermissionDef("android.permission.POST_NOTIFICATIONS", "通知", "网页通知、下载完成提醒（Android 13+）", "通知与系统", true),
        PackPermissionDef("android.permission.VIBRATE", "震动", "navigator.vibrate 与触感反馈", "通知与系统"),
        PackPermissionDef("android.permission.WAKE_LOCK", "保持唤醒", "后台播放音频时保持运行", "通知与系统"),
        PackPermissionDef("android.permission.RECEIVE_BOOT_COMPLETED", "开机启动", "开机后恢复通知或后台任务", "通知与系统"),
        PackPermissionDef("android.permission.SCHEDULE_EXACT_ALARM", "精确闹钟", "定时提醒、准时通知", "通知与系统", true),
        PackPermissionDef("android.permission.SYSTEM_ALERT_WINDOW", "悬浮窗", "在其他应用上层显示窗口", "通知与系统", true),
        PackPermissionDef("android.permission.WRITE_SETTINGS", "修改系统设置", "调节屏幕亮度等系统参数", "通知与系统", true),
        PackPermissionDef("android.permission.REQUEST_INSTALL_PACKAGES", "安装应用", "在应用内打开 APK 安装器", "通知与系统", true),

        PackPermissionDef("android.permission.FOREGROUND_SERVICE", "前台服务", "下载、播放等长时间任务", "后台运行"),
        PackPermissionDef("android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK", "前台音频播放", "后台播放网页音频（Android 14+）", "后台运行"),
        PackPermissionDef("android.permission.FOREGROUND_SERVICE_DATA_SYNC", "前台数据同步", "后台下载与同步（Android 14+）", "后台运行"),

        PackPermissionDef("android.permission.READ_CONTACTS", "读取联系人", "网页选择联系人", "通讯录与通话", true),
        PackPermissionDef("android.permission.WRITE_CONTACTS", "写入联系人", "网页新增联系人", "通讯录与通话", true),
        PackPermissionDef("android.permission.READ_CALENDAR", "读取日历", "网页读取日程", "通讯录与通话", true),
        PackPermissionDef("android.permission.WRITE_CALENDAR", "写入日历", "网页新增日程", "通讯录与通话", true),
        PackPermissionDef("android.permission.READ_PHONE_STATE", "电话状态", "读取设备与通话状态", "通讯录与通话", true),
        PackPermissionDef("android.permission.CALL_PHONE", "拨打电话", "网页直接拨号", "通讯录与通话", true),
        PackPermissionDef("android.permission.READ_CALL_LOG", "通话记录", "读取最近通话", "通讯录与通话", true),
        PackPermissionDef("android.permission.SEND_SMS", "发送短信", "网页发送短信", "通讯录与通话", true),
        PackPermissionDef("android.permission.READ_SMS", "读取短信", "网页读取短信", "通讯录与通话", true),
        PackPermissionDef("android.permission.RECEIVE_SMS", "接收短信", "网页接收验证码短信", "通讯录与通话", true),

        PackPermissionDef("android.permission.BLUETOOTH", "蓝牙", "连接蓝牙设备（Android 11 及以下）", "设备与传感器", false, 30),
        PackPermissionDef("android.permission.BLUETOOTH_CONNECT", "连接蓝牙设备", "连接已配对设备（Android 12+）", "设备与传感器", true),
        PackPermissionDef("android.permission.BLUETOOTH_SCAN", "扫描蓝牙", "发现附近蓝牙设备（Android 12+）", "设备与传感器", true),
        PackPermissionDef("android.permission.NFC", "NFC", "读取 NFC 标签", "设备与传感器"),
        PackPermissionDef("android.permission.BODY_SENSORS", "身体传感器", "读取心率等传感器", "设备与传感器", true),
        PackPermissionDef("android.permission.ACTIVITY_RECOGNITION", "运动识别", "计步与活动识别", "设备与传感器", true),
        PackPermissionDef("android.permission.HIGH_SAMPLING_RATE_SENSORS", "高频传感器", "高频读取加速度等数据", "设备与传感器"),
        PackPermissionDef("android.permission.USE_BIOMETRIC", "生物识别", "指纹/人脸验证", "设备与传感器"),
        PackPermissionDef("android.permission.GET_ACCOUNTS", "账户列表", "读取系统账户", "设备与传感器", true),
        PackPermissionDef("android.permission.QUERY_ALL_PACKAGES", "读取已安装应用", "检测应用是否安装、分享到指定应用", "设备与传感器", true),
        PackPermissionDef("android.permission.PACKAGE_USAGE_STATS", "应用使用统计", "读取应用使用时长（需用户授权）", "设备与传感器", true),
    )

    val groups: List<String> = all.map { it.group }.distinct()

    fun def(name: String): PackPermissionDef? = all.firstOrNull { it.name == name }

    fun defaultSelected(): List<String> = listOf(
        "android.permission.INTERNET",
        "android.permission.ACCESS_NETWORK_STATE",
        "android.permission.POST_NOTIFICATIONS",
        "android.permission.VIBRATE",
        "android.permission.CAMERA",
        "android.permission.RECORD_AUDIO",
        "android.permission.ACCESS_FINE_LOCATION",
        "android.permission.ACCESS_COARSE_LOCATION",
        "android.permission.READ_MEDIA_IMAGES",
        "android.permission.READ_MEDIA_VIDEO",
        "android.permission.READ_MEDIA_AUDIO",
        "android.permission.READ_EXTERNAL_STORAGE",
        "android.permission.WRITE_EXTERNAL_STORAGE",
        "android.permission.REQUEST_INSTALL_PACKAGES",
        "android.permission.WAKE_LOCK",
        "android.permission.FOREGROUND_SERVICE",
        "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK",
        "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
    )
}
