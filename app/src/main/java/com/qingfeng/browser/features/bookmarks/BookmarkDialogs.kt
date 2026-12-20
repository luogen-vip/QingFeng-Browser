package com.qingfeng.browser.features.bookmarks

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.L
import com.qingfeng.browser.ui.*
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 新建 / 编辑书签（网址 + 标题） */
@Composable
fun BookmarkEditDialog(initial: Bookmark?, parentId: Int, presetUrl: String = "", onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(initial?.title ?: "") }
    var url by remember { mutableStateOf(initial?.url ?: presetUrl) }
    val editing = initial != null
    QDialog(
        onDismiss = onDismiss,
        title = if (editing) L("编辑书签") else L("新建书签"),
        buttons = {
            QButton(L("取消"), onDismiss, Modifier.weight(1f), style = BtnStyle.Outline)
            QButton(
                L("保存"),
                {
                    val u = url.trim()
                    val finalUrl = if (u.contains("://") || u.startsWith("about:")) u else "https://$u"
                    if (editing) Bookmarks.update(initial!!.id, title, finalUrl) else Bookmarks.addIn(parentId, title, finalUrl)
                    onDismiss()
                },
                Modifier.weight(1f), style = BtnStyle.Primary, enabled = url.isNotBlank(),
            )
        },
    ) {
        QText(L("标题"), color = colors().sub, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        QTextField(title, { title = it }, placeholder = L("网页标题"), singleLine = true)
        Spacer(Modifier.height(12.dp))
        QText(L("网址"), color = colors().sub, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        QTextField(url, { url = it }, placeholder = L("https://"), keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri, singleLine = true)
    }
}

/** 选择目标文件夹：树形缩进列表，可新建文件夹。 */
@Composable
fun FolderPickerDialog(
    title: String,
    exclude: Set<Int>,
    selected: Int?,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var folders by remember { mutableStateOf<List<Bookmark>>(emptyList()) }
    var depthById by remember { mutableStateOf<Map<Int, Int>>(emptyMap()) }
    var showNew by remember { mutableStateOf(false) }
    LaunchedEffect(Bookmarks.changed.value) {
        val (list, depths) = withContext(Dispatchers.IO) {
            val all = Bookmarks.folders()
            val byParent = all.groupBy { it.parentId }
            val out = ArrayList<Bookmark>()
            val depths = HashMap<Int, Int>()
            fun walk(pid: Int, d: Int) {
                for (f in byParent[pid].orEmpty()) {
                    if (f.id in exclude) continue
                    out.add(f); depths[f.id] = d
                    walk(f.id, d + 1)
                }
            }
            walk(0, 0)
            out to depths
        }
        folders = list
        depthById = depths
    }
    QDialog(
        onDismiss = onDismiss,
        title = title,
        buttons = {
            QButton(L("新建文件夹"), { showNew = true }, Modifier.weight(1f), style = BtnStyle.Outline, icon = "folder_plus")
            QButton(L("取消"), onDismiss, Modifier.weight(1f), style = BtnStyle.Primary)
        },
    ) {
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            PickRow(L("书签"), 0, selected == 0, 0) { onPick(0); onDismiss() }
            for (f in folders) {
                PickRow(f.title, f.id, selected == f.id, depthById[f.id] ?: 0) { onPick(f.id); onDismiss() }
            }
        }
    }
    if (showNew) {
        InputDialog(
            title = L("新建文件夹"),
            initial = "",
            placeholder = L("文件夹名称"),
            onConfirm = {
                val id = Bookmarks.addFolder(selected ?: 0, it)
                showNew = false
                onPick(id.toInt()); onDismiss()
            },
            onDismiss = { showNew = false },
        )
    }
}

@Composable
private fun PickRow(label: String, id: Int, selected: Boolean, depth: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().tap { onClick() }.padding(start = (12 + depth * 18).dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon("folder", tint = colors().primary, size = 20.dp)
        Spacer(Modifier.width(10.dp))
        QText(label, Modifier.weight(1f), fontSize = 15.sp, fontWeight = if (selected) FontWeight.SemiBold else null, maxLines = 1)
        QRadio(selected, null)
    }
}
