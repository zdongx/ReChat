package com.specktest.chat.ui.chat

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.specktest.chat.ui.chat.history.HistoryFormatter
import com.specktest.chat.ui.chat.history.HistorySearch
import com.specktest.chat.ui.chat.history.HistorySection
import com.specktest.chat.ui.components.ChatIcons
import com.specktest.chat.ui.theme.ChatVisualTokens
import java.time.ZoneId

const val HISTORY_PANEL_WIDTH_FRACTION = 0.82f

@Composable
fun HistoryDrawer(
    conversations: List<HistoryConversationUiModel>,
    currentConversationId: Long?,
    tokens: ChatVisualTokens,
    onSelectConversation: (Long) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onNewConversation: () -> Unit = {},
    isOpen: Boolean = true,
    onExitFinished: () -> Unit = {},
) {
    val zone = remember { ZoneId.systemDefault() }
    val now = remember(conversations) { System.currentTimeMillis() }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val normalizedQuery = remember(searchQuery) { HistorySearch.normalizeQuery(searchQuery) }
    val sections = remember(conversations, searchQuery, now, zone) {
        HistorySearch.sections(conversations, searchQuery, now, zone)
    }
    val scrimInteraction = remember { MutableInteractionSource() }
    val context = LocalContext.current
    val animationsEnabled = remember { areSystemAnimationsEnabled(context) }
    val exitProgress = remember { Animatable(1f) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val onExitFinishedLatest by rememberUpdatedState(onExitFinished)
    var exitFinished by remember { mutableStateOf(false) }

    fun finishExitOnce() {
        if (!exitFinished) {
            exitFinished = true
            onExitFinishedLatest()
        }
    }

    LaunchedEffect(isOpen, animationsEnabled) {
        if (isOpen) {
            exitFinished = false
            exitProgress.snapTo(1f)
            return@LaunchedEffect
        }
        if (!DrawerExitTransition.shouldAnimate(animationsEnabled) ||
            !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        ) {
            exitProgress.snapTo(0f)
            finishExitOnce()
            return@LaunchedEffect
        }
        exitProgress.animateTo(
            targetValue = 0f,
            animationSpec = tween(
                durationMillis = DrawerExitTransition.DURATION_MILLIS,
                easing = FastOutSlowInEasing,
            ),
        )
        finishExitOnce()
    }

    DisposableEffect(lifecycleOwner, isOpen) {
        if (isOpen) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_DESTROY) {
                    finishExitOnce()
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = DrawerExitTransition.scrimAlpha(exitProgress.value)
                }
                .background(tokens.drawerScrim)
                .testTag("history_scrim")
                .clickable(
                    interactionSource = scrimInteraction,
                    indication = null,
                    onClick = onClose,
                ),
        )
        Surface(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .fillMaxWidth(HISTORY_PANEL_WIDTH_FRACTION)
                .graphicsLayer {
                    translationX = size.width *
                        DrawerExitTransition.panelTranslationFraction(exitProgress.value)
                }
                .testTag("history_panel"),
            shape = tokens.drawerShape,
            color = tokens.surface,
            shadowElevation = 12.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .imePadding(),
            ) {
                DrawerHeader(tokens = tokens, onClose = onClose)
                HistorySearchField(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    tokens = tokens,
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    when {
                        conversations.isEmpty() -> HistoryEmptyState(tokens = tokens)

                        normalizedQuery.isNotEmpty() && sections.isEmpty() -> SearchEmptyState(
                            tokens = tokens,
                            onClear = { searchQuery = "" },
                        )

                        else -> HistorySectionsList(
                            sections = sections,
                            currentConversationId = currentConversationId,
                            now = now,
                            zone = zone,
                            tokens = tokens,
                            onSelectConversation = onSelectConversation,
                        )
                    }
                }

                HorizontalDivider(color = tokens.outline)
                NewConversationButton(tokens = tokens, onClick = onNewConversation)
            }
        }

        if (!isOpen) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                event.changes.forEach { it.consume() }
                            }
                        }
                    },
            )
        }
    }
}

@Composable
private fun DrawerHeader(
    tokens: ChatVisualTokens,
    onClose: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 10.dp, top = 14.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "历史会话",
            color = tokens.aiBubbleContent,
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 18.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .testTag("history_panel_close")
                .sizeIn(minWidth = tokens.minTouchTarget, minHeight = tokens.minTouchTarget)
                .clip(CircleShape)
                .semantics { contentDescription = "关闭" }
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(tokens.surface)
                    .border(BorderStroke(1.dp, tokens.outline), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = ChatIcons.Close,
                    contentDescription = null,
                    tint = tokens.aiBubbleContent,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@Composable
private fun HistorySearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    tokens: ChatVisualTokens,
) {
    val focusRequester = remember { FocusRequester() }
    val interaction = remember { MutableInteractionSource() }
    val textStyle = MaterialTheme.typography.bodyMedium.copy(
        fontSize = 13.sp,
        color = tokens.onBrandContainer,
    )
    val placeholderStyle = MaterialTheme.typography.bodyMedium.copy(
        fontSize = 13.sp,
        color = tokens.onBrandContainer,
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, bottom = 8.dp)
            .heightIn(min = tokens.minTouchTarget),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 38.dp)
                .clip(RoundedCornerShape(19.dp))
                .background(tokens.brandContainer)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                ) {
                    runCatching { focusRequester.requestFocus() }
                }
                .padding(
                    start = 13.dp,
                    end = if (query.isNotEmpty()) 40.dp else 13.dp,
                    top = 6.dp,
                    bottom = 6.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = ChatIcons.Search,
                contentDescription = null,
                tint = tokens.onBrandContainer,
                modifier = Modifier.size(15.dp),
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = "搜索会话",
                        color = tokens.onBrandContainer,
                        style = placeholderStyle,
                        maxLines = 1,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .testTag("history_search_input")
                        .semantics { contentDescription = "搜索会话" },
                    textStyle = textStyle,
                    cursorBrush = SolidColor(tokens.brand),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                )
            }
        }
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .sizeIn(minWidth = tokens.minTouchTarget, minHeight = tokens.minTouchTarget)
                    .clip(CircleShape)
                    .testTag("history_search_clear")
                    .semantics { contentDescription = "清除搜索" }
                    .clickable {
                        onQueryChange("")
                        runCatching { focusRequester.requestFocus() }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = ChatIcons.Close,
                    contentDescription = null,
                    tint = tokens.onBrandContainer,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun HistoryEmptyState(tokens: ChatVisualTokens) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("history_empty_state"),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "还没有历史会话",
            color = tokens.emptyStateContent,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(24.dp),
        )
    }
}

@Composable
private fun SearchEmptyState(
    tokens: ChatVisualTokens,
    onClear: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("history_search_empty")
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "未找到相关会话",
            color = tokens.statusContent,
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .sizeIn(minHeight = tokens.minTouchTarget)
                .clip(RoundedCornerShape(19.dp))
                .background(tokens.brandContainer)
                .testTag("history_search_clear_empty")
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClear,
                )
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "清除搜索",
                color = tokens.onBrandContainer,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            )
        }
    }
}

@Composable
private fun HistorySectionsList(
    sections: List<HistorySection>,
    currentConversationId: Long?,
    now: Long,
    zone: ZoneId,
    tokens: ChatVisualTokens,
    onSelectConversation: (Long) -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("history_list"),
        contentPadding = PaddingValues(vertical = 6.dp),
    ) {
        sections.forEach { section ->
            item(key = "group_${section.group.name}") {
                Text(
                    text = section.group.title,
                    color = tokens.statusContent,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.sp,
                    ),
                    modifier = Modifier.padding(start = 18.dp, end = 16.dp, top = 10.dp, bottom = 4.dp),
                )
            }
            items(section.items, key = { it.id }) { conversation ->
                ConversationRow(
                    conversation = conversation,
                    isCurrent = conversation.id == currentConversationId,
                    timeLabel = HistoryFormatter.timeLabel(conversation.updatedAt, now, zone),
                    tokens = tokens,
                    onClick = { onSelectConversation(conversation.id) },
                )
            }
        }
    }
}

@Composable
private fun ConversationRow(
    conversation: HistoryConversationUiModel,
    isCurrent: Boolean,
    timeLabel: String,
    tokens: ChatVisualTokens,
    onClick: () -> Unit,
) {
    val rowShape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 2.dp)
            .testTag("history_item_${conversation.id}")
            .clip(rowShape)
            .then(if (isCurrent) Modifier.background(tokens.brandContainer) else Modifier)
            .clickable(onClick = onClick)
            .sizeIn(minHeight = tokens.minTouchTarget),
    ) {
        if (isCurrent) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(tokens.brand)
                        .testTag("history_current_badge"),
                )
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = conversation.title,
                    color = if (isCurrent) tokens.onBrandContainer else tokens.aiBubbleContent,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = timeLabel,
                    color = tokens.statusContent,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
            }
            Text(
                text = conversation.preview,
                color = if (isCurrent) tokens.onBrandContainer else tokens.statusContent,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun NewConversationButton(
    tokens: ChatVisualTokens,
    onClick: () -> Unit,
) {
    val brush = remember(tokens.userBubbleStart, tokens.userBubbleEnd) {
        Brush.linearGradient(listOf(tokens.userBubbleStart, tokens.userBubbleEnd))
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .testTag("history_new_conversation")
                .fillMaxWidth()
                .sizeIn(minHeight = tokens.minTouchTarget)
                .clip(RoundedCornerShape(24.dp))
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 42.dp)
                    .clip(RoundedCornerShape(21.dp))
                    .background(brush)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = ChatIcons.Plus,
                    contentDescription = null,
                    tint = tokens.userBubbleContent,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "新建会话",
                    color = tokens.userBubbleContent,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
    }
}

private fun areSystemAnimationsEnabled(context: android.content.Context): Boolean =
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) != 0f
