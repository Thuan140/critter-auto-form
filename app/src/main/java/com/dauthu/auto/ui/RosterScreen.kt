package com.dauthu.auto.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dauthu.auto.data.RosterEntry
import com.dauthu.auto.data.RosterStore
import com.dauthu.auto.data.TacticalTrait
import com.dauthu.auto.data.TatariCatalog
import com.dauthu.auto.model.Element
import com.dauthu.auto.model.Role
import com.dauthu.auto.model.TatariFamily
import com.dauthu.auto.ui.components.AppIcons
import com.dauthu.auto.ui.theme.TacticalColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyRosterScreen(
    catalog: TatariCatalog,
    rosterStore: RosterStore
) {
    val families = remember { catalog.allFamilies() }
    val rosterVersion by RosterStore.rosterVersion.collectAsState()
    var roster by remember { mutableStateOf(rosterStore.loadAll(families)) }
    LaunchedEffect(rosterVersion) {
        roster = rosterStore.loadAll(families)
    }

    var selectedElement by remember { mutableStateOf<Element?>(null) }
    var selectedRole by remember { mutableStateOf<Role?>(null) }
    var onlyEnabled by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    var editingFamilyId by remember { mutableStateOf<String?>(null) }
    var showImportDialog by remember { mutableStateOf(false) }
    var confirmAction by remember { mutableStateOf<String?>(null) }
    var importInput by remember { mutableStateOf("") }
    var backupMessage by remember { mutableStateOf<String?>(null) }
    var backupIsError by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    val filteredFamilies = remember(families, selectedElement, selectedRole, onlyEnabled, searchQuery, roster) {
        val q = searchQuery.trim().lowercase()
        val list = families.filter { fam ->
            val entry = roster[fam.familyId]
            val matchEl = selectedElement == null || fam.element == selectedElement
            val matchRole = selectedRole == null || fam.role == selectedRole
            val matchEnabled = !onlyEnabled || entry?.enabled == true
            val matchQuery = q.isEmpty() ||
                fam.name.lowercase().contains(q) ||
                fam.familyId.lowercase().contains(q) ||
                fam.forms.any { it.name.lowercase().contains(q) || it.formId.lowercase().contains(q) }
            matchEl && matchRole && matchEnabled && matchQuery
        }
        list.sortedWith(
            compareByDescending<TatariFamily> { roster[it.familyId]?.enabled == true }
                .thenByDescending { roster[it.familyId]?.priority ?: 2 }
                .thenByDescending { roster[it.familyId]?.tier ?: 1 }
        )
    }

    val enabledCount = roster.values.count { it.enabled }
    val t3PlusCount = roster.values.count { it.enabled && it.tier >= 3 }
    val carryCount = roster.values.count { it.enabled && it.priority == 3 }

    fun saveEntry(entry: RosterEntry) {
        roster = rosterStore.updateEntry(families, entry)
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Compact Summary & Actions Header
        item(span = { GridItemSpan(2) }) {
            Card(
                colors = CardDefaults.cardColors(containerColor = TacticalColors.Surface),
                border = BorderStroke(1.dp, TacticalColors.Border),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        RosterStatBadge(
                            value = "$enabledCount/${families.size}",
                            label = "Đang bật",
                            color = TacticalColors.EmeraldBright,
                            modifier = Modifier.weight(1f)
                        )
                        RosterStatBadge(
                            value = "$t3PlusCount",
                            label = "Bậc T3+",
                            color = TacticalColors.Sky,
                            modifier = Modifier.weight(1f)
                        )
                        RosterStatBadge(
                            value = "$carryCount",
                            label = "Chủ lực ★",
                            color = TacticalColors.Amber,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CompactActionChip(
                            label = "Sao lưu",
                            color = TacticalColors.Sky,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val json = rosterStore.exportJson(families)
                                clipboard.setText(AnnotatedString(json))
                                backupIsError = false
                                backupMessage = "Đã sao chép bản sao lưu Kho (${families.size} con) vào bộ nhớ tạm!"
                            }
                        )
                        CompactActionChip(
                            label = "Khôi phục",
                            color = TacticalColors.EmeraldBright,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                importInput = clipboard.getText()?.text.orEmpty()
                                showImportDialog = true
                            }
                        )
                        CompactActionChip(
                            label = "Bỏ hết",
                            color = TacticalColors.RedSoft,
                            modifier = Modifier.weight(1f),
                            onClick = { confirmAction = "disable_all" }
                        )
                        CompactActionChip(
                            label = "Reset",
                            color = TacticalColors.TextSecondary,
                            modifier = Modifier.weight(1f),
                            onClick = { confirmAction = "reset" }
                        )
                    }

                    backupMessage?.let { msg ->
                        Text(
                            text = msg,
                            fontSize = 12.sp,
                            color = if (backupIsError) TacticalColors.RedSoft else TacticalColors.EmeraldBright
                        )
                    }
                }
            }
        }

        // 2. Search & Element/Role Filter Strip
        item(span = { GridItemSpan(2) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Tìm Tatari (Blitzmane, Frugagon, Rockwu...)", fontSize = 13.sp) },
                    leadingIcon = {
                        Icon(
                            imageVector = AppIcons.Search,
                            contentDescription = null,
                            tint = TacticalColors.TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(
                                    imageVector = AppIcons.Close,
                                    contentDescription = "Xóa tìm kiếm",
                                    tint = TacticalColors.TextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = TacticalColors.Emerald,
                        unfocusedBorderColor = TacticalColors.Border,
                        focusedContainerColor = TacticalColors.Surface,
                        unfocusedContainerColor = TacticalColors.Surface
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                // 2-Row x 7-Column In-Game Style Filter Panel (Role Row + Element Row — zero horizontal scroll!)
                Card(
                    colors = CardDefaults.cardColors(containerColor = TacticalColors.Surface),
                    border = BorderStroke(1.dp, TacticalColors.Border),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // Row 1: Role Filter (matches in-game top row icons: Shield, Sword, Arrow, Plus, Flask, Eye)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconFilterTile(
                                label = "Tất cả",
                                icon = AppIcons.Grid,
                                accent = TacticalColors.Sky,
                                selected = selectedRole == null,
                                modifier = Modifier.weight(1f),
                                onClick = { selectedRole = null }
                            )
                            val roleShortLabels = mapOf(
                                Role.TANK to "Tank",
                                Role.GUARDIAN to "Đấu sĩ",
                                Role.DPS to "DPS",
                                Role.HEALER to "Hồi",
                                Role.SUPPORT to "Hỗ trợ",
                                Role.SPECIALIST to "Chuyên"
                            )
                            for (role in Role.entries) {
                                IconFilterTile(
                                    label = roleShortLabels[role] ?: role.displayVi,
                                    icon = AppIcons.forRole(role),
                                    accent = TacticalColors.Sky,
                                    selected = selectedRole == role,
                                    modifier = Modifier.weight(1f),
                                    onClick = { selectedRole = if (selectedRole == role) null else role }
                                )
                            }
                        }

                        // Row 2: Element Filter (matches in-game bottom row: Water, Fire, Grass, Twin-Peak Rock, Lightning) + Enabled toggle
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconFilterTile(
                                label = "Tất cả",
                                icon = AppIcons.Grid,
                                accent = TacticalColors.EmeraldBright,
                                selected = selectedElement == null,
                                modifier = Modifier.weight(1f),
                                onClick = { selectedElement = null }
                            )
                            for (el in Element.entries) {
                                IconFilterTile(
                                    label = el.displayVi,
                                    icon = AppIcons.forElement(el),
                                    accent = TacticalColors.forElement(el),
                                    selected = selectedElement == el,
                                    modifier = Modifier.weight(1f),
                                    onClick = { selectedElement = if (selectedElement == el) null else el }
                                )
                            }
                            IconFilterTile(
                                label = "Đã bật",
                                icon = AppIcons.Check,
                                accent = TacticalColors.EmeraldBright,
                                selected = onlyEnabled,
                                modifier = Modifier.weight(1f),
                                onClick = { onlyEnabled = !onlyEnabled }
                            )
                        }
                    }
                }

                Text(
                    text = "Chạm vào thẻ thú để chỉnh Bậc T1–T4, Chủ lực ★ và Đặc tính • Mẹo: dùng nút 🔍 trên thanh nổi để quét nhanh từ game.",
                    fontSize = 11.sp,
                    color = TacticalColors.TextSecondary
                )
            }
        }

        // 3. 2-Column Visual Avatar Grid (or Friendly Empty State)
        if (filteredFamilies.isEmpty()) {
            item(span = { GridItemSpan(2) }) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = TacticalColors.Surface),
                    border = BorderStroke(1.dp, TacticalColors.Border),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Không có Tatari nào khớp bộ lọc",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = TacticalColors.TextPrimary
                        )
                        Text(
                            text = "Thử bỏ bớt điều kiện Hệ, Vai trò hoặc từ khóa tìm kiếm.",
                            fontSize = 12.sp,
                            color = TacticalColors.TextSecondary
                        )
                        OutlinedButton(
                            onClick = {
                                selectedElement = null
                                selectedRole = null
                                onlyEnabled = false
                                searchQuery = ""
                            },
                            border = BorderStroke(1.dp, TacticalColors.Emerald)
                        ) {
                            Text("Xóa bộ lọc", fontSize = 12.sp, color = TacticalColors.EmeraldBright)
                        }
                    }
                }
            }
        } else {
            items(filteredFamilies, key = { it.familyId }) { fam ->
                val entry = roster[fam.familyId] ?: RosterStore.defaultEntryFor(fam)
                RosterGridCard(
                    family = fam,
                    entry = entry,
                    catalog = catalog,
                    onClick = { editingFamilyId = fam.familyId }
                )
            }
        }

        item(span = { GridItemSpan(2) }) {
            Spacer(Modifier.height(12.dp))
        }
    }

    // 4. Edit Tatari ModalBottomSheet (Large Live-Evolving Avatar + Easy Tap Controls)
    val editingFamily = editingFamilyId?.let { id -> families.firstOrNull { it.familyId == id } }
    if (editingFamily != null) {
        val entry = roster[editingFamily.familyId] ?: RosterStore.defaultEntryFor(editingFamily)
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { editingFamilyId = null },
            sheetState = sheetState,
            containerColor = TacticalColors.Surface,
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(top = 12.dp, bottom = 6.dp)
                        .width(40.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(TacticalColors.Border)
                )
            }
        ) {
            TatariEditSheetContent(
                family = editingFamily,
                entry = entry,
                catalog = catalog,
                onChange = { saveEntry(it) },
                onClose = { editingFamilyId = null }
            )
        }
    }

    // 5. Confirmation Dialog for Destructive Roster Actions ("Bỏ hết" / "Reset")
    val pendingAction = confirmAction
    if (pendingAction != null) {
        val isDisableAll = pendingAction == "disable_all"
        AlertDialog(
            onDismissRequest = { confirmAction = null },
            containerColor = TacticalColors.Surface,
            title = {
                Text(
                    text = if (isDisableAll) "Tắt toàn bộ Kho Tatari?" else "Khôi phục Kho về mặc định?",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = if (isDisableAll) {
                        "Tất cả Tatari sẽ bị tắt khỏi bộ giải Tự tính (bậc tiến hóa T1–T4 và Trait vẫn giữ nguyên). Bạn có chắc chắn không?"
                    } else {
                        "Toàn bộ bậc T1–T4, Chủ lực ★ và đặc tính bạn đã chỉnh sẽ quay về danh sách mặc định. Mẹo: hãy bấm Sao lưu trước nếu muốn giữ bản cũ."
                    },
                    fontSize = 13.sp,
                    color = TacticalColors.TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        roster = if (isDisableAll) {
                            rosterStore.disableAll(families)
                        } else {
                            rosterStore.resetToDefaults(families)
                        }
                        backupIsError = false
                        backupMessage = if (isDisableAll) {
                            "Đã tắt toàn bộ Tatari trong Kho."
                        } else {
                            "Đã đặt lại Kho Tatari về mặc định."
                        }
                        confirmAction = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isDisableAll) TacticalColors.Red else TacticalColors.Amber,
                        contentColor = if (isDisableAll) Color.White else TacticalColors.OnAmber
                    )
                ) {
                    Text(if (isDisableAll) "Tắt hết" else "Đặt lại", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmAction = null }) {
                    Text("Hủy", color = TacticalColors.TextSecondary)
                }
            }
        )
    }

    // 6. Restore Roster JSON Dialog
    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            containerColor = TacticalColors.Surface,
            title = { Text("Khôi phục Kho Tatari (JSON)", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Dán chuỗi JSON đã sao lưu trước đó để khôi phục toàn bộ bậc T1–T4, Chủ lực ★ và Trait.",
                        fontSize = 12.sp,
                        color = TacticalColors.TextSecondary
                    )
                    OutlinedTextField(
                        value = importInput,
                        onValueChange = { importInput = it },
                        label = { Text("Chuỗi JSON Kho Tatari", fontSize = 12.sp) },
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = { importInput = clipboard.getText()?.text.orEmpty() },
                        border = BorderStroke(1.dp, TacticalColors.Border)
                    ) {
                        Text("Dán từ bộ nhớ tạm", fontSize = 12.sp, color = TacticalColors.Sky)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val res = rosterStore.importJson(families, importInput)
                        res.onSuccess { count ->
                            roster = rosterStore.loadAll(families)
                            backupIsError = false
                            backupMessage = "Đã khôi phục thành công $count Tatari vào Kho!"
                            showImportDialog = false
                        }.onFailure { err ->
                            backupIsError = true
                            backupMessage = "Khôi phục thất bại: ${err.message}"
                            showImportDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TacticalColors.Emerald,
                        contentColor = TacticalColors.OnEmerald
                    )
                ) {
                    Text("Khôi phục", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text("Hủy", color = TacticalColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun RosterGridCard(
    family: TatariFamily,
    entry: RosterEntry,
    catalog: TatariCatalog,
    onClick: () -> Unit
) {
    val activeForm = family.forms.firstOrNull { it.tier == entry.tier } ?: family.forms.last()
    val spriteBmp = remember(activeForm.formId) { catalog.loadSpriteBitmap(activeForm.formId) }
    val elColor = TacticalColors.forElement(family.element)
    val resolvedTrait = RosterStore.resolveTrait(family, entry)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (entry.enabled) 1f else 0.48f)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = TacticalColors.Surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (entry.enabled) elColor.copy(alpha = 0.45f) else TacticalColors.Border
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            elColor.copy(alpha = if (entry.enabled) 0.08f else 0.02f),
                            Color.Transparent
                        )
                    )
                )
                .padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                // Real Tatari Sprite Avatar with element-colored frame
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(elColor.copy(alpha = 0.14f))
                        .border(1.5.dp, elColor.copy(alpha = 0.75f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (spriteBmp != null) {
                        Image(
                            bitmap = spriteBmp.asImageBitmap(),
                            contentDescription = activeForm.name,
                            modifier = Modifier.size(50.dp)
                        )
                    }
                }

                // Right-side Tier + Priority badges
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(TacticalColors.Emerald.copy(alpha = 0.18f))
                            .border(1.dp, TacticalColors.Emerald.copy(alpha = 0.4f), RoundedCornerShape(7.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "T${entry.tier}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = TacticalColors.EmeraldBright
                        )
                    }

                    if (entry.priority == 3 && entry.enabled) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(TacticalColors.Amber.copy(alpha = 0.18f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.Star,
                                contentDescription = null,
                                tint = TacticalColors.Amber,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = "Chủ lực",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = TacticalColors.Amber
                            )
                        }
                    } else {
                        Text(
                            text = if (entry.enabled) "Đang bật" else "Đang tắt",
                            fontSize = 10.sp,
                            color = if (entry.enabled) TacticalColors.EmeraldBright else TacticalColors.TextSecondary
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = activeForm.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = TacticalColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.forRole(family.role),
                        contentDescription = family.role.displayVi,
                        tint = elColor,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = "${family.element.displayVi} • ${family.role.displayVi}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = elColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = resolvedTrait.shortTag,
                    fontSize = 11.sp,
                    color = TacticalColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun TatariEditSheetContent(
    family: TatariFamily,
    entry: RosterEntry,
    catalog: TatariCatalog,
    onChange: (RosterEntry) -> Unit,
    onClose: () -> Unit
) {
    val activeForm = family.forms.firstOrNull { it.tier == entry.tier } ?: family.forms.last()
    val maxTier = family.forms.maxOfOrNull { it.tier } ?: 1
    val spriteBmp = remember(activeForm.formId) { catalog.loadSpriteBitmap(activeForm.formId) }
    val elColor = TacticalColors.forElement(family.element)
    val resolvedTrait = RosterStore.resolveTrait(family, entry)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header with Live-Evolving Avatar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(elColor.copy(alpha = 0.16f))
                    .border(2.dp, elColor, RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (spriteBmp != null) {
                    Image(
                        bitmap = spriteBmp.asImageBitmap(),
                        contentDescription = activeForm.name,
                        modifier = Modifier.size(62.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = activeForm.name,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = TacticalColors.TextPrimary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.forRole(family.role),
                        contentDescription = family.role.displayVi,
                        tint = elColor,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "${family.element.displayVi} • ${family.role.displayVi} • Tối đa T$maxTier",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = elColor
                    )
                }
                Text(
                    text = "Mã họ: ${family.familyId}",
                    fontSize = 11.sp,
                    color = TacticalColors.TextSecondary
                )
            }

            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(TacticalColors.SurfaceElevated)
            ) {
                Icon(
                    imageVector = AppIcons.Close,
                    contentDescription = "Đóng",
                    tint = TacticalColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Enable Toggle Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(TacticalColors.SurfaceElevated)
                .border(1.dp, TacticalColors.Border, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Cho phép bộ giải chọn con này", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (entry.enabled) "Đang nằm trong danh sách ưu tiên xếp trận" else "Tạm ẩn khỏi bộ giải Tự tính",
                    fontSize = 11.sp,
                    color = TacticalColors.TextSecondary
                )
            }
            Switch(
                checked = entry.enabled,
                onCheckedChange = { onChange(entry.copy(enabled = it)) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = TacticalColors.OnEmerald,
                    checkedTrackColor = TacticalColors.Emerald
                )
            )
        }

        // Evolution Tier Selector (T1..Tmax)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Bậc tiến hóa hiện tại", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (t in 1..maxTier) {
                    val selected = entry.tier == t
                    val formName = family.forms.firstOrNull { it.tier == t }?.name ?: "T$t"
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) TacticalColors.Emerald else TacticalColors.SurfaceElevated)
                            .border(
                                1.dp,
                                if (selected) TacticalColors.Emerald else TacticalColors.Border,
                                RoundedCornerShape(12.dp)
                            )
                            .clickable { onChange(entry.copy(tier = t, enabled = true)) }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "T$t",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (selected) TacticalColors.OnEmerald else TacticalColors.TextPrimary
                            )
                            Text(
                                text = formName,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (selected) TacticalColors.OnEmerald.copy(alpha = 0.8f) else TacticalColors.TextSecondary
                            )
                        }
                    }
                }
            }
        }

        // Priority Selector
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Mức độ ưu tiên xếp trận", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val options = listOf(
                    Triple(1, "Thấp", TacticalColors.TextSecondary),
                    Triple(2, "Thường", TacticalColors.Sky),
                    Triple(3, "★ Chủ lực", TacticalColors.Amber)
                )
                for ((prioVal, label, activeCol) in options) {
                    val selected = entry.priority == prioVal
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) activeCol else TacticalColors.SurfaceElevated)
                            .border(
                                1.dp,
                                if (selected) activeCol else TacticalColors.Border,
                                RoundedCornerShape(12.dp)
                            )
                            .clickable { onChange(entry.copy(priority = prioVal, enabled = true)) }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) {
                                if (prioVal == 1) TacticalColors.Bg else TacticalColors.OnAmber
                            } else {
                                TacticalColors.TextPrimary
                            }
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = TacticalColors.Border)

        // Tactical Trait Selector
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Đặc tính xếp vị trí", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = if (entry.trait == TacticalTrait.AUTO) "Mặc định: ${resolvedTrait.shortTag}" else "Đang tùy chỉnh",
                    fontSize = 11.sp,
                    color = TacticalColors.Sky
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (trait in TacticalTrait.entries) {
                    val selected = entry.trait == trait
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (selected) TacticalColors.Sky.copy(alpha = 0.16f) else TacticalColors.SurfaceElevated
                            )
                            .border(
                                1.dp,
                                if (selected) TacticalColors.Sky else TacticalColors.Border,
                                RoundedCornerShape(12.dp)
                            )
                            .clickable { onChange(entry.copy(trait = trait, enabled = true)) }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = trait.labelVi,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) TacticalColors.Sky else TacticalColors.TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        if (selected) {
                            Icon(
                                imageVector = AppIcons.Check,
                                contentDescription = null,
                                tint = TacticalColors.Sky,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RosterStatBadge(
    value: String,
    label: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(TacticalColors.Bg.copy(alpha = 0.65f))
            .border(1.dp, TacticalColors.Border, RoundedCornerShape(12.dp))
            .padding(vertical = 8.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = value, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = color)
        Text(text = label, fontSize = 11.sp, color = TacticalColors.TextSecondary)
    }
}

@Composable
private fun CompactActionChip(
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun IconFilterTile(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accent.copy(alpha = 0.22f) else TacticalColors.Bg.copy(alpha = 0.65f))
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) accent else TacticalColors.Border,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) accent else accent.copy(alpha = 0.78f),
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            fontSize = 9.sp,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
            color = if (selected) accent else TacticalColors.TextSecondary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip
        )
    }
}
