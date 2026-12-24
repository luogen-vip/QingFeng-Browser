package com.qingfeng.browser.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import com.qingfeng.browser.ui.QDialog
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.BtnStyle
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.qingfeng.browser.core.L
import com.qingfeng.browser.ui.ConfirmDialog
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.theme.colors
import com.qingfeng.browser.ui.glassSurface
import com.qingfeng.browser.ui.tap
import kotlin.math.roundToInt

/** 标签卡片总览：左右滑动切换、卡片关闭、宫格拖拽排序 */
@Composable
fun TabOverview(onDismiss: () -> Unit) {
    val normal by Tabs.normal.collectAsState()
    val incognito by Tabs.incognito.collectAsState()
    val mode by Tabs.incognitoMode.collectAsState()
    val currentId by Tabs.currentId.collectAsState()
    val c = colors()
    var grid by remember { mutableStateOf(com.qingfeng.browser.core.App.settings.value.tabOverviewGrid) }
    var confirmCloseAll by remember { mutableStateOf(false) }
    var previewTab by remember { mutableStateOf<Tab?>(null) }
    val tabs = if (mode) incognito else normal

    Column(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(c.bg, c.bg2)))
            .statusBarsPadding(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp)
                .glassSurface(c, 20.dp, if (c.isDark) 10.dp else 14.dp)
                .padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QText(if (mode) L("无痕标签") else L("标签页"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(8.dp))
            QText(
                tabs.size.toString(), fontSize = 13.sp, color = c.onPrimary,
                modifier = Modifier.shadow(4.dp, CircleShape).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(c.primary, c.primaryAlt)))
                    .padding(horizontal = 7.dp, vertical = 1.dp),
            )
            Spacer(Modifier.weight(1f))
            QIconButton(if (grid) "list" else "grid", {
                grid = !grid
                com.qingfeng.browser.core.SettingsStore.update { it.copy(tabOverviewGrid = grid) }
            })
            QIconButton("incognito", { Tabs.setIncognitoMode(!mode) }, tint = if (mode) c.primary else c.icon)
            QIconButton("plus", { Tabs.newTab(incognito = mode); onDismiss() })
            QIconButton("trash", { confirmCloseAll = true }, enabled = tabs.isNotEmpty())
        }
        if (mode) {
            QText(L("无痕标签与普通标签完全隔离，关闭全部无痕标签后将清除相关 Cookie 与缓存"), color = c.sub, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        }
        Box(Modifier.weight(1f)) {
            if (tabs.isEmpty()) {
                com.qingfeng.browser.ui.EmptyView(L("暂无标签页"), icon = "tabs")
            } else if (grid) {
                TabGrid(tabs, currentId, onDismiss, onPreview = { previewTab = it })
            } else {
                val pager = rememberPagerState(pageCount = { tabs.size })
                LaunchedEffect(currentId, tabs.size) {
                    val idx = tabs.indexOfFirst { it.id == currentId }
                    if (idx >= 0 && idx != pager.currentPage) pager.scrollToPage(idx)
                }
                HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), pageSpacing = 12.dp) { i ->
                    val t = tabs.getOrNull(i) ?: return@HorizontalPager
                    val active = t.id == currentId
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 30.dp, vertical = 18.dp)
                            .glassSurface(c, 24.dp, if (active) 20.dp else 14.dp)
                            .then(
                                if (active) Modifier.border(1.5.dp, c.primary.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                                else Modifier,
                            )
                            .pointerInput(t.id) {
                                detectTapGestures(
                                    onTap = { Tabs.selectTab(t.id); onDismiss() },
                                    onLongPress = { previewTab = t },
                                )
                            }
                            .padding(18.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SiteIcon(if (t.showHome) "" else t.url, 22.dp, radius = 6.dp)
                            Spacer(Modifier.width(8.dp))
                            QText(if (t.showHome) L("首页") else t.url, fontSize = 11.sp, color = c.sub, maxLines = 1, modifier = Modifier.weight(1f))
                            QIconButton(if (t.muted) "mute" else "volume", {
                                TabAudio.toggle(t)
                            }, size = 32.dp, iconSize = 18.dp,
                                tint = if (t.muted) c.primary else c.sub)
                            QIconButton(if (t.locked) "lock" else "unlock", {
                                t.locked = !t.locked
                                com.qingfeng.browser.core.Toasts.show(
                                    if (t.locked) com.qingfeng.browser.core.L("已锁定标签，防止误关")
                                    else com.qingfeng.browser.core.L("已解锁标签")
                                )
                            }, size = 32.dp, iconSize = 18.dp,
                                tint = if (t.locked) c.primary else c.sub)
                            QIconButton("close", {
                                if (t.locked) {
                                    com.qingfeng.browser.core.Toasts.show(com.qingfeng.browser.core.L("这个标签已锁定，先点锁解锁"))
                                } else Tabs.closeTab(t.id)
                            }, size = 32.dp, iconSize = 18.dp)
                        }
                        Spacer(Modifier.height(20.dp))
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            if (t.showHome) com.qingfeng.browser.ui.AppIcon(size = 64.dp)
                            else SiteIcon(t.url, 64.dp, radius = 16.dp, placeholder = "file")
                        }
                        Spacer(Modifier.height(14.dp))
                        QText(
                            if (t.showHome) L("青枫浏览器") else t.title.ifBlank { t.url },
                            fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, align = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(), overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.weight(1f))
                        QText(L("点击卡片切换标签"), fontSize = 11.sp, color = c.sub, modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
                    }
                }
            }
        }
        Spacer(Modifier.navigationBarsPadding().height(8.dp))
    }

    previewTab?.let { p ->
        // 长按预览必须在页面稳定一帧后再抓。原实现是在 Composable 组合时同步 draw，
        // 页面滚到下半屏时硬件层还没刷新，draw 出来就是整张空白；顶部页面因为已经稳定
        // 才看起来正常。这里延迟到下一次绘制后再抓，并切到软件层兜底。
        val shot by produceState<android.graphics.Bitmap?>(null, p.id) {
            delay(160)
            value = withContext(Dispatchers.Main) {
                p.page.webView?.let { PageCapture.snapshotStable(it) }
            }
        }
        QDialog(
            onDismiss = { previewTab = null },
            title = L("标签预览"),
            buttons = {
                QButton(L("关闭"), { previewTab = null }, Modifier.weight(1f), style = BtnStyle.Outline)
                QButton(L("切换到此标签"), {
                    Tabs.selectTab(p.id)
                    previewTab = null
                    onDismiss()
                }, Modifier.weight(1f), style = BtnStyle.Primary)
            },
        ) {
            val preview = shot
            if (preview != null) {
                Image(
                    preview.asImageBitmap(), null,
                    modifier = Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(14.dp)),
                    contentScale = ContentScale.Fit,
                )
            } else {
                Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                    if (p.showHome) com.qingfeng.browser.ui.AppIcon(size = 56.dp)
                    else QText(p.title.ifBlank { p.url }, fontSize = 14.sp, color = colors().sub)
                }
            }
            Spacer(Modifier.height(8.dp))
            QText(p.title.ifBlank { p.url }, fontSize = 13.sp, maxLines = 2)
            QText(p.url, fontSize = 11.sp, color = colors().sub, maxLines = 1)
        }
    }

    if (confirmCloseAll) {
        ConfirmDialog(
            title = if (mode) L("关闭全部无痕标签？") else L("关闭全部标签？"),
            message = if (mode) L("将清除无痕浏览产生的 Cookie 与缓存，不留任何记录") else L("将关闭所有已打开的标签页"),
            danger = true, confirmText = L("全部关闭"),
            onConfirm = { confirmCloseAll = false; if (mode) Tabs.closeAllIncognito() else { Tabs.closeAllNormal() }; onDismiss() },
            onDismiss = { confirmCloseAll = false },
        )
    }
}

/** 宫格视图，长按拖拽排序 */
@Composable
private fun TabGrid(tabs: List<Tab>, currentId: Int, onDismiss: () -> Unit, onPreview: (Tab) -> Unit) {
    val c = colors()
    val state = rememberLazyGridState()
    var draggingId by remember { mutableStateOf<Int?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var moved by remember { mutableStateOf(false) }

    fun currentTabs(): List<Tab> =
        if (tabs.firstOrNull()?.incognito == true) Tabs.incognito.value else Tabs.normal.value

    fun move(from: Int, to: Int) {
        val listNow = currentTabs()
        if (from == to || from < 0 || to < 0 || from >= listNow.size || to >= listNow.size) return
        val inc = listNow[0].incognito
        val flow = if (inc) Tabs.incognito else Tabs.normal
        val list = flow.value.toMutableList()
        val item = list.removeAt(from)
        list.add(to, item)
        flow.value = list
        Tabs.scheduleSave()
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2), state = state, modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(tabs, key = { _, t -> t.id }) { i, t ->
            val active = t.id == currentId
            Box(
                Modifier
                    .zIndex(if (draggingId == t.id) 1f else 0f)
                    .graphicsLayer { translationX = if (draggingId == t.id) dragOffset.x else 0f; translationY = if (draggingId == t.id) dragOffset.y else 0f }
                    .aspectRatio(0.75f)
                    .glassSurface(c, 20.dp, if (draggingId == t.id) 22.dp else if (active) 16.dp else 12.dp)
                    .then(
                        if (active) Modifier.border(1.5.dp, c.primary.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
                        else Modifier,
                    )
                    .tap { if (!moved) { Tabs.selectTab(t.id); onDismiss() } }
                    .pointerInput(t.id, tabs.size) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                draggingId = t.id
                                moved = false
                                dragOffset = Offset.Zero
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                val listNow = currentTabs()
                                val from = listNow.indexOfFirst { it.id == draggingId }
                                if (from < 0) return@detectDragGesturesAfterLongPress
                                dragOffset += amount
                                val info = state.layoutInfo
                                val origin = info.visibleItemsInfo.firstOrNull { it.index == from } ?: return@detectDragGesturesAfterLongPress
                                val cx = origin.offset.x + origin.size.width / 2 + dragOffset.x
                                val cy = origin.offset.y + origin.size.height / 2 + dragOffset.y
                                val over = info.visibleItemsInfo.firstOrNull {
                                    cx >= it.offset.x && cx <= it.offset.x + it.size.width && cy >= it.offset.y && cy <= it.offset.y + it.size.height
                                }
                                if (over != null && over.index != from) {
                                    move(from, over.index)
                                    dragOffset = Offset(
                                        origin.offset.x - over.offset.x + dragOffset.x,
                                        origin.offset.y - over.offset.y + dragOffset.y,
                                    )
                                    moved = true
                                }
                            },
                            onDragEnd = {
                                val wasMoved = moved
                                draggingId = null
                                dragOffset = Offset.Zero
                                if (!wasMoved) onPreview(t)
                                AppScopeDelay { moved = false }
                            },
                            onDragCancel = { draggingId = null; dragOffset = Offset.Zero; moved = false },
                        )
                    }
                    .padding(12.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(if (active) c.primary else c.divider))
                        Spacer(Modifier.weight(1f))
                        QIconButton(if (t.muted) "mute" else "volume", {
                            TabAudio.toggle(t)
                        }, size = 30.dp, iconSize = 16.dp, tint = if (t.muted) c.primary else c.sub)
                        QIconButton("close", {
                            if (t.locked) com.qingfeng.browser.core.Toasts.show(com.qingfeng.browser.core.L("这个标签已锁定，先解锁"))
                            else Tabs.closeTab(t.id)
                        }, size = 30.dp, iconSize = 16.dp)
                    }
                    if (t.showHome) com.qingfeng.browser.ui.AppIcon(size = 44.dp) else SiteIcon(t.url, 44.dp, radius = 12.dp, placeholder = "file")
                    Spacer(Modifier.height(8.dp))
                    Text2(if (t.showHome) L("首页") else t.title.ifBlank { t.url }, c.text)
                    Text2(if (t.showHome) "" else t.url, c.sub)
                    Spacer(Modifier.weight(1f))
                    Icon("drag", tint = c.sub, size = 18.dp)
                }
            }
        }
    }
}

@Composable
private fun Text2(s: String, color: androidx.compose.ui.graphics.Color) {
    if (s.isNotEmpty()) QText(s, fontSize = 12.sp, color = color, maxLines = 1, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
}

private fun AppScopeDelay(block: () -> Unit) {
    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ block() }, 80)
}
