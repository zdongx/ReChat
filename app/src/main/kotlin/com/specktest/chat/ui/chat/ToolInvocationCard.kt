package com.specktest.chat.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.specktest.chat.domain.models.ToolInvocationStatus
import com.specktest.chat.ui.components.ChatIcons
import com.specktest.chat.ui.theme.ChatVisualTokens

@Composable
fun ToolInvocationCard(
    invocation: ToolInvocationUiModel,
    tokens: ChatVisualTokens,
    modifier: Modifier = Modifier,
) {
    val uriHandler = LocalUriHandler.current
    var expanded by rememberSaveable(invocation.id) {
        mutableStateOf(CardCollapsePolicy.DEFAULT_EXPANDED)
    }
    var showAllSources by rememberSaveable(invocation.id) { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("tool_card_${invocation.id}"),
        color = tokens.pageBackground,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, tokens.outline),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .sizeIn(minHeight = tokens.minTouchTarget)
                    .testTag("tool_card_header_${invocation.id}")
                    .clickable(role = Role.Button) {
                        expanded = CardCollapsePolicy.toggled(expanded)
                    }
                    .semantics {
                        contentDescription = if (expanded) {
                            "收起${invocation.displayName}详情"
                        } else {
                            "展开${invocation.displayName}详情"
                        }
                        stateDescription = if (expanded) "已展开" else "已收起"
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(tokens.brandContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = toolIcon(invocation.toolName),
                        contentDescription = null,
                        tint = tokens.onBrandContainer,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Text(
                    text = invocation.displayName,
                    color = tokens.aiBubbleContent,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                ToolStatusBadge(
                    status = invocation.status,
                    tokens = tokens,
                    modifier = Modifier.testTag("tool_status_${invocation.id}"),
                )
                Icon(
                    imageVector = ChatIcons.ChevronDown,
                    contentDescription = null,
                    tint = tokens.statusContent,
                    modifier = Modifier
                        .size(14.dp)
                        .graphicsLayer { rotationZ = if (expanded) 180f else 0f },
                )
            }

            if (expanded) {
                if (invocation.argumentsSummary.isNotBlank()) {
                    Text(
                        text = invocation.argumentsSummary,
                        color = tokens.statusContent,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tool_argument_summary_${invocation.id}"),
                    )
                }

                val presentation = resultPresentation(invocation)
                val display = if (
                    invocation.status == ToolInvocationStatus.CANCELLED &&
                    presentation is ToolResultPresentation.SuccessSummary &&
                    invocation.resultSummary.isNullOrBlank()
                ) {
                    ToolResultPresentation.SuccessSummary("已取消")
                } else {
                    presentation
                }
                val showResult = display is ToolResultPresentation.Failure ||
                    invocation.status != ToolInvocationStatus.RUNNING ||
                    !invocation.resultSummary.isNullOrBlank() ||
                    invocation.sources.isNotEmpty()
                if (showResult) {
                    ToolResultContent(
                        invocationId = invocation.id,
                        presentation = display,
                        tokens = tokens,
                    )
                }

                if (invocation.truncated) {
                    Text(
                        text = "结果已截断",
                        color = tokens.statusContent,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.testTag("tool_truncated_${invocation.id}"),
                    )
                }

                if (display !is ToolResultPresentation.Failure && invocation.sources.isNotEmpty()) {
                    val visible = visibleSources(invocation.sources, expanded = showAllSources)
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        visible.forEach { source ->
                            SourceRow(
                                invocationId = invocation.id,
                                source = source,
                                tokens = tokens,
                                onOpen = { url ->
                                    runCatching { uriHandler.openUri(url) }
                                },
                            )
                        }
                    }
                    if (invocation.sources.size > DEFAULT_VISIBLE_SOURCE_COUNT) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .sizeIn(minHeight = tokens.minTouchTarget)
                                .testTag("tool_show_all_sources_${invocation.id}")
                                .clickable(role = Role.Button) { showAllSources = !showAllSources }
                                .semantics {
                                    stateDescription = if (showAllSources) "已展开全部来源" else "已收起剩余来源"
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = if (showAllSources) {
                                    "收起来源"
                                } else {
                                    "查看全部 ${invocation.sources.size} 条来源"
                                },
                                color = tokens.markdownLinkColor,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                imageVector = ChatIcons.ChevronDown,
                                contentDescription = null,
                                tint = tokens.markdownLinkColor,
                                modifier = Modifier
                                    .size(13.dp)
                                    .graphicsLayer { rotationZ = if (showAllSources) 180f else 0f },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolStatusBadge(
    status: ToolInvocationStatus,
    tokens: ChatVisualTokens,
    modifier: Modifier = Modifier,
) {
    val container = when (status) {
        ToolInvocationStatus.RUNNING -> tokens.brandContainer
        ToolInvocationStatus.SUCCESS -> tokens.successContainer
        ToolInvocationStatus.FAILED -> tokens.errorContent.copy(alpha = 0.14f)
        ToolInvocationStatus.CANCELLED -> tokens.surface
    }
    val content = when (status) {
        ToolInvocationStatus.RUNNING -> tokens.onBrandContainer
        ToolInvocationStatus.SUCCESS -> tokens.successContent
        ToolInvocationStatus.FAILED -> tokens.errorContent
        ToolInvocationStatus.CANCELLED -> tokens.statusContent
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(container)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        when (status) {
            ToolInvocationStatus.RUNNING -> CircularProgressIndicator(
                modifier = Modifier.size(10.dp),
                strokeWidth = 1.5.dp,
                color = tokens.brand,
            )

            ToolInvocationStatus.SUCCESS -> Icon(
                imageVector = ChatIcons.Check,
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(11.dp),
            )

            ToolInvocationStatus.FAILED -> Icon(
                imageVector = ChatIcons.Close,
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(11.dp),
            )

            ToolInvocationStatus.CANCELLED -> Unit
        }
        Text(
            text = toolStatusLabel(status),
            color = content,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
        )
    }
}

@Composable
private fun ToolResultContent(
    invocationId: Long,
    presentation: ToolResultPresentation,
    tokens: ChatVisualTokens,
) {
    when (presentation) {
        is ToolResultPresentation.Failure -> {
            Text(
                text = presentation.message,
                color = tokens.errorContent,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tool_result_summary_$invocationId"),
            )
        }

        is ToolResultPresentation.SuccessSummary -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tool_result_summary_$invocationId"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = presentation.text,
                    color = tokens.aiBubbleContent,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (presentation.showSourceCount && presentation.sourceCount != null) {
                    Text(
                        text = "来源 ${presentation.sourceCount}",
                        color = tokens.statusContent,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun SourceRow(
    invocationId: Long,
    source: SourceUiModel,
    tokens: ChatVisualTokens,
    onOpen: (String) -> Unit,
) {
    val clickableUrl = source.url.takeIf { it.isNotBlank() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .sizeIn(minHeight = tokens.minTouchTarget)
            .clip(RoundedCornerShape(8.dp))
            .background(tokens.surface)
            .clickable(enabled = clickableUrl != null, role = Role.Button) {
                clickableUrl?.let(onOpen)
            }
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .testTag("tool_source_${invocationId}_${source.index}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(tokens.brandContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = source.index.toString(),
                color = tokens.onBrandContainer,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = source.title,
                color = tokens.aiBubbleContent,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (source.domain.isNotBlank()) {
                Text(
                    text = source.domain,
                    color = tokens.statusContent,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("tool_source_domain_${invocationId}_${source.index}"),
                )
            }
        }
    }
}

private fun toolIcon(toolName: String): ImageVector = when (toolName) {
    "web_search" -> ChatIcons.Search
    "calculator" -> ChatIcons.Calculator
    "current_time" -> ChatIcons.Clock
    else -> ChatIcons.Spark
}

private fun toolStatusLabel(status: ToolInvocationStatus): String = when (status) {
    ToolInvocationStatus.RUNNING -> "调用中"
    ToolInvocationStatus.SUCCESS -> "成功"
    ToolInvocationStatus.FAILED -> "失败"
    ToolInvocationStatus.CANCELLED -> "已取消"
}
