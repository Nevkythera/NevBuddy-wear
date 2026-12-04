package com.Nevkythera.NevBuddyWear.presentation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Input
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.Nevkythera.NevBuddyWear.data.ChatMessage
import com.Nevkythera.NevBuddyWear.data.ChatRole
import com.Nevkythera.NevBuddyWear.data.TaskStatus
import com.Nevkythera.NevBuddyWear.data.pageSteps
import com.Nevkythera.NevBuddyWear.data.stepsFacts
import com.Nevkythera.NevBuddyWear.presentation.components.nevaShimmerBehindContent

/** 触感反馈开关（由设置驱动）。 */
val LocalHapticsEnabled = staticCompositionLocalOf { true }

/** Long press copies the complete text, including content hidden by ellipsis. */
@Composable
fun rememberCopyText(): (String) -> Unit {
    val context = androidx.compose.ui.platform.LocalContext.current
    val strings = LocalStrings.current
    return remember(context, strings) { { text: String ->
        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(strings.copyTextLabel, text))
        android.widget.Toast.makeText(context, strings.copiedText, android.widget.Toast.LENGTH_SHORT).show()
    } }
}

@Composable
fun Modifier.copyOnLongPress(text: String): Modifier {
    val copy = rememberCopyText()
    return this.then(Modifier.combinedClickable(onClick = {}, onLongClickLabel = LocalStrings.current.copyTextLabel,
        onLongClick = { copy(text) }))
}

/** 主操作点击时的一次触感反馈。 */
@Composable
fun rememberClickHaptic(): () -> Unit {
    val feedback = LocalHapticFeedback.current
    val enabled = LocalHapticsEnabled.current
    return remember(feedback, enabled) {
        if (enabled) {
            { feedback.performHapticFeedback(HapticFeedbackType.LongPress) }
        } else {
            {}
        }
    }
}

@Composable
fun statusLabelOf(status: TaskStatus): String {
    val s = LocalStrings.current
    return when (status) {
        TaskStatus.WORKING -> s.statusExecuting
        TaskStatus.BLOCKED -> s.statusWaitingInput
        TaskStatus.DONE -> s.statusDone
        TaskStatus.FAILED -> s.statusFailed
        TaskStatus.STOPPED -> s.statusStopped
    }
}

@Composable
fun statusColorOf(status: TaskStatus): Color = when (status) {
    TaskStatus.WORKING -> MaterialTheme.colorScheme.primary
    TaskStatus.BLOCKED -> MaterialTheme.colorScheme.tertiary
    TaskStatus.DONE -> MaterialTheme.colorScheme.primary
    TaskStatus.FAILED -> MaterialTheme.colorScheme.error
    TaskStatus.STOPPED -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** 状态小徽标：圆角胶囊文字（配合卡片使用）。 */
@Composable
fun StatusBadge(status: TaskStatus, modifier: Modifier = Modifier) {
    val color = statusColorOf(status)
    Box(
        modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.18f))
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(
            statusLabelOf(status),
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

/** 合并两份 PaddingValues（ScreenScaffold 的内边距 + 页面自己的边距）。 */
@Composable
operator fun PaddingValues.plus(other: PaddingValues): PaddingValues {
    val dir = androidx.compose.ui.platform.LocalLayoutDirection.current
    return PaddingValues(
        start = calculateLeftPadding(dir) + other.calculateLeftPadding(dir),
        top = calculateTopPadding() + other.calculateTopPadding(),
        end = calculateRightPadding(dir) + other.calculateRightPadding(dir),
        bottom = calculateBottomPadding() + other.calculateBottomPadding()
    )
}

/** 灰色分组卡片：默认圆弧外形，介绍等长文本可单独指定圆角矩形。 */
@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = androidx.wear.compose.material3.CardDefaults.shape,
    onClick: () -> Unit = {},
    titleColor: Color = MaterialTheme.colorScheme.primary,
    content: @Composable () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)
    ) {
        Text(
            title,
            style = MaterialTheme.typography.labelMedium,
            color = titleColor,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        Spacer(Modifier.height(6.dp))
        Column(Modifier.fillMaxWidth()) { content() }
    }
}

/** 分组内的一行：图标 + 标签 + 尾值 + 箭头，整行可点击。 */
@Composable
fun SettingRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    value: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    val haptic = rememberClickHaptic()
    androidx.wear.compose.material3.FilledTonalButton(
        onClick = { haptic(); onClick() }, modifier = modifier.fillMaxWidth()
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
        }
        Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (value != null) { Spacer(Modifier.width(6.dp)); Text(value, maxLines = 1) }
        trailing?.invoke()
    }
}

/** 底部输入条：左侧选模型，右侧打开「发消息」输入页。 */
@Composable
fun InputBar(
    onModelClick: () -> Unit,
    onOpenInput: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val haptic = rememberClickHaptic()
    val buttonShapes = IconButtonDefaults.shapes(shape = RoundedCornerShape(percent = 50))
    val buttonSize = Modifier.size(width = 58.dp, height = 48.dp)
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
    ) {
        FilledTonalIconButton(
            onClick = {
                haptic()
                onModelClick()
            },
            modifier = buttonSize,
            shapes = buttonShapes,
            enabled = enabled
        ) {
            Icon(
                Icons.Rounded.SmartToy,
                contentDescription = LocalStrings.current.modelPickerTitle,
                modifier = Modifier.size(22.dp)
            )
        }
        FilledTonalIconButton(
            onClick = {
                haptic()
                onOpenInput()
            },
            modifier = buttonSize,
            shapes = buttonShapes,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ),
            enabled = enabled
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.Input,
                contentDescription = LocalStrings.current.composeTitle,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

/** 多行文本输入（新建项目 / 登录表单）。 */
@Composable
fun FieldInput(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String = "",
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else 4,
    keyboardOptions: androidx.compose.foundation.text.KeyboardOptions =
        androidx.compose.foundation.text.KeyboardOptions.Default
) {
    Box(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        if (value.isEmpty()) {
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            maxLines = maxLines,
            keyboardOptions = keyboardOptions,
            textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * 对话消息：用户 / 助手正文使用灰色容器；思考过程和工具调用采用弱化样式。
 * 工具调用条目学官方移动端：扳手图标 + 等宽命令 + 右侧执行状态。
 */
@Composable
fun MessageBubble(
    message: ChatMessage,
    modifier: Modifier = Modifier,
    showThoughts: Boolean = false,
) {
    val copy = rememberCopyText()
    when (message.role) {
        ChatRole.THOUGHT -> ThoughtCard(message.text, copy, modifier, showThoughts)
        ChatRole.TOOL -> ToolCallRow(message.text, copy, modifier)
        else -> {
            // 用户消息用 Material You（莫奈）强调色高亮，与助手的灰色容器明确区分；
            // 强调色取自当前 colorScheme 的 primaryContainer / onPrimaryContainer，
            // 会随主题色（蓝/绿/紫/琥珀）一起变化。
            val isUser = message.role == ChatRole.USER
            Card(
                onClick = {},
                onLongClick = { copy(message.text) },
                onLongClickLabel = LocalStrings.current.copyTextLabel,
                modifier = modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (isUser) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = if (isUser) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurface
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                // 助手输出走轻量 Markdown 渲染：标题/列表/引用/代码块识别成对应控件，
                // 其余文本原样显示（宽松解析）。用户/思考/工具消息维持原纯文本样式。
                if (message.role == ChatRole.ASSISTANT) {
                    com.Nevkythera.NevBuddyWear.presentation.components.MarkdownText(message.text)
                } else {
                    Text(
                        message.text,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

/**
 * 工具调用条目（学官方移动端的执行日志样式）：
 * 左侧扳手图标，中间等宽字体的工具名 / 命令，右侧执行状态（✓ / ✕ / 转圈）。
 */
@Composable
private fun ToolCallRow(
    text: String,
    copy: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val label = text.substringBefore('\n')
    val mark = if (text.contains('\n')) text.substringAfter('\n') else ""
    Row(
        verticalAlignment = Alignment.Top,
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {},
                onLongClickLabel = LocalStrings.current.copyTextLabel,
                onLongClick = { copy(text) }
            )
            .padding(horizontal = 6.dp, vertical = 3.dp)
    ) {
        Icon(
            Icons.Rounded.Build,
            contentDescription = null,
            modifier = Modifier.size(13.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        when (mark) {
            "✓" -> Icon(
                Icons.Rounded.Check,
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            "✕" -> Icon(
                Icons.Rounded.Close,
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = MaterialTheme.colorScheme.error
            )
            "…" -> CircularProgressIndicator(
                modifier = Modifier.size(12.dp),
                strokeWidth = 2.dp
            )
        }
    }
}

/**
 * 思考过程：可折叠卡片（默认收起，学官方移动端）。
 * 标题行是「思考过程」+ 展开箭头，展开后显示灰色小字全文。
 */
@Composable
private fun ThoughtCard(
    text: String,
    copy: (String) -> Unit,
    modifier: Modifier = Modifier,
    showThoughts: Boolean = false
) {
    val s = LocalStrings.current
    // showThoughts 全局开关决定思考分片默认是否展开（移植自 CloudBuddy）。
    var expanded by rememberSaveable(showThoughts) { mutableStateOf(showThoughts) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val highlight = when {
        pressed -> 0.15f
        expanded -> 0.07f
        else -> 0f
    }
    val background by animateColorAsState(Color.White.copy(alpha = highlight).compositeOver(surface))
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = if (expanded) s.collapseThought else s.expandThought,
                onClick = { expanded = !expanded },
                onLongClick = { copy(text) },
                onLongClickLabel = s.copyTextLabel
            )
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Rounded.Psychology,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(6.dp))
            Text(
                s.thoughtLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            Icon(
                if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (expanded) {
            Spacer(Modifier.height(4.dp))
            Text(
                text.trim(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * 一轮对话的「中间步骤」折叠组（移植自 CloudBuddy StepsGroup）。
 *
 * 折叠时只占一行摘要（N 个步骤 / 工具调用 / 思考），点整行展开/收回，箭头翻转。
 * 展开明细按页铺（先铺最近一页，更早的压进顶部一行按需补齐），避免长任务一次性
 * 组合几十上百个卡片卡首帧。展开/收回用 AnimatedVisibility 播一次高度动画；组内
 * 还有步骤在跑时不播（明细每个分片都在变高，动画会被反复打断并逐帧重测）。
 *
 * 展开态由外部（会话级）控制，手动点过只影响当前会话的这一条。
 */
@Composable
fun StepsGroup(
    steps: List<ChatMessage>,
    expanded: Boolean,
    showThoughts: Boolean,
    groupKey: String,
    onToggle: () -> Unit,
    /**
     * 该步骤组所属会话正在执行、且这是当前轮——由调用方（会话页）判定。
     * 组内有工具处于 `…` 运行态时自身即 running；但 agent 在思考 / 写正文的间隙，
     * 整轮工具可能都是已完成态（facts.running=false），此时仍需靠本标志让当前轮
     * 的步骤卡片继续显示异步加载微光。历史已完成轮调用方不传 true，故不会闪。
     */
    executing: Boolean = false,
    modifier: Modifier = Modifier
) {
    val facts = remember(steps) { stepsFacts(steps) }
    val accent = when {
        facts.failed -> MaterialTheme.colorScheme.error
        facts.running -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    // 第一行：运行中显示「正在做什么」，否则只显示步骤总数（不再堆工具/思考数）。
    val label = facts.current
        ?.let { "正在 " + it.text.lineSequence().firstOrNull().orEmpty().take(20) }
        ?: "${facts.total} 个步骤"
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(expanded) {
        rotation.animateTo(if (expanded) 180f else 0f, animationSpec = tween(300))
    }

    var showAll by rememberSaveable(groupKey) { mutableStateOf(false) }
    val page = remember(steps, showAll) { pageSteps(steps, showAll) }
    val animateToggle = !facts.busy

    // 用自绘容器替代 Wear Card：Wear Material3 的 Card 内部施加了
    // defaultMinSize(0, CardDefaults.Height)，折叠态只剩一行标题时下方会留出一大块空占位。
    // 这里用 Box + background + clip 精确贴合内容高度，折叠态不再有空占位。
    // 执行中叠 Neva 微光扫光：亮带画在内容之下、不铺灰底，与全局时钟同步，
    // 扫过正在执行中的步骤卡片。组内有工具在跑(facts.running)或整个会话正在执行
    // 当前轮(executing)都算执行中——后者覆盖工具间隙（思考 / 写正文）这类卡片。
    val shimmering = facts.running || executing
    val cardShape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .let { if (shimmering) it.nevaShimmerBehindContent(cardShape) else it }
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = rotation.value },
                    tint = accent
                )
                Icon(
                    if (facts.hasThought) Icons.Rounded.Psychology else Icons.Rounded.Build,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = accent
                )
                // 摘要拆成两行：第一行步骤总数 / 正在做什么，第二行工具调用 + 思考数。
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val toolsText = if (facts.tools > 0) "${facts.tools} 次工具调用" else ""
                    val thoughtsText = if (facts.thoughts > 0) "${facts.thoughts} 段思考" else ""
                    val notesText = if (facts.notes > 0) "${facts.notes} 段过程说明" else ""
                    val secondLine = listOf(toolsText, thoughtsText, notesText)
                        .filter { it.isNotEmpty() }.joinToString(" · ")
                        .ifEmpty { "过程" }
                    Text(
                        secondLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // 右侧圆环指示器强调工具调用等运行状态：
                // 运行中走不确定态持续转动；否则按已完成/总数显示确定进度。
                if (facts.running) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 3.dp)
                } else if (facts.tools > 0) {
                    CircularProgressIndicator(
                        progress = { facts.toolsDone.toFloat() / facts.tools.toFloat() },
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 3.dp
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                modifier = Modifier.fillMaxWidth(),
                enter = if (animateToggle) expandVertically(expandFrom = Alignment.Top) else EnterTransition.None,
                exit = if (animateToggle) shrinkVertically(shrinkTowards = Alignment.Top) else ExitTransition.None,
            ) {
                Column(
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (page.hidden > 0) {
                        Text(
                            "展开更早的 ${page.hidden} 个步骤",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { showAll = true }.padding(vertical = 2.dp)
                        )
                    }
                    page.rows.forEach { step ->
                        MessageBubble(step, showThoughts = showThoughts)
                    }
                }
            }
        }
    }
}

/** 空态提示。 */
@Composable
fun EmptyHint(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 20.dp)
    )
}

/** 手机号打码：138****1234。 */
fun maskPhone(phone: String): String =
    if (phone.length == 11) phone.take(3) + "****" + phone.takeLast(4) else phone

/** 积分显示：整数不带小数点。 */
fun formatPoints(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString()
    else String.format(java.util.Locale.US, "%.1f", value)
