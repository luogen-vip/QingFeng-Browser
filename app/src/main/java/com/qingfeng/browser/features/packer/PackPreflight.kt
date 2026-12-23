package com.qingfeng.browser.features.packer

import android.content.Context
import java.io.File

data class PackCheck(
    val key: SigningKey? = null,
    val warnings: List<String> = emptyList(),
    val blocking: String = "",
)

object PackPreflight {

    fun inspect(ctx: Context, cfg: PackConfig): PackCheck {
        val warnings = mutableListOf<String>()
        if (cfg.offline) warnings += "静态离线抓取只能保存首页、样式和图片；动态接口、登录态、防盗链资源抓不全时会自动回退为网址模式，不会生成白屏包。"
        if (cfg.buildType == "debug") warnings += "当前使用调试签名：可以安装测试，但不适合正式发布或覆盖已上架版本。"
        val result = runCatching {
            when {
                cfg.buildType == "debug" -> PackerKeystore.default(ctx, true)
                cfg.signingMode == "custom" -> PackerKeystore.load(
                    File(cfg.keystorePath),
                    cfg.storePassword,
                    cfg.keyAlias,
                    cfg.keyPassword,
                )
                else -> PackerKeystore.default(ctx, false)
            }
        }
        val key = result.getOrNull()
        if (key == null) {
            val detail = result.exceptionOrNull()?.message?.take(180)
            return PackCheck(
                warnings = warnings,
                blocking = if (cfg.signingMode == "custom") {
                    "自定义签名读取失败：请检查密钥库密码、别名和私钥密码。" + (detail?.let { "（$it）" } ?: "")
                } else {
                    "默认签名读取失败：" + (detail ?: "内置证书无法解析")
                },
            )
        }
        if (cfg.signingMode == "custom" && key.isDebug) {
            warnings += "这个密钥库看起来是调试证书，正式分发前建议换成自己的正式证书。"
        }
        val state = PackInstalled.inspect(ctx, PackRecord(config = cfg))
        if (state.installed) {
            if (state.certSha256.isNotBlank() && state.certSha256 != key.certSha256) {
                warnings += "签名冲突：手机上已安装的「${cfg.packageName}」证书不同，覆盖安装会被系统拒绝，需要先卸载旧版。"
            }
            if (state.versionCode > cfg.versionCode) {
                warnings += "版本降级：手机上已是 ${state.versionName}（${state.versionCode}），新包版本号 ${cfg.versionCode} 更低，安装器可能拒绝覆盖。"
            }
            if (state.versionCode == cfg.versionCode.toLong()) {
                warnings += "同版本覆盖：新包与已安装版本号相同，可以覆盖安装，但部分系统会提示“未安装”。"
            }
        }
        return PackCheck(key = key, warnings = warnings)
    }
}
