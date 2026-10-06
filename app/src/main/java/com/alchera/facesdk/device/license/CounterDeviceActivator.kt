package com.alchera.facesdk.device.license

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.alchera.facesdk.device.core.ActivationInfo
import com.alchera.facesdk.device.core.DeviceActivator
import com.alchera.facesdk.device.core.EngineError
import com.alchera.facesdk.device.core.EngineErrorCode
import com.alchera.facesdk.device.core.EngineResult
import com.alchera.facesdk.device.core.EngineStage
import com.alchera.facesdk.device.diagnostics.logInfo
import com.alchera.facesdk.device.diagnostics.logWarn
import com.alchera.facesdk.device.license.fido.CtapHid
import com.alchera.facesdk.device.license.fido.TrustKeyAdmin
import com.alchera.facesdk.device.model.ModelStore
import com.alcherainc.facesdk.FaceSDK
import com.alcherainc.license.Activator
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * COUNTER 라이선스 활성화(보안키 사용 횟수 1회 차감). 고객 sample `MainActivity.activate()`를 옮긴 것이다.
 *
 * 순서(COUNTER 가이드 §13-2, 바꾸면 안 된다):
 * `2 확인 → ReadCounterFile(1) → assertionAny(터치) → PIN → delete → enumerate 확인 → SetDeviceBinding`
 * 그다음 `Initialize`는 [com.alchera.facesdk.device.engine.AndroidFaceEngine]이 부른다.
 *
 * - 이미 활성화된 기기(`2` 있음)는 키를 읽지 않고 `SetDeviceBinding(device_id, "")`만 한다.
 * - 횟수 차감(credential 삭제)이 확인되기 전에는 binding도 Initialize도 하지 않는다(§14 ④).
 * - 키를 기다리고 터치를 기다리는 동안 호출 thread를 막으므로 UI thread에서 부르면 안 된다(§14 ⑨).
 *
 * @param deviceIdSuffix 시험용. "X" 등을 붙이면 `DeviceChanged`를 재현할 수 있다.
 */
class CounterDeviceActivator(
    context: Context,
    private val pinPrompt: PinPrompt = PinPrompt { _, _ -> null },
    private val deviceIdSuffix: String = "",
) : DeviceActivator {
    private val appContext = context.applicationContext

    override suspend fun activate(
        modelDirectory: File,
        progress: (String) -> Unit,
    ): EngineResult<ActivationInfo> {
        // device_id는 재설치 뒤에도 같아야 한다. ANDROID_ID는 서명 키·사용자·기기마다 다르다(§14 ①).
        val deviceId = Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID).orEmpty() +
            deviceIdSuffix

        if (File(modelDirectory, ModelStore.ACTIVATION_FILE).isFile) {
            progress("활성화된 기기입니다. 보안키 확인을 건너뜁니다.")
            logInfo("activation SKIP (2 exists)")
            bind(deviceId, "")
            return EngineResult.Success(ActivationInfo(deviceId, alreadyActivated = true))
        }

        progress("사용 가능 횟수 목록(1)을 읽습니다.")
        val one = try {
            CounterFile.read(
                Activator(),
                File(modelDirectory, LICENSE_FILE).absolutePath,
                File(modelDirectory, SLOT_LIST_FILE).absolutePath,
            )
        } catch (error: RuntimeException) {
            return failure(
                "사용 가능 횟수 목록(1)을 읽지 못했습니다: ${error.message}",
                "license.cer와 1이 같은 라이선스(unique_number)로 발급됐는지 확인하세요.",
                error,
            )
        }
        logInfo("activation 1 N=${one.n} slots=${one.credIds.size} lic=${one.licNum}")

        val usb = appContext.getSystemService(Context.USB_SERVICE) as UsbManager
        progress("보안키를 연결하세요 (${USB_WAIT_SEC}초)")
        val device = waitKey(usb)
            ?: return failure(
                "보안키 없음: ${USB_WAIT_SEC}초 안에 USB 보안키(HID)를 찾지 못했습니다.",
                "T110을 연결한 뒤 앱을 다시 실행하거나 설정에서 다시 초기화하세요.",
            )
        progress("USB 권한을 허용하세요.")
        if (!requestPermission(usb, device)) {
            return failure("USB 권한 거부", "보안키를 다시 꽂고 권한 창에서 허용을 누르세요.")
        }

        return try {
            TrustKeyAdmin(usb, device).use { key -> consumeSlot(key, one, deviceId, progress) }
        } catch (error: TrustKeyAdmin.CtapException) {
            val hint = when (error.status) {
                STATUS_NO_CREDENTIALS -> "남은 횟수가 없거나 이 라이선스로 발급되지 않은 키입니다."
                STATUS_PIN_BLOCKED, STATUS_PIN_AUTH_BLOCKED -> "PIN이 잠겼습니다. 0x34는 키를 다시 꽂으면 풀리고, 0x32는 키 리셋 외에 방법이 없습니다."
                STATUS_USER_ACTION_TIMEOUT -> "${TrustKeyAdmin.TOUCH_TIMEOUT_MS / 1000}초 안에 키를 터치하지 않았습니다."
                else -> null
            }
            failure("보안키 오류: ${error.message}", hint, error)
        } catch (error: IOException) {
            // PIN 입력 취소 · 삭제 실패 · USB 통신 오류. 차감 전이면 남은 횟수는 그대로다.
            failure("활성화 중단: ${error.message}", null, error)
        }
    }

    private fun consumeSlot(
        key: TrustKeyAdmin,
        one: CounterFile.Content,
        deviceId: String,
        progress: (String) -> Unit,
    ): EngineResult<ActivationInfo> {
        progress("보안키를 터치하세요 (${TrustKeyAdmin.TOUCH_TIMEOUT_MS / 1000}초)")
        val slot = key.assertionAny(one.credIds).credId
        if (!CounterFile.contains(one.credIds, slot)) {
            return failure("보안키가 돌려준 credId가 사용 가능 횟수 목록(1)에 없습니다.", "이 라이선스로 발급된 키인지 확인하세요.")
        }

        progress("보안키 PIN을 입력하세요.")
        val info = key.getInfo()
        // PinProvider는 동기 호출이다. 이 thread는 이미 백그라운드(Dispatchers.IO)이므로 여기서 막아도 된다.
        key.pinToken(info.protocol) { retries, reason -> runBlocking { pinPrompt.requestPin(retries, reason) } }

        progress("사용 횟수 1회를 차감합니다.")
        key.delete(slot)
        // 차감이 실제로 반영됐는지 다시 센다. 지운 credential이 남아 있으면 Initialize를 부르지 않는다.
        val after = CounterFile.intersect(one.credIds, key.enumerate(TrustKeyAdmin.RP_ID))
        if (CounterFile.contains(after, slot)) throw IOException("차감한 credential이 키에 남아 있음")

        val slotHex = hex(slot)
        logInfo("activation OK slot=${slotHex.take(16)}.. remaining=${after.size}/${one.n}")
        bind(deviceId, slotHex)
        return EngineResult.Success(
            ActivationInfo(
                deviceId = deviceId,
                alreadyActivated = false,
                consumedSlotHex = slotHex,
                remainingSlots = after.size,
            ),
        )
    }

    /** 결과는 로그로만 남긴다. 성패는 이어지는 `Initialize`가 판정한다. */
    private fun bind(deviceId: String, trustKey: String) {
        val result = FaceSDK.SetDeviceBinding(deviceId, trustKey)
        val keyLabel = if (trustKey.isEmpty()) "\"\"" else "credId=${trustKey.take(16)}.."
        logInfo("SetDeviceBinding($deviceId, $keyLabel) result=${result.result} err=${result.last_error}")
    }

    /** HID interface가 있는 USB 기기가 나타날 때까지 1초 간격으로 본다. */
    private suspend fun waitKey(usb: UsbManager): UsbDevice? {
        repeat(USB_WAIT_SEC) {
            usb.deviceList.values.firstOrNull { CtapHid.findHidInterface(it) != null }?.let { return it }
            delay(1_000)
        }
        return null
    }

    private suspend fun requestPermission(usb: UsbManager, device: UsbDevice): Boolean {
        if (usb.hasPermission(device)) return true
        return suspendCancellableCoroutine { continuation ->
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    appContext.unregisterReceiver(this)
                    if (continuation.isActive) {
                        continuation.resume(intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false))
                    }
                }
            }
            ContextCompat.registerReceiver(
                appContext,
                receiver,
                IntentFilter(ACTION_USB_PERMISSION),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            continuation.invokeOnCancellation { runCatching { appContext.unregisterReceiver(receiver) } }
            // 시스템이 결과 extra를 채워 넣으므로 API 31+에서는 MUTABLE이어야 한다.
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val intent = Intent(ACTION_USB_PERMISSION).setPackage(appContext.packageName)
            usb.requestPermission(device, PendingIntent.getBroadcast(appContext, 0, intent, flags))
        }
    }

    private fun failure(message: String, hint: String?, cause: Throwable? = null): EngineResult.Failure {
        logWarn("activation 실패: $message", cause)
        return EngineResult.Failure(
            EngineError(
                code = EngineErrorCode.CUSTOMER_AUTH_FAILED,
                stage = EngineStage.DEVICE_ACTIVATION,
                message = message,
                recoveryHint = hint,
                cause = cause,
            ),
        )
    }

    private companion object {
        const val LICENSE_FILE = "license.cer"
        const val SLOT_LIST_FILE = "1"
        const val USB_WAIT_SEC = 60
        const val ACTION_USB_PERMISSION = "com.alchera.facesdk.device.USB_PERMISSION"

        const val STATUS_NO_CREDENTIALS = 0x2E
        const val STATUS_USER_ACTION_TIMEOUT = 0x2F
        const val STATUS_PIN_BLOCKED = 0x32
        const val STATUS_PIN_AUTH_BLOCKED = 0x34

        fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
