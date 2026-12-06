// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.sync.simkl

import tv.halko.app.provider.ServiceCode
import tv.halko.app.provider.DeviceSignIn
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.ServiceTokens
import tv.halko.app.provider.SignInExpiredException
import tv.halko.app.provider.SignInPoll
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

@Serializable
internal data class SimklCode(
    @SerialName("device_code") val deviceCode: String,
    @SerialName("user_code") val userCode: String,
    @SerialName("verification_uri") val verificationUri: String = "https://simkl.com/pin",
    @SerialName("expires_in") val expiresIn: Int = 900,
    val interval: Int = 5,
)

@Serializable
internal data class SimklToken(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresIn: Long? = null,
)

/** Simkl's device sign-in (OAuth 2.0 device flow), which needs only the app's public client ID. */
class SimklSignIn(
    client: OkHttpClient,
    private val app: SimklApp,
    apiUrl: HttpUrl = "https://api.simkl.com".toHttpUrl(),
    private val now: () -> Long = System::currentTimeMillis,
) : DeviceSignIn {
    private val http = SimklHttp(client, apiUrl, app)

    override suspend fun requestCode(): ServiceCode {
        val code = try {
            SimklJson.decodeFromString(
                SimklCode.serializer(),
                post("oauth2/device") {
                    put("client_id", app.clientId)
                    put("scope", SCOPE)
                },
            )
        } catch (e: SimklHttpException) {
            if (e.code in REJECTED) throw ProviderException("Simkl didn't accept the app's client ID.", e)
            throw e
        }
        return ServiceCode(code.deviceCode, code.userCode, code.verificationUri, code.expiresIn, code.interval)
    }

    override suspend fun poll(code: ServiceCode): SignInPoll = try {
        SignInPoll.Approved(
            tokens(
                post("oauth2/token") {
                    put("grant_type", DEVICE_GRANT)
                    put("device_code", code.deviceCode)
                    put("client_id", app.clientId)
                },
                keep = null,
            ),
        )
    } catch (e: SimklHttpException) {
        when {
            e.error == "authorization_pending" -> SignInPoll.Pending
            e.error == "slow_down" || e.code == 429 -> SignInPoll.SlowDown
            e.error == "expired_token" -> SignInPoll.Ended("The code expired. Start again.")
            e.code in REJECTED -> SignInPoll.Ended("Simkl refused the sign-in. Start again.")
            else -> throw e
        }
    }

    override suspend fun refresh(tokens: ServiceTokens): ServiceTokens {
        val refresh = tokens.refresh ?: throw SignInExpiredException("Sign in to Simkl again.")
        return try {
            tokens(
                post("oauth2/token") {
                    put("grant_type", "refresh_token")
                    put("refresh_token", refresh)
                    put("client_id", app.clientId)
                },
                keep = refresh,
            )
        } catch (e: SimklHttpException) {
            if (e.code in REJECTED) throw SignInExpiredException("Sign in to Simkl again.")
            throw e
        }
    }

    override suspend fun signOut(tokens: ServiceTokens) {
        post("oauth2/revoke") {
            put("token", tokens.refresh ?: tokens.access)
            put("client_id", app.clientId)
        }
    }

    private suspend fun post(path: String, body: JsonObjectBuilder.() -> Unit): String =
        http.request("POST", path, body = buildJsonObject(body).toString())

    /** Simkl keeps the same refresh token, so [keep] it when a reply leaves it out. */
    private fun tokens(body: String, keep: String?): ServiceTokens {
        val t = SimklJson.decodeFromString(SimklToken.serializer(), body)
        return ServiceTokens(t.accessToken, t.refreshToken ?: keep, t.expiresIn?.let { now() + it * 1000 })
    }

    private companion object {
        const val SCOPE = "media:read media:write"
        const val DEVICE_GRANT = "urn:ietf:params:oauth:grant-type:device_code"
        val REJECTED = setOf(400, 401, 403, 412)
    }
}
