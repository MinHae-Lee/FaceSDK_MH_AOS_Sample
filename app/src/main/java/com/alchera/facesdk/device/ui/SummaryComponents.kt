package com.alchera.facesdk.device.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/*
 * 요약 화면 공통 부품. 화면 폭과 시스템 글자 크기가 바뀌어도 잘리지 않도록
 * 고정 크기 대신 최소 크기와 weight만 쓴다.
 */

/**
 * 이름표와 값을 한 줄에 놓는다. 둘 다 weight를 받아 어느 한쪽이 상대를 0폭으로 밀어내지 못한다.
 *
 * `SpaceBetween`만 쓰면 이름표가 긴 경우(예: `antispoofingFaceQualityThreshold`) 값이 남은 몇 dp에
 * 한 글자씩 줄바꿈된다. 값은 넘치면 자기 칸 안에서 줄을 바꾸고 오른쪽 정렬을 유지한다.
 */
@Composable
internal fun LabelValueRow(
    label: String,
    value: String,
    labelStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    valueStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    labelColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    valueColor: Color = Color.Unspecified,
    monospaceValue: Boolean = true,
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(label, modifier = Modifier.weight(1f), style = labelStyle, color = labelColor)
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            modifier = Modifier.weight(1f, fill = false),
            style = valueStyle,
            color = valueColor,
            fontFamily = if (monospaceValue) FontFamily.Monospace else null,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
        )
    }
}

/** 결과 화면 맨 위. 아이콘·제목·이유 한 줄만으로 통과 여부와 다음 행동을 알 수 있게 한다. */
@Composable
internal fun VerdictHeader(summary: ResultSummary) {
    val (container, onContainer) = when (summary.verdict) {
        Verdict.PASS -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        Verdict.FAIL -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        Verdict.PENDING -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = container) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 고정 size 대신 최소 크기만 둔다. 글자 크기를 키워도 기호가 원 밖으로 나가지 않는다.
            Box(
                modifier = Modifier
                    .sizeIn(minWidth = 64.dp, minHeight = 64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center,
            ) {
                when (summary.verdict) {
                    Verdict.PENDING -> CircularProgressIndicator(modifier = Modifier.size(32.dp), strokeWidth = 3.dp)
                    else -> Text(
                        if (summary.verdict == Verdict.PASS) "✓" else "✕",
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (summary.verdict == Verdict.PASS) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                }
            }
            Spacer(Modifier.size(12.dp))
            Text(
                summary.title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = onContainer,
                textAlign = TextAlign.Center,
            )
            summary.reason?.let {
                Spacer(Modifier.size(6.dp))
                Text(it, style = MaterialTheme.typography.bodyLarge, color = onContainer, textAlign = TextAlign.Center)
            }
        }
    }
}

/** 핵심 수치 2~3개. 좁은 화면이나 큰 글씨에서는 다음 줄로 내려간다. */
@Composable
internal fun SummaryTiles(tiles: List<SummaryTileData>) {
    if (tiles.isEmpty()) return
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        maxItemsInEachRow = 3,
    ) {
        tiles.forEach { tile ->
            Surface(
                modifier = Modifier
                    .widthIn(min = 96.dp)
                    .weight(1f),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(modifier = Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        tile.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(tile.value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Spacer(Modifier.size(6.dp))
                    PassBadge(tile.passed)
                }
            }
        }
    }
}

@Composable
private fun PassBadge(passed: Boolean?) {
    val (text, color) = when (passed) {
        true -> "통과" to MaterialTheme.colorScheme.secondary
        false -> "미달" to MaterialTheme.colorScheme.error
        null -> "–" to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(
        text,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 10.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = color,
    )
}

/** 촬영 중 확인 항목. 통과 ✓, 미달 ✕, 판정 불가 –. */
@Composable
internal fun CaptureCheckRow(checks: CaptureChecks) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CheckChip("위치", checks.position)
        CheckChip("각도", checks.pose)
        CheckChip("품질", checks.quality)
    }
}

@Composable
private fun CheckChip(label: String, passed: Boolean?) {
    val (mark, color) = when (passed) {
        true -> "✓" to MaterialTheme.colorScheme.secondary
        false -> "✕" to MaterialTheme.colorScheme.error
        null -> "–" to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(
        "$mark $label",
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = color,
    )
}

/**
 * 원시 수치를 접어 두는 칸. 기본은 접힘이다. 고객은 요약만 보고, 개발자는 펼쳐서 기존 값을 그대로 본다.
 * 화면 회전에도 펼침 상태를 유지한다.
 */
@Composable
internal fun DetailsSection(
    title: String = "자세히 보기",
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable(title) { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
            Text(if (expanded) "$title ▴" else "$title ▾")
        }
        if (expanded) content()
    }
}
