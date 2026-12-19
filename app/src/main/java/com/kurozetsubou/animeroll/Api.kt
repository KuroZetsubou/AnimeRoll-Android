package com.kurozetsubou.animeroll

import android.app.Activity
import android.content.Context
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

// ---- Models (same JSON as AnimeRoll.Server) ----
@Serializable data class User(
    val id: String, val username: String, val aniListConnected: Boolean, val aniListUserName: String? = null, val passkeyCount: Int = 0,
    val avatar: Int = 0, val hasPasscode: Boolean = false,
    /** Active list: "anilist", "mal" or null when none is connected. */
    val tracker: String? = null, val malConnected: Boolean = false, val malUserName: String? = null,
) { val hasTracker get() = tracker != null }
@Serializable data class Profile(val id: String, val name: String, val avatar: Int = 0, val hasPasscode: Boolean = false, val isCurrent: Boolean = false, val isOwner: Boolean = false)
@Serializable data class TrackerAccount(val configured: Boolean = false, val connected: Boolean = false, val userName: String? = null)
@Serializable data class TrackerInfo(val active: String? = null, val aniList: TrackerAccount = TrackerAccount(), val mal: TrackerAccount = TrackerAccount())
/** Hand edit of a list entry: any combination; score 0-10 (0 removes the rating). */
@Serializable data class EntryUpdate(val status: String? = null, val progress: Int? = null, val score: Int? = null)
@Serializable data class AuthResponse(val accessToken: String, val user: User)
@Serializable data class Media(
    val id: Int, val title: String, val titleRomaji: String? = null, val description: String? = null,
    val coverUrl: String? = null, val bannerUrl: String? = null, val episodes: Int? = null, val year: Int? = null,
    val format: String? = null, val genres: List<String> = emptyList(), val averageScore: Int? = null,
    val status: String? = null, val nextAiringEpisode: Int? = null, val nextAiringAt: Long? = null, val malId: Int? = null,
)
@Serializable data class Entry(val media: Media, val status: String, val progress: Int, val score: Double? = null)
@Serializable data class Series(
    val id: Int, val aniListId: Int? = null, val title: String, val description: String? = null,
    val posterUrl: String? = null, val bannerUrl: String? = null, val totalEpisodes: Int? = null, val episodeCount: Int = 0,
    val titleRomaji: String? = null, val genres: String? = null, val year: Int? = null, val updatedAt: String? = null,
) { val genreList get() = genres.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() } }
/** Hand edits of a series: null leaves a field as it is, "" clears it, aniListId 0 unlinks. */
@Serializable data class SeriesEdit(
    val title: String? = null, val description: String? = null, val posterUrl: String? = null, val bannerUrl: String? = null,
    val aniListId: Int? = null, val refreshFromAniList: Boolean = false,
)
@Serializable data class Episode(
    val id: Int, val seriesId: Int, val number: Double, val title: String? = null, val sizeBytes: Long = 0,
    val durationSeconds: Double? = null, val source: String, val positionSeconds: Double? = null, val completed: Boolean = false,
    val isExtra: Boolean = false, val titleSource: String? = null,
) { /** "5", "5.5", or "X1" for extras (so "E" + label reads "EX1"). */
    val label get() = (if (number % 1.0 == 0.0) number.toInt().toString() else number.toString()).let { if (isExtra) "X$it" else it } }
/** Answer to "take the episode names from…": when `seasons` is set nothing changed, ask again with one of them. */
@Serializable data class EpisodeNames(val updated: Int, val missing: List<Double> = emptyList(), val seasons: List<String>? = null)
@Serializable data class EpisodeNamesRequest(val source: String, val ref: String? = null, val season: String? = null)
@Serializable data class EpisodeEdit(val number: Double, val isExtra: Boolean, val title: String? = null)
@Serializable data class ContinueItem(val series: Series, val episode: Episode)
@Serializable data class Home(
    val continueWatching: List<ContinueItem>, val recentlyAdded: List<Series>, val aniListWatching: List<Entry>,
    val trending: List<Media>, val seasonal: List<Media>,
)
@Serializable data class Subtitle(val index: Int, val language: String? = null, val label: String, val isDefault: Boolean = false,
    val isForced: Boolean = false, val isSignsOnly: Boolean = false, val url: String, val assUrl: String? = null)
@Serializable data class StreamInfo(val url: String, val downloadUrl: String, val resumeAt: Double? = null, val subtitles: List<Subtitle> = emptyList())
@Serializable data class Related(val relation: String, val media: Media)
@Serializable data class MoveEpisodesRequest(val episodeIds: List<Int>, val aniListId: Int, val numberOffset: Double)
@Serializable data class MoveEpisodesResult(val seriesId: Int)
@Serializable data class SubtitleRefreshRequest(val source: String, val seriesRef: String, val season: String? = null, val episodeId: Int? = null, val episodeRef: String? = null)
@Serializable data class SubtitleRefreshResult(val queued: Int = 0, val notFound: List<Double> = emptyList(), val seasons: List<String> = emptyList())
@Serializable data class Provider(val id: String, val name: String, val enabled: Boolean, val canSearch: Boolean, val canListEpisodes: Boolean, val canStream: Boolean, val hint: String? = null, val canSubtitles: Boolean? = null)
@Serializable data class SourceResult(val ref: String, val title: String, val posterUrl: String? = null, val subtitle: String? = null, val extra: Map<String, String>? = null)
@Serializable data class SourceEpisode(val ref: String, val number: Double? = null, val title: String, val extra: Map<String, String>? = null)
@Serializable data class DownloadItem(val sourceRef: String, val episodeNumber: Double? = null)
@Serializable data class DownloadRequest(val source: String, val seriesTitle: String, val aniListId: Int?, val items: List<DownloadItem>, val query: String? = null)
@Serializable data class Job(val id: String, val source: String, val seriesTitle: String, val episodeNumber: Double? = null, val status: String, val progress: Double, val message: String? = null,
    val priority: Int = 0, val aniListId: Int? = null, val episodeId: Int? = null, val createdAt: String? = null, val sourceRef: String = "") {
    val isActive get() = status in setOf("Queued", "Running", "PostProcessing")
    val isRunning get() = status == "Running" || status == "PostProcessing"
    val canPause get() = status == "Queued" || status == "Running"
    val canResume get() = status == "Paused"
    val canRetry get() = status == "Failed" || status == "Cancelled"
    val canCancel get() = isActive || status == "Paused"
}
@Serializable data class QueueSettings(val maxConcurrentDownloads: Int = 3)
/** Space on the server disk (Profile). */
@Serializable data class StorageInfo(val totalBytes: Long = 0, val freeBytes: Long = 0, val libraryBytes: Long = 0, val reserveBytes: Long = 0) {
    val usedBytes get() = (totalBytes - freeBytes).coerceAtLeast(0)
}
@Serializable data class PasskeyInfo(val id: Int, val name: String, val createdAt: String? = null, val lastUsedAt: String? = null)
@Serializable data class TelegramStatus(val configured: Boolean, val loggedIn: Boolean)
@Serializable data class TelegramLogin(val next: String? = null, val loggedIn: Boolean = false)
@Serializable data class TelegramChannel(val id: Long, val title: String, val username: String? = null, val enabled: Boolean)

@Serializable data class ServerStatus(val version: String? = null, val minClient: String? = null)

/** Which server versions this app was written for: older ones lack features, newer ones may have changed. */
object AppCompat {
    const val SERVER_MIN = "0.6.0"
    const val SERVER_MAX = "0.7.0"
    /** <0, 0, >0 on the numeric part (pre-release tags are ignored: a nightly of X counts as X). */
    fun compare(a: String, b: String): Int {
        fun parts(v: String) = v.substringBefore('-').substringBefore('+').split('.').map { it.toIntOrNull() ?: 0 }
        val (x, y) = parts(a) to parts(b)
        for (i in 0 until 3) { val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }; if (d != 0) return d }
        return 0
    }
    /** What is wrong between this app and the server, or null when they fit (or the server does not say). */
    fun problem(status: ServerStatus, clientVersion: String): String? {
        val v = status.version ?: return null
        status.minClient?.let { if (compare(clientVersion, it) < 0) return tr(R.string.compat_app_old, clientVersion, it) }
        if (compare(v, SERVER_MIN) < 0) return tr(R.string.compat_server_old, v, SERVER_MIN)
        if (compare(v, SERVER_MAX) > 0) return tr(R.string.compat_server_new, v)
        return null
    }
}

class ApiException(val code: Int, message: String) : Exception(message)

/** OkHttp client for AnimeRoll.Server. Token + server URL are stored in private prefs. */
class Api(context: Context) {
    /** This app's version, sent to the server so it can tell which apps would break with an update. */
    val clientVersion: String = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "0.0.0"
    private val prefs = context.getSharedPreferences("animeroll", Context.MODE_PRIVATE)
    private val http = OkHttpClient()
    val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    var baseUrl: String
        get() = prefs.getString("server", "https://") ?: "https://"
        set(v) = prefs.edit().putString("server", v.trim().trimEnd('/')).apply()
    var token: String?
        get() = prefs.getString("token", null)
        set(v) = prefs.edit().putString("token", v).apply()

    private suspend fun raw(method: String, path: String, body: String? = null, query: Map<String, String> = emptyMap(), auth: Boolean = true): String =
        withContext(Dispatchers.IO) {
            val url = "$baseUrl/$path".toHttpUrl().newBuilder().apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
            val req = Request.Builder().url(url).method(method, body?.toRequestBody("application/json".toMediaType())
                ?: if (method == "GET") null else ByteArray(0).toRequestBody())
            if (auth) token?.let { req.header("Authorization", "Bearer $it") }
            req.header("X-Client-Platform", "Android").header("X-Client-Version", clientVersion)
            http.newCall(req.build()).execute().use { res ->
                val text = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    val msg = runCatching { json.parseToJsonElement(text).jsonObject["error"]?.jsonPrimitive?.content }.getOrNull()
                    throw ApiException(res.code, msg ?: if (res.code == 401) tr(R.string.err_invalid_credentials) else tr(R.string.err_http, res.code))
                }
                text
            }
        }

    private suspend inline fun <reified T> get(path: String, query: Map<String, String> = emptyMap()): T =
        json.decodeFromString(raw("GET", path, query = query))
    private suspend inline fun <reified B, reified T> send(method: String, path: String, body: B, auth: Boolean = true): T =
        json.decodeFromString(raw(method, path, json.encodeToString(body), auth = auth))
    private suspend inline fun <reified T> send(method: String, path: String, body: kotlinx.serialization.json.JsonObject): T =
        json.decodeFromString(raw(method, path, body.toString()))

    suspend fun serverStatus(): ServerStatus = get("api/auth/status")
    suspend fun login(u: String, p: String): AuthResponse =
        send<Map<String, String>, AuthResponse>("POST", "api/auth/login", mapOf("username" to u, "password" to p), auth = false).also { token = it.accessToken }
    suspend fun me(): User = get("api/auth/me")
    suspend fun home(): Home = get("api/library/home")
    suspend fun library(): List<Series> = get("api/library/series")
    suspend fun series(id: Int): Series = get("api/library/series/$id")
    suspend fun seriesByAniList(id: Int): Series? = runCatching { get<Series>("api/library/by-anilist/$id") }.getOrNull()
    suspend fun episodes(seriesId: Int): List<Episode> = get("api/library/series/$seriesId/episodes")
    suspend fun stream(episodeId: Int): StreamInfo = get("api/library/episodes/$episodeId/stream")
    suspend fun progress(episodeId: Int, pos: Double, dur: Double?) {
        raw("PUT", "api/library/episodes/$episodeId/progress", json.encodeToString(mapOf("positionSeconds" to pos, "durationSeconds" to dur)))
    }
    suspend fun media(id: Int): Media = get("api/anilist/media/$id")
    suspend fun entry(id: Int): Entry? = runCatching { get<Entry?>("api/tracker/entry/$id") }.getOrNull()
    suspend fun search(q: String): List<Media> = get("api/anilist/search", mapOf("q" to q))
    suspend fun providers(): List<Provider> = get("api/sources")
    suspend fun sourceSearch(source: String, q: String): List<SourceResult> = get("api/sources/$source/search", mapOf("q" to q))
    /** Words used last time to download this series, by source id. */
    suspend fun searchKeywords(title: String, aniListId: Int?): Map<String, String> =
        get("api/sources/keywords", buildMap { put("title", title); aniListId?.let { put("aniListId", it.toString()) } })
    suspend fun sourceEpisodes(source: String, ref: String): List<SourceEpisode> = get("api/sources/$source/episodes", mapOf("ref" to ref))
    suspend fun sendToNas(req: DownloadRequest) { raw("POST", "api/downloads", json.encodeToString(req)) }
    suspend fun jobs(): List<Job> = get("api/downloads")
    suspend fun cancelJob(id: String) { raw("POST", "api/downloads/$id/cancel") }
    suspend fun pauseJob(id: String) { raw("POST", "api/downloads/$id/pause") }
    suspend fun resumeJob(id: String) { raw("POST", "api/downloads/$id/resume") }
    suspend fun retryJob(id: String) { raw("POST", "api/downloads/$id/retry") }
    suspend fun startJobNow(id: String) { raw("POST", "api/downloads/$id/start-now") }
    suspend fun setJobPriority(id: String, priority: Int) { raw("PUT", "api/downloads/$id/priority", """{"priority":$priority}""") }
    suspend fun pauseAll() { raw("POST", "api/downloads/pause-all") }
    suspend fun resumeAll() { raw("POST", "api/downloads/resume-all") }
    suspend fun clearFinished() { raw("DELETE", "api/downloads/finished") }
    suspend fun queueSettings(): QueueSettings = get("api/settings/queue")
    suspend fun setQueueSettings(s: QueueSettings): QueueSettings = send("PUT", "api/settings/queue", s)
    suspend fun librarySearch(q: String): List<Series> = get("api/library/series", mapOf("q" to q))
    /** Deletes an episode (file, subtitles, progress) from the server; the series goes with its last episode. */
    suspend fun deleteEpisode(id: Int) { raw("DELETE", "api/library/episodes/$id") }
    /** Fixes a series' title, description, images and AniList link, or re-reads them from AniList. */
    suspend fun editSeries(id: Int, edit: SeriesEdit): Series = send("PATCH", "api/library/series/$id", edit)
    /** Fixes the number of one episode and/or flags it as extra content (EX1, not counted on AniList). */
    /** `title`: null keeps the name, "" goes back to "Episode N". */
    suspend fun editEpisode(id: Int, number: Double, isExtra: Boolean, title: String? = null) { raw("PATCH", "api/library/episodes/$id", json.encodeToString(EpisodeEdit(number, isExtra, title))) }
    /** Names the episodes of a series after "anilist", "mal" or "crunchyroll" (which needs `ref`, the series on Crunchyroll). */
    suspend fun episodeNames(seriesId: Int, source: String, ref: String? = null, season: String? = null): EpisodeNames =
        send("POST", "api/library/series/$seriesId/episode-titles", EpisodeNamesRequest(source, ref, season))
    /** Deletes a whole series from the server to free space. */
    suspend fun deleteSeries(id: Int) { raw("DELETE", "api/library/series/$id") }
    suspend fun storage(): StorageInfo = get("api/settings/storage")
    suspend fun repairSeries(id: Int) { raw("POST", "api/library/series/$id/repair") }
    /** Queues the original (ASS) subtitles from a source; no video is downloaded. For the whole series (with `season` when the
     *  source has several: otherwise `seasons` comes back and nothing is queued), or for one library episode paired by hand
     *  with `episodeId` + `episodeRef`. */
    suspend fun refreshSubtitles(seriesId: Int, source: String, seriesRef: String, season: String? = null,
                                 episodeId: Int? = null, episodeRef: String? = null): SubtitleRefreshResult =
        send("POST", "api/library/series/$seriesId/subtitles", SubtitleRefreshRequest(source, seriesRef, season, episodeId, episodeRef))
    suspend fun repairEpisode(id: Int) { raw("POST", "api/library/episodes/$id/repair") }
    suspend fun trending(): List<Media> = get("api/anilist/trending")
    /** "Simili": AniList's own recommendations for a title. */
    /** Seasons before/after, side stories, spin-offs (relation already in Italian). */
    suspend fun relations(id: Int): List<Related> = get("api/anilist/media/$id/relations")
    /** Moves episodes to another series (by AniList id); numberOffset is added to every episode number. */
    suspend fun moveEpisodes(ids: List<Int>, aniListId: Int, numberOffset: Double): MoveEpisodesResult =
        send("POST", "api/library/episodes/move", MoveEpisodesRequest(ids, aniListId, numberOffset))
    suspend fun recommendations(id: Int): List<Media> = get("api/anilist/media/$id/recommendations")
    /** Esplora: one AniList season (WINTER, SPRING, SUMMER, FALL) of a year, optionally one genre. */
    suspend fun browse(season: String, year: Int, genre: String?): List<Media> =
        get("api/anilist/browse", buildMap { put("season", season); put("year", year.toString()); genre?.let { put("genre", it) } })
    suspend fun scanInbox() { raw("POST", "api/library/scan-inbox") }
    /** The profile's list in the active tracker (AniList or MyAnimeList): CURRENT, PLANNING, COMPLETED, PAUSED, DROPPED, REPEATING. */
    suspend fun trackerList(status: String): List<Entry> = get("api/tracker/list/$status")
    /** Manual change of status, episodes watched and rating; 409 when no list is connected. */
    suspend fun saveEntry(mediaId: Int, u: EntryUpdate) { raw("PUT", "api/tracker/entry/$mediaId", json.encodeToString(u)) }
    suspend fun tracker(): TrackerInfo = get("api/tracker")
    suspend fun setActiveTracker(provider: String): TrackerInfo = send("PUT", "api/tracker/active", mapOf("provider" to provider))
    suspend fun malConnectUrl(): String = json.parseToJsonElement(raw("GET", "api/tracker/mal/connect")).jsonObject["url"]!!.jsonPrimitive.content
    suspend fun malDisconnect() { raw("DELETE", "api/tracker/mal/connect") }
    // ---- Profiles: one profile = one user on the server ----
    suspend fun profiles(): List<Profile> = get("api/profiles")
    suspend fun createProfile(name: String, avatar: Int, passcode: String?): Profile =
        send("POST", "api/profiles", buildJsonObject { put("name", name); put("avatar", avatar); passcode?.let { put("passcode", it) } })
    suspend fun updateProfile(id: String, name: String, avatar: Int) { raw("PATCH", "api/profiles/$id", buildJsonObject { put("name", name); put("avatar", avatar) }.toString()) }
    /** [passcode] null removes it; [current] is required when one is already set (401 if wrong). */
    suspend fun setPasscode(current: String?, passcode: String?) {
        raw("PUT", "api/profiles/me/passcode", buildJsonObject { current?.let { put("current", it) }; put("passcode", passcode) }.toString())
    }
    /** Switches to a profile; the server answers with that profile's token (403 when the passcode is wrong). */
    suspend fun enterProfile(id: String, passcode: String?): AuthResponse =
        json.decodeFromString<AuthResponse>(raw("POST", "api/profiles/$id/enter", buildJsonObject { passcode?.let { put("passcode", it) } }.toString()))
            .also { token = it.accessToken }
    suspend fun deleteProfile(id: String, passcode: String? = null) { raw("DELETE", "api/profiles/$id", query = passcode?.let { mapOf("passcode" to it) } ?: emptyMap()) }
    suspend fun aniListConnectUrl(): String = json.parseToJsonElement(raw("GET", "api/anilist/connect")).jsonObject["url"]!!.jsonPrimitive.content
    suspend fun aniListDisconnect() { raw("DELETE", "api/anilist/connect") }
    suspend fun passkeys(): List<PasskeyInfo> = get("api/auth/passkeys")
    suspend fun deletePasskey(id: Int) { raw("DELETE", "api/auth/passkeys/$id") }
    suspend fun telegramStatus(): TelegramStatus = get("api/telegram/status")
    suspend fun telegramLogin(code: String?): TelegramLogin =
        json.decodeFromString(raw("POST", "api/telegram/login", buildJsonObject { code?.let { put("code", it) } }.toString()))
    suspend fun telegramChannels(): List<TelegramChannel> = get("api/telegram/channels")
    suspend fun saveTelegramChannels(c: List<TelegramChannel>) { raw("PUT", "api/telegram/channels", json.encodeToString(c)) }

    /** Last signed-in user, so the app can open offline (device downloads) when the server is unreachable. */
    var cachedUser: User?
        get() = prefs.getString("user", null)?.let { runCatching { json.decodeFromString<User>(it) }.getOrNull() }
        set(v) = prefs.edit().putString("user", v?.let { json.encodeToString(it) }).apply()

    // ---- Passkeys via Credential Manager (needs /.well-known/assetlinks.json on the server) ----
    suspend fun passkeyLogin(activity: Activity, username: String?): AuthResponse {
        val begin = json.parseToJsonElement(raw("POST", "api/auth/passkeys/login/begin",
            buildJsonObject { username?.let { put("username", it) } }.toString(), auth = false)).jsonObject
        val cm = CredentialManager.create(activity)
        val result = cm.getCredential(activity, GetCredentialRequest(listOf(GetPublicKeyCredentialOption(begin["options"].toString()))))
        val cred = result.credential as PublicKeyCredential
        val body = buildJsonObject {
            put("ceremonyId", begin["ceremonyId"]!!.jsonPrimitive.content)
            put("response", json.parseToJsonElement(cred.authenticationResponseJson))
        }
        return json.decodeFromString<AuthResponse>(raw("POST", "api/auth/passkeys/login/finish", body.toString(), auth = false))
            .also { token = it.accessToken }
    }

    suspend fun passkeyRegister(activity: Activity, name: String) {
        val begin = json.parseToJsonElement(raw("POST", "api/auth/passkeys/register/begin", "{}")).jsonObject
        val cm = CredentialManager.create(activity)
        val res = cm.createCredential(activity, CreatePublicKeyCredentialRequest(begin["options"].toString())) as CreatePublicKeyCredentialResponse
        val body = buildJsonObject {
            put("ceremonyId", begin["ceremonyId"]!!.jsonPrimitive.content)
            put("name", name)
            put("response", json.parseToJsonElement(res.registrationResponseJson))
        }
        raw("POST", "api/auth/passkeys/register/finish", body.toString())
    }
}

fun String?.stripHtml() = orEmpty().replace(Regex("<br\\s*/?>"), "\n").replace(Regex("<[^>]+>"), "")

