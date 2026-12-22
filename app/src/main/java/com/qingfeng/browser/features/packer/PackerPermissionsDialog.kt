package com.qingfeng.browser.features.packer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.L
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QCheck
import com.qingfeng.browser.ui.QDialog
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.tap
import com.qingfeng.browser.ui.theme.colors

@Composable
fun PackerPermissionsDialog(
    selected: List<String>,
    onDismiss: () -> Unit,
    onApply: (List<String>) -> Unit,
) {
    val local = remember { selected.toMutableSet() }
    val c = colors()
    QDialog(
        onDismiss = onDismiss,
        title = L("选择权限"),
        buttons = {
            QButton(L("取消"), onDismiss, Modifier.weight(1f), style = BtnStyle.Outline)
            QButton(L("应用"), { onApply(local.toList()) }, Modifier.weight(1f), style = BtnStyle.Primary)
        },
    ) {
        QText(
            L("只勾选网页真正需要的权限。敏感权限越多，安装时用户看到的权限列表越长。"),
            color = c.sub, fontSize = 12.sp,
        )
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.fillMaxWidth().height(420.dp)) {
            PackPermissions.groups.forEach { group ->
                val defs = PackPermissions.all.filter { it.group == group }
                val allOn = defs.all { it.name in local }
                item(key = "head-$group") {
                    Row(
                        Modifier.fillMaxWidth().background(
                            Brush.horizontalGradient(listOf(c.primary.copy(alpha = 0.10f), c.primary.copy(alpha = 0.02f)),
                            ),
                            RoundedCornerShape(8.dp),
                        ).padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        QText(group, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
                        QCheck(allOn, { on ->
                            if (on) defs.forEach { local.add(it.name) } else defs.forEach { local.remove(it.name) }
                        })
                    }
                    Divider()
                }
                items(defs, key = { it.name }) { p ->
                    Row(
                        Modifier.fillMaxWidth().tap { if (p.name in local) local.remove(p.name) else local.add(p.name) }
                            .padding(horizontal = 4.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                QText(p.label, fontSize = 14.sp)
                                if (p.dangerous) {
                                    Spacer(Modifier.width(6.dp))
                                    DangerChip(L("敏感"))
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            QText(p.desc, color = c.sub, fontSize = 11.5.sp, maxLines = 2)
                        }
                        QCheck(p.name in local, null)
                    }
                    Divider()
                }
            }
        }
    }
}

@Composable
private fun DangerChip(text: String) {
    val c = colors()
    QText(
        text,
        color = c.danger,
        fontSize = 10.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(c.danger.copy(alpha = 0.10f))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}
