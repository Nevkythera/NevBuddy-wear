package com.Nevkythera.NevBuddyWear.presentation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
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
                Icons.AutoMirrored.Rounded.Send,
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
    /**
     * 是否显示积分消耗行。仅该轮「最终回答」卡片传 true；
     * 思考过程/工具/中间正文（折叠组展开后的 step）一律 false，避免每张卡都挂积分。
     */
    showCredits: Boolean = false,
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
                    Column {
                        com.Nevkythera.NevBuddyWear.presentation.components.MarkdownText(message.text)
                        // 积分消耗只挂在「该轮最终回答」卡片（showCredits=true）；
                        // 思考过程卡 / 工具行 / 折叠组展开的中间正文一律不显示，避免每张卡都挂。
                        // 本轮积分消耗：右下角弱化的「已消耗 X.XX ✨」，来自 ACP usage 通知（仅本轮，已排除会话累计）。
                        // credits==null 表示本轮尚未结算：先用无高亮背景的扫光条占位；
                        // 结算写入后（credit=0 限免同样有效）用 450ms 淡入淡出切换到文案。
                        if (showCredits) {
                            Crossfade(
                                targetState = message.credits,
                                animationSpec = tween(450),
                                label = "creditCrossfade"
                            ) { credits ->
                                if (credits == null) {
                                    // 扫光占位：圆角、不铺灰色高亮底，只让一条微光带扫过；右对齐且与文案同高。
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 4.dp),
                                        contentAlignment = Alignment.CenterEnd
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(76.dp)
                                                .height(14.dp)
                                                .nevaShimmerBehindContent(RoundedCornerShape(7.dp))
                                        )
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 4.dp),
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            LocalStrings.current.creditsUsed + String.format(java.util.Locale.US, "%.2f", credits),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(Modifier.width(3.dp))
                                        Icon(
                                            Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            modifier = Modifier.size(11.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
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
 * 工具调用条目（agent 输出操作卡片）：
 * 单行显示——左侧扳手图标 + 等宽工具名/命令（超出省略），右侧执行状态（✓ / ✕ / 转圈）
 * 与「>」箭头。点击整行弹出 Dialog 查看完整操作内容（命令全文 + 状态）；长按复制全文。
 */
@Composable
private fun ToolCallRow(
    text: String,
    copy: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val label = text.substringBefore('\n')
    val mark = if (text.contains('\n')) text.substringAfter('\n') else ""
    var showDetail by remember { mutableStateOf(false) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = { showDetail = true },
                onLongClickLabel = LocalStrings.current.copyTextLabel,
                onLongClick = { copy(text) }
            )
            .padding(horizontal = 6.dp, vertical = 4.dp)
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
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(4.dp))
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
        Spacer(Modifier.width(2.dp))
        Icon(
            Icons.Rounded.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(13.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    // 点击查看完整操作：Dialog 展示命令全文与执行状态；确认按钮为图标按钮（无需文案）。
    if (showDetail) {
        AlertDialog(
            visible = true,
            onDismissRequest = { showDetail = false },
            title = { Text(LocalStrings.current.operationDetail) },
            text = {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace
                )
            },
            confirmButton = {
                AlertDialogDefaults.ConfirmButton(onClick = { showDetail = false })
            }
        )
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
                // 摘要拆成三行：① 步骤总数 / 正在做什么 ② 工具调用数 ③ 思考数（过程说明并入第三行）。
                Column(modifier = Modifier.weight(1f)) {
                    // 第一行「正在做什么 / 步骤数」超宽时跑马灯滚动，保证长操作名完整可读。
                    Text(
                        label,
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee()
                    )
                    val toolsText = if (facts.tools > 0) "${facts.tools} 次工具调用" else ""
                    val thoughtsText = buildString {
                        if (facts.thoughts > 0) append("${facts.thoughts} 段思考")
                        if (facts.notes > 0) {
                            if (isNotEmpty()) append(" · ")
                            append("${facts.notes} 段过程说明")
                        }
                    }
                    if (toolsText.isNotEmpty()) {
                        Text(
                            toolsText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (thoughtsText.isNotEmpty()) {
                        Text(
                            thoughtsText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (toolsText.isEmpty()) {
                        // 无工具、无思考时保留一行占位，避免折叠卡片塌成一行标题。
                        Text(
                            "过程",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
                // 右侧状态指示器：
                // - 运行中：不确定态持续转动；
                // - 全部工具成功完成且无失败（toolsDone == tools）：显示「✓」，不再显示满圈进度环；
                // - 其余：按已完成/总数显示确定进度。
                when {
                    facts.running -> CircularProgressIndicator(
                        modifier = Modifier.size(18.dp), strokeWidth = 3.dp
                    )
                    facts.tools > 0 && !facts.failed && facts.toolsDone >= facts.tools -> Icon(
                        Icons.Rounded.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    facts.tools > 0 -> CircularProgressIndicator(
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

/**
 * 实时思考卡片：整轮折叠 + 开启「显示实时思考过程」时，把最新一轮正在产出的深度思考
 * 从折叠组领出，作为会话底部的独立卡片。
 *
 * - 默认展开，展开/收起动画复用 [StepsGroup] 的箭头翻转 + 高度过渡；
 * - 正文用固定约 5 行高的文字滚动容器，默认定位在最底部，思考文本换行增长时实时跟随；
 * - 「回到底部」图标按钮常驻显示（避免随滚动状态反复重组），点击恢复跟随；
 * - 只有用户手指直接按在文字容器上滑动才暂停跟随，滑动外层对话列表不影响其定位。
 */
@Composable
fun LiveThoughtCard(
    text: String,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    var expanded by rememberSaveable { mutableStateOf(true) }
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(expanded) {
        rotation.animateTo(if (expanded) 180f else 0f, animationSpec = tween(300))
    }

    // 逐字渐显：head 是「已推进到的字符数」整数计数，可略微超过 text.length 以便末尾字最终稳定为不透明。
    // 性能要点（修复卡顿/延迟）：
    // - 不用逐帧 Animatable：固定 ~8 帧 × 40ms 追平，时长与字数解耦；帧数少、重组次数低。
    // - 只渲染 head 之前的字符，未显现字符不进入 AnnotatedString / 不参与排版。
    // - 仅末尾 fadeWindow 个字带阶梯 alpha，其余整段 append，Span 数量恒定。
    val fadeWindow = 4
    var head by remember { mutableStateOf(0) }
    LaunchedEffect(text) {
        val target = text.length + fadeWindow // 多推进 fadeWindow 让末尾字淡入后稳定为实色
        if (target < head) {
            head = target // 新一轮文本骤减：snap 归位
            return@LaunchedEffect
        }
        val frames = 8
        while (head < target) {
            val step = maxOf(1, (target - head + frames - 1) / frames)
            head = minOf(target, head + step)
            delay(40)
        }
    }

    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    // 是否跟随底部：默认跟随。仅当用户手指直接按在文字容器上时才评估暂停/恢复；
    // 滑动外层对话列表不会触发该手势，文字容器定位保持不变。
    var followBottom by remember { mutableStateOf(true) }

    // 思考文本增长时定位到底部（仅在跟随模式下）。用 scrollTo 而非 animateScrollTo，
    // 避免持续滚动动画与逐字渐显的重组相互竞争造成卡顿。
    LaunchedEffect(text, expanded) {
        if (expanded && followBottom && scrollState.maxValue > 0) {
            scrollState.scrollTo(scrollState.maxValue)
        }
    }
    // 展开瞬间也定位到底部。
    LaunchedEffect(expanded) {
        if (expanded && scrollState.maxValue > 0) scrollState.scrollTo(scrollState.maxValue)
    }

    val cardShape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column {
            // 标题行：与 StepsGroup 同款布局，点击整行展开/收起。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = rotation.value },
                    tint = MaterialTheme.colorScheme.primary
                )
                Icon(
                    Icons.Rounded.Psychology,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    s.liveThoughtTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                modifier = Modifier.fillMaxWidth(),
                enter = expandVertically(expandFrom = Alignment.Top),
                exit = shrinkVertically(shrinkTowards = Alignment.Top),
            ) {
                Column(modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp)) {
                    // 约 5 行高的文字滚动容器：固定高度 + verticalScroll。
                    // pointerInput 只监听「手指直接按在文字容器上」的手势：按下/拖动时按当前
                    // 位置评估是否跟随底部。滑动外层对话列表不会触发它，故文字容器定位保持不变。
                    // 用 awaitPointerEvent 观察而不消耗事件，拖动仍交给 verticalScroll 正常处理。
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp)
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    // 按在文字容器上即暂停跟随，允许自由查看；抬手时若停在底部则恢复。
                                    followBottom = false
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        if (event.changes.none { it.pressed }) break
                                    }
                                    followBottom = scrollState.value >= scrollState.maxValue - 8
                                }
                            }
                            .verticalScroll(scrollState)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .padding(8.dp)
                    ) {
                        // 逐字 alpha 渐显渲染：只取 head 之前的「已显现」字符，未显现字不进入文本，
                        // 不参与排版。alpha 按「距推进头 head 的距离」计算：刚显现的字最淡，
                        // 随 head 继续推进逐渐变实（head 会多走 fadeWindow 让末尾字最终稳定为实色）。
                        // 仅末尾 fadeWindow 个字带 Span，其余整段 append，Span 数量恒定。
                        val baseColor = MaterialTheme.colorScheme.onSurfaceVariant
                        val shown = head.coerceIn(0, text.length)
                        val fadeStart = (head - fadeWindow).coerceAtLeast(0).coerceAtMost(shown)
                        val fadeText = buildAnnotatedString {
                            if (fadeStart > 0) append(text.substring(0, fadeStart))
                            for (i in fadeStart until shown) {
                                val alpha = ((head - i).toFloat() / fadeWindow.toFloat()).coerceIn(0f, 1f)
                                if (alpha >= 1f) {
                                    append(text[i])
                                } else {
                                    withStyle(SpanStyle(color = baseColor.copy(alpha = alpha))) {
                                        append(text[i])
                                    }
                                }
                            }
                        }
                        Text(
                            fadeText,
                            style = MaterialTheme.typography.bodySmall,
                            color = baseColor
                        )
                    }
                    // 「回到底部」按钮常驻显示：避免 atBottom derivedStateOf 随滚动反复重组。
                    Spacer(Modifier.height(4.dp))
                    FilledTonalIconButton(
                        onClick = {
                            followBottom = true
                            if (scrollState.maxValue > 0) {
                                scope.launch { scrollState.scrollTo(scrollState.maxValue) }
                            }
                        },
                        modifier = Modifier.align(Alignment.CenterHorizontally).size(30.dp),
                    ) {
                        Icon(
                            Icons.Rounded.KeyboardArrowDown,
                            contentDescription = s.backToBottom,
                            modifier = Modifier.size(16.dp)
                        )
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
