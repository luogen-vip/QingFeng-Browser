package com.qingfeng.browser.features.about

import com.qingfeng.browser.ui.theme.colors
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.core.copyToClipboard
import com.qingfeng.browser.features.profile.ModulePage
import com.qingfeng.browser.ui.*

private data class Lic(val name: String, val license: String, val url: String)

@Composable
fun LicensesScreen() {
    val components = listOf(
        Lic("AndroidX (AppCompat, Core, Activity, Compose, Lifecycle)", "Apache License 2.0", "https://developer.android.com/jetpack/androidx"),
        Lic("Kotlin 标准库", "Apache License 2.0", "https://kotlinlang.org"),
        Lic("Kotlinx Coroutines", "Apache License 2.0", "https://github.com/Kotlin/kotlinx.coroutines"),
        Lic("Kotlinx Serialization", "Apache License 2.0", "https://github.com/Kotlin/kotlinx.serialization"),
        Lic("OkHttp", "Apache License 2.0", "https://square.github.io/okhttp/"),
        Lic("Android System WebView", "随 Android 系统提供，使用受 Google 相关条款约束", "https://developer.android.com/reference/android/webkit/WebView"),
    )
    val rules = listOf(
        Lic("EasyList", "CC BY-SA 3.0 / GPL，以仓库声明为准", "https://github.com/easylist/easylist"),
        Lic("EasyList China", "CC BY-SA 3.0 / GPL，以仓库声明为准", "https://github.com/easylist/easylistchina"),
        Lic("Phishing Database", "MIT 风格许可证，以仓库声明为准", "https://github.com/mitchellkrogza/Phishing.Database"),
    )
    val c = colors()
    ModulePage(title = L("开源许可")) {
        item {
            QText(
                L("青枫浏览器基于以下开源组件和公开规则列表构建，感谢这些项目的作者。完整许可证文本可在各项目主页查看。"),
                color = c.sub, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }
        item {
            SettingGroup(title = L("开源组件")) {
                components.forEachIndexed { i, lic ->
                    SettingRow(lic.name, summary = lic.license, onClick = { AboutModule.openInTab(lic.url) })
                    if (i < components.lastIndex) Divider(indent = 16.dp)
                }
            }
        }
        item {
            SettingGroup(
                title = L("拦截规则列表"),
                footer = L("以上规则列表由各自社区维护并定期更新，授权条款以各自仓库的最新声明为准。"),
            ) {
                rules.forEachIndexed { i, lic ->
                    SettingRow(lic.name, summary = lic.license, onClick = { AboutModule.openInTab(lic.url) })
                    if (i < rules.lastIndex) Divider(indent = 16.dp)
                }
            }
        }
        item {
            SettingGroup(title = L("本应用")) {
                SettingRow(
                    L("青枫浏览器源代码"),
                    summary = L("以开源仓库中的许可证文件为准"),
                    onClick = { AboutModule.openInTab(AboutModule.repoUrl(App.settings.value)) },
                )
            }
        }
        item { Spacer(Modifier.height(30.dp)) }
    }
}

private data class FeedbackType(val label: String, val prefix: String)

/** 未提交的反馈草稿：返回上一级再进来仍然保留，提交后才清空。 */
private object FeedbackDraft {
    private const val SP = "feedback_draft"
    data class Draft(val type: Int, val content: String, val contact: String)
    private fun sp(ctx: android.content.Context) =
        ctx.getSharedPreferences(SP, android.content.Context.MODE_PRIVATE)
    fun load(ctx: android.content.Context): Draft = Draft(
        sp(ctx).getInt("type", 0).coerceIn(0, 2),
        sp(ctx).getString("content", "").orEmpty(),
        sp(ctx).getString("contact", "").orEmpty(),
    )
    fun save(ctx: android.content.Context, type: Int, content: String, contact: String) {
        sp(ctx).edit().putInt("type", type).putString("content", content).putString("contact", contact).apply()
    }
    fun clear(ctx: android.content.Context) {
        sp(ctx).edit().clear().apply()
    }
}

@Composable
fun FeedbackScreen() {
    val ctx = LocalContext.current
    val settings by App.settings.collectAsState()
    val types = listOf(FeedbackType(L("功能建议"), "[功能建议]"), FeedbackType(L("问题反馈"), "[问题反馈]"), FeedbackType(L("其他"), "[其他]"))
    val draft = remember { FeedbackDraft.load(ctx) }
    var type by remember { mutableIntStateOf(draft.type) }
    var content by remember { mutableStateOf(draft.content) }
    var contact by remember { mutableStateOf(draft.contact) }
    val c = colors()

    val version = remember { AboutModule.versionName(ctx) }

    fun body(): String = buildString {
        append(L("类型")).append("：").append(types[type].label).append('\n')
        append(L("联系方式")).append("：").append(contact.trim().ifBlank { L("未填写") }).append("\n\n")
        append(L("内容")).append("：\n").append(content.trim()).append("\n\n---\n")
        append(L("青枫浏览器")).append(' ').append(version).append(" · Android ").append(Build.VERSION.RELEASE)
        append(" · ").append(Build.MODEL)
    }

    fun title(): String = types[type].prefix + " " + content.trim().lineSequence().firstOrNull().orEmpty().take(60)

    ModulePage(title = L("意见反馈")) {
        item {
            QText(
                L("提交会在浏览器中打开本项目的 GitHub 新建 Issue 页面，需要登录 GitHub；也可以选择用系统邮件把反馈发送到开发者邮箱。"),
                color = c.sub, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }
        item {
            SettingGroup(title = L("反馈类型")) {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    types.forEachIndexed { i, t ->
                        QChip(t.label, i == type, {
                            type = i
                            FeedbackDraft.save(ctx, i, content, contact)
                        })
                    }
                }
            }
        }
        item {
            SettingGroup(title = L("反馈内容")) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    QTextField(
                        content, {
                            content = it.take(2000)
                            FeedbackDraft.save(ctx, type, content, contact)
                        }, singleLine = false, maxLines = 8,
                        placeholder = L("请描述您遇到的问题或希望增加的功能（至少 5 个字）"),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        QText(String.format(L("%d / 2000"), content.length), Modifier.weight(1f), color = c.sub, fontSize = 12.sp)
                        QButton(L("复制内容"), { copyToClipboard(ctx, body()) }, style = BtnStyle.Outline, height = 34.dp, fontSize = 13.sp)
                    }
                }
            }
        }
        item {
            SettingGroup(title = L("联系方式"), footer = L("选填。填写邮箱或其它联系方式，方便我们在需要时向您了解详情。")) {
                QTextField(contact, {
                    contact = it.take(100)
                    FeedbackDraft.save(ctx, type, content, contact)
                }, Modifier.fillMaxWidth().padding(16.dp), placeholder = L("邮箱或其它联系方式"))
            }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                QButton(
                    L("提交到 GitHub"),
                    {
                        when {
                            content.trim().length < 5 -> Toasts.show(L("请至少输入 5 个字的问题描述"))
                            else -> {
                                val url = "https://github.com/" + settings.updateRepo.trim().trimStart('/') +
                                    "/issues/new?title=" + java.net.URLEncoder.encode(title(), "UTF-8") +
                                    "&body=" + java.net.URLEncoder.encode(body(), "UTF-8")
                                FeedbackDraft.clear(ctx)
                                content = ""
                                contact = ""
                                AboutModule.openInTab(url, newTab = true)
                            }
                        }
                    },
                    Modifier.fillMaxWidth(),
                    style = BtnStyle.Primary,
                )
                QButton(
                    L("发送到邮箱"),
                    {
                        when {
                            content.trim().length < 5 -> Toasts.show(L("请至少输入 5 个字的问题描述"))
                            else -> {
                                val ok = try {
                                    // mailto: 比 ACTION_SEND + message/rfc822 更可靠，直接列出邮件应用；
                                    // 部分机型对 rfc822 的 MIME 匹配不完整，会出现“明明有邮箱却打不开”。
                                    val intent = android.content.Intent(
                                        android.content.Intent.ACTION_SENDTO,
                                        android.net.Uri.parse("mailto:" + AboutModule.EMAIL),
                                    ).apply {
                                        putExtra(android.content.Intent.EXTRA_EMAIL, arrayOf(AboutModule.EMAIL))
                                        putExtra(android.content.Intent.EXTRA_SUBJECT, title())
                                        putExtra(android.content.Intent.EXTRA_TEXT, body())
                                    }
                                    ctx.startActivity(android.content.Intent.createChooser(intent, L("发送反馈")))
                                    FeedbackDraft.clear(ctx)
                                    content = ""
                                    contact = ""
                                    true
                                } catch (_: Exception) {
                                    false
                                }
                                if (!ok) {
                                    copyToClipboard(ctx, body())
                                    Toasts.show(L("没有找到邮件应用，内容已复制，可手动发送到 ") + AboutModule.EMAIL)
                                }
                            }
                        }
                    },
                    Modifier.fillMaxWidth(),
                    style = BtnStyle.Outline,
                )
            }
        }
        item {
            SettingGroup {
                SettingRow(L("联系邮箱"), summary = AboutModule.EMAIL, onClick = { copyToClipboard(ctx, AboutModule.EMAIL) })
            }
        }
        item {
            SettingGroup {
                SettingRow(L("查看已有反馈"), summary = L("在 GitHub 上查看其他人提出的问题和建议"), onClick = {
                    AboutModule.openInTab("https://github.com/" + settings.updateRepo.trim().trimStart('/') + "/issues")
                })
            }
        }
        item { Spacer(Modifier.height(30.dp)) }
    }
}
