package com.alchera.facesdk.device.license

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 보안키 PIN을 사람에게 묻는 창구. null은 취소다. */
fun interface PinPrompt {
    suspend fun requestPin(retries: Int, reason: String?): String?
}

/**
 * engine(백그라운드)이 낸 PIN 요청을 화면으로 넘기고 답을 돌려준다.
 *
 * engine은 [DeviceSampleApp]에서 ViewModel보다 먼저 만들어지므로 Activity나 ViewModel을 직접 잡지 않고
 * 이 relay를 사이에 둔다. 화면은 [request]가 null이 아닐 때 입력창을 띄우고 [submit]으로 답한다.
 *
 * PIN은 이 객체를 지나가기만 한다. 로그나 상태에 남기지 않는다(COUNTER 가이드 §14 ⑪).
 */
class PinRequestRelay : PinPrompt {
    data class Request(val retries: Int, val reason: String?)

    private val _request = MutableStateFlow<Request?>(null)
    val request: StateFlow<Request?> = _request.asStateFlow()

    @Volatile
    private var pending: CompletableDeferred<String?>? = null

    override suspend fun requestPin(retries: Int, reason: String?): String? {
        val answer = CompletableDeferred<String?>()
        pending = answer
        _request.value = Request(retries, reason)
        return try {
            answer.await()
        } finally {
            pending = null
            _request.value = null
        }
    }

    /** 입력값을 넘긴다. 취소는 null. */
    fun submit(pin: String?) {
        pending?.complete(pin)
    }
}
