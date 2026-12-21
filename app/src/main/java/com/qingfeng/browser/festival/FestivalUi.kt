package com.qingfeng.browser.festival

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.R
import com.qingfeng.browser.core.SettingsStore
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QDialog
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.theme.colors
import java.io.File

fun FestivalVisual.backgroundRes(): Int = when (this) {
    FestivalVisual.SPRING -> R.drawable.festival_bg_spring
    FestivalVisual.DRAGON -> R.drawable.festival_bg_dragon
    FestivalVisual.MOON -> R.drawable.festival_bg_moon
    FestivalVisual.NATIONAL -> R.drawable.festival_bg_national
    FestivalVisual.NEWYEAR -> R.drawable.festival_bg_newyear
    FestivalVisual.CHRISTMAS -> R.drawable.festival_bg_christmas
    FestivalVisual.AUTUMN -> R.drawable.festival_bg_autumn
    FestivalVisual.DIWALI -> R.drawable.festival_bg_diwali
    FestivalVisual.SAKURA -> R.drawable.festival_bg_sakura
    FestivalVisual.GENERIC -> R.drawable.festival_bg_generic
}

fun FestivalVisual.iconRes(): Int = when (this) {
    FestivalVisual.SPRING -> R.mipmap.festival_icon_spring
    FestivalVisual.DRAGON -> R.mipmap.festival_icon_dragon
    FestivalVisual.MOON -> R.mipmap.festival_icon_moon
    FestivalVisual.NATIONAL -> R.mipmap.festival_icon_national
    FestivalVisual.NEWYEAR -> R.mipmap.festival_icon_newyear
    FestivalVisual.CHRISTMAS -> R.mipmap.festival_icon_christmas
    FestivalVisual.AUTUMN -> R.mipmap.festival_icon_autumn
    FestivalVisual.DIWALI -> R.mipmap.festival_icon_diwali
    FestivalVisual.SAKURA -> R.mipmap.festival_icon_sakura
    FestivalVisual.GENERIC -> R.mipmap.festival_icon_generic
}

/** 首页背景：用户自定义图优先；否则节日当天用节日背景。 */
@Composable
fun FestivalBackdrop(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val settings by SettingsStore.settings.collectAsState()
    val active by FestivalState.active.collectAsState()
    val path = settings.homeBackground
    val custom = remember(path) {
        if (path.isNotBlank() && File(path).exists()) {
            try { BitmapFactory.decodeFile(path)?.asImageBitmap() } catch (_: Exception) { null }
        } else null
    }
    val visual = active?.festival?.visual
    if (custom == null && visual == null) return
    val c = colors()
    Box(modifier.fillMaxSize()) {
        if (custom != null) {
            Image(custom, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else if (visual != null) {
            Image(painterResource(visual.backgroundRes()), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(c.bg.copy(alpha = 0.34f), c.bg.copy(alpha = 0.58f), c.bg.copy(alpha = 0.82f)),
                ),
            ),
        )
    }
}

/** 节日当天打开 App 的祝福弹窗；同一天/同一节日周期只弹一次。 */
@Composable
fun FestivalGreetingHost() {
    val occ by FestivalState.greeting.collectAsState()
    val item = occ ?: return
    val c = colors()
    QDialog(
        onDismiss = { FestivalState.dismissGreeting() },
        title = item.greeting(),
        buttons = {
            QButton(if (com.qingfeng.browser.core.Strings.lang.value == "zh") "收下祝福" else "Thank you", {
                FestivalState.dismissGreeting()
            }, Modifier.fillMaxWidth(), style = BtnStyle.Primary)
        },
    ) {
        Image(
            painterResource(item.festival.visual.backgroundRes()), null,
            Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(14.dp)),
            contentScale = ContentScale.Crop,
        )
        Spacer(Modifier.height(12.dp))
        QText(item.name(), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(6.dp))
        QText(item.festival.note(), color = c.sub, fontSize = 12.sp, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}
