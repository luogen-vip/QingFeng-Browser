package com.qingfeng.browser.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.L
import com.qingfeng.browser.browser.SiteIcon
import com.qingfeng.browser.ui.theme.C
import com.qingfeng.browser.ui.theme.colors
import kotlin.math.roundToInt

private fun dialogRadius(style: String): androidx.compose.ui.unit.Dp = when (style) {
    "native_sharp" -> 2.dp
    "native_round" -> 18.dp
    "compact" -> 14.dp
    else -> DIALOG_RADIUS
}

/** 全局弹窗外观。系统直角/圆角使用实色不透明表面，玻璃卡片保留原来的悬浮玻璃质感。 */
@Composable
private fun Modifier.qDialogSurface(c: C, style: String, elevation: androidx.compose.ui.unit.Dp): Modifier {
    if (style == "glass") return glassSurface(c, dialogRadius(style), elevation)
    val shape = RoundedCornerShape(dialogRadius(style))
    val card = if (c.isDark) c.card else Color.White
    return this
        .shadow(
            if (style == "native_sharp") 4.dp else elevation,
            shape,
            ambientColor = Color.Black.copy(alpha = if (c.isDark) 0.24f else 0.08f),
            spotColor = Color.Black.copy(alpha = 0.12f),
        )
        .clip(shape)
        .background(card)
        .border(1.dp, if (c.isDark) Color.White.copy(alpha = 0.10f) else c.stroke.copy(alpha = 0.8f), shape)
}

/** 居中弹窗（替代系统/浏览器默认弹窗） */
@Composable
fun QDialog(
    onDismiss: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    buttons: @Composable RowScope.() -> Unit = { QButton(L("确定"), onDismiss, Modifier.weight(1f), style = BtnStyle.Primary) },
    dismissOnClickOutside: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = colors()
    val dialogStyle = App.settings.value.dialogStyle
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = dismissOnClickOutside, usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().statusBarsPadding().imePadding(), contentAlignment = Alignment.Center) {
            // 长内容（例如很长的 URL）不能把按钮顶到屏幕外：内容区限高并可滚动。
            // Dialog 的约束有时是 Infinity，直接乘 0.86 会得到非有限 Dp，heightIn 会抛异常导致闪退。
            val maxContent = if (maxHeight.value.isFinite()) minOf(maxHeight * 0.86f, 560.dp) else 560.dp
            var shown by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { shown = true }
            val dialogScale by animateFloatAsState(
                if (shown) 1f else 0.94f,
                tween(190, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                label = "dialogScale",
            )
            val dialogAlpha by animateFloatAsState(if (shown) 1f else 0f, tween(130), label = "dialogAlpha")
            Column(
                modifier
                    .padding(horizontal = 32.dp)
                    .heightIn(max = maxContent)
                    .graphicsLayer { scaleX = dialogScale; scaleY = dialogScale; alpha = dialogAlpha }
                    .qDialogSurface(c, dialogStyle, 30.dp)
                    .padding(top = 22.dp, bottom = 14.dp, start = 22.dp, end = 22.dp),
            ) {
                QText(
                    title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, align = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(14.dp))
                Column(
                    Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()),
                    content = content,
                )
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) { buttons() }
            }
        }
    }
}

/** 底部弹层：需放在覆盖内容的 Box 中。 */
@Composable
fun Sheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    showHandle: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = colors()
    val scrimState = remember { MutableTransitionState(false).apply { targetState = true } }
    val sheetState = remember { MutableTransitionState(false).apply { targetState = true } }
    AnimatedVisibility(visibleState = scrimState, enter = fadeIn(tween(220)), exit = fadeOut(tween(160))) {
        Box(Modifier.fillMaxSize().background(c.scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() })
    }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visibleState = sheetState,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(240, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { it } + fadeIn(tween(160)),
            exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(140)),
        ) {
            val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
            Column(
                modifier
                    .offset { IntOffset(0, dragOffset.roundToInt()) }
                    .fillMaxWidth()
                    .shadow(
                        28.dp, shape,
                        ambientColor = Color.Black.copy(alpha = if (c.isDark) 0.35f else 0.10f),
                        spotColor = Color.Black.copy(alpha = 0.16f),
                    )
                    .clip(shape)
                    .background(
                        Brush.verticalGradient(
                            if (c.isDark) listOf(c.card, c.card)
                            else listOf(Color.White, Color(0xFFF8FAFF)),
                        ),
                        shape,
                    )
                    .border(1.dp, if (c.isDark) Color.White.copy(alpha = 0.10f) else c.stroke.copy(alpha = 0.95f), shape)
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                if (showHandle) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(30.dp)
                            .pointerInput(Unit) {
                                detectVerticalDragGestures(
                                    onVerticalDrag = { change, amount ->
                                        change.consume()
                                        dragOffset = (dragOffset + amount).coerceAtLeast(0f)
                                    },
                                    onDragEnd = {
                                        if (dragOffset > 80f) onDismiss()
                                        dragOffset = 0f
                                    },
                                    onDragCancel = { dragOffset = 0f },
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .size(width = 36.dp, height = 4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(c.divider),
                        )
                    }
                }
                content()
            }
        }
    }
}

@Composable
fun SheetHeader(title: String, onClose: () -> Unit, action: (@Composable RowScope.() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QText(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
        if (action != null) action()
        QIconButton("close", onClose, size = 36.dp, iconSize = 20.dp)
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmText: String = L("确定"),
    cancelText: String = L("取消"),
    danger: Boolean = false,
) {
    QDialog(
        onDismiss = onDismiss,
        title = title,
        buttons = {
            QButton(cancelText, onDismiss, Modifier.weight(1f), style = BtnStyle.Outline)
            QButton(confirmText, onConfirm, Modifier.weight(1f), style = if (danger) BtnStyle.Danger else BtnStyle.Primary)
        },
    ) {
        QText(message, color = colors().text, fontSize = 14.sp)
    }
}

/** 单行输入弹窗 */
@Composable
fun InputDialog(
    title: String,
    initial: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    placeholder: String = "",
    hint: String? = null,
    confirmText: String = L("确定"),
    keyboardType: KeyboardType = KeyboardType.Text,
    isPassword: Boolean = false,
    allowEmpty: Boolean = false,
) {
    var v by remember { mutableStateOf(initial) }
    QDialog(
        onDismiss = onDismiss,
        title = title,
        buttons = {
            QButton(L("取消"), onDismiss, Modifier.weight(1f), style = BtnStyle.Outline)
            QButton(confirmText, { onConfirm(v) }, Modifier.weight(1f), style = BtnStyle.Primary, enabled = allowEmpty || v.isNotBlank())
        },
    ) {
        QTextField(
            v, { v = it }, placeholder = placeholder, keyboardType = keyboardType, isPassword = isPassword,
            onDone = { if (allowEmpty || v.isNotBlank()) onConfirm(v) },
        )
        if (hint != null) {
            Spacer(Modifier.height(8.dp))
            QText(hint, color = colors().sub, fontSize = 12.sp)
        }
    }
}

/** 多行输入弹窗 */
@Composable
fun TextAreaDialog(
    title: String,
    initial: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    placeholder: String = "",
    hint: String? = null,
    confirmText: String = L("确定"),
    allowEmpty: Boolean = false,
) {
    var v by remember { mutableStateOf(initial) }
    QDialog(
        onDismiss = onDismiss,
        title = title,
        buttons = {
            QButton(L("取消"), onDismiss, Modifier.weight(1f), style = BtnStyle.Outline)
            QButton(confirmText, { onConfirm(v) }, Modifier.weight(1f), style = BtnStyle.Primary, enabled = allowEmpty || v.isNotBlank())
        },
    ) {
        QTextField(v, { v = it }, placeholder = placeholder, singleLine = false, maxLines = 6, onDone = { })
        if (hint != null) {
            Spacer(Modifier.height(8.dp))
            QText(hint, color = colors().sub, fontSize = 12.sp)
        }
    }
}

/** 单选列表弹窗 */
@Composable
fun <T> ChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T?,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    QDialog(onDismiss = onDismiss, title = title) {
        // QDialog 的内容区本身已经可滚动；这里再套 verticalScroll 会形成嵌套滚动，
        // 在弹窗约束为无限高度时直接抛 IllegalStateException，导致点搜索引擎闪退。
        Column {
            options.forEach { (value, label) ->
                Row(
                    Modifier.fillMaxWidth().tap { onSelect(value) }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QText(label, Modifier.weight(1f), fontSize = 15.sp, maxLines = 2)
                    QRadio(value == selected, null)
                }
            }
        }
    }
}

data class MenuEntry(
    val icon: String,
    val label: String,
    val onClick: () -> Unit,
    val show: Boolean = true,
    val danger: Boolean = false,
    val trailing: String = "",
    /** 第二行说明，例如历史记录的完整时间。 */
    val subtitle: String = "",
    /** 有站点地址时用真实站点图标取代通用图标。 */
    val leadingUrl: String = "",
    /** 打开二级弹窗时保持面板不动，避免面板先被移除导致弹窗状态丢失。 */
    val keepOpen: Boolean = false,
    /** 长按快捷操作；未设置时长按等同点击 */
    val onLongClick: (() -> Unit)? = null,
)

/** 居中列表菜单（长按网页、更多操作等） */
@Composable
fun ListMenu(items: List<MenuEntry>, onDismiss: () -> Unit, title: String? = null) {
    val c = colors()
    val dialogStyle = App.settings.value.dialogStyle
    val list = items.filter { it.show }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .padding(horizontal = 32.dp)
                .heightIn(max = 560.dp)
                .qDialogSurface(c, dialogStyle, 28.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            if (title != null) {
                QText(
                    title, color = c.sub, fontSize = 13.sp, align = TextAlign.Center, maxLines = 3,
                    modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp, start = 18.dp, end = 18.dp),
                )
            }
            list.forEach { item ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .tap { onDismiss(); item.onClick() }
                        .padding(horizontal = 16.dp, vertical = if (item.subtitle.isNotBlank()) 10.dp else 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (item.leadingUrl.isNotBlank()) {
                        SiteIcon(item.leadingUrl, 30.dp, radius = 8.dp, placeholder = item.icon)
                    } else {
                        Icon(item.icon, tint = if (item.danger) c.danger else c.icon, size = 20.dp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        QText(
                            item.label, color = if (item.danger) c.danger else c.text,
                            fontSize = 14.5.sp, modifier = Modifier.fillMaxWidth(), maxLines = 1,
                        )
                        if (item.subtitle.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            QText(item.subtitle, color = c.sub, fontSize = 11.5.sp, maxLines = 1)
                        }
                    }
                    if (item.trailing.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        QText(item.trailing, color = c.sub, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** 底部工具宫格（“更多”面板） */
@Composable
fun ToolSheet(
    items: List<MenuEntry>,
    onDismiss: () -> Unit,
    title: String? = null,
    columns: Int = 5,
    header: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val c = colors()
    val list = items.filter { it.show }
    Sheet(onDismiss = onDismiss) {
        if (title != null) SheetHeader(title, onDismiss)
        if (header != null) header()
        val rows = list.chunked(columns)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    row.forEach { item ->
                        var pressed by remember(item) { mutableStateOf(false) }
                        val pressScale by animateFloatAsState(
                            if (pressed) 0.94f else 1f,
                            tween(if (pressed) 80 else 140, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                            label = "toolPress",
                        )
                        val compact = when (item.label) {
                            L("JavaScript") -> "JS"
                            L("添加到首页快捷网站") -> L("首页快捷")
                            L("切换为手机模式") -> L("手机模式")
                            L("切换为电脑模式") -> L("电脑模式")
                            L("保存为 MHTML") -> "MHTML"
                            L("网页信息与权限") -> L("网页权限")
                            else -> item.label
                        }
                        Column(
                            Modifier
                                .weight(1f)
                                .height(74.dp)
                                .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
                                .pointerInput(item) {
                                    detectTapGestures(
                                        onPress = {
                                            pressed = true
                                            tryAwaitRelease()
                                            pressed = false
                                        },
                                        onTap = {
                                            if (!item.keepOpen) onDismiss()
                                            item.onClick()
                                        },
                                        onLongPress = {
                                            if (!item.keepOpen) onDismiss()
                                            (item.onLongClick ?: item.onClick).invoke()
                                        },
                                    )
                                }
                                .padding(horizontal = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box {
                                Box(
                                    Modifier
                                        .size(44.dp)
                                        .shadow(
                                            4.dp, RoundedCornerShape(17.dp),
                                            ambientColor = Color.Black.copy(alpha = if (c.isDark) 0.30f else 0.06f),
                                            spotColor = Color.Black.copy(alpha = if (c.isDark) 0.24f else 0.09f),
                                        )
                                        .clip(RoundedCornerShape(17.dp))
                                        .background(
                                            Brush.verticalGradient(
                                                if (c.isDark) listOf(c.field, c.card)
                                                else listOf(Color.White, Color(0xFFF2F7FF)),
                                            ),
                                        )
                                        .border(
                                            1.dp,
                                            if (c.isDark) Color.White.copy(alpha = 0.10f) else c.stroke,
                                            RoundedCornerShape(17.dp),
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(item.icon, tint = if (item.danger) c.danger else c.icon, size = 22.dp)
                                }
                                if (item.trailing.isNotBlank()) {
                                    QText(
                                        item.trailing, color = c.onPrimary, fontSize = 9.sp,
                                        modifier = Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp)
                                            .clip(RoundedCornerShape(8.dp)).background(c.primary)
                                            .shadow(3.dp, RoundedCornerShape(8.dp))
                                            .padding(horizontal = 4.dp, vertical = 1.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.height(5.dp))
                            QText(
                                compact, color = if (item.danger) c.danger else c.text, fontSize = 10.5.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 1.dp), align = TextAlign.Center,
                            )
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
fun SheetSpacer() = Spacer(Modifier.height(12.dp))

@Composable
fun StatusBarSpacer() = Spacer(Modifier.statusBarsPadding())
