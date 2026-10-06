package com.alchera.facesdk.device.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.alchera.facesdk.device.license.PinRequestRelay

/**
 * COUNTER 첫 활성화의 보안키 PIN 입력창.
 *
 * 틀린 PIN이면 같은 요청이 [PinRequestRelay.Request.reason]과 함께 다시 온다.
 * 입력값은 [onSubmit]으로만 넘기고 어디에도 남기지 않는다. 남은 시도가 0이 되면 키를 리셋해야 하고
 * 그때 남은 사용 횟수가 모두 사라지므로 남은 시도 횟수를 눈에 띄게 보여준다.
 */
@Composable
internal fun PinDialog(request: PinRequestRelay.Request, onSubmit: (String?) -> Unit) {
    // 다시 묻는 요청이 오면 이전 입력을 비운다.
    var pin by remember(request) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = {},
        title = { Text("보안키 PIN") },
        text = {
            Column {
                request.reason?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(6.dp))
                }
                Text("남은 시도 ${request.retries}회", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    label = { Text("PIN") },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSubmit(pin) }, enabled = pin.isNotEmpty()) { Text("확인") }
        },
        dismissButton = {
            TextButton(onClick = { onSubmit(null) }) { Text("취소") }
        },
    )
}
