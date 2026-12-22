package com.qingfeng.browser.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.ui.theme.C
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val DIALOG_RADIUS = 28.dp
val CARD_RADIUS = 20.dp
val FIELD_RADIUS = 14.dp
val BUTTON_RADIUS = 14.dp

/** 统一点击：无水波纹，按压时整体变淡。 */
fun Modifier.tap(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    pressable(src, enabled, onClick)
}

@Composable
fun Modifier.pressable(interaction: MutableInteractionSource, enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed && enabled) 0.982f else 1f,
        androidx.compose.animation.core.tween(if (pressed && enabled) 80 else 150, easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "pressScale",
    )
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .alpha(if (pressed && enabled) 0.90f else 1f)
        .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
}

/** 全应用统一的悬浮玻璃表面：柔和蓝色环境阴影 + 顶部高光描边 + 轻微纵向渐变。 */
fun Modifier.glassSurface(c: C, radius: Dp = CARD_RADIUS, elevation: Dp = 12.dp): Modifier {
    val shape = RoundedCornerShape(radius)
    // 注意：这里必须是完全不透明表面。Compose 没有实时背景模糊，
    // 半透明卡片会把下面的页面透上来，浅色模式就会发灰、发蒙、像两层页面重叠。
    return this
        .shadow(
            elevation,
            shape,
            ambientColor = Color.Black.copy(alpha = if (c.isDark) 0.28f else 0.08f),
            spotColor = Color.Black.copy(alpha = if (c.isDark) 0.22f else 0.10f),
        )
        .clip(shape)
        .background(
            Brush.verticalGradient(
                if (c.isDark) listOf(c.card, c.card)
                else listOf(Color.White, Color(0xFFF8FAFF)),
            ),
            shape,
        )
        .border(
            1.dp,
            if (c.isDark) Color.White.copy(alpha = 0.08f) else c.stroke.copy(alpha = 0.92f),
            shape,
        )
}

/** 圆角卡片 */
@Composable
fun Card(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    radius: Dp = CARD_RADIUS,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = colors()
    val base = modifier.glassSurface(c, radius, if (c.isDark) 10.dp else 14.dp)
    val m = if (onClick != null) base.tap { onClick() } else base
    Column(modifier = m.padding(contentPadding), content = content)
}

@Composable
fun Divider(modifier: Modifier = Modifier, indent: Dp = 0.dp) {
    Box(
        modifier
            .fillMaxWidth()
            .padding(start = indent)
            .height(0.7.dp)
            .background(colors().divider),
    )
}

enum class BtnStyle { Primary, Outline, Text, Danger }

@Composable
fun QButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: BtnStyle = BtnStyle.Outline,
    enabled: Boolean = true,
    icon: String? = null,
    height: Dp = 40.dp,
    fontSize: TextUnit = 15.sp,
) {
    val c = colors()
    var bg = Color.Transparent
    var fg = c.text
    var border = false
    when (style) {
        BtnStyle.Primary -> { bg = c.primary; fg = c.onPrimary }
        BtnStyle.Outline -> { fg = c.text; border = true }
        BtnStyle.Text -> fg = c.primary
        BtnStyle.Danger -> { bg = c.danger; fg = Color.White }
    }
    val shape = RoundedCornerShape(BUTTON_RADIUS)
    val fill = if (style == BtnStyle.Primary)
        Modifier.background(Brush.linearGradient(listOf(c.primary, c.primaryAlt)), shape)
    else Modifier.background(bg, shape)
    Row(
        modifier
            .height(height)
            .then(
                if (style == BtnStyle.Primary && enabled)
                    Modifier.shadow(14.dp, shape, ambientColor = c.primary.copy(alpha = 0.35f), spotColor = c.primary.copy(alpha = 0.22f))
                else Modifier,
            )
            .clip(shape)
            .then(fill)
            .then(if (border) Modifier.border(1.dp, c.stroke, shape) else Modifier)
            .alpha(if (enabled) 1f else 0.4f)
            .tap(enabled) { onClick() }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, tint = fg, size = 18.dp)
            Spacer(Modifier.width(6.dp))
        }
        QText(text, color = fg, fontSize = fontSize, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
fun QIconButton(
    icon: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 22.dp,
    tint: Color = colors().icon,
    enabled: Boolean = true,
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .alpha(if (enabled) 1f else 0.35f)
            .tap(enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, tint = tint, size = iconSize)
    }
}

/** 支持尾随 lambda 的写法：QIconButton("back") { ... } */
@Composable
fun QIconButton(
    icon: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 22.dp,
    tint: Color = colors().icon,
    enabled: Boolean = true,
    onClick: () -> Unit,
) = QIconButton(icon, onClick, modifier, size, iconSize, tint, enabled)

@Composable
fun QText(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = colors().text,
    fontSize: TextUnit = 15.sp,
    fontWeight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    align: TextAlign = TextAlign.Start,
) {
    androidx.compose.foundation.text.BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(color = color, fontSize = fontSize, fontWeight = fontWeight, textAlign = align, fontFamily = com.qingfeng.browser.ui.theme.LocalQFont.current),
        maxLines = maxLines,
        overflow = overflow,
    )
}

@Composable
fun QText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = colors().text,
    fontSize: TextUnit = 15.sp,
    fontWeight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    align: TextAlign = TextAlign.Start,
) {
    androidx.compose.foundation.text.BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(color = color, fontSize = fontSize, fontWeight = fontWeight, textAlign = align, fontFamily = com.qingfeng.browser.ui.theme.LocalQFont.current),
        maxLines = maxLines,
        overflow = overflow,
    )
}

@Composable
fun QSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = colors()
    val anim by animateFloatAsState(if (checked) 1f else 0f, tween(160), label = "switch")
    Box(
        modifier
            .size(width = 44.dp, height = 26.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(
                if (anim > 0.5f) Brush.linearGradient(listOf(c.primary, c.primaryAlt)) else Brush.linearGradient(listOf(c.divider, c.divider)),
            )
            .alpha(if (enabled) 1f else 0.5f)
            .tap(enabled) { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .padding(start = 3.dp)
                .size(20.dp)
                .offset(x = 18.dp * anim)
                .shadow(4.dp, CircleShape)
                .background(Color.White, CircleShape),
        )
    }
}

@Composable
fun QCheck(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    val c = colors()
    val shape = RoundedCornerShape(4.dp)
    val base = modifier
        .size(size)
        .clip(shape)
        .background(if (checked) c.primary else Color.Transparent)
        .border(1.5.dp, if (checked) c.primary else c.sub, shape)
    Box(
        if (onCheckedChange != null) base.tap { onCheckedChange(!checked) } else base,
        contentAlignment = Alignment.Center,
    ) {
        if (checked) Icon("check", tint = Color.White, size = size * 0.8f, strokeWidth = 2.6.dp)
    }
}

@Composable
fun QRadio(selected: Boolean, onClick: (() -> Unit)?, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    val c = colors()
    val base = modifier
        .size(size)
        .clip(CircleShape)
        .border(1.5.dp, if (selected) c.primary else c.sub, CircleShape)
    Box(if (onClick != null) base.tap { onClick() } else base, contentAlignment = Alignment.Center) {
        if (selected) Box(Modifier.size(size * 0.5f).background(c.primary, CircleShape))
    }
}

@Composable
fun QSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val c = colors()
    var widthPx by remember { mutableFloatStateOf(1f) }
    val span = valueRange.endInclusive - valueRange.start
    // 手势协程只启动一次；用 rememberUpdatedState 保证它始终调用最新回调，
    // 否则外层状态被重建后仍写入旧状态，表现为“第二次拖动没反应”。
    val latestChange by rememberUpdatedState(onValueChange)
    val latestFinished by rememberUpdatedState(onValueChangeFinished)
    fun posToValue(x: Float): Float {
        val f = (x / widthPx).coerceIn(0f, 1f)
        return valueRange.start + f * span
    }
    Canvas(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .semantics { progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo(value, valueRange) }
            // 不要用 valueRange 作为 pointerInput key：设置页每次重组都会新建范围对象，
            // 手势协程被中途取消后会出现“第一次能拖、松手后再也拖不动”的现象。
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // 按下就跳到对应位置，之后跟手移动；不再从滑块当前位置做增量累加。
                    latestChange(posToValue(down.position.x))
                    down.consume()
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            latestChange(posToValue(change.position.x))
                            change.consume()
                        }
                    } finally {
                        latestFinished?.invoke()
                    }
                }
            },
    ) {
        val y = size.height / 2
        val f = fractionOf(valueRange, value)
        val x = size.width * f
        drawLine(c.divider, Offset(0f, y), Offset(size.width, y), 4.dp.toPx(), StrokeCap.Round)
        drawLine(c.primary, Offset(0f, y), Offset(x, y), 4.dp.toPx(), StrokeCap.Round)
        drawCircle(c.card, radius = 12.dp.toPx(), center = Offset(x, y))
        drawCircle(c.primary, radius = 10.dp.toPx(), center = Offset(x, y))
    }
}

private fun fractionOf(range: ClosedFloatingPointRange<Float>, v: Float): Float =
    ((v - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)

@Composable
fun QTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    isPassword: Boolean = false,
    leadingIcon: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    fontSize: TextUnit = 15.sp,
    imeAction: ImeAction = ImeAction.Done,
    onDone: (() -> Unit)? = null,
    enabled: Boolean = true,
    bg: Color? = null,
) {
    val c = colors()
    val bring = remember { BringIntoViewRequester() }
    val focusScope = rememberCoroutineScope()
    val action = KeyboardActions(
        onDone = { onDone?.invoke() },
        onSearch = { onDone?.invoke() },
        onGo = { onDone?.invoke() },
        onSend = { onDone?.invoke() },
    )
    Row(
        modifier
            .bringIntoViewRequester(bring)
            .then(if (singleLine) Modifier.height(44.dp) else Modifier.defaultMinSize(minHeight = 44.dp))
            .clip(RoundedCornerShape(FIELD_RADIUS))
            .background(bg ?: c.field)
            .border(1.dp, c.stroke.copy(alpha = 0.55f), RoundedCornerShape(FIELD_RADIUS))
            .then(if (singleLine) Modifier.padding(horizontal = 12.dp) else Modifier.padding(horizontal = 12.dp, vertical = 11.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            Icon(leadingIcon, tint = c.sub, size = 18.dp)
            Spacer(Modifier.width(8.dp))
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty() && placeholder.isNotEmpty()) {
                QText(placeholder, color = c.sub, fontSize = fontSize, maxLines = maxLines)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth().onFocusChanged { state ->
                    if (state.isFocused) {
                        // 输入法弹出是异步的：先让 IME 完成布局，再把整个输入框滚进可视区。
                        // 多行反馈框在键盘上方被遮住时，会随输入自动上移；失焦后列表恢复原位。
                        focusScope.launch {
                            delay(280)
                            runCatching { bring.bringIntoView() }
                            delay(320)
                            runCatching { bring.bringIntoView() }
                        }
                    }
                },
                singleLine = singleLine,
                maxLines = maxLines,
                enabled = enabled,
                textStyle = TextStyle(color = c.text, fontSize = fontSize, fontFamily = com.qingfeng.browser.ui.theme.LocalQFont.current),
                cursorBrush = SolidColor(c.primary),
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
                keyboardActions = action,
                visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(4.dp))
            trailing()
        }
    }
}

@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = colors()
    Row(
        modifier
            .clip(RoundedCornerShape(FIELD_RADIUS))
            .background(c.field.copy(alpha = if (c.isDark) 0.72f else 0.82f), RoundedCornerShape(FIELD_RADIUS))
            .border(1.dp, c.stroke.copy(alpha = 0.55f), RoundedCornerShape(FIELD_RADIUS))
            .padding(3.dp),
    ) {
        options.forEachIndexed { i, label ->
            val sel = i == selected
            Box(
                Modifier
                    .weight(1f)
                    .then(
                        if (sel) Modifier
                            .shadow(5.dp, RoundedCornerShape(9.dp), ambientColor = c.primary.copy(alpha = 0.18f))
                            .clip(RoundedCornerShape(9.dp))
                            .background(c.card, RoundedCornerShape(9.dp))
                            .border(1.dp, Color.White.copy(alpha = if (c.isDark) 0.13f else 0.9f), RoundedCornerShape(9.dp))
                        else Modifier
                    )
                    .tap { onSelect(i) }
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                QText(
                    label,
                    color = if (sel) c.primary else c.sub,
                    fontSize = 12.5.sp,
                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun QChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: String? = null) {
    val c = colors()
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (selected) Brush.linearGradient(listOf(c.primary, c.primaryAlt)) else Brush.linearGradient(listOf(c.chip, c.chip)),
                RoundedCornerShape(50),
            )
            .tap { onClick() }
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, tint = if (selected) c.onPrimary else c.sub, size = 14.dp)
            Spacer(Modifier.width(4.dp))
        }
        QText(text, color = if (selected) c.onPrimary else c.text, fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = { Icon("chevron_right", tint = colors().sub, size = 18.dp) },
) {
    val c = colors()
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.tap { onClick() } else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            QText(title, fontSize = 15.sp, maxLines = 2)
            if (!summary.isNullOrEmpty()) {
                Spacer(Modifier.height(3.dp))
                QText(summary, color = c.sub, fontSize = 12.sp, maxLines = 3)
            }
        }
        Spacer(Modifier.width(8.dp))
        trailing()
    }
}

@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
) {
    SettingRow(
        title = title,
        modifier = modifier,
        summary = summary,
        onClick = if (enabled) ({ onCheckedChange(!checked) }) else null,
        trailing = { QSwitch(checked, onCheckedChange, enabled = enabled) },
    )
}

@Composable
fun SettingGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = colors()
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        if (title != null) {
            Row(
                Modifier.padding(start = 4.dp, top = 14.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.width(3.dp).height(13.dp).clip(RoundedCornerShape(2.dp))
                        .background(Brush.verticalGradient(listOf(c.primary, c.primaryAlt))),
                )
                Spacer(Modifier.width(7.dp))
                QText(title, color = c.sub, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .glassSurface(c, CARD_RADIUS, if (c.isDark) 10.dp else 16.dp),
            content = content,
        )
        if (footer != null) {
            QText(footer, color = c.sub, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
fun ActionBar(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = { }) {
    val c = colors()
    Row(
        modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 10.dp, vertical = 7.dp)
            .glassSurface(c, 20.dp, if (c.isDark) 10.dp else 14.dp)
            .padding(end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QIconButton("back", onBack)
        QText(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
        actions()
    }
}

@Composable
fun BoxScope.Badge(count: Int, modifier: Modifier = Modifier) {
    val label = if (count > 99) "99+" else count.toString()
    Box(
        modifier
            .align(Alignment.TopEnd)
            .clip(RoundedCornerShape(50))
            .background(colors().primary)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        QText(label, color = colors().onPrimary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun EmptyView(text: String, modifier: Modifier = Modifier, icon: String = "file") {
    Column(
        modifier.fillMaxWidth().padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, tint = colors().sub, size = 46.dp, strokeWidth = 1.3.dp)
        Spacer(Modifier.height(12.dp))
        QText(text, color = colors().sub, fontSize = 14.sp)
    }
}

@Composable
fun Loading(modifier: Modifier = Modifier, size: Dp = 28.dp) {
    val c = colors()
    val t = rememberInfiniteTransition(label = "spin")
    val a by t.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "angle")
    Canvas(modifier.size(size)) {
        rotate(a * 360f) {
            drawArc(c.primary, 0f, 285f, false, style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

@Composable
fun ProgressLine(progress: Float, modifier: Modifier = Modifier) {
    val c = colors()
    Canvas(modifier.fillMaxWidth().height(4.dp)) {
        val sz = this.size
        drawRoundRect(c.divider, size = sz, cornerRadius = androidx.compose.ui.geometry.CornerRadius(sz.height / 2))
        val w = sz.width * progress.coerceIn(0f, 1f)
        if (w > 0f) {
            drawRoundRect(
                Brush.horizontalGradient(listOf(c.primary, c.primaryAlt)),
                size = Size(w, sz.height),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(sz.height / 2),
            )
        }
    }
}

/** 下拉刷新容器 */
class PullRefreshState {
    var offset by mutableFloatStateOf(0f)
    var refreshing by mutableStateOf(false)
    var thresholdPx = 0f
}

@Composable
fun rememberPullRefreshState(): PullRefreshState = remember { PullRefreshState() }

@Composable
fun PullRefreshBox(
    state: PullRefreshState,
    enabled: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val c = colors()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val threshold = with(density) { 72.dp.toPx() }
    val connection = remember(state, enabled) {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): Offset {
                // 内容向上滚动时先收回下拉偏移
                if (available.y < 0 && state.offset > 0) {
                    val consume = available.y
                    state.offset = (state.offset + consume).coerceAtLeast(0f)
                    return Offset(0f, consume)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): Offset {
                if (!enabled || source != androidx.compose.ui.input.nestedscroll.NestedScrollSource.Drag) return Offset.Zero
                if (available.y > 0 && state.offset < threshold * 1.6f) {
                    val d = available.y * 0.5f
                    state.offset = (state.offset + d).coerceAtMost(threshold * 1.6f)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                if (state.offset > 0) {
                    if (enabled && state.offset >= threshold && !state.refreshing) {
                        state.refreshing = true
                        state.offset = threshold
                        onRefresh()
                    } else {
                        androidx.compose.animation.core.animate(
                            initialValue = state.offset, targetValue = 0f,
                            animationSpec = tween(220),
                        ) { v, _ -> state.offset = v }
                    }
                }
                return androidx.compose.ui.unit.Velocity.Zero
            }
        }
    }
    Box(modifier.nestedScroll(connection)) {
        Box(Modifier.offset { IntOffset(0, state.offset.toInt()) }) { content() }
        Canvas(Modifier.fillMaxWidth().height(80.dp)) {
            if (state.offset > 4f) {
                val p = (state.offset / threshold).coerceIn(0f, 1f)
                rotate(p * 360f) {
                    drawArc(
                        c.primary, 0f, 285f, false,
                        style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round),
                        topLeft = Offset((size.width - 28.dp.toPx()) / 2, 16.dp.toPx()),
                        size = Size(28.dp.toPx(), 28.dp.toPx()),
                    )
                }
            }
        }
    }
}
