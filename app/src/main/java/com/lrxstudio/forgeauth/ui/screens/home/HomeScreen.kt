package com.lrxstudio.forgeauth.ui.screens.home

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.lrxstudio.forgeauth.R
import com.lrxstudio.forgeauth.core.OtpAccount
import com.lrxstudio.forgeauth.core.OtpType
import com.lrxstudio.forgeauth.core.VaultGroup
import com.lrxstudio.forgeauth.ui.nav.Routes
import com.lrxstudio.forgeauth.ui.state.ForgeViewModel
import com.lrxstudio.forgeauth.ui.state.UiEvent
import com.lrxstudio.forgeauth.ui.theme.ForgeButton
import com.lrxstudio.forgeauth.ui.theme.ForgeButtonVariant
import com.lrxstudio.forgeauth.ui.theme.ForgeCheckbox
import com.lrxstudio.forgeauth.ui.theme.ForgeDimens
import com.lrxstudio.forgeauth.ui.theme.ForgeEmptyState
import com.lrxstudio.forgeauth.ui.theme.ForgeFab
import com.lrxstudio.forgeauth.ui.theme.ForgeIconButton
import com.lrxstudio.forgeauth.ui.theme.ForgePressable
import com.lrxstudio.forgeauth.ui.theme.ForgeSkeletonRow
import com.lrxstudio.forgeauth.ui.theme.ForgeSpacing
import com.lrxstudio.forgeauth.ui.theme.ForgeTag
import com.lrxstudio.forgeauth.ui.theme.ForgeTextField
import com.lrxstudio.forgeauth.ui.theme.ForgeType
import com.lrxstudio.forgeauth.ui.theme.LumenSkin
import com.lrxstudio.forgeauth.ui.theme.forgeCardShape
import com.lrxstudio.forgeauth.ui.theme.forgeColors
import com.lrxstudio.forgeauth.ui.theme.forgeMotion

/**
 * 主屏（真库/伪装库同构复用，D-18 无露馅提示；D-13/D-14/D-16）。
 * 原型 #scr-home/#scr-decoy：顶栏 56 · 搜索 48 · 组头 48 · 行 64 · FAB 56 · 环 20/2 · 码 32 等宽。
 */
@Composable
fun HomeScreen(vm: ForgeViewModel, nav: NavHostController) {
    val cs = forgeColors
    val ctx = LocalContext.current
    val home by vm.home.collectAsState()
    val security by vm.security.collectAsState()
    val session by vm.session.collectAsState()
    val epoch by vm.epochSec.collectAsState()

    var fabMenu by remember { mutableStateOf(false) }
    var copyToast by remember { mutableStateOf<String?>(null) }
    var groupSheetFor by remember { mutableStateOf<Set<String>?>(null) }
    // 批量导出 SAF（§5：ACTION_CREATE_DOCUMENT，无存储权限；声明序：copyToast 在前）
    val createDoc = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) vm.pendingExport?.let { bytes ->
            runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } }
                .onSuccess { copyToast = ctx.getString(R.string.backup_done) }
                .onFailure { copyToast = ctx.getString(R.string.backup_failed) }
        }
        vm.pendingExport = null
    }

    // toast 事件流（复制成功等）
    LaunchedEffect(Unit) {
        vm.events.collect { e ->
            when (e) {
                UiEvent.Copied -> copyToast = ctx.getString(R.string.home_toast_copied)
                is UiEvent.Message -> copyToast = e.text
            }
        }
    }
    LaunchedEffect(copyToast) {
        if (copyToast != null) { delay(1800); copyToast = null }
    }

    Box(Modifier.fillMaxSize().background(cs.background)) {
        Column(Modifier.fillMaxSize()) {
            // 顶栏 56：标题+计数 · 🗑 回收站 · ⚙ 设置（decoyMode 参数 → C-01 精简）
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(ForgeDimens.appBarH)
                    .padding(horizontal = ForgeSpacing.sp3),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.app_name),
                    fontSize = ForgeType.fs20,
                    fontWeight = FontWeight.Bold,
                    color = cs.text1,
                )
                Text(
                    stringResource(R.string.home_account_count, home.accounts.size),
                    fontSize = ForgeType.fs12,
                    color = cs.text3,
                    modifier = Modifier.padding(start = ForgeSpacing.sp2),
                )
                Spacer(Modifier.weight(1f))
                // C-01：精简视图（伪装库内）隐藏回收站入口
                if (!session.decoyMode) {
                    ForgeIconButton(onClick = { nav.navigate(Routes.RECYCLE) }, glyph = "🗑")
                }
                ForgeIconButton(
                    onClick = { nav.navigate(Routes.settings(session.decoyMode)) },
                    glyph = "⚙",
                )
            }

            when {
                home.loading -> Column(Modifier.padding(top = ForgeSpacing.sp2)) {
                    repeat(4) {
                        ForgeSkeletonRow(Modifier.padding(horizontal = ForgeSpacing.sp3, vertical = ForgeSpacing.sp1))
                    }
                }
                home.accounts.isEmpty() && home.query.isEmpty() -> ForgeEmptyState(
                    title = stringResource(R.string.home_empty_title),
                    desc = stringResource(R.string.home_empty_desc),
                    actionLabel = stringResource(R.string.home_empty_action),
                    onAction = { nav.navigate(Routes.add(tab = "manual")) },
                    modifier = Modifier.padding(top = ForgeSpacing.sp6),
                )
                else -> {
                    // 搜索栏 48
                    ForgeTextField(
                        value = home.query,
                        onValueChange = vm::setQuery,
                        placeholder = stringResource(R.string.home_search_ph),
                        singleLine = true,
                        modifier = Modifier.padding(
                            start = ForgeSpacing.sp3,
                            end = ForgeSpacing.sp3,
                            bottom = ForgeSpacing.sp2,
                        ),
                    )
                    AccountList(
                        vm = vm,
                        accounts = home.accounts.filter {
                            home.query.isBlank() ||
                                it.label.contains(home.query, true) ||
                                it.issuer.contains(home.query, true)
                        },
                        groups = home.groups,
                        security = security,
                        epoch = epoch,
                        revealed = home.revealed,
                        selected = home.selected,
                        unlocked = home.unlockedIds,
                        collapsed = home.collapsed,
                        onRowTap = { a ->
                            when (vm.onRowTap(a)) {
                                ForgeViewModel.RowTapResult.NeedAccountUnlock ->
                                    copyToast = ctx.getString(R.string.home_need_unlock)
                                else -> Unit
                            }
                        },
                        onRowLong = { id -> vm.toggleSelect(id) },
                        onHotpPlus = { vm.hotpAdvance(it) },
                        onToggleCollapse = { vm.toggleCollapse(it) },
                    )
                }
            }
        }

        // 多选条（长按行进入；删除/移组/加锁/导出，spec D-13 + §5 二次确认由对话框把关）
        AnimatedVisibility(visible = home.selectionMode, modifier = Modifier.align(Alignment.TopCenter)) {
            SelectionBar(
                count = home.selected.size,
                showEdit = home.selected.size == 1 && !session.decoyMode,
                onExit = vm::exitSelection,
                onDelete = { vm.softDelete(home.selected) },
                onMove = { groupSheetFor = home.selected },
                onLock = { vm.setAccountLock(home.selected, true) },
                onExport = {
                    vm.exportSelected(home.selected) { bytes ->
                        vm.pendingExport = bytes
                        createDoc.launch("forgeauth-selected-uris.txt")
                    }
                },
                onEdit = { nav.navigate(Routes.add(editId = home.selected.first())) },
            )
        }

        // FAB 56：点=扫码（Add scan tab），长按=手输/导入次级菜单（原型 #fabmenu）
        ForgeFab(
            onClick = { nav.navigate(Routes.add(tab = "scan")); fabMenu = false },
            onLongClick = { fabMenu = !fabMenu },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = ForgeSpacing.sp4, bottom = ForgeSpacing.sp6),
        )
        AnimatedVisibility(
            visible = fabMenu,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = ForgeSpacing.sp4, bottom = 96.dp),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2),
                horizontalAlignment = Alignment.End,
            ) {
                FabMenuItem(stringResource(R.string.add_manual), "✍️") {
                    fabMenu = false
                    nav.navigate(Routes.add(tab = "manual"))
                }
                FabMenuItem(stringResource(R.string.home_import_backup), "📥") {
                    fabMenu = false
                    nav.navigate(Routes.add(tab = "import"))
                }
            }
        }

        // toast（原型 #toast：bottom 120，1.8s）
        copyToast?.let { msg ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 120.dp)
                    .clip(forgeCardShape())
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(horizontal = ForgeSpacing.sp3, vertical = ForgeSpacing.sp2),
            ) {
                Text(msg, fontSize = ForgeType.fs12, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    // 移组弹层（D-13 分组）
    MoveGroupSheet(
        visible = groupSheetFor != null,
        groups = home.groups,
        onDismiss = { groupSheetFor = null },
        onPick = { gid -> groupSheetFor?.let { vm.moveGroup(it, gid) }; groupSheetFor = null },
        onCreate = { name -> vm.createGroup(name); groupSheetFor = null },
    )
}

// ────────────────────── 列表与分组 ──────────────────────

@Composable
private fun AccountList(
    vm: ForgeViewModel,
    accounts: List<OtpAccount>,
    groups: List<VaultGroup>,
    security: com.lrxstudio.forgeauth.ui.state.SecuritySettings,
    epoch: Long,
    revealed: Set<String>,
    selected: Set<String>,
    unlocked: Set<String>,
    collapsed: Set<String>,
    onRowTap: (OtpAccount) -> Unit,
    onRowLong: (String) -> Unit,
    onHotpPlus: (String) -> Unit,
    onToggleCollapse: (String) -> Unit,
) {
    if (accounts.isEmpty()) {
        // 搜索无匹配（非空状态，原型 render() 行为）
        Text(
            stringResource(R.string.home_no_match),
            fontSize = ForgeType.fs12,
            color = forgeColors.text3,
            modifier = Modifier.padding(ForgeSpacing.sp4),
        )
        return
    }
    // 分组表头：按 group.order；置顶账户组恒最前；未分组置底（spec D-13）
    val groupOrder = groups.sortedBy { it.order }
    val byGroup = accounts.groupBy { a -> a.groupId }
    val groupedIds = groupOrder.map { it.id }.toSet()
    val headers: List<Pair<VaultGroup, List<OtpAccount>>> =
        groupOrder
            .mapNotNull { g -> byGroup[g.id]?.let { g to sortWithin(g, it) } }
            .sortedWith(compareByDescending<Pair<VaultGroup, List<OtpAccount>>> { g -> g.second.any { it.pinned } }
                .thenBy { g -> g.first.order }) +
        (accounts.filter { it.groupId.isEmpty() || it.groupId !in groupedIds }
            .takeIf { it.isNotEmpty() }
            ?.let { listOf(VaultGroup("", "", 999) to it.sortedWith(
                compareByDescending<OtpAccount> { a -> a.pinned }.thenBy { a -> a.sortOrder },
            )) }
            ?: emptyList())

    LazyColumn(Modifier.fillMaxSize()) {
        headers.forEach { (group, items) ->
            val gid = group.id
            val isCollapsed = gid.isNotEmpty() && gid in collapsed
            item(key = "h_${gid.ifEmpty { "ung" }}") {
                GroupHeader(
                    name = if (gid.isEmpty()) stringResource(R.string.home_group_ungrouped) else group.name,
                    count = items.size,
                    collapsed = isCollapsed,
                    onToggle = { if (gid.isNotEmpty()) onToggleCollapse(gid) },
                )
            }
            if (!isCollapsed) {
                items(items, key = { it.id }) { acc ->
                    AccountRow(
                        vm = vm,
                        account = acc,
                        security = security,
                        epoch = epoch,
                        revealed = acc.id in revealed,
                        selected = acc.id in selected,
                        sessionUnlocked = acc.id in unlocked,
                        onTap = { onRowTap(acc) },
                        onLong = { onRowLong(acc.id) },
                        onHotp = { onHotpPlus(acc.id) },
                    )
                }
            }
        }
    }
}

/** 组内排序：置顶最前 + sortOrder（D-13） */
private fun sortWithin(g: VaultGroup, list: List<OtpAccount>): List<OtpAccount> =
    list.sortedWith(compareByDescending<OtpAccount> { it.pinned }.thenBy { it.sortOrder })

/** 组头 48px：▾/▸ caret（44 热区）+ 名称 14 粗 + 计数 accent 等宽 */
@Composable
private fun GroupHeader(name: String, count: Int, collapsed: Boolean, onToggle: () -> Unit) {
    val cs = forgeColors
    Row(
        Modifier
            .fillMaxWidth()
            .height(ForgeDimens.groupHeaderH)
            .padding(horizontal = ForgeSpacing.sp1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(ForgeDimens.touchMin)
                .clip(CircleShape)
                .clickable(onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (collapsed) "▸" else "▾",
                fontSize = ForgeType.fs14,
                color = cs.text3,
            )
        }
        Text(
            name,
            fontSize = ForgeType.fs14,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.4.sp,
            color = cs.text2,
        )
        Text(
            " $count",
            fontSize = ForgeType.fs12,
            fontFamily = FontFamily.Monospace,
            color = cs.accent,
        )
    }
}

/** FAB 次级菜单项（≥44 高，原型 .fabmenu button） */
@Composable
private fun FabMenuItem(text: String, glyph: String, onClick: () -> Unit) {
    val cs = forgeColors
    ForgePressable(
        Modifier
            .height(ForgeDimens.touchMin)
            .width(180.dp)
            .clip(forgeCardShape())
            .background(cs.card)
            .border(1.dp, cs.outline, forgeCardShape()),
        onClick = onClick,
    ) { _ ->
        Row(Modifier.fillMaxSize().padding(horizontal = ForgeSpacing.sp3), verticalAlignment = Alignment.CenterVertically) {
            Text(glyph, fontSize = 16.sp)
            Spacer(Modifier.width(ForgeSpacing.sp2))
            Text(text, fontSize = ForgeType.fs14, color = cs.text1)
        }
    }
}

/** 多选条（原型 .selbar：44 按钮行，计数 accent 14 粗） */
@Composable
private fun SelectionBar(
    count: Int,
    showEdit: Boolean,
    onExit: () -> Unit,
    onDelete: () -> Unit,
    onMove: () -> Unit,
    onLock: () -> Unit,
    onExport: () -> Unit,
    onEdit: () -> Unit,
) {
    val cs = forgeColors
    var confirmDelete by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .height(ForgeDimens.rowH - 20.dp)
            .background(cs.card)
            .border(1.dp, cs.outline.copy(alpha = 0.5f), RoundedCornerShape(0.dp))
            .padding(horizontal = ForgeSpacing.sp2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ForgeIconButton(onClick = onExit, glyph = "✕")
        Text(
            stringResource(R.string.home_selected_count, count),
            fontSize = ForgeType.fs14,
            fontWeight = FontWeight.Bold,
            color = cs.accent,
            modifier = Modifier.weight(1f),
        )
        if (showEdit) {
            SelAction(stringResource(R.string.home_sel_edit)) { onEdit() }
        }
        SelAction(stringResource(R.string.home_sel_lock)) { onLock() }
        SelAction(stringResource(R.string.home_sel_move)) { onMove() }
        SelAction(stringResource(R.string.home_sel_export)) { onExport() }
        SelAction(stringResource(R.string.home_sel_delete), danger = true) { confirmDelete = true }
    }
    // §5：批量破坏性操作二次确认
    com.lrxstudio.forgeauth.ui.theme.ForgeDialog(
        visible = confirmDelete,
        onDismiss = { confirmDelete = false },
        title = stringResource(R.string.home_sel_delete),
        text = stringResource(R.string.home_delete_confirm_desc, count),
        confirmLabel = stringResource(R.string.home_sel_delete),
        danger = true,
        onConfirm = { confirmDelete = false; onDelete() },
    )
}

@Composable
private fun SelAction(text: String, danger: Boolean = false, onClick: () -> Unit) {
    Text(
        text,
        fontSize = ForgeType.fs12,
        fontWeight = FontWeight.SemiBold,
        color = if (danger) forgeColors.error else forgeColors.primary,
        modifier = Modifier
            .height(ForgeDimens.touchMin)
            .clip(forgeCardShape())
            .clickable(onClick = onClick)
            .padding(horizontal = ForgeSpacing.sp2),
        maxLines = 1,
    )
}

/** 移组弹层 */
@Composable
private fun MoveGroupSheet(
    visible: Boolean,
    groups: List<VaultGroup>,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
    onCreate: (String) -> Unit,
) {
    var newGroup by remember { mutableStateOf("") }
    val cs = forgeColors
    com.lrxstudio.forgeauth.ui.theme.ForgeBottomSheet(visible = visible, onDismiss = onDismiss) {
        com.lrxstudio.forgeauth.ui.theme.ForgeSheetTitle(stringResource(R.string.home_move_group_title))
        groups.forEach { g ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(ForgeDimens.touchMin)
                    .clickable { onPick(g.id) }
                    .padding(horizontal = ForgeSpacing.sp2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(g.name, fontSize = ForgeType.fs16, color = cs.text1)
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = ForgeSpacing.sp2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ForgeTextField(
                value = newGroup,
                onValueChange = { newGroup = it },
                placeholder = stringResource(R.string.home_new_group_ph),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(ForgeSpacing.sp2))
            ForgeButton(
                text = stringResource(R.string.home_new_group_add),
                onClick = { if (newGroup.isNotBlank()) onCreate(newGroup.trim()) },
                variant = ForgeButtonVariant.GHOST,
            )
        }
    }
}

private suspend fun delay(ms: Long) = kotlinx.coroutines.delay(ms)
