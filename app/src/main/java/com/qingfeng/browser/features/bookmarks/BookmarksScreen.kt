package com.qingfeng.browser.features.bookmarks

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.core.*
import com.qingfeng.browser.features.profile.ModulePage
import com.qingfeng.browser.ui.*
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object BookmarksModule {
    fun init(ctx: Context) {
        Router.register("bookmarks") { args -> BookmarksScreen(args) }
    }
}

private class BookmarkUiState {
    var folderId by mutableIntStateOf(0)
    var items by mutableStateOf<List<Bookmark>>(emptyList())
    var path by mutableStateOf<List<Bookmark>>(emptyList())
    var query by mutableStateOf("")
    var searching by mutableStateOf(false)
    var editing by mutableStateOf(false)
    var loading by mutableStateOf(true)
    var addDialog by mutableStateOf(false)
    var editTarget by mutableStateOf<Bookmark?>(null)
    var moveTarget by mutableStateOf<Bookmark?>(null)
    var newFolder by mutableStateOf(false)
    var renameTarget by mutableStateOf<Bookmark?>(null)
    var deleteTarget by mutableStateOf<Bookmark?>(null)
    var menuFor by mutableStateOf<Bookmark?>(null)
    var toolsMenu by mutableStateOf(false)
    var folderNames by mutableStateOf<Map<Int, String>>(emptyMap())
}

private fun openUrl(url: String, newTab: Boolean = false) {
    if (url.isBlank()) return
    Tabs.openUrl(url, newTab = newTab)
    Router.clear()
}

@Composable
fun BookmarksScreen(args: Map<String, String>) {
    val ctx = LocalContext.current
    val st = remember { BookmarkUiState() }
    val version by Bookmarks.changed.collectAsState()

    LaunchedEffect(version, st.folderId, st.query) {
        st.loading = true
        val q = st.query.trim()
        val result = withContext(Dispatchers.IO) {
            if (q.isNotEmpty()) Triple(Bookmarks.search(q), emptyList<Bookmark>(), false)
            else Triple(Bookmarks.list(st.folderId), Bookmarks.path(st.folderId), true)
        }
        st.items = result.first
        st.path = result.second
        st.folderNames = Bookmarks.folders().associate { it.id to it.title }
        st.loading = false
    }

    // 从浏览器“添加书签”进入：带上 url 参数时直接弹出新建窗口
    var pendingUrl by remember(args["url"]) { mutableStateOf(args["url"] ?: "") }
    LaunchedEffect(pendingUrl) {
        if (pendingUrl.isNotBlank()) {
            val exists = withContext(Dispatchers.IO) { Bookmarks.isBookmarked(pendingUrl) }
            if (exists) {
                Toasts.show(L("这个网页已在书签中"))
                st.query = pendingUrl
                st.searching = true
            } else {
                st.addDialog = true
            }
            pendingUrl = ""
        }
    }

    val back: () -> Unit = {
        if (st.searching) { st.searching = false; st.query = "" }
        else if (st.editing) st.editing = false
        else if (st.folderId != 0) st.folderId = Bookmarks.get(st.folderId)?.parentId ?: 0
        else Router.pop()
    }

    ModulePage(
        title = if (st.searching) "" else L("书签"),
        onBack = back,
        underBar = if (st.searching) ({
            Row(
                Modifier.fillMaxWidth().background(colors().bar).padding(start = 12.dp, end = 4.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QTextField(
                    st.query, { st.query = it }, Modifier.weight(1f), placeholder = L("搜索书签"),
                    leadingIcon = "search", onDone = { },
                    trailing = if (st.query.isNotEmpty()) ({ QIconButton("clear", { st.query = "" }, size = 32.dp, iconSize = 16.dp) }) else null,
                )
                QIconButton("close", { st.searching = false; st.query = "" }, size = 36.dp, iconSize = 20.dp)
            }
        }) else if (!st.editing) ({
            Row(
                Modifier.fillMaxWidth().background(colors().bar).horizontalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Crumb(L("全部书签"), st.folderId == 0) { st.folderId = 0 }
                for (p in st.path) {
                    Icon("chevron_right", tint = colors().sub, size = 14.dp)
                    Crumb(p.title, p.id == st.folderId) { st.folderId = p.id }
                }
            }
        }) else ({
            QText(
                L("点击条目可编辑，使用右侧按钮调整顺序或删除。"),
                color = colors().sub, fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth().background(colors().bar).padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }),
        actions = {
            if (st.searching || st.editing) {
                QIconButton("close", back, size = 36.dp, iconSize = 20.dp)
            } else {
                QIconButton("search", { st.searching = true })
                QIconButton("plus", { st.addDialog = true })
                QIconButton("edit", { st.editing = true })
                QIconButton("more", { st.toolsMenu = true })
            }
        },
    ) {
        if (!st.loading && st.items.isEmpty()) {
            item {
                EmptyView(
                    if (st.query.isNotBlank()) L("没有找到匹配的书签")
                    else if (st.folderId == 0) L("还没有书签")
                    else L("这个文件夹是空的"),
                    icon = if (st.query.isNotBlank()) "search" else "bookmark",
                )
            }
        }
        if (st.query.isBlank()) {
            val folders = st.items.filter { it.isFolder == 1 }
            val links = st.items.filter { it.isFolder == 0 }
            if (folders.isNotEmpty()) {
                item { SectionLabel(L("文件夹"), folders.size) }
                item {
                    Card(Modifier.padding(horizontal = 12.dp)) {
                        folders.forEachIndexed { i, b ->
                            BookmarkRow(b, st.editing, onClick = { st.folderId = b.id }, onMore = { st.menuFor = b }, canUp = i > 0, canDown = i < folders.lastIndex,
                                onMove = { Bookmarks.moveBy(b.id, it) }, onDelete = { st.deleteTarget = b })
                            if (i < folders.lastIndex) Divider(indent = 54.dp)
                        }
                    }
                }
            }
            if (links.isNotEmpty()) {
                item { SectionLabel(L("书签"), links.size) }
                item {
                    Card(Modifier.padding(horizontal = 12.dp)) {
                        links.forEachIndexed { i, b ->
                            BookmarkRow(b, st.editing, onClick = { if (st.editing) st.editTarget = b else openUrl(b.url) }, onMore = { st.menuFor = b }, canUp = i > 0, canDown = i < links.lastIndex,
                                onMove = { Bookmarks.moveBy(b.id, it) }, onDelete = { st.deleteTarget = b })
                            if (i < links.lastIndex) Divider(indent = 54.dp)
                        }
                    }
                }
            }
        } else {
            item {
                Card(Modifier.padding(horizontal = 12.dp)) {
                    st.items.forEachIndexed { i, b ->
                        val parent = if (b.parentId == 0) L("全部书签") else st.folderNames[b.parentId] ?: L("全部书签")
                        Column {
                            BookmarkRow(b, false, onClick = { openUrl(b.url) }, onMore = { st.menuFor = b }, canUp = false, canDown = false, onMove = {}, onDelete = {}, sub = parent)
                            if (i < st.items.lastIndex) Divider(indent = 54.dp)
                        }
                    }
                }
            }
        }
        if (st.loading) item { Box(Modifier.fillMaxWidth().padding(30.dp), contentAlignment = Alignment.Center) { Loading() } }
        item { Spacer(Modifier.height(30.dp)) }
    }

    val transfer = rememberBookmarkTransfer()
    Dialogs(ctx, st, transfer)
}

@Composable
private fun SectionLabel(text: String, n: Int) {
    Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        QText(text, color = colors().sub, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.width(6.dp))
        QText(n.toString(), color = colors().sub, fontSize = 12.sp)
    }
}

@Composable
private fun Crumb(label: String, current: Boolean, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(50)).then(if (current) Modifier.background(colors().chip) else Modifier).tap { onClick() }.padding(horizontal = 10.dp, vertical = 5.dp)) {
        QText(label, color = if (current) colors().primary else colors().text, fontSize = 13.sp, fontWeight = if (current) FontWeight.SemiBold else null, maxLines = 1)
    }
}

@Composable
private fun BookmarkRow(
    b: Bookmark,
    editing: Boolean,
    onClick: () -> Unit,
    onMore: () -> Unit,
    canUp: Boolean,
    canDown: Boolean,
    onMove: (Int) -> Unit,
    onDelete: () -> Unit,
    sub: String? = null,
) {
    Row(
        Modifier.fillMaxWidth().tap { onClick() }.heightIn(min = 54.dp).padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(if (b.isFolder == 1) colors().primary.copy(alpha = 0.12f) else colors().field),
            contentAlignment = Alignment.Center,
        ) {
            if (b.isFolder == 1) Icon("folder", tint = colors().primary, size = 20.dp) else com.qingfeng.browser.browser.SiteIcon(b.url, 20.dp, radius = 5.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            QText(b.title, fontSize = 15.sp, maxLines = 1)
            if (b.isFolder == 0) {
                Spacer(Modifier.height(2.dp))
                QText(sub ?: b.url, color = colors().sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (editing) {
            QIconButton("arrow_up", { onMove(-1) }, size = 34.dp, iconSize = 18.dp, enabled = canUp)
            QIconButton("arrow_down", { onMove(1) }, size = 34.dp, iconSize = 18.dp, enabled = canDown)
            QIconButton("trash", onDelete, size = 34.dp, iconSize = 18.dp, tint = colors().danger)
        } else {
            QIconButton("more", onMore, size = 36.dp, iconSize = 18.dp)
        }
    }
}

@Composable
private fun ToolsMenu(st: BookmarkUiState, transfer: BookmarkTransfer) {
    ListMenu(
        onDismiss = { st.toolsMenu = false },
        items = listOf(
            MenuEntry("plus", L("新建书签"), { st.addDialog = true }),
            MenuEntry("folder_plus", L("新建文件夹"), { st.newFolder = true }),
            MenuEntry("import", L("导入书签"), transfer.importFromFile),
            MenuEntry("export", L("导出书签"), transfer.exportToFile),
        ),
    )
}

@Composable
private fun Dialogs(ctx: Context, st: BookmarkUiState, transfer: BookmarkTransfer) {
    if (st.toolsMenu) ToolsMenu(st, transfer)
    if (st.addDialog) BookmarkEditDialog(null, st.folderId, onDismiss = { st.addDialog = false })
    st.editTarget?.let { b -> BookmarkEditDialog(b, st.folderId, onDismiss = { st.editTarget = null }) }
    if (st.newFolder) {
        InputDialog(
            title = L("新建文件夹"), initial = "", placeholder = L("文件夹名称"),
            onConfirm = { Bookmarks.addFolder(st.folderId, it); st.newFolder = false; Toasts.show(L("已创建")) },
            onDismiss = { st.newFolder = false },
        )
    }
    st.renameTarget?.let { b ->
        InputDialog(
            title = L("重命名"), initial = b.title, placeholder = L("名称"),
            onConfirm = { Bookmarks.rename(b.id, it); st.renameTarget = null },
            onDismiss = { st.renameTarget = null },
        )
    }
    st.moveTarget?.let { b ->
        FolderPickerDialog(
            title = L("移动到"), exclude = if (b.isFolder == 1) Bookmarks.descendantFolders(b.id) else emptySet(),
            selected = b.parentId,
            onPick = { Bookmarks.moveTo(b.id, it); Toasts.show(L("已移动")) },
            onDismiss = { st.moveTarget = null },
        )
    }
    st.deleteTarget?.let { b ->
        val isFolder = b.isFolder == 1
        ConfirmDialog(
            title = if (isFolder) L("删除文件夹") else L("删除书签"),
            message = if (isFolder) L("文件夹“%s”将被删除，其中的书签和子文件夹会移动到上一级。").format(b.title)
            else L("确定删除书签“%s”吗？").format(b.title),
            confirmText = L("删除"), danger = true,
            onConfirm = { Bookmarks.delete(b.id); st.deleteTarget = null; Toasts.show(L("已删除")) },
            onDismiss = { st.deleteTarget = null },
        )
    }
    st.menuFor?.let { b ->
        val isFolder = b.isFolder == 1
        ListMenu(
            title = b.title,
            onDismiss = { st.menuFor = null },
            items = if (isFolder) listOf(
                MenuEntry("rename", L("重命名"), { st.renameTarget = b }),
                MenuEntry("folder", L("移动到"), { st.moveTarget = b }),
                MenuEntry("plus", L("在此文件夹中新建书签"), {
                    // 在目标文件夹内新建：切换目录后弹出新建窗口
                    st.folderId = b.id
                    st.addDialog = true
                }),
                MenuEntry("trash", L("删除"), { st.deleteTarget = b }, danger = true),
            ) else listOf(
                MenuEntry("open_in_new", L("在新标签页打开"), { openUrl(b.url, true) }),
                MenuEntry("edit", L("编辑"), { st.editTarget = b }),
                MenuEntry("folder", L("移动到"), { st.moveTarget = b }),
                MenuEntry("copy", L("复制链接"), { copyToClipboard(ctx, b.url) }),
                MenuEntry("trash", L("删除"), { st.deleteTarget = b }, danger = true),
            ),
        )
    }
}
