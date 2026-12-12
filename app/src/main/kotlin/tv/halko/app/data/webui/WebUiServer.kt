// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.webui

import tv.halko.app.ui.sources.ServerOffers
import tv.halko.app.data.settings.LibrarySection
import tv.halko.app.data.settings.PosterOverlays
import tv.halko.app.data.settings.ScoreBadge
import android.content.res.AssetManager
import android.os.Build
import tv.halko.app.BuildConfig
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.SyncConflictPolicy
import tv.halko.app.data.IntegrationHelp
import tv.halko.app.data.sync.SignInState
import tv.halko.app.data.sync.SyncDirection
import tv.halko.app.data.sync.SyncServiceIds
import tv.halko.app.data.sync.SyncTiming
import tv.halko.app.provider.SetupHelp
import tv.halko.app.data.sync.SyncSettings
import tv.halko.app.data.sync.Tracker
import tv.halko.app.data.discover.DiscoverSettings
import tv.halko.app.provider.ConfigField
import tv.halko.app.provider.ProviderException
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.contentOrNull
import tv.halko.app.provider.iptv.IptvUserAgents
import tv.halko.app.ui.live.LiveSettingsViewModel
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * HTTP side of the web configuration tool: static files from `assets/webui` and a small JSON API.
 *
 * Defences, since this listens on the local network:
 *  - every API call except pairing needs a session cookie (HttpOnly, SameSite=Strict);
 *  - state-changing calls must carry an `X-Halko` header, which a cross-site form can't send;
 *  - the Host header must be an IP address, which defeats DNS-rebinding from a web page;
 *  - secrets are never sent back to the browser, only masked;
 *  - a saved key goes only to the address it was saved for: a new address needs its key sent again;
 *  - after five wrong pairing codes, pairing closes for a minute, doubling up to an hour, with a new code on the TV;
 *  - the TV's QR code puts the pairing code after `#pair=`, which browsers never send: the page posts it to
 *    `/api/pair` like a typed code (same checks and limits) and takes it out of the address bar first.
 */
internal class WebUiServer(
    port: Int,
    private val manager: WebUiManager,
    private val assets: AssetManager,
) : NanoHTTPD(port) {

    private val c get() = manager.container
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val links = ConcurrentHashMap<String, Link>()

    /** A sign-in from the page; [profile] is the profile on the TV when it began, whose servers it adds to. */
    private class Link(val kind: String, val profile: String) {
        @Volatile var state: String = "starting"
        @Volatile var userCode: String? = null
        @Volatile var url: String? = null
        @Volatile var message: String? = null
        /** The address typed into the form, to tell the person if it had to be shortened. */
        @Volatile var entered: String? = null
        @Volatile var job: Job? = null
        /** The servers found, while the browser is asked which to add. */
        @Volatile var offers: List<tv.halko.app.ui.sources.ServerOffer> = emptyList()
        /** The servers Halko had when this sign-in began, to say "signed in again" rather than "added". */
        @Volatile var before: List<tv.halko.app.provider.SourceConfig> = emptyList()
        val createdAt = System.currentTimeMillis()
    }

    override fun serve(session: IHTTPSession): Response {
        val response = try {
            route(session)
        } catch (e: HttpError) {
            error(e.status, e.message ?: "Error")
        } catch (e: ProviderException) {
            error(Response.Status.BAD_REQUEST, e.message ?: "That didn't work.")
        } catch (e: Exception) {
            error(Response.Status.INTERNAL_ERROR, "Something went wrong on the TV.")
        }
        return response.apply {
            addHeader("X-Content-Type-Options", "nosniff")
            addHeader("X-Frame-Options", "DENY")
            addHeader("Referrer-Policy", "no-referrer")
        }
    }

    private fun route(s: IHTTPSession): Response {
        if (!hostAllowed(s.headers["host"])) throw HttpError(Response.Status.FORBIDDEN, "Open Halko by its IP address.")
        val path = s.uri.trimEnd('/').ifEmpty { "/" }
        if (!path.startsWith("/api/")) return static(path)

        val method = s.method
        if (method != Method.GET) {
            if (s.headers["x-halko"] != "1") throw HttpError(Response.Status.FORBIDDEN, "Missing request header.")
            val origin = s.headers["origin"]
            if (origin != null && origin != "http://${s.headers["host"]}") throw HttpError(Response.Status.FORBIDDEN, "Cross-site request refused.")
        }
        val token = s.cookies.read(COOKIE)

        // Unauthenticated endpoints.
        when {
            path == "/api/session" && method == Method.GET -> return ok(buildJsonObject {
                put("paired", manager.isValidSession(token))
                put("device", deviceName())
                put("version", BuildConfig.VERSION_NAME)
            })
            // The app's current theme as the page's CSS variables, so the set-up page matches the app (also before pairing).
            path == "/api/theme" && method == Method.GET -> return ok(WebTheme.json(runBlocking { c.settings.posterOverlays.first() }.themeId))
            path == "/api/pair" && method == Method.POST -> {
                val code = body(s)["code"]?.jsonPrimitive?.content.orEmpty()
                return when (val r = manager.pair(code)) {
                    is WebUiManager.PairResult.Paired -> ok(buildJsonObject { put("paired", true) }).apply {
                        addHeader("Set-Cookie", "$COOKIE=${r.token}; Path=/; HttpOnly; SameSite=Strict; Max-Age=${WebUiManager.SESSION_MS / 1000}")
                    }
                    is WebUiManager.PairResult.Failed -> {
                        Thread.sleep(FAILED_PAIR_DELAY_MS)
                        error(Response.Status.UNAUTHORIZED, r.message)
                    }
                }
            }
        }

        if (!manager.isValidSession(token)) throw HttpError(Response.Status.UNAUTHORIZED, "Pair this browser with the code on the TV.")

        val parts = path.removePrefix("/api/").split('/')
        return runBlocking {
            when {
                path == "/api/logout" && method == Method.POST -> {
                    manager.endSession(token)
                    token?.let(userResults::remove)
                    ok(buildJsonObject { put("paired", false) }).apply { addHeader("Set-Cookie", "$COOKIE=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0") }
                }
                path == "/api/dashboard" && method == Method.GET -> ok(dashboard())
                path == "/api/now/image" && method == Method.GET -> nowImage()

                path == "/api/servers" && method == Method.GET -> ok(servers())
                path == "/api/servers/order" && method == Method.POST -> {
                    val order = (body(s)["order"] as? kotlinx.serialization.json.JsonArray)
                        ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { p -> p.isString }?.content }
                        ?: throw HttpError(Response.Status.BAD_REQUEST, "Send the servers in their new order.")
                    c.sourceManager.reorder(order.map(::SourceId))
                    ok(servers())
                }
                path == "/api/servers/library" && method == Method.POST -> {
                    val b = body(s)
                    val key = b.string("key").takeIf { it.isNotBlank() } ?: throw HttpError(Response.Status.BAD_REQUEST, "Say which library.")
                    val place = tv.halko.app.data.sections.Placement.decode(b.string("place"))
                    c.libraryPlaces.setPlace(key, place)
                    // Wait for the change to reach the list, so the page shows it.
                    kotlinx.coroutines.withTimeoutOrNull(LIBRARIES_WAIT_MS) {
                        c.librarySections.libraries.first { libs -> libs?.firstOrNull { it.key == key }?.chosen == place }
                    }
                    ok(servers())
                }
                path == "/api/servers/section" && method == Method.POST -> {
                    val b = body(s)
                    val section = tv.halko.app.data.sections.RailSection.entries.firstOrNull { it.code == b.string("section") }
                        ?: throw HttpError(Response.Status.BAD_REQUEST, "Say which section.")
                    val mode = tv.halko.app.data.sections.SectionMode.entries.firstOrNull { it.name == b.string("mode") }
                        ?: throw HttpError(Response.Status.BAD_REQUEST, "Choose Automatic, Always show or Off.")
                    c.libraryPlaces.setSection(section, mode)
                    ok(servers())
                }
                path == "/api/servers/link" && method == Method.POST -> ok(startLink(body(s)))
                parts.size == 3 && parts[0] == "servers" && parts[1] == "link" && method == Method.GET -> ok(linkState(parts[2]))
                parts.size == 4 && parts[0] == "servers" && parts[1] == "link" && parts[3] == "add" && method == Method.POST ->
                    ok(chooseServers(parts[2], body(s)))
                parts.size == 3 && parts[0] == "servers" && parts[2] == "name" && method == Method.POST -> {
                    // Empty goes back to the server's own name, as the page's prompt says.
                    c.sourceManager.rename(SourceId(parts[1]), body(s).present("name"))
                    ok(servers())
                }
                parts.size == 2 && parts[0] == "servers" && method == Method.DELETE -> {
                    c.sourceManager.remove(SourceId(parts[1]))
                    ok(servers())
                }

                path == "/api/playlists" && method == Method.GET -> ok(playlists())
                path == "/api/playlists" && method == Method.POST -> {
                    val b = body(s)
                    val added = c.iptvManager.add(b.string("kind"), b.stringMap("input"))
                    added.forEach { cfg -> c.appScope.launch { c.iptvManager.refresh(cfg.id) } }
                    ok(playlists())
                }
                parts.size == 3 && parts[0] == "playlists" && parts[2] == "refresh" && method == Method.POST -> {
                    val id = SourceId(parts[1])
                    c.appScope.launch { c.iptvManager.refresh(id) }
                    ok(playlists())
                }
                parts.size == 2 && parts[0] == "playlists" && method == Method.DELETE -> {
                    c.iptvManager.remove(SourceId(parts[1]))
                    ok(playlists())
                }

                path == "/api/keys" && method == Method.GET -> ok(keys())
                path == "/api/keys/discover" && method == Method.POST -> {
                    val b = body(s)
                    val cur = c.discover.settings.value
                    c.discover.save(cur.copy(tmdbKey = b.optString("tmdbKey") ?: cur.tmdbKey))
                    // A Seerr address sent the old way (older pages and scripts) is added, once.
                    b.optString("seerrUrl")?.let { url ->
                        val normal = tv.halko.app.discover.SeerrClient.normalize(url)
                        if (c.discover.settings.value.seerrs.none { tv.halko.app.discover.SeerrClient.normalize(it.url) == normal }) c.discover.addSeerr(url)
                    }
                    ok(keys())
                }
                // Seerr servers: added, tied to a server, removed. Each profile signs in to them itself, in the app.
                path == "/api/seerr" && method == Method.POST -> {
                    c.discover.addSeerr(body(s).string("url"))
                    ok(keys())
                }
                parts.size == 2 && parts[0] == "seerr" && method == Method.POST -> {
                    val id = parts[1]
                    if (c.discover.settings.value.seerrs.none { it.id == id }) throw HttpError(Response.Status.NOT_FOUND, "No such Seerr.")
                    val server = body(s).optString("server")?.takeIf { it.isNotBlank() }
                    if (server != null && c.discover.tieChoices(c.discover.settings.value.seerrs.first { it.id == id }).none { it.key == server }) {
                        throw HttpError(Response.Status.BAD_REQUEST, "That server can't be served by this Seerr.")
                    }
                    c.discover.tieSeerr(id, server)
                    ok(keys())
                }
                parts.size == 2 && parts[0] == "seerr" && method == Method.DELETE -> {
                    c.discover.removeSeerr(parts[1])
                    ok(keys())
                }
                path == "/api/keys/mdblist" && method == Method.POST -> {
                    c.syncManager.connect(body(s).string("apiKey"))
                    ok(keys())
                }
                path == "/api/keys/mdblist" && method == Method.DELETE -> {
                    c.syncManager.disconnect()
                    ok(keys())
                }
                parts.size == 3 && parts[0] == "trackers" && parts[2] == "client" && method == Method.POST -> {
                    val t = tracker(parts[1])
                    if (!t.ownClientId) throw HttpError(Response.Status.BAD_REQUEST, "${t.label} doesn't use a client ID of your own.")
                    // Empty takes the saved ID away. A refused one is reported, not shown as saved.
                    c.syncManager.trackers.setClientId(t, body(s).present("clientId"))?.let { throw HttpError(Response.Status.BAD_REQUEST, it) }
                    ok(keys())
                }
                parts.size == 3 && parts[0] == "trackers" && parts[2] == "signin" && method == Method.POST -> {
                    c.syncManager.trackers.beginSignIn(tracker(parts[1]))
                    ok(keys())
                }
                parts.size == 3 && parts[0] == "trackers" && parts[2] == "signin" && method == Method.DELETE -> {
                    val t = tracker(parts[1])
                    if (c.syncManager.settings.value.trackers[t]?.signedIn == true) c.syncManager.trackers.signOut(t)
                    else c.syncManager.trackers.cancelSignIn(t)
                    ok(keys())
                }
                path == "/api/lists" && method == Method.GET -> ok(onlineLists(token))
                path == "/api/lists/toggle" && method == Method.POST -> {
                    val b = body(s)
                    val id = b.string("id")
                    val current = c.onlineLists.lists.first().firstOrNull { it.id == id }
                    // The box's new state, so two browsers asking for "on" both end with it on (older pages send none: flip).
                    val want = b.boolOrAbsent("on") ?: (current == null)
                    if (!want) {
                        current?.let { c.onlineLists.setOn(it, false) }
                    } else if (current == null) {
                        val found = (c.onlineLists.suggestions() + c.onlineLists.own()).map { it.list } + userResults(token)
                        c.onlineLists.setOn(found.firstOrNull { it.id == id } ?: throw HttpError(Response.Status.NOT_FOUND, "That list is no longer offered."), true)
                    }
                    ok(onlineLists(token))
                }
                path == "/api/home/rows" && method == Method.GET -> ok(homeRows())
                path == "/api/home/order" && method == Method.POST -> {
                    val order = (body(s)["order"] as? kotlinx.serialization.json.JsonArray)
                        ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { p -> p.isString }?.content }
                        ?: throw HttpError(Response.Status.BAD_REQUEST, "Send the rows in their new order.")
                    c.settings.updateHomeLayout { it.reordered(order) }
                    ok(homeRows())
                }
                path == "/api/home/reset" && method == Method.POST -> {
                    c.settings.resetHomeOrder()
                    ok(homeRows())
                }
                path == "/api/home/shown" && method == Method.POST -> {
                    val b = body(s)
                    val shown = (b["shown"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull()
                        ?: throw HttpError(Response.Status.BAD_REQUEST, "Say whether the row is shown.")
                    c.settings.updateHomeLayout { it.withShown(b.string("key"), shown) }
                    ok(homeRows())
                }
                path == "/api/lists/home" && method == Method.POST -> {
                    val b = body(s)
                    val key = tv.halko.app.data.settings.HomeRowPref.ONLINE_PREFIX + b.string("id")
                    val shown = b.boolOrAbsent("shown")
                    c.settings.updateHomeLayout { if (shown != null) it.withShown(key, shown) else it.toggled(key) }
                    ok(onlineLists(token))
                }
                path == "/api/lists/user" && method == Method.POST -> {
                    val b = body(s)
                    val source = tv.halko.app.data.lists.ListSource.entries.firstOrNull { it.name == b.string("source") }
                        ?: throw HttpError(Response.Status.BAD_REQUEST, "Choose MDBList or Trakt.")
                    val found = c.onlineLists.ofUser(source, b.string("username")).getOrElse { throw HttpError(Response.Status.BAD_REQUEST, it.message ?: "Couldn't find their lists.") }
                    keepUserResults(token, found)
                    ok(onlineLists(token))
                }
                path == "/api/lists/address" && method == Method.POST -> {
                    c.onlineLists.addAddress(body(s).string("address")).getOrElse { throw HttpError(Response.Status.BAD_REQUEST, it.message ?: "Couldn't add that list.") }
                    ok(onlineLists(token))
                }
                path == "/api/lists/upload" && method == Method.POST -> {
                    val b = body(s, MAX_UPLOAD_BODY_BYTES, "The file is larger than 2 MB.")
                    c.onlineLists.upload(b.optString("name").orEmpty(), b.string("csv")).getOrElse { throw HttpError(Response.Status.BAD_REQUEST, it.message ?: "Couldn't read that file.") }
                    ok(onlineLists(token))
                }
                path == "/api/lists/refresh" && method == Method.POST -> {
                    val id = body(s).string("id")
                    val list = c.onlineLists.lists.first().firstOrNull { it.id == id } ?: throw HttpError(Response.Status.NOT_FOUND, "That list has been removed.")
                    if (list.source.isUpload) throw HttpError(Response.Status.BAD_REQUEST, "An uploaded list is changed by uploading it again.")
                    c.onlineLists.refresh(id, force = true)
                    // A failed read keeps the old titles and records why; say so rather than "Refreshed".
                    c.onlineLists.status.value[id]?.error?.let { throw HttpError(Response.Status.SERVICE_UNAVAILABLE, it) }
                    ok(onlineLists(token))
                }
                path == "/api/lists/remove" && method == Method.POST -> {
                    c.onlineLists.remove(body(s).string("id"))
                    ok(onlineLists(token))
                }
                path == "/api/sync" && method == Method.POST -> {
                    val b = body(s)
                    val interval = b["intervalHours"]?.jsonPrimitive?.intOrNull?.takeIf { it in SyncTiming.INTERVAL_HOURS }
                    val lookback = b["lookbackDays"]?.jsonPrimitive?.intOrNull?.takeIf { it in SyncTiming.LOOKBACK_DAYS }
                    c.syncManager.update { it.copy(intervalHours = interval ?: it.intervalHours, lookbackDays = lookback ?: it.lookbackDays) }
                    ok(keys())
                }
                parts.size == 3 && parts[0] == "sync" && parts[1] == "service" && method == Method.POST -> {
                    val id = parts[2].takeIf { it == SyncServiceIds.MDBLIST || Tracker.of(it) != null }
                        ?: throw HttpError(Response.Status.BAD_REQUEST, "Unknown service.")
                    val b = body(s)
                    val direction = b.optString("direction")?.let { d -> SyncDirection.entries.firstOrNull { it.name == d } }
                    val watchlist = b["watchlist"]?.jsonPrimitive?.booleanOrNull
                    val scrobble = b["scrobble"]?.jsonPrimitive?.booleanOrNull
                    c.syncManager.update { cur ->
                        val o = cur.options(id)
                        val next = o.copy(direction = direction ?: o.direction, watchlist = watchlist ?: o.watchlist, scrobble = scrobble ?: o.scrobble)
                        cur.copy(services = cur.services + (id to next))
                    }
                    ok(keys())
                }
                path == "/api/watchlist" && method == Method.POST -> {
                    val leave = body(s)["leaveWhenWatched"]?.jsonPrimitive?.booleanOrNull
                    if (leave != null) c.syncManager.local.changeOptions(c.profileManager.active.value) { it.copy(leaveWhenWatched = leave) }
                    ok(keys())
                }
                // Typed on the phone, searched on the TV: only while Halko is on screen there and nothing is playing.
                path == "/api/search" && method == Method.POST -> {
                    val typed = (body(s)["q"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    when (manager.remoteSearch.send(typed)) {
                        RemoteSearch.Sent.YES -> ok(buildJsonObject { put("sent", true) })
                        RemoteSearch.Sent.EMPTY -> throw HttpError(Response.Status.BAD_REQUEST, "Type something to search for.")
                        RemoteSearch.Sent.NOT_SHOWING -> throw HttpError(Response.Status.CONFLICT, "Halko can't search right now. Open it on the TV, stop anything playing, then search again.")
                    }
                }
                path == "/api/sync/now" && method == Method.POST -> {
                    c.syncManager.syncNow()
                    ok(keys())
                }

                path == "/api/settings" && method == Method.GET -> ok(settings())
                path == "/api/settings" && method == Method.POST -> {
                    val b = body(s)
                    b["general"]?.jsonObject?.let { g -> g.optString("country")?.let { c.country.set(it) } }
                    b["player"]?.jsonObject?.let { p ->
                        c.settings.updatePlayer {
                            it.copy(
                                introSkip = p.index("introSkip", tv.halko.app.data.settings.IntroSkip.entries.size)
                                    ?.let { i -> tv.halko.app.data.settings.IntroSkip.entries[i] } ?: it.introSkip,
                                autoPlayNext = p.bool("autoPlayNext") ?: it.autoPlayNext,
                                stillWatchingAfter = p.index("stillWatching", tv.halko.app.player.StillWatching.CHOICES.size)
                                    ?.let { i -> tv.halko.app.player.StillWatching.CHOICES[i] } ?: it.stillWatchingAfter,
                                cinemaTrailers = p.int("cinemaTrailers")?.coerceIn(0, tv.halko.app.data.settings.PlayerSettings.MAX_TRAILERS) ?: it.cinemaTrailers,
                                matchFrameRate = p.bool("matchFrameRate") ?: it.matchFrameRate,
                                externalMedia = p.int("externalMedia")?.let { i -> i == 1 } ?: it.externalMedia,
                                externalLive = p.int("externalLive")?.let { i -> i == 1 } ?: it.externalLive,
                                audioPassthrough = p.int("audioPassthrough")
                                    ?.let { i -> tv.halko.app.player.AudioPassthrough.entries.getOrNull(i) } ?: it.audioPassthrough,
                                subtitleSize = p.index("subtitleSize", SUBTITLE_SIZES.size) ?: it.subtitleSize,
                                subtitleColour = p.index("subtitleColour", SUBTITLE_COLOURS.size) ?: it.subtitleColour,
                                subtitleBackground = p.index("subtitleBackground", SUBTITLE_BACKGROUNDS.size) ?: it.subtitleBackground,
                                subtitleEdge = p.index("subtitleEdge", SUBTITLE_EDGES.size) ?: it.subtitleEdge,
                                subtitleFileStyles = p.bool("subtitleFileStyles") ?: it.subtitleFileStyles,
                                subtitleAssAsAuthored = p.bool("subtitleAssAsAuthored") ?: it.subtitleAssAsAuthored,
                                subtitleFromServer = p.bool("subtitleFromServer") ?: it.subtitleFromServer,
                                subtitleChoiceFromServer = p.bool("subtitleChoiceFromServer") ?: it.subtitleChoiceFromServer,
                            )
                        }
                    }
                    b["live"]?.jsonObject?.let { l ->
                        c.settings.updateLive {
                            it.copy(
                                guideGrid = l.bool("guideGrid") ?: it.guideGrid,
                                showChannelNumbers = l.bool("showChannelNumbers") ?: it.showChannelNumbers,
                                invertChannelSwitching = l.bool("invertChannelSwitching") ?: it.invertChannelSwitching,
                                epgShiftHours = l.int("epgShiftHours")?.coerceIn(-12, 12) ?: it.epgShiftHours,
                                guidePastHours = l.int("guidePastHours")?.coerceIn(0, 168) ?: it.guidePastHours,
                                playlistUpdateHours = l.int("playlistUpdateHours")?.coerceIn(1, 168) ?: it.playlistUpdateHours,
                                updateOnStart = l.bool("updateOnStart") ?: it.updateOnStart,
                                bufferLevel = l.int("bufferLevel")?.coerceIn(0, LiveSettingsViewModel.BUFFER_LABELS.lastIndex) ?: it.bufferLevel,
                                autoReconnect = l.bool("autoReconnect") ?: it.autoReconnect,
                                autoRestartStalled = l.bool("autoRestartStalled") ?: it.autoRestartStalled,
                                preferSoftwareDecoder = l.bool("preferSoftwareDecoder") ?: it.preferSoftwareDecoder,
                                aspectMode = l.int("aspectMode")?.coerceIn(0, LiveSettingsViewModel.ASPECT_LABELS.lastIndex) ?: it.aspectMode,
                                overlayTimeoutSec = l.int("overlayTimeoutSec")?.takeIf { s -> s in LiveSettingsViewModel.OVERLAY_TIMEOUTS } ?: it.overlayTimeoutSec,
                                resumeLastChannel = l.bool("resumeLastChannel") ?: it.resumeLastChannel,
                                showAllAndRecentGroups = l.bool("showAllAndRecentGroups") ?: it.showAllAndRecentGroups,
                                backgroundUpdates = l.bool("backgroundUpdates") ?: it.backgroundUpdates,
                                userAgent = (l["userAgent"] as? JsonPrimitive)?.contentOrNull?.let { ua ->
                                    IptvUserAgents.sanitize(ua)
                                        ?: throw HttpError(Response.Status.BAD_REQUEST, "User-Agent must be plain text (letters, numbers and symbols), up to ${IptvUserAgents.MAX_LENGTH} characters.")
                                } ?: it.userAgent,
                            )
                        }
                    }
                    b["appearance"]?.jsonObject?.let { a ->
                        c.settings.updatePosterOverlays {
                            it.copy(
                                score = a.optString("score")?.let { n -> ScoreBadge.entries.firstOrNull { e -> e.name == n } } ?: it.score,
                                resolution = a.bool("resolution") ?: it.resolution,
                                edition = a.bool("edition") ?: it.edition,
                                contentRating = a.bool("contentRating") ?: it.contentRating,
                                hdr = a.bool("hdr") ?: it.hdr,
                                audio = a.bool("audio") ?: it.audio,
                                subtitles = a.bool("subtitles") ?: it.subtitles,
                                versions = a.bool("versions") ?: it.versions,
                                badgeSize = a.int("badgeSize")?.let { i -> tv.halko.app.data.settings.BadgeSize.entries.getOrNull(i) } ?: it.badgeSize,
                                logos = a.bool("logos") ?: it.logos,
                                badgeStyle = a.int("badgeStyle")?.let { i -> tv.halko.app.data.settings.BadgeStyle.entries.getOrNull(i) } ?: it.badgeStyle,
                                badgeShape = a.int("badgeShape")?.let { i -> tv.halko.app.data.settings.BadgeShape.entries.getOrNull(i) } ?: it.badgeShape,
                                badgeWeight = a.int("badgeWeight")?.let { i -> tv.halko.app.data.settings.BadgeWeight.entries.getOrNull(i) } ?: it.badgeWeight,
                                badgeCaps = a.int("badgeCaps")?.let { i -> tv.halko.app.data.settings.BadgeCaps.entries.getOrNull(i) } ?: it.badgeCaps,
                                scoreLogo = a.bool("scoreLogo") ?: it.scoreLogo,
                                serverAll = a.bool("serverAll") ?: it.serverAll,
                                resolutionAll = a.bool("resolutionAll") ?: it.resolutionAll,
                                audioAll = a.bool("audioAll") ?: it.audioAll,
                                server = a.int("server")?.let { i -> tv.halko.app.data.settings.ServerBadge.entries.getOrNull(i) } ?: it.server,
                                showStatus = a.bool("showStatus") ?: it.showStatus,
                                unwatched = a.bool("unwatched") ?: it.unwatched,
                                watched = a.bool("watched") ?: it.watched,
                                progress = a.bool("progress") ?: it.progress,
                                titleColours = a.bool("titleColours") ?: it.titleColours,
                                postersPerRow = a.int("postersPerRow")?.takeIf { n -> n in PosterOverlays.PER_ROW_CHOICES } ?: it.postersPerRow,
                                defaultLibrarySection = a.optString("defaultLibrarySection")
                                    ?.let { n -> LibrarySection.entries.firstOrNull { e -> e.name == n } } ?: it.defaultLibrarySection,
                                interfaceScale = a.int("interfaceScale")?.takeIf { n -> PosterOverlays.SCALE_CHOICES.any { s -> s.first == n } } ?: it.interfaceScale,
                                focusBackdrop = a.bool("focusBackdrop") ?: it.focusBackdrop,
                                themeMusic = a.bool("themeMusic") ?: it.themeMusic,
                                hideSpoilers = a.bool("hideSpoilers") ?: it.hideSpoilers,
                            )
                        }
                    }
                    ok(settings())
                }
                else -> throw HttpError(Response.Status.NOT_FOUND, "Not found.")
            }
        }
    }

    // ---- views -------------------------------------------------------------------------------

    private fun dashboard(): JsonObject {
        val profile = c.profileManager.active.value
        val now = c.history.nowPlaying.value
        return buildJsonObject {
            put("profile", profile)
            put("nowPlaying", now?.let {
                buildJsonObject {
                    put("kind", it.kind)
                    put("title", it.title)
                    put("subtitle", it.subtitle)
                    put("positionMs", it.positionMs)
                    put("durationMs", it.durationMs)
                    put("startedAt", it.startedAtEpochMs)
                    put("hasImage", it.image != null)
                }
            } ?: JsonPrimitive(null as String?))
            put("stats", json.encodeToJsonElement(c.history.stats(profile)))
            put("recent", json.encodeToJsonElement(c.history.recent(profile, 30)))
            put("servers", c.sourceManager.configs.value.size)
            put("playlists", c.iptvManager.playlists.value.size)
            val sync = c.syncManager.settings.value
            putJsonObject("sync") {
                put("connected", sync.connected)
                put("services", sync.accounts.joinToString { it.first })
                put("scrobble", sync.scrobble)
                put("lastSync", sync.latestSyncEpochMs)
                put("lastResult", sync.lastResult)
            }
        }
    }

    /** Artwork is fetched here so server tokens in image URLs never reach the browser. */
    private fun nowImage(): Response {
        val url = c.history.nowPlaying.value?.image ?: throw HttpError(Response.Status.NOT_FOUND, "No image.")
        if (!url.startsWith("http")) throw HttpError(Response.Status.NOT_FOUND, "No image.")
        c.httpClient.newCall(Request.Builder().url(url).build()).execute().use { r ->
            // Asking for one byte more than allowed stops an oversized image being read whole.
            if (!r.isSuccessful || r.body.source().request(MAX_IMAGE_BYTES + 1L)) throw HttpError(Response.Status.NOT_FOUND, "No image.")
            val bytes = r.body.bytes()
            // Raster images only: an SVG from a server, opened from this address, could run its script as the page.
            val type = r.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it in IMAGE_TYPES } ?: "image/jpeg"
            return newFixedLengthResponse(Response.Status.OK, type, ByteArrayInputStream(bytes), bytes.size.toLong()).apply {
                addHeader("Cache-Control", "private, max-age=60")
                addHeader("Content-Security-Policy", "default-src 'none'; sandbox")
            }
        }
    }

    private suspend fun servers(): JsonObject {
        // The libraries are read from each server, so wait a little for them; servers still list without them.
        val placed = kotlinx.coroutines.withTimeoutOrNull(LIBRARIES_WAIT_MS) { c.librarySections.libraries.first { it != null } }.orEmpty()
        val modes = c.libraryPlaces.sections.first()
        val showing = tv.halko.app.data.sections.visibleSections(placed, modes)
        return buildJsonObject {
            serversJson(placed).forEach { (k, v) -> put(k, v) }
            putJsonArray("sections") {
                tv.halko.app.data.sections.RailSection.entries.forEach { section ->
                    val mode = modes[section] ?: tv.halko.app.data.sections.SectionMode.AUTO
                    add(buildJsonObject {
                        put("code", section.code)
                        put("label", section.label)
                        put("mode", mode.name)
                        put("detail", tv.halko.app.data.sections.PlaceChoices.sectionDetail(section, mode, placed))
                        put("showing", section in showing)
                    })
                }
            }
            putJsonArray("modes") {
                tv.halko.app.data.sections.SectionMode.entries.forEach { m -> add(buildJsonObject { put("code", m.name); put("name", m.label) }) }
            }
        }
    }

    private fun serversJson(placed: List<tv.halko.app.data.sections.PlacedLibrary>): JsonObject = buildJsonObject {
        putJsonArray("servers") {
            c.sourceManager.configs.value.forEach { cfg ->
                add(buildJsonObject {
                    putJsonArray("libraries") {
                        placed.filter { it.library.ref.source == cfg.id }.forEach { lib ->
                            add(buildJsonObject {
                                put("key", lib.key)
                                put("title", lib.library.title)
                                put("place", lib.chosen.code)
                                put("label", tv.halko.app.data.sections.PlaceChoices.label(lib))
                                put("detail", tv.halko.app.data.sections.PlaceChoices.detail(lib))
                                putJsonArray("choices") {
                                    tv.halko.app.data.sections.PlaceChoices.all.forEach { p ->
                                        add(buildJsonObject {
                                            put("code", p.code)
                                            put("name", tv.halko.app.data.sections.PlaceChoices.choiceName(p, lib))
                                        })
                                    }
                                }
                            })
                        }
                    }
                    put("id", cfg.id.value)
                    put("kind", cfg.factoryKind)
                    put("name", tv.halko.app.ui.sources.shownName(cfg))
                    put("savedName", cfg.displayName)
                    put("customName", tv.halko.app.ui.sources.customName(cfg).orEmpty())
                })
            }
        }
        putJsonArray("kinds") {
            c.sourceManager.factoryList.value.forEach { f ->
                add(buildJsonObject {
                    put("kind", f.kind)
                    put("name", f.displayName)
                    put("fields", fields(f.configFields))
                    put("help", help(f.setupHelp))
                })
            }
        }
    }

    private fun startLink(b: JsonObject): JsonObject {
        links.entries.removeIf { System.currentTimeMillis() - it.value.createdAt > LINK_TTL_MS }
        // Only sign-ins still waiting count; finished ones stay a while so the page can read their result.
        if (links.values.count { it.state == "starting" || it.state == "code" } >= MAX_LINKS) {
            throw HttpError(Response.Status.TOO_MANY_REQUESTS, "Too many sign-ins in progress.")
        }
        val kind = b.string("kind")
        val input = b.stringMap("input")
        val auth = c.sourceManager.deviceAuth(kind, input)
        if (auth == null) {
            // Signs in with the form's address, username and password (Jellyfin, Emby): no code to approve, so
            // the result goes straight back and nothing waits.
            val link = Link(kind, c.profileManager.active.value).apply { before = c.sourceManager.configs.value }
            link.entered = input["url"]
            runBlocking {
                try {
                    val added = c.sourceManager.configureIf(kind, input) { mayAdd(link) }
                    if (added == null) {
                        link.state = "failed"; link.message = refusedMessage(link)
                    } else {
                        link.state = "linked"; link.message = addedMessage(added, link)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ProviderException) {
                    link.state = "failed"; link.message = e.message
                } catch (e: Exception) {
                    link.state = "failed"; link.message = "Couldn't sign in. Check the address and the TV's connection."
                }
            }
            return linkState("", link)
        }
        val id = UUID.randomUUID().toString()
        val link = Link(kind, c.profileManager.active.value).apply { before = c.sourceManager.configs.value }
        link.entered = input["url"]
        links[id] = link
        link.job = c.appScope.launch {
            try {
                var code = auth.start()
                link.userCode = code.userCode; link.url = code.verificationUrl; link.state = "code"
                while (System.currentTimeMillis() - link.createdAt < LINK_TTL_MS) {
                    if (System.currentTimeMillis() >= code.expiresAtEpochMs) {
                        code = auth.start()
                        link.userCode = code.userCode; link.url = code.verificationUrl
                    }
                    delay(code.pollIntervalMs)
                    val configs = auth.poll(code) ?: continue
                    if (configs.isEmpty()) {
                        link.state = "failed"; link.message = "Signed in, but there was nothing to add."
                    } else {
                        val offers = ServerOffers.of(configs, c.sourceManager.configs.value.map { it.id }.toSet(), auth::about)
                        if (!mayAdd(link)) {
                            link.state = "failed"; link.message = refusedMessage(link)
                        } else if (auth.offersChoice && ServerOffers.needsChoice(offers)) {
                            link.offers = offers; link.state = "choose"
                        } else if (c.sourceManager.addIf(configs) { mayAdd(link) }) {
                            link.state = "linked"; link.message = addedMessage(configs, link)
                        } else {
                            link.state = "failed"; link.message = refusedMessage(link)
                        }
                    }
                    return@launch
                }
                link.state = "failed"; link.message = "The sign-in timed out."
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProviderException) {
                link.state = "failed"; link.message = e.message
            } catch (e: Exception) {
                link.state = "failed"; link.message = "Couldn't complete sign-in. Check the TV's connection."
            }
        }
        // Give the provider a moment so the first response usually carries the code.
        runBlocking { withTimeoutOrNull(5_000) { while (link.state == "starting") delay(100) } }
        return linkState(id)
    }

    private fun linkState(id: String): JsonObject =
        linkState(id, links[id] ?: throw HttpError(Response.Status.NOT_FOUND, "That sign-in has expired."))

    private fun linkState(id: String, link: Link): JsonObject {
        return buildJsonObject {
            put("id", id)
            put("state", link.state)
            put("userCode", link.userCode)
            put("url", link.url)
            put("message", link.message)
            if (link.state == "choose") {
                putJsonArray("servers") {
                    link.offers.forEach { o ->
                        add(buildJsonObject {
                            put("id", o.config.id.value)
                            put("name", o.config.displayName)
                            put("detail", if (o.added) "Already added" else o.detail)
                            put("added", o.added)
                        })
                    }
                }
            }
        }
    }

    /**
     * "Added Den." or, for a server Halko already had, "Signed in again to Den.", plus a line when the address typed in
     * had to be shortened before the server answered.
     */
    private fun addedMessage(configs: List<tv.halko.app.provider.SourceConfig>, link: Link): String {
        val note = tv.halko.app.provider.ServerAddress.noteFor(link.entered, configs)
        val again = tv.halko.app.ui.sources.signedInAgain(configs, link.before)
        val names = configs.joinToString { c -> link.before.firstOrNull { it.id == c.id }?.let { tv.halko.app.ui.sources.shownName(it) } ?: c.displayName }
        return (if (again) "Signed in again to $names." else "Added $names.") + (note?.let { " $it" } ?: "")
    }

    /**
     * True while [link]'s servers may be added: web configuration is still on, and the profile in use is the one that started
     * it (otherwise they would go to the wrong person; switching away and back is fine). Checked again under the lock a
     * profile switch takes.
     */
    @Volatile private var stopped = false

    private fun mayAdd(link: Link) = !stopped && c.profileManager.active.value == link.profile

    private fun refusedMessage(link: Link) =
        if (stopped) "Web configuration was turned off before the sign-in finished." else PROFILE_CHANGED

    /** Sign-ins still waiting end with the server, and none still running adds anything once web configuration is off. */
    override fun stop() {
        stopped = true
        links.values.forEach { it.job?.cancel() }
        links.clear()
        super.stop()
    }

    /** Adds the servers the browser ticked from a finished sign-in. */
    private fun chooseServers(id: String, body: JsonObject): JsonObject {
        val link = links[id]?.takeIf { it.state == "choose" } ?: throw HttpError(Response.Status.NOT_FOUND, "That sign-in has expired.")
        val picked = (body["servers"] as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty().toSet()
        val configs = ServerOffers.chosen(link.offers, picked)
        if (configs.isEmpty()) throw HttpError(Response.Status.BAD_REQUEST, "Tick a server to add.")
        val added = runBlocking { c.sourceManager.addIf(configs) { mayAdd(link) } }
        link.offers = emptyList()
        if (added) {
            link.state = "linked"; link.message = addedMessage(configs, link)
        } else {
            link.state = "failed"; link.message = refusedMessage(link)
        }
        return linkState(id, link)
    }

    private fun playlists(): JsonObject = buildJsonObject {
        val status = c.iptvManager.status.value
        putJsonArray("playlists") {
            c.iptvManager.playlists.value.forEach { cfg ->
                val st = status[cfg.id]
                add(buildJsonObject {
                    put("id", cfg.id.value)
                    put("kind", cfg.factoryKind)
                    put("name", tv.halko.app.ui.sources.shownName(cfg))
                    put("channels", st?.channelCount ?: 0)
                    put("programmes", st?.programmeCount ?: 0)
                    put("lastRefresh", st?.lastRefreshEpochMs)
                    put("refreshing", st?.refreshing ?: false)
                    put("error", st?.error)
                })
            }
        }
        putJsonArray("kinds") {
            c.iptvManager.factoryList.value.forEach { f ->
                add(buildJsonObject {
                    put("kind", f.kind)
                    put("name", f.displayName)
                    put("fields", fields(f.configFields))
                    put("help", help(f.setupHelp))
                })
            }
        }
    }

    private suspend fun keys(): JsonObject {
        val d = c.discover.settings.value
        val s = c.syncManager.settings.value
        return buildJsonObject {
            putJsonObject("discover") {
                put("tmdbKey", mask(d.tmdbKey))
                putJsonArray("seerrs") {
                    for (seerr in d.seerrs) {
                        val choices = runCatching { c.discover.tieChoices(seerr) }.getOrDefault(emptyList())
                        add(buildJsonObject {
                            put("id", seerr.id)
                            put("address", seerr.url.substringAfter("://").trimEnd('/'))
                            put("server", seerr.server)
                            put("serves", choices.firstOrNull { it.key == seerr.server }?.name)
                            putJsonArray("choices") {
                                choices.forEach { ch -> add(buildJsonObject { put("key", ch.key); put("name", ch.name) }) }
                            }
                        })
                    }
                }
                put("tmdbHelp", help(IntegrationHelp.TMDB))
                put("seerrHelp", help(IntegrationHelp.SEERR))
            }
            // The active profile's watchlist settings that make sense from a browser (notifications are the phone's own).
            putJsonObject("watchlist") {
                put("leaveWhenWatched", c.syncManager.local.readOptions(c.profileManager.active.value).leaveWhenWatched)
            }
            putJsonObject("sync") {
                put("connected", s.connected)
                put("policy", s.policy.name)
                put("scrobble", s.scrobble)
                put("lastSync", s.latestSyncEpochMs)
                put("lastResult", s.lastResult)
                put("syncing", c.syncManager.syncing.value)
                put("intervalHours", s.intervalHours)
                put("lookbackDays", s.lookbackDays)
                putJsonArray("intervals") { SyncTiming.INTERVAL_HOURS.forEach { h -> add(buildJsonObject { put("value", h); put("label", SyncTiming.intervalLabel(h)) }) } }
                putJsonArray("lookbacks") { SyncTiming.LOOKBACK_DAYS.forEach { d -> add(buildJsonObject { put("value", d); put("label", SyncTiming.lookbackLabel(d)) }) } }
                putJsonArray("directions") { SyncDirection.entries.forEach { d -> add(buildJsonObject { put("value", d.name); put("label", d.label) }) } }
            }
            put("trackers", trackers(s))
            putJsonObject("mdblist") {
                put("connected", s.mdblistConnected)
                put("account", s.account)
                put("apiKey", mask(s.apiKey))
                put("help", help(IntegrationHelp.MDBLIST))
                put("options", options(s, SyncServiceIds.MDBLIST))
            }
        }
    }

    private fun tracker(id: String): Tracker = Tracker.of(id) ?: throw HttpError(Response.Status.BAD_REQUEST, "Unknown service.")

    private fun trackers(s: SyncSettings): JsonArray = buildJsonArray {
        val signIns = c.syncManager.trackers.signIns.value
        Tracker.entries.forEach { t ->
            val state = s.trackers[t]
            val progress = signIns[t]
            add(
                buildJsonObject {
                    put("id", t.id)
                    put("label", t.label)
                    put("registerAt", t.registerAt)
                    put("ownClientId", t.ownClientId)
                    put("tracksWatched", t.tracksWatched)
                    put("clientId", state?.ownClientId)
                    put("builtIn", state?.builtInClientId != null)
                    put("signedIn", state?.signedIn == true)
                    put("account", state?.account)
                    put("starting", progress == SignInState.Starting)
                    (progress as? SignInState.Waiting)?.let {
                        put("code", it.code.userCode)
                        put("url", it.code.verificationUrl)
                    }
                    put("error", (progress as? SignInState.Failed)?.message)
                    put("help", help(t.help))
                    put("options", options(s, t.id))
                },
            )
        }
    }

    private suspend fun settings(): JsonObject {
        val p = c.settings.player.first()
        val l = c.settings.live.first()
        val a = c.settings.posterOverlays.first()
        return buildJsonObject {
            putJsonObject("general") { put("country", c.country.code.value) }
            putJsonObject("player") {
                put("introSkip", p.introSkip.ordinal)
                put("autoPlayNext", p.autoPlayNext)
                put("stillWatching", tv.halko.app.player.StillWatching.CHOICES.indexOf(p.stillWatchingAfter).coerceAtLeast(0))
                put("cinemaTrailers", p.cinemaTrailers)
                put("matchFrameRate", p.matchFrameRate)
                put("audioPassthrough", p.audioPassthrough.ordinal)
                put("externalMedia", if (p.externalMedia) 1 else 0)
                put("externalLive", if (p.externalLive) 1 else 0)
                put("subtitleSize", p.subtitleSize)
                put("subtitleColour", p.subtitleColour)
                put("subtitleBackground", p.subtitleBackground)
                put("subtitleEdge", p.subtitleEdge)
                put("subtitleFileStyles", p.subtitleFileStyles)
                put("subtitleAssAsAuthored", p.subtitleAssAsAuthored)
                put("subtitleFromServer", p.subtitleFromServer)
                put("subtitleChoiceFromServer", p.subtitleChoiceFromServer)
            }
            putJsonObject("appearance") {
                put("score", a.score.name)
                put("resolution", a.resolution)
                put("edition", a.edition)
                put("contentRating", a.contentRating)
                put("hdr", a.hdr)
                put("audio", a.audio)
                put("subtitles", a.subtitles)
                put("versions", a.versions)
                put("server", a.server.ordinal)
                put("badgeSize", a.badgeSize.ordinal)
                put("logos", a.logos)
                put("badgeStyle", a.badgeStyle.ordinal)
                put("badgeShape", a.badgeShape.ordinal)
                put("badgeWeight", a.badgeWeight.ordinal)
                put("badgeCaps", a.badgeCaps.ordinal)
                put("scoreLogo", a.scoreLogo)
                put("titleColours", a.titleColours)
                put("serverAll", a.serverAll)
                put("resolutionAll", a.resolutionAll)
                put("audioAll", a.audioAll)
                put("showStatus", a.showStatus)
                put("unwatched", a.unwatched)
                put("watched", a.watched)
                put("progress", a.progress)
                put("postersPerRow", a.postersPerRow)
                put("defaultLibrarySection", a.defaultLibrarySection.name)
                put("interfaceScale", a.interfaceScale)
                put("focusBackdrop", a.focusBackdrop)
                put("themeMusic", a.themeMusic)
                put("hideSpoilers", a.hideSpoilers)
            }
            putJsonObject("live") {
                put("guideGrid", l.guideGrid)
                put("showChannelNumbers", l.showChannelNumbers)
                put("invertChannelSwitching", l.invertChannelSwitching)
                put("epgShiftHours", l.epgShiftHours)
                put("guidePastHours", l.guidePastHours)
                put("playlistUpdateHours", l.playlistUpdateHours)
                put("updateOnStart", l.updateOnStart)
                put("bufferLevel", l.bufferLevel)
                put("autoReconnect", l.autoReconnect)
                put("autoRestartStalled", l.autoRestartStalled)
                put("preferSoftwareDecoder", l.preferSoftwareDecoder)
                put("aspectMode", l.aspectMode)
                put("userAgent", l.userAgent)
                put("overlayTimeoutSec", l.overlayTimeoutSec)
                put("resumeLastChannel", l.resumeLastChannel)
                put("showAllAndRecentGroups", l.showAllAndRecentGroups)
                put("backgroundUpdates", l.backgroundUpdates)
            }
            // Labels live in the app so the TV and the browser always agree.
            putJsonObject("options") {
                put("bufferLevel", buildJsonArray { LiveSettingsViewModel.BUFFER_LABELS.forEach { add(it) } })
                put("aspectMode", buildJsonArray { LiveSettingsViewModel.ASPECT_LABELS.forEach { add(it) } })
                fun choices(list: List<Pair<Any, String>>) = buildJsonArray {
                    list.forEach { (value, label) ->
                        add(buildJsonObject {
                            put("label", label)
                            if (value is Int) put("value", value) else put("value", value.toString())
                        })
                    }
                }
                put("overlayTimeoutSec", choices(LiveSettingsViewModel.OVERLAY_TIMEOUTS.map { it to if (it == 0) "Never" else "$it seconds" }))
                put("stillWatching", buildJsonArray { tv.halko.app.player.StillWatching.CHOICES.forEach { add(tv.halko.app.player.StillWatching.label(it)) } })
                put("introSkip", buildJsonArray { tv.halko.app.data.settings.IntroSkip.entries.forEach { add(it.label) } })
                put("subtitleSize", buildJsonArray { SUBTITLE_SIZES.forEach { add(it) } })
                put("subtitleColour", buildJsonArray { SUBTITLE_COLOURS.forEach { add(it) } })
                put("subtitleBackground", buildJsonArray { SUBTITLE_BACKGROUNDS.forEach { add(it) } })
                put("subtitleEdge", buildJsonArray { SUBTITLE_EDGES.forEach { add(it) } })
                put("score", choices(ScoreBadge.entries.map { it.name to it.label }))
                put("country", choices(tv.halko.app.data.settings.countries(java.util.Locale.getDefault().country, c.country.code.value).map { it.code to it.name }))
                put("defaultLibrarySection", choices(LibrarySection.entries.map { it.name to it.label }))
                put("postersPerRow", choices(PosterOverlays.PER_ROW_CHOICES.map { it to "$it" }))
                put("interfaceScale", choices(PosterOverlays.SCALE_CHOICES.map { (v, l) -> v to "$l ($v%)" }))
                put("userAgentPresets", buildJsonArray {
                    IptvUserAgents.PRESETS.forEach { p -> add(buildJsonObject { put("label", p.label); put("value", p.value) }) }
                })
            }
        }
    }

    private fun help(help: SetupHelp?): JsonElement = help?.let { json.encodeToJsonElement(SetupHelp.serializer(), it) } ?: JsonPrimitive(null as String?)

    private fun options(s: SyncSettings, id: String): JsonObject = s.options(id).let { o ->
        buildJsonObject {
            put("direction", (o.direction ?: SyncDirection.TWO_WAY).name)
            put("watchlist", o.watchlist)
            put("scrobble", o.scrobble != false)
        }
    }

    private fun fields(list: List<ConfigField>): JsonArray = buildJsonArray {
        list.forEach { f ->
            add(buildJsonObject {
                put("key", f.key)
                put("label", f.label)
                put("type", f.kind.name.lowercase())
                put("required", f.required)
                put("default", f.default)
                put("hint", f.hint)
            })
        }
    }

    // ---- plumbing ------------------------------------------------------------------------------

    private fun static(path: String): Response {
        val name = when (path) {
            "/" -> "index.html"
            else -> path.removePrefix("/")
        }
        if (name !in STATIC_FILES) throw HttpError(Response.Status.NOT_FOUND, "Not found.")
        val bytes = assets.open("webui/$name").use { it.readBytes() }
        val type = when (name.substringAfterLast('.')) {
            "html" -> "text/html; charset=utf-8"
            "css" -> "text/css; charset=utf-8"
            "js" -> "text/javascript; charset=utf-8"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            else -> "application/octet-stream"
        }
        return newFixedLengthResponse(Response.Status.OK, type, ByteArrayInputStream(bytes), bytes.size.toLong()).apply {
            addHeader("Cache-Control", "no-cache")
            if (name == "index.html") {
                addHeader(
                    "Content-Security-Policy",
                    "default-src 'self'; img-src 'self' data:; style-src 'self'; " +
                        "connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'",
                )
            }
        }
    }

    /** Home screen rows in order, named as the TV names them. */
    private suspend fun homeRows(): JsonObject {
        val layout = c.settings.homeLayout.first()
        val entries = tv.halko.app.ui.settings.homeRowEntries(layout, c.settings.smartLists.first(), c.onlineLists.lists.first(), c.onlineLists.hasTrendingCharts())
        val kinds = layout.rows.associate { it.key to it.type }
        return buildJsonObject {
            put("rows", buildJsonArray {
                entries.forEach { e ->
                    add(buildJsonObject {
                        put("key", e.key)
                        put("name", e.name)
                        (e.logo?.let { "From ${it.label}" } ?: e.detail)?.let { put("detail", it) }
                        put("shown", !e.hidden)
                        put("kind", when (kinds[e.key]) {
                            tv.halko.app.data.settings.HomeRowType.ONLINE_LIST -> "Online list"
                            tv.halko.app.data.settings.HomeRowType.SMART_LIST -> "Smart list"
                            else -> "Built in"
                        })
                    })
                }
            })
        }
    }

    /** The lists each browser last found by user name, so one of them can be switched on; two browsers don't mix them. */
    private val userResults = ConcurrentHashMap<String, Pair<Long, List<tv.halko.app.data.lists.OnlineList>>>()

    private fun userResults(token: String?): List<tv.halko.app.data.lists.OnlineList> = token?.let { userResults[it]?.second }.orEmpty()

    @Synchronized
    private fun keepUserResults(token: String?, found: List<tv.halko.app.data.lists.OnlineList>) {
        token ?: return
        // A browser's results go when it signs out; past a few browsers, the oldest search's results are dropped.
        if (userResults.size >= MAX_USER_RESULTS && !userResults.containsKey(token)) {
            userResults.entries.minByOrNull { it.value.first }?.key?.let(userResults::remove)
        }
        userResults[token] = System.currentTimeMillis() to found
    }

    /** Online lists: those switched on (with matches and status), the suggestions, the viewer's own and this browser's search. */
    private suspend fun onlineLists(token: String?): JsonObject {
        val lists = c.onlineLists
        val on = lists.lists.first()
        val layout = c.settings.homeLayout.first()
        // Counted as the Home rows show them: without libraries outside Movies and TV Shows.
        val counts = lists.matchCounts(on, c.librarySections.outsideMainNow().orEmpty())
        val status = lists.status.value
        val onIds = on.mapTo(HashSet()) { it.id }
        fun offered(list: tv.halko.app.data.lists.OnlineList, group: String?) = buildJsonObject {
            put("id", list.id)
            put("name", list.name)
            group?.let { put("group", it) }
            list.owner?.let { put("owner", it) }
            put("on", list.id in onIds)
        }
        return buildJsonObject {
            put("lists", buildJsonArray {
                on.forEach { list ->
                    add(buildJsonObject {
                        put("id", list.id)
                        put("name", list.name)
                        put("source", list.source.label)
                        list.owner?.let { put("owner", it) }
                        put("upload", list.source.isUpload)
                        put("byTitle", list.byTitle)
                        put("onHome", layout.rows.firstOrNull { it.key == tv.halko.app.data.settings.HomeRowPref.ONLINE_PREFIX + list.id }?.shown ?: true)
                        counts[list.id]?.let { (matched, total) -> put("matched", matched); put("total", total) }
                        status[list.id]?.fetchedAt?.let { put("updated", it) }
                        status[list.id]?.error?.let { put("error", it) }
                    })
                }
            })
            put("suggestions", buildJsonArray { lists.suggestions().forEach { add(offered(it.list, it.group)) } })
            put("own", buildJsonArray { lists.own().forEach { add(offered(it.list, it.group)) } })
            put("userResults", buildJsonArray { userResults(token).forEach { add(offered(it, null)) } })
        }
    }

    private fun body(s: IHTTPSession, limit: Int = MAX_BODY_BYTES, tooLarge: String = "Request too large."): JsonObject {
        val length = s.headers["content-length"]?.toIntOrNull() ?: 0
        if (length <= 0) return JsonObject(emptyMap())
        if (length > limit) throw HttpError(Response.Status.PAYLOAD_TOO_LARGE, tooLarge)
        val buf = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = s.inputStream.read(buf, read, length - read)
            if (n < 0) break
            read += n
        }
        return try {
            json.parseToJsonElement(String(buf, 0, read)).jsonObject
        } catch (_: Exception) {
            throw HttpError(Response.Status.BAD_REQUEST, "Malformed request.")
        }
    }

    private fun ok(body: JsonElement): Response =
        newFixedLengthResponse(Response.Status.OK, "application/json", body.toString()).apply { addHeader("Cache-Control", "no-store") }

    private fun error(status: Response.Status, message: String): Response =
        newFixedLengthResponse(status, "application/json", buildJsonObject { put("error", message) }.toString())
            .apply { addHeader("Cache-Control", "no-store") }

    private fun hostAllowed(host: String?): Boolean {
        if (host == null) return false
        val name = if (host.startsWith("[")) host.substringBefore(']') + "]" else host.substringBeforeLast(':')
        return name == "localhost" || IPV4.matches(name) || name.startsWith("[")
    }

    private fun deviceName(): String = tv.halko.app.data.DeviceNames.friendly(null, Build.MODEL, television = true)

    private fun mask(secret: String?): String? = secret?.takeIf { it.isNotBlank() }?.let { "••••" + it.takeLast(4) }

    private fun JsonObject.string(key: String): String =
        this[key]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: throw HttpError(Response.Status.BAD_REQUEST, "Missing $key.")

    /** [key]'s text, which may be empty; a request without it is refused, so a stray `{}` never clears anything. */
    private fun JsonObject.present(key: String): String =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: throw HttpError(Response.Status.BAD_REQUEST, "Missing $key.")

    /** Null when absent or empty, so a blank field in the browser means "keep what's saved". */
    private fun JsonObject.optString(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.stringMap(key: String): Map<String, String> =
        (this[key] as? JsonObject)?.mapValues { (_, v) -> (v as? JsonPrimitive)?.content.orEmpty() }.orEmpty()

    private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

    /** Null only when [key] is absent; anything there that isn't true or false is refused rather than read as absent. */
    private fun JsonObject.boolOrAbsent(key: String): Boolean? =
        if (key !in this) null else bool(key) ?: throw HttpError(Response.Status.BAD_REQUEST, "$key must be true or false.")
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.index(key: String, size: Int): Int? = int(key)?.takeIf { it in 0 until size }

    private class HttpError(val status: Response.Status, message: String) : Exception(message)

    companion object {
        const val COOKIE = "halko_session"
        private val STATIC_FILES = setOf(
            "index.html", "app.css", "app.js", "logo.svg", "wordmark.svg",
            // Server type logos for the server list.
            "logos/plex.svg", "logos/jellyfin.svg", "logos/emby.svg", "logos/silo.png",
        )
        private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")
        private const val MAX_BODY_BYTES = 64 * 1024
        /** A 2 MB export, with room for the JSON escaping around it. */
        private const val MAX_UPLOAD_BODY_BYTES = 3 * 1024 * 1024
        private const val MAX_IMAGE_BYTES = 4 * 1024 * 1024
        private const val FAILED_PAIR_DELAY_MS = 1_000L
        private const val LINK_TTL_MS = 15 * 60 * 1000L
        private const val LIBRARIES_WAIT_MS = 5_000L
        private const val MAX_LINKS = 4
        private const val MAX_USER_RESULTS = 8
        private val IMAGE_TYPES = setOf("image/jpeg", "image/png", "image/webp", "image/gif", "image/avif")
        private const val PROFILE_CHANGED = "The profile on the TV changed during sign-in. Switch back and sign in again."
    }
}


// Subtitle option labels, from the player's own lists so the TV and the browser agree.
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private val SUBTITLE_SIZES = tv.halko.app.player.SubtitleStyles.SIZES.map { it.first }
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private val SUBTITLE_COLOURS = tv.halko.app.player.SubtitleStyles.COLOURS.map { it.first }
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private val SUBTITLE_BACKGROUNDS = tv.halko.app.player.SubtitleStyles.BACKGROUNDS.map { it.first }
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private val SUBTITLE_EDGES = tv.halko.app.player.SubtitleStyles.EDGES.map { it.first }
