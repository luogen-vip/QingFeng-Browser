package com.qingfeng.browser.features.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.L
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.Segmented
import com.qingfeng.browser.ui.SettingRow
import com.qingfeng.browser.ui.theme.colors

/** 行内分段选择 */
@Composable
fun SegRow(
    title: String,
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
) {
    val c = colors()
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            QText(title, fontSize = 15.sp, maxLines = 2)
            if (!summary.isNullOrEmpty()) {
                Spacer(Modifier.height(3.dp))
                QText(summary, color = c.sub, fontSize = 12.sp, maxLines = 3)
            }
        }
        Spacer(Modifier.width(12.dp))
        androidx.compose.foundation.layout.Box(Modifier.width(168.dp)) {
            Segmented(options, selected, { if (enabled) onSelect(it) })
        }
    }
}
