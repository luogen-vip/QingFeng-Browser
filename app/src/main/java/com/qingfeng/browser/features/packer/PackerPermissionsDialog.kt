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
    // 必须使用 Compose 可观察状态：原来的 MutableSet 改了集合也不会触发重组，
    // 界面会一直显示旧勾选，表现就是所有权限都“点不动”。
    var local by remember { mutableStateOf(selected.toSet()) }
    fun toggle(name: String, on: Boolean? = null) {
        val checked = on ?: (name !in local)
        local = if (checked) local + name else local - name
    }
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
                        ).tap {
                            val on = !allOn
                            local = if (on) local + defs.map { it.name } else local - defs.map { it.name }.toSet()
                        }.padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        QText(group, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
                        // 分类标题不是权限项，不放复选框；用文字明确表达“全选/取消全选”，
                        // 避免出现一个看起来能勾、实际点不动的空框。
                        QText(
                            if (allOn) L("取消全选") else L("全选"),
                            color = c.primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(RoundedCornerShape(50))
                                .background(c.primary.copy(alpha = 0.10f))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .tap {
                                    val on = !allOn
                                    local = if (on) local + defs.map { it.name } else local - defs.map { it.name }.toSet()
                                },
                        )
                    }
                    Divider()
                }
                items(defs, key = { it.name }) { p ->
                    Row(
                        // 整行和右侧复选框都能切换；复选框自己带回调，不再依赖父 Row 的点击。
                        Modifier.fillMaxWidth().tap { toggle(p.name) }
                            .padding(horizontal = 4.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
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
                        QCheck(p.name in local, { toggle(p.name, it) })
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
