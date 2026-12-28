package com.liskovsoft.googlecommon.common.helpers

import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.net.ProtocolException
import java.util.concurrent.atomic.AtomicBoolean

/** A local Retrofit tag. A write belongs to one account, one session and one network exchange. */
internal class AccountPostRequest(
    private val owner: String? = null,
    private val authorization: String? = null,
    private val page: String? = null
) {
    val writing get() = owner != null
    private val dispatched = AtomicBoolean()

    fun beforeSend(request: Request, current: String, signed: Boolean, headers: Map<String, String>) {
        if (!signed || current != owner || authorization == null || !authorization.startsWith("Bearer ") ||
            authorization != headers["Authorization"] || page != headers["X-Goog-Pageid"] ||
            authorization != request.header("Authorization") || page != request.header("X-Goog-Pageid") ||
            !dispatched.compareAndSet(false, true)) throw ProtocolException("Post write session changed or already sent")
    }

    companion object {
        fun isWrite(request: Request) = request.tag(AccountPostRequest::class.java)?.writing == true

        fun permitsAuthRetry(request: Request, code: Int) = code == 401 && !isWrite(request)

        fun oneShot(body: RequestBody) = object : RequestBody() {
            override fun contentType() = body.contentType()
            override fun contentLength() = body.contentLength()
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) = body.writeTo(sink)
        }
    }
}
