package com.qingfeng.browser.features.qr

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.browser.QrTools
import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.core.copyToClipboard
import com.qingfeng.browser.core.shareText
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QDialog
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.SettingGroup
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 二维码：生成当前网页地址，识别当前网页画面或相册里的二维码。 */
@Composable
fun QrScreen(args: Map<String, String>) {
    val c = colors()
    val ctx = LocalContext.current
    val url = args["url"].orEmpty()
    val tabId = args["tabId"]?.toIntOrNull()
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val qr by produceState<Bitmap?>(null, url) {
        value = withContext(Dispatchers.Default) { if (url.isBlank()) null else QrTools.generate(url, 720) }
    }
    BackHandler { Router.pop() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            scanning = true
            val text = QrTools.decodeUri { ctx.contentResolver.openInputStream(uri) }
            scanning = false
            if (text == null) QrTools.toastNoQr() else result = text
        }
    }

    fun scanPage() {
        if (tabId == null) { Toasts.show(L("当前页面无法识别")); return }
        scope.launch {
            scanning = true
            val text = QrTools.scanTab(tabId)
            scanning = false
            if (text == null) QrTools.toastNoQr() else result = text
        }
    }

    Column(Modifier.fillMaxSize()) {
        ActionBar(L("二维码"), { Router.pop() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SettingGroup(title = L("当前网页二维码")) {
                Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.size(260.dp).clip(RoundedCornerShape(18.dp)).background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (qr != null) {
                            Image(qr!!.asImageBitmap(), null, Modifier.fillMaxSize().padding(10.dp), contentScale = ContentScale.Fit)
                        } else {
                            QText(if (url.isBlank()) L("没有可生成的网页地址") else L("正在生成…"), color = Color.DarkGray, fontSize = 13.sp)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    QText(url.ifBlank { L("首页") }, fontSize = 12.sp, color = c.sub, maxLines = 3, align = TextAlign.Center)
                }
                Divider()
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QButton(L("复制链接"), { copyToClipboard(ctx, url); Toasts.show(L("已复制链接")) }, Modifier.weight(1f), enabled = url.isNotBlank())
                    QButton(L("分享"), { shareText(ctx, url) }, Modifier.weight(1f), enabled = url.isNotBlank())
                }
                Divider()
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QButton(L("保存二维码"), {
                        qr?.let { QrTools.save(it) } ?: Toasts.show(L("二维码还没有生成完成"))
                    }, Modifier.weight(1f), style = BtnStyle.Primary, enabled = qr != null)
                }
            }

            SettingGroup(title = L("识别二维码"), footer = L("识别当前网页时只截取屏幕正在显示的画面；二维码被挡住时先滚动到屏幕中间。")) {
                QButton(L(if (scanning) "识别中…" else "识别当前网页画面"), { scanPage() }, Modifier.fillMaxWidth().padding(12.dp), enabled = !scanning)
                Divider()
                QButton(L("从相册选择图片识别"), { picker.launch("image/*") }, Modifier.fillMaxWidth().padding(12.dp), enabled = !scanning)
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    result?.let { text ->
        QDialog(
            onDismiss = { result = null },
            title = L("识别结果"),
            buttons = {
                QButton(L("关闭"), { result = null }, Modifier.weight(1f), style = BtnStyle.Outline)
                if (text.startsWith("http://") || text.startsWith("https://")) {
                    QButton(L("打开"), {
                        result = null
                        Tabs.openUrl(text, newTab = true)
                        Router.pop()
                    }, Modifier.weight(1f), style = BtnStyle.Primary)
                } else {
                    QButton(L("复制"), {
                        copyToClipboard(ctx, text)
                        Toasts.show(L("已复制识别结果"))
                    }, Modifier.weight(1f), style = BtnStyle.Primary)
                }
            },
        ) {
            QText(text, fontSize = 14.sp)
            Spacer(Modifier.height(8.dp))
            QText(L("如果是网址，可以直接用新标签打开。"), fontSize = 12.sp, color = c.sub)
        }
    }
}
