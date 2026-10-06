package com.alchera.facesdk.device.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.alchera.facesdk.device.core.EngineError
import com.alchera.facesdk.device.core.MaskCheck
import com.alchera.facesdk.device.core.ThresholdCheck
import java.util.Locale

@Composable
internal fun StepPage(
    step: Int,
    title: String,
    description: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item { StepIndicator(step) }
        item {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
        item { Column(verticalArrangement = Arrangement.spacedBy(14.dp), content = content) }
    }
}

@Composable
internal fun StepIndicator(current: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        (1..4).forEach { step ->
            // 최소 크기만 두어 큰 글씨에서도 숫자가 원 밖으로 나가지 않는다.
            Box(
                modifier = Modifier
                    .sizeIn(minWidth = 28.dp, minHeight = 28.dp)
                    .clip(CircleShape)
                    .background(if (step <= current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    step.toString(),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    color = if (step <= current) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (step < 4) {
                Box(
                    modifier = Modifier
                        .width(34.dp)
                        .height(2.dp)
                        .background(if (step < current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant),
                )
            }
        }
    }
}

@Composable
internal fun CroppedReferencePreview(jpeg: ByteArray, compact: Boolean = false) {
    val bitmap = remember(jpeg) { BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) }
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        if (bitmap == null) {
            Box(modifier = Modifier.fillMaxWidth().height(if (compact) 120.dp else 240.dp), contentAlignment = Alignment.Center) {
                Text("croppedFace preview를 decode할 수 없습니다.", color = MaterialTheme.colorScheme.error)
            }
        } else {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "croppedFace width 150 ratio 0.25",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) 120.dp else 240.dp),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

@Composable
internal fun SectionCard(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            content()
        }
    }
}

@Composable
internal fun MetricRow(label: String, value: String) {
    LabelValueRow(label, value)
}

/** 오류와 해결 방법. 재활성화 경고처럼 사용자가 행동하기 전에 알아야 할 내용은 hint에 있으므로 함께 보여 준다. */
@Composable
internal fun CompactError(error: EngineError) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.error, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            "${error.code}: ${error.message}",
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
        )
        error.recoveryHint?.let {
            Text(it, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodySmall)
        }
    }
}

internal fun modeLabel(mode: SampleMode?): String = when (mode) {
    SampleMode.CLIENT -> "Client Mode"
    SampleMode.SERVER -> "Server Mode"
    null -> "Mode 미선택"
}

internal fun thresholdText(check: ThresholdCheck, format: String = "%.4f"): String =
    "$format / $format · %s".format(Locale.US, check.confidence, check.threshold, passLabel(check.isValid))

internal fun maskText(check: MaskCheck): String =
    "%.4f / %.4f · %s".format(
        Locale.US,
        check.confidence,
        check.threshold,
        if (check.isMasked) "MASK" else "CLEAR",
    )

internal fun passLabel(value: Boolean?): String = when (value) {
    true -> "PASS"
    false -> "FAIL"
    null -> "N/A"
}
