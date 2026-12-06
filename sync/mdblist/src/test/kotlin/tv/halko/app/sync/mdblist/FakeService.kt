// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.sync.mdblist

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer

/** Answers requests from [reply] (status and body) without a network, and keeps what was asked. */
class FakeService(
    private val headers: Map<String, String> = emptyMap(),
    private val reply: (Request) -> Pair<Int, String>,
) {
    val calls = mutableListOf<String>()
    val requests = mutableListOf<Request>()
    val bodies = mutableListOf<String>()

    val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain -> answer(chain.request()) }).build()

    private fun answer(request: Request): Response {
        calls += "${request.method} ${request.url.encodedPath}"
        requests += request
        bodies += request.body?.let { body -> Buffer().also(body::writeTo).readUtf8() }.orEmpty()
        val (code, body) = reply(request)
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("")
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }
}
