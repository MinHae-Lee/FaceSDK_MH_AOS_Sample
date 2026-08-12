package com.alchera.facesdk.device.diagnostics

import android.os.SystemClock
import com.alchera.facesdk.device.core.DetectionReport
import com.alchera.facesdk.device.core.EngineError
import com.alchera.facesdk.device.core.FaceFrame
import com.alchera.facesdk.device.core.FaceResultCode
import com.alchera.facesdk.device.core.FaceValidationInfo
import com.alchera.facesdk.device.core.FrameOrientation
import com.alchera.facesdk.device.core.InferenceStages
import java.util.Locale

/** camera frame이 SDK까지 도달하지 못한 이유. */
enum class FrameDropReason(val label: String) {
    /** engine이 아직 READY가 아니다. 초기화가 끝나기 전이거나 실패한 상태. */
    ENGINE_NOT_READY("notReady"),

    /** 직전 frame의 추론이 끝나지 않아 건너뛰었다. 추론이 camera fps를 못 따라간다는 뜻. */
    PREVIOUS_FRAME_BUSY("busy"),

    /** `ImageProxy` → NV21 변환이 실패했다. */
    CONVERSION_FAILED("convert"),
}

/**
 * "카메라는 뜨는데 얼굴이 잡히지 않는" 상황의 원인을 좁히기 위한 frame pipeline 계측.
 *
 * 검출이 안 될 때 확인해야 하는 지점은 네 곳이고, 각각을 아래 항목으로 구분할 수 있다.
 *
 * | 확인할 것 | 요약 log 항목 |
 * |---|---|
 * | analyzer가 frame을 주고 있는가 | `arrived` |
 * | 그 frame이 SDK까지 갔는가 | `analyzed`, `drop.*` |
 * | SDK에 넣은 영상의 방향/크기가 맞는가 | `input=WxH view=D sdk=D mirror=B` |
 * | 검출은 됐는데 판정에서 걸리는가 | `face`, `result=` |
 *
 * 30fps에서 frame마다 log를 남기면 logcat이 넘치므로 요약은 1초에 한 줄로 제한하고,
 * 입력 방향이 바뀌거나 얼굴 검출 여부가 바뀌는 순간만 즉시 남긴다.
 * frame 단위 상세 log는 [logFrame]으로 남기며 기본적으로 꺼져 있다.
 */
class FramePipelineTrace(private val elapsedRealtimeMs: () -> Long = SystemClock::elapsedRealtime) {
    private val lock = Any()
    private val drops = IntArray(FrameDropReason.entries.size)

    private var windowStartedMs = 0L
    private var arrived = 0
    private var analyzed = 0
    private var framesWithFace = 0
    private var failures = 0
    private var inferenceSumMs = 0L
    private var stageSum = InferenceStages()
    private var inputSignature = ""
    private var lastResultCode: FaceResultCode? = null

    /** 직전까지 얼굴이 잡히고 있었는지. 아직 한 frame도 처리하지 않았으면 null. */
    private var hadFace: Boolean? = null

    /** 직전에 남긴 추론 실패 내용. 같은 실패가 이어지는 동안에는 다시 남기지 않는다. */
    private var lastFailureSignature: String? = null

    /** 촬영 화면에 들어가거나 회전 보정을 바꾼 시점처럼, 이전 통계를 이어서 보면 안 되는 지점에서 호출한다. */
    fun reset(reason: String) {
        synchronized(lock) {
            clearWindow(elapsedRealtimeMs())
            inputSignature = ""
            lastResultCode = null
            hadFace = null
            lastFailureSignature = null
        }
        logInfo("pipeline reset ($reason)")
    }

    fun onFrameArrived() {
        synchronized(lock) { arrived += 1 }
    }

    fun onFrameDropped(reason: FrameDropReason, detail: String? = null) {
        val summary = synchronized(lock) {
            drops[reason.ordinal] += 1
            summaryIfDue()
        }
        logFrame { "drop ${reason.label}${detail?.let { " ($it)" }.orEmpty()}" }
        summary?.let(::logDebug)
    }

    /**
     * SDK 입력 직전에 호출한다. 입력 geometry가 바뀌면 그 자리에서 한 줄 남긴다.
     *
     * 화면과 SDK 각도를 함께 남기는 것이 중요하다. 둘이 어긋나면 화면은 멀쩡한데 검출만 실패하는데,
     * 한쪽 각도만 보고 있으면 그 상태를 알아챌 수 없다.
     */
    fun onFrameSubmitted(frame: FaceFrame, orientation: FrameOrientation) {
        val signature = "input=${frame.width}x${frame.height}" +
            " view=${orientation.viewRotationDegrees} sdk=${frame.rotationDegrees}" +
            " base=${orientation.baseRotationDegrees} user=${orientation.userRotationDegrees}" +
            " mirror=${frame.mirrored}"
        val changed = synchronized(lock) {
            (inputSignature != signature).also { inputSignature = signature }
        }
        if (changed) logInfo("SDK 입력 geometry 변경: $signature (nv21 ${frame.nv21.size}B)")
    }

    fun onDetection(report: DetectionReport, resultCode: FaceResultCode?, captureReady: Boolean) {
        val face = report.faces.firstOrNull()
        var transition: String? = null
        val summary = synchronized(lock) {
            analyzed += 1
            inferenceSumMs += report.inferenceMs
            stageSum += report.stages
            if (face != null) framesWithFace += 1
            lastResultCode = resultCode
            if (hadFace != (face != null)) {
                // 시작 직후에는 아직 얼굴이 잡힌 적이 없으므로 "끊김"이 아니다. 이 구간은 요약 log의
                // `face=0`으로 드러나므로 전환 log를 남기지 않는다.
                val neverHadFace = hadFace == null
                hadFace = face != null
                transition = when {
                    face != null -> "얼굴 검출 시작. id=${face.id} box=%.0f,%.0f %.0fx%.0f $inputSignature".format(
                        Locale.US,
                        face.box.x,
                        face.box.y,
                        face.box.width,
                        face.box.height,
                    )
                    neverHadFace -> null
                    else -> "얼굴 검출 끊김. $inputSignature result=${resultCode?.name ?: "-"}"
                }
            }
            summaryIfDue()
        }

        transition?.let(::logInfo)
        logFrame { detailLine(report, resultCode, captureReady) }
        summary?.let(::logDebug)
    }

    /**
     * 같은 실패가 frame마다 반복되면 logcat이 그 한 줄로 덮이므로, 내용이 바뀔 때만 전체를 남긴다.
     * 반복 횟수는 요약 log의 `fail=`로 확인한다.
     */
    fun onDetectionFailed(error: EngineError) {
        val signature = "${error.code}|${error.message}|${error.nativeError}"
        var isNewFailure = false
        val summary = synchronized(lock) {
            failures += 1
            isNewFailure = lastFailureSignature != signature
            lastFailureSignature = signature
            summaryIfDue()
        }
        if (isNewFailure) {
            val nativeError = error.nativeError?.let { " native=$it(${it.description})" }.orEmpty()
            logWarn("추론 실패 [${error.code}] ${error.message}$nativeError", error.cause)
        }
        summary?.let(::logDebug)
    }

    /** frame 단위 상세 log. 판정에서 걸린 이유를 값까지 함께 본다. */
    private fun detailLine(
        report: DetectionReport,
        resultCode: FaceResultCode?,
        captureReady: Boolean,
    ): String = buildString {
        append("detect faces=").append(report.faces.size)
        append(" ").append(report.inferenceMs).append("ms")
        append(" [").append(report.stages.describe()).append(']')
        append(" result=").append(resultCode?.name ?: "-")
        append(" ready=").append(captureReady)
        report.faces.firstOrNull()?.let { face ->
            append(
                " box=%.0f,%.0f %.0fx%.0f pose=%.1f/%.1f/%.1f".format(
                    Locale.US,
                    face.box.x,
                    face.box.y,
                    face.box.width,
                    face.box.height,
                    face.pose.yawDegree,
                    face.pose.pitchDegree,
                    face.pose.rollDegree,
                ),
            )
        }
        report.validation?.let { append(" validation=").append(failedChecks(it.info)) }
        report.faceQuality?.let { append(" quality=%.2f/%.2f".format(Locale.US, it.confidence, it.threshold)) }
        report.landmark?.let { append(" landmark=%.3f/%.3f".format(Locale.US, it.confidence, it.threshold)) }
        report.mask?.let { append(" mask=%.3f masked=".format(Locale.US, it.confidence)).append(it.isMasked) }
        report.liveness?.let { liveness ->
            append(" livenessFrames=").append(liveness.collectedFrames)
            liveness.check?.let { append(" liveness=%.3f/%.3f".format(Locale.US, it.confidence, it.threshold)) }
        }
    }

    /** 통과한 항목은 빼고 실패한 항목만 나열한다. 전부 통과하면 `ok`. */
    private fun failedChecks(info: FaceValidationInfo): String = buildList {
        if (!info.isFaceDetected) add("faceDetected")
        if (!info.isValidYaw) add("yaw")
        if (!info.isValidPitchOver) add("pitchOver")
        if (!info.isValidPitchUnder) add("pitchUnder")
        if (!info.isValidRoll) add("roll")
        if (!info.isValidSizeMin) add("sizeMin")
        if (!info.isValidSizeMax) add("sizeMax")
        if (!info.isValidPosition) add("position")
    }.joinToString(",").ifEmpty { "ok" }

    /** [SUMMARY_INTERVAL_MS]가 지났으면 요약 문자열을 만들고 window를 비운다. lock 안에서만 호출한다. */
    private fun summaryIfDue(): String? {
        val now = elapsedRealtimeMs()
        if (windowStartedMs == 0L) {
            windowStartedMs = now
            return null
        }
        val windowMs = now - windowStartedMs
        if (windowMs < SUMMARY_INTERVAL_MS) return null

        val summary = buildString {
            append("arrived=").append(arrived)
            append(" analyzed=").append(analyzed)
            append(" face=").append(framesWithFace)
            FrameDropReason.entries.forEach { reason ->
                val count = drops[reason.ordinal]
                if (count > 0) append(" drop.").append(reason.label).append('=').append(count)
            }
            if (failures > 0) append(" fail=").append(failures)
            if (analyzed > 0) {
                append(" infer=").append(inferenceSumMs / analyzed).append("ms")
                append(" fps=%.1f".format(Locale.US, analyzed * 1000f / windowMs))
                // 어느 SDK 호출이 시간을 쓰는지. 추론이 느릴 때 손댈 extension을 여기서 고른다.
                append(" [").append(stageSum.averagedOver(analyzed).describe()).append(']')
            }
            append(' ').append(inputSignature.ifEmpty { "input=-" })
            append(" result=").append(lastResultCode?.name ?: "-")
        }
        clearWindow(now)
        return summary
    }

    private fun clearWindow(now: Long) {
        windowStartedMs = now
        arrived = 0
        analyzed = 0
        framesWithFace = 0
        failures = 0
        inferenceSumMs = 0
        stageSum = InferenceStages()
        drops.fill(0)
    }

    private companion object {
        const val SUMMARY_INTERVAL_MS = 1_000L
    }
}
