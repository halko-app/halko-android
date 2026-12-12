// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.sync.trakt

import tv.halko.app.provider.ServiceCode
import tv.halko.app.provider.DeviceSignIn
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.ServiceTokens
import tv.halko.app.provider.SignInExpiredException
import tv.halko.app.provider.SignInPoll
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

@Serializable
internal data class TraktCode(
    @SerialName("device_code") val deviceCode: String,
    @SerialName("user_code") val userCode: String,
    @SerialName("verification_url") val verificationUrl: String,
    @SerialName("expires_in") val expiresIn: Int = 600,
    val interval: Int = 5,
)

@Serializable
internal data class TraktToken(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresIn: Long? = null,
)

/**
 * Trakt's device sign-in (auth.trakt.tv), which needs only the app's public client ID. Refresh tokens work once:
 * each refresh returns the next one.
 */
class TraktSignIn(
    client: OkHttpClient,
    private val clientId: String,
    userAgent: String,
    authUrl: HttpUrl = "https://auth.trakt.tv".toHttpUrl(),
    private val now: () -> Long = System::currentTimeMillis,
) : DeviceSignIn {
    private val http = TraktHttp(client, authUrl, clientId, userAgent)

    override suspend fun requestCode(): ServiceCode {
        val code = try {
            TraktJson.decodeFromString(TraktCode.serializer(), post("oauth/device/code") { put("client_id", clientId) })
        } catch (e: TraktHttpException) {
            if (e.code in REJECTED) throw ProviderException("Trakt didn't accept the app's client ID.", e)
            throw e
        }
        return ServiceCode(code.deviceCode, code.userCode, code.verificationUrl, code.expiresIn, code.interval)
    }

    override suspend fun poll(code: ServiceCode): SignInPoll = try {
        SignInPoll.Approved(
            tokens(
                post("oauth/device/token") {
                    put("code", code.deviceCode)
                    put("client_id", clientId)
                },
            ),
        )
    } catch (e: TraktHttpException) {
        when (e.code) {
            400 -> SignInPoll.Pending
            429 -> SignInPoll.SlowDown
            404 -> SignInPoll.Ended("Trakt doesn't know that code any more. Start again.")
            409 -> SignInPoll.Ended("That code has already been used. Start again.")
            410 -> SignInPoll.Ended("The code expired. Start again.")
            418 -> SignInPoll.Ended("The sign-in was refused.")
            // Any other refusal won't change by asking again; a time-out or a server error might, so it is waited out.
            408 -> throw e
            in 400..499 -> SignInPoll.Ended("Trakt refused the sign-in (HTTP ${e.code}). Start again.")
            else -> throw e
        }
    }

    override suspend fun refresh(tokens: ServiceTokens): ServiceTokens {
        val refresh = tokens.refresh ?: throw SignInExpiredException("Sign in to Trakt again.")
        return try {
            tokens(
                post("oauth/token") {
                    put("refresh_token", refresh)
                    put("client_id", clientId)
                    put("redirect_uri", DEVICE_REDIRECT)
                    put("grant_type", "refresh_token")
                },
            )
        } catch (e: TraktHttpException) {
            if (e.code in REJECTED) throw SignInExpiredException("Sign in to Trakt again.")
            throw e
        }
    }

    override suspend fun signOut(tokens: ServiceTokens) {
        post("oauth/revoke") {
            put("token", tokens.access)
            put("client_id", clientId)
        }
    }

    private suspend fun post(path: String, body: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): String =
        http.request("POST", path, body = buildJsonObject(body).toString()).body

    private fun tokens(body: String): ServiceTokens {
        val t = TraktJson.decodeFromString(TraktToken.serializer(), body)
        return ServiceTokens(t.accessToken, t.refreshToken, t.expiresIn?.let { now() + it * 1000 })
    }

    private companion object {
        const val DEVICE_REDIRECT = "urn:ietf:wg:oauth:2.0:oob"
        val REJECTED = setOf(400, 401, 403)
    }
}
