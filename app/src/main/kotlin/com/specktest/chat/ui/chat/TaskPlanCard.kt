package com.specktest.chat.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.specktest.chat.domain.tasks.TaskPlanStatus
import com.specktest.chat.domain.tasks.TaskStatus
import com.specktest.chat.ui.components.ChatIcons
import com.specktest.chat.ui.theme.ChatVisualTokens

@Composable
fun TaskPlanCard(
    messageId: Long,
    plan: TaskPlanUiModel,
    tokens: ChatVisualTokens,
    toolInvocations: List<ToolInvocationUiModel> = emptyList(),
    modifier: Modifier = Modifier,
) {
    val summary = planSummary(plan)
    val stepModels = buildTaskStepToolUiModels(plan, toolInvocations)
    var expanded by rememberSaveable(messageId, plan.planId) {
        mutableStateOf(CardCollapsePolicy.DEFAULT_EXPANDED)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("task_plan_card_$messageId"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .sizeIn(minHeight = tokens.minTouchTarget)
                .testTag("task_plan_summary_$messageId")
                .clickable(role = Role.Button) {
                    expanded = CardCollapsePolicy.toggled(expanded)
                }
                .semantics {
                    contentDescription = "任务计划，${summary.metaText}"
                    stateDescription = if (expanded) "已展开" else "已收起"
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PlanStatusGlyph(plan = plan, summary = summary, tokens = tokens)
            Text(
                text = "任务计划",
                color = tokens.aiBubbleContent,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = summary.metaText,
                color = if (summary.isFailure) tokens.errorContent else tokens.statusContent,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = ChatIcons.ChevronDown,
                contentDescription = if (expanded) "收起任务步骤" else "展开任务步骤",
                tint = tokens.statusContent,
                modifier = Modifier
                    .size(14.dp)
                    .graphicsLayer { rotationZ = if (expanded) 180f else 0f }
                    .testTag("task_plan_toggle_$messageId"),
            )
        }

        if (expanded) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!plan.goal.isNullOrBlank()) {
                    Text(
                        text = plan.goal,
                        color = tokens.statusContent,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                stepModels.forEach { model ->
                    TaskStepRow(
                        messageId = messageId,
                        planId = plan.planId,
                        model = model,
                        tokens = tokens,
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(tokens.outline),
        )
    }
}

@Composable
private fun PlanStatusGlyph(
    plan: TaskPlanUiModel,
    summary: PlanSummaryUi,
    tokens: ChatVisualTokens,
) {
    Box(
        modifier = Modifier
            .size(18.dp)
            .clip(CircleShape)
            .background(
                when {
                    summary.isActive -> tokens.brandContainer
                    summary.isFailure -> tokens.errorContent.copy(alpha = 0.14f)
                    plan.status == TaskPlanStatus.COMPLETED -> tokens.successContainer
                    else -> tokens.surface
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        when {
            summary.isActive -> CircularProgressIndicator(
                modifier = Modifier.size(11.dp),
                strokeWidth = 1.5.dp,
                color = tokens.brand,
            )

            summary.isFailure -> Icon(
                imageVector = ChatIcons.Close,
                contentDescription = null,
                tint = tokens.errorContent,
                modifier = Modifier.size(11.dp),
            )

            plan.status == TaskPlanStatus.COMPLETED -> Icon(
                imageVector = ChatIcons.Check,
                contentDescription = null,
                tint = tokens.successContent,
                modifier = Modifier.size(11.dp),
            )

            else -> Icon(
                imageVector = ChatIcons.Close,
                contentDescription = null,
                tint = tokens.statusContent,
                modifier = Modifier.size(11.dp),
            )
        }
    }
}

@Composable
private fun TaskStepRow(
    messageId: Long,
    planId: Long,
    model: TaskStepToolUiModel,
    tokens: ChatVisualTokens,
) {
    val step = model.step
    val uriHandler = LocalUriHandler.current
    var sourcesExpanded by rememberSaveable(
        messageId,
        planId,
        step.taskKey,
        step.stepOrder,
        step.toolName,
    ) {
        mutableStateOf(false)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("task_step_${step.taskKey}"),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(tokens.brandContainer)
                    .padding(horizontal = 6.dp, vertical = 1.dp)
                    .testTag("task_step_label_${step.taskKey}"),
            ) {
                Text(
                    text = model.taskLabel,
                    color = tokens.onBrandContainer,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
            }
            Text(
                text = step.title.ifBlank { step.taskKey },
                color = tokens.aiBubbleContent,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TaskStepStatus(status = step.status, taskKey = step.taskKey, tokens = tokens)
        }

        val meta = buildString {
            append(model.toolDisplayName)
            model.dependencyLabels.forEach { label ->
                append(" · $label")
            }
            if (model.parallelizable) append(" · 可并行")
        }
        Text(
            text = meta,
            color = tokens.statusContent,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        if (model.resultText.isNotBlank()) {
            Text(
                text = "结果：${model.resultText}",
                color = if (model.isFailure) tokens.errorContent else tokens.aiBubbleContent,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("task_step_result_${step.taskKey}"),
            )
        }

        if (model.truncated) {
            Text(
                text = "结果已截断",
                color = tokens.statusContent,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.testTag("task_step_truncated_${step.taskKey}"),
            )
        }

        if (model.showSourcesAction) {
            Row(
                modifier = Modifier
                    .sizeIn(minHeight = tokens.minTouchTarget)
                    .testTag("task_step_sources_toggle_${step.taskKey}")
                    .clickable(role = Role.Button) {
                        sourcesExpanded = !sourcesExpanded
                    }
                    .semantics {
                        stateDescription = if (sourcesExpanded) "已展开来源" else "已收起来源"
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (sourcesExpanded) {
                        "收起来源"
                    } else {
                        "查看 ${model.sourceCount} 条来源"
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
                        .graphicsLayer { rotationZ = if (sourcesExpanded) 180f else 0f },
                )
            }

            if (sourcesExpanded) {
                val visible = visibleSources(model.sources, expanded = true)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    visible.forEach { source ->
                        TaskSourceRow(
                            taskKey = step.taskKey,
                            source = source,
                            tokens = tokens,
                            onOpen = { url -> runCatching { uriHandler.openUri(url) } },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskStepStatus(
    status: TaskStatus,
    taskKey: String,
    tokens: ChatVisualTokens,
) {
    Row(
        modifier = Modifier.testTag("task_step_status_$taskKey"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        when (status) {
            TaskStatus.SUCCESS -> Icon(
                imageVector = ChatIcons.Check,
                contentDescription = null,
                tint = tokens.successContent,
                modifier = Modifier.size(11.dp),
            )

            TaskStatus.RUNNING -> CircularProgressIndicator(
                modifier = Modifier.size(10.dp),
                strokeWidth = 1.5.dp,
                color = tokens.brand,
            )

            TaskStatus.FAILED -> Icon(
                imageVector = ChatIcons.Close,
                contentDescription = null,
                tint = tokens.errorContent,
                modifier = Modifier.size(11.dp),
            )

            else -> Unit
        }
        Text(
            text = taskStatusLabel(status),
            color = when (status) {
                TaskStatus.FAILED -> tokens.errorContent
                TaskStatus.SUCCESS -> tokens.successContent
                TaskStatus.RUNNING -> tokens.brand
                else -> tokens.statusContent
            },
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}

@Composable
private fun TaskSourceRow(
    taskKey: String,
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
            .testTag("task_source_${taskKey}_${source.index}"),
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
                    modifier = Modifier.testTag("task_source_domain_${taskKey}_${source.index}"),
                )
            }
        }
    }
}

private fun taskStatusLabel(status: TaskStatus): String = when (status) {
    TaskStatus.PENDING -> "待执行"
    TaskStatus.RUNNING -> "执行中"
    TaskStatus.SUCCESS -> "成功"
    TaskStatus.FAILED -> "失败"
    TaskStatus.CANCELLED -> "已取消"
    TaskStatus.SKIPPED -> "已跳过"
}
