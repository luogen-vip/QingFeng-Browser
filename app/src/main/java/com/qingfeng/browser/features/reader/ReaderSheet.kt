package com.qingfeng.browser.features.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.L
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.Loading
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QChip
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.Sheet
import com.qingfeng.browser.ui.SheetHeader
import com.qingfeng.browser.ui.theme.colors
import com.qingfeng.browser.ui.tap

/** 关闭面板后的常驻朗读控制条：暂停/继续、打开面板、停止。 */
@Composable
fun ReaderMiniBar(tabId: Int, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val st by Reader.state.collectAsState()
    if (st.tabId != tabId || (st.sentences.isEmpty() && st.error == null)) return
    val c = colors()
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.card).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon("volume", tint = c.primary, size = 20.dp)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f).tap { onOpen() }) {
            QText(st.title.ifBlank { L("屏幕朗读") }, fontSize = 12.sp, maxLines = 1)
            QText(
                st.error ?: st.sentences.getOrNull(st.index).orEmpty(),
                color = if (st.error != null) c.danger else c.sub, fontSize = 11.sp, maxLines = 1,
            )
        }
        QIconButton(if (st.playing) "pause" else "play", size = 34.dp, iconSize = 18.dp) { Reader.toggle() }
        QIconButton("close", size = 32.dp, iconSize = 16.dp) { Reader.stop() }
    }
}

/** 朗读控制面板（底部弹层）。由调用方在需要时显示。 */
@Composable
fun ReaderSheet(tabId: Int, onDismiss: () -> Unit) {
    val c = colors()
    val st by Reader.state.collectAsState()
    LaunchedEffect(tabId) {
        if (Reader.state.value.tabId != tabId) Reader.start(tabId)
    }
    val current = st.sentences.getOrNull(st.index) ?: ""

    Sheet(onDismiss = onDismiss) {
        SheetHeader(L("屏幕朗读"), onDismiss)
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                QText(st.title, color = c.sub, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f))
                QText(
                    if (st.playing) L("正在朗读") else L("已暂停"),
                    color = if (st.playing) c.primary else c.sub, fontSize = 12.sp,
                )
            }
            Spacer(Modifier.height(10.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.field).padding(14.dp),
            ) {
                when {
                    st.loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Loading(size = 18.dp)
                        Spacer(Modifier.width(10.dp))
                        QText(L("正在读取页面正文…"), color = c.sub, fontSize = 14.sp)
                    }
                    st.error != null -> TextRow(L("×"), st.error!!, c.danger)
                    st.sentences.isEmpty() -> TextRow("", L("这个页面没有可朗读的正文"), c.sub)
                    else -> {
                        QText(current, fontSize = 16.sp, maxLines = 3)
                        Spacer(Modifier.height(8.dp))
                        QText(String.format(L("%d / %d"), st.index + 1, st.sentences.size), color = c.sub, fontSize = 12.sp)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Ctrl("skip_previous", L("上一句"), enabled = st.sentences.isNotEmpty()) { Reader.prev() }
                Spacer(Modifier.width(20.dp))
                Box(
                    Modifier.size(64.dp).clip(CircleShape).background(c.primary).tap { Reader.toggle() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (st.playing) "pause" else "play", tint = c.onPrimary, size = 30.dp)
                }
                Spacer(Modifier.width(20.dp))
                Ctrl("skip_next", L("下一句"), enabled = st.sentences.isNotEmpty()) { Reader.next() }
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                QText(L("语速"), color = c.sub, fontSize = 13.sp)
                Spacer(Modifier.width(10.dp))
                Reader.SPEEDS.forEach { s ->
                    val selected = kotlin.math.abs(st.speed - s) < 0.001f
                    QChip(if (s == 1.0f) "1.0" else s.toString(), selected, { Reader.setSpeed(s) }, icon = if (selected) "check" else null)
                    Spacer(Modifier.width(6.dp))
                }
                Spacer(Modifier.weight(1f))
                QButton(L("停止"), { Reader.stop(); onDismiss() }, style = BtnStyle.Danger, height = 34.dp, fontSize = 13.sp)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun TextRow(prefix: String, text: String, color: androidx.compose.ui.graphics.Color) {
    QText(text, color = color, fontSize = 14.sp)
}

@Composable
private fun Ctrl(icon: String, label: String, enabled: Boolean, onClick: () -> Unit) {
    val c = colors()
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.tap(enabled) { onClick() }) {
        Icon(icon, tint = if (enabled) c.text else c.sub, size = 26.dp)
        Spacer(Modifier.height(2.dp))
        QText(label, color = c.sub, fontSize = 11.sp)
    }
}
