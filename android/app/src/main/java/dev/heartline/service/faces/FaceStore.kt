package dev.heartline.service.faces

import dev.heartline.service.phone.AgpsUpdater
import dev.heartline.service.phone.ZeppApi
import dev.heartline.service.phone.ZeppSession
import dev.heartline.service.phone.ZeppSignedOut
import android.content.Context
import android.telephony.TelephonyManager
import dev.heartline.app.optObjects
import dev.heartline.ble.rethrowIfCancelled
import dev.heartline.data.HeartlineDatabase
import dev.heartline.protocol.WatchFaceFile
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.Currency
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * A face in Zepp's store. [id] is the number the watch knows it by (the store's `builtin_id`, also inside the file), so a
 * face on the watch and one in the store can be matched. [picture] and [file] are Zepp's own addresses.
 */
data class StoreFace(val id: Long, val name: String, val picture: String, val file: String, val bytes: Int,
    val about: String? = null, val maker: String? = null, val price: String? = null) {
    /** Free, or bought by this account. One that isn't has a [price] and no [file]: it is here to look at. */
    val free: Boolean get() = price == null

    fun encode(): JSONObject = JSONObject().put("id", id).put("name", name).put("picture", picture).put("file", file).put("bytes", bytes)
        .apply { about?.let { put("about", it) }; maker?.let { put("maker", it) }; price?.let { put("price", it) } }

    companion object {
        fun decode(o: JSONObject) = StoreFace(o.getLong("id"), o.getString("name"), o.getString("picture"), o.optString("file"), o.optInt("bytes"),
            o.optString("about").ifEmpty { null }, o.optString("maker").ifEmpty { null }, o.optString("price").ifEmpty { null })
    }
}

/** One way to look through the store: everything by popularity, the newest, or one of Zepp's categories. */
data class StoreShelf(val key: String, val title: String)

data class FaceStoreState(
    val signedIn: Boolean? = null,
    val shelves: List<StoreShelf> = FaceStore.FIXED,
    /** The faces on each shelf opened so far, by [StoreShelf.key]. */
    val faces: Map<String, List<StoreFace>> = emptyMap(),
    /** The shelves with more to load than is in [faces]. */
    val more: Set<String> = emptySet(),
    val loading: Set<String> = emptySet(),
    /** How many faces the store has. */
    val total: Int? = null,
    val error: String? = null,
    /** The faces marked with a heart in Heartline, the last one first; sold ones too. Kept on the phone, not sent to Zepp. */
    val liked: List<StoreFace> = emptyList(),
    /** The wearer's scores, 0 to 5 stars, the last one given first. No entry: not scored, which is not the same as 0. */
    val scored: List<FaceScore> = emptyList(),
    /** The models' guesses for every face, the best first. Empty when none were made. */
    val guesses: List<FaceGuess> = emptyList(),
) {
    private val guessed by lazy { guesses.associateBy { it.face.id } }
    fun guess(id: Long): FaceGuess? = guessed[id]

    /** What is known of the face [id]. One bought since it was first seen counts as bought. */
    fun face(id: Long): StoreFace? {
        val all = faces.values.flatMap { l -> l.filter { it.id == id } }
        return all.firstOrNull { it.free } ?: all.firstOrNull() ?: liked.firstOrNull { it.id == id } ?: scored.firstOrNull { it.face.id == id }?.face ?: guess(id)?.face
    }
}

/** [stars] (0 to 5) for [face], given at [at] (seconds). All of the face is kept with it, so the scores say what the wearer likes by themselves. */
data class FaceScore(val face: StoreFace, val stars: Int, val at: Long) {
    fun encode(): JSONObject = JSONObject().put("stars", stars).put("at", at).put("face", face.encode())
    companion object { fun decode(o: JSONObject) = FaceScore(StoreFace.decode(o.getJSONObject("face")), o.getInt("stars"), o.optLong("at")) }
}

/** What two models together think of [face]'s design, from 0 to 5, each face judged alone. Never mixed with the wearer's own stars. */
data class FaceGuess(val face: StoreFace, val stars: Float, val shelves: List<String>)

/** What the store says about a face already on the watch. [own]: it came with the watch, which keeps it. */
data class OfficialFace(val id: Long, val name: String, val picture: String, val own: Boolean)

/**
 * Zepp's watch face store for the GTR 2e, read as Zepp 10.11.4 reads it (`market/devices/209/watch/...`, 209 being the
 * GTR 2e outside China) with the account signed in for GPS assist. It has to be told the country (`user_country`): without it
 * it gave 202 faces, all free, and with it 3,526 (26 December 2026), the sold ones among them. Those are shown to look at:
 * the store sends their file's address too, bought or not, and [parse] and [withoutUnbought] drop it. The first page of each
 * shelf is kept, so there is something to show at once and without a connection.
 */
class FaceStore(context: Context, private val agps: AgpsUpdater, private val scope: CoroutineScope) {
    private val dir = File(context.cacheDir, "face-store").apply { mkdirs() }
    private val state = MutableStateFlow(FaceStoreState())
    val status: StateFlow<FaceStoreState> = state

    private val db = HeartlineDatabase.get(context)
    private val guessFile = File(context.filesDir, GUESSES)
    @Volatile private var guessesFrom = 0L
    private val likes = scope.launch {
        val kept = runCatching { JSONArray(db.meta.get(LIKES_KEY) ?: "[]").optObjects().map { StoreFace.decode(it) } }.getOrDefault(emptyList())
        val scored = runCatching { JSONArray(db.meta.get(SCORES_KEY) ?: "[]").optObjects().map { FaceScore.decode(it) } }.getOrDefault(emptyList())
        state.update { it.copy(liked = kept, scored = scored) }
        newGuesses()
    }

    /** Reads the guesses when they are new since the last look: they arrive while the app runs. */
    private suspend fun newGuesses() = withContext(Dispatchers.IO) {
        val at = guessFile.lastModified()
        if (at == guessesFrom) return@withContext
        runCatching { readGuesses(guessFile) }.onSuccess { g -> guessesFrom = at; state.update { it.copy(guesses = g) } }
    }

    /** The guesses are made on the computer (docs/watch-faces.md) and put in the app's own folder. They say no file address. */
    private fun readGuesses(file: File): List<FaceGuess> = if (!file.isFile) emptyList() else JSONArray(file.readText()).optObjects().map { o ->
        FaceGuess(StoreFace.decode(o), o.getDouble("stars").toFloat(),
            o.optJSONArray("shelves")?.let { a -> List(a.length()) { CATEGORY[a.getString(it)] ?: a.getString(it).replaceFirstChar { c -> c.uppercase() } } }.orEmpty())
    }.sortedByDescending { it.stars }

    /** Marks [face] with a heart, or takes it away. */
    suspend fun like(face: StoreFace, on: Boolean) {
        likes.join()
        state.update { s -> (s.liked.filter { it.id != face.id }).let { s.copy(liked = if (on) listOf(face) + it else it) } }
        db.meta.set(LIKES_KEY, JSONArray(state.value.liked.map { it.encode() }).toString())
    }

    /** Gives [face] its [stars], or with null takes the score away. */
    suspend fun score(face: StoreFace, stars: Int?) {
        likes.join()
        state.update { s -> s.scored.filter { it.face.id != face.id }.let { s.copy(scored = if (stars != null) listOf(FaceScore(face, stars.coerceIn(0, 5), System.currentTimeMillis() / 1000)) + it else it) } }
        db.meta.set(SCORES_KEY, JSONArray(state.value.scored.map { it.encode() }).toString())
    }

    private val country = (runCatching { (context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager).simCountryIso }.getOrNull()
        ?.takeIf { it.length == 2 } ?: Locale.getDefault().country.ifEmpty { "US" }).uppercase()
    private val asked = mapOf("country" to country, "user_country" to country, "user_region" to "1")
    private val pages = ConcurrentHashMap<String, Int>()

    /** Shows [key]'s first faces: the kept ones at once, then the store's own when those are [FRESH_MS] old or [again]. */
    fun open(key: String, again: Boolean = false) = load(key) { session ->
        if (key == EVERY) {
            if (state.value.total == null) answers("home", HOME, session, again) { showShelves(it) }
            if (again || !pages.containsKey(key)) everything(session, 1, again)
        } else coroutineScope {
            val shelves = async { if (again || state.value.total == null) answers("home", HOME, session, again) { showShelves(it) } }
            answers(key, path(key, 1), session, again) { text ->
                // Back on a shelf already scrolled down: what was loaded stays, under what is new at the top.
                if (again) pages[key] = 1 else pages.putIfAbsent(key, 1)
                show(key, parse(text, key == NEW), text, from = if (again) emptyList() else state.value.faces[key].orEmpty())
            }
            shelves.await()
        }
    }

    /** Loads the next [count] pages of [key]. */
    fun more(key: String, count: Int = 1) {
        if (key !in state.value.more) return
        load(key) { session ->
            val from = pages[key] ?: 1
            if (key == EVERY) return@load everything(session, from + 1, false)
            val texts = coroutineScope { (1..count).map { n -> async { runCatching { ZeppApi.market(session, path(key, from + n), asked) } } }.map { it.await() } }
            for (t in texts) { val text = t.getOrThrow(); pages.merge(key, 1, Int::plus); show(key, state.value.faces[key].orEmpty(), text, parse(text, false)); if (key !in state.value.more) break }
        }
    }

    /** What the store finds for [words]; its shelf's key. The one before is let go. */
    fun search(words: String): String {
        val key = SEARCH + words.trim()
        state.update { s -> s.copy(faces = s.faces.filterKeys { !it.startsWith(SEARCH) || it == key }, more = s.more.filterTo(mutableSetOf()) { !it.startsWith(SEARCH) || it == key }) }
        if (key !in state.value.faces) open(key)
        return key
    }

    private fun show(key: String, first: List<StoreFace>, text: String, from: List<StoreFace>) = state.update {
        // Popular and This week say 36 pages and send nothing after the third (they rank only free faces), so an empty one is the end.
        val left = key != NEW && (pages[key] ?: 1) < JSONObject(text).run { if (optJSONArray("data").optObjects().isEmpty()) 0 else optInt("total_page") }
        it.copy(faces = it.faces + (key to (first + from).distinctBy { f -> f.id }), more = if (left) it.more + key else it.more - key)
    }

    private val ends = ConcurrentHashMap<String, Int>()

    /** Page [n] of every category at once, newest first: the only way to the sold faces all together. */
    private suspend fun everything(session: ZeppSession, n: Int, again: Boolean) {
        val gate = Semaphore(5)
        val shelves = state.value.shelves.map { it.key }.filter { it.startsWith("category/") && (n == 1 || n <= (ends[it] ?: 0)) }
        val texts = coroutineScope {
            shelves.map { key -> async { gate.acquire(); try {
                var text = ""
                if (n == 1) answers(key, path(key, 1), session, again) { text = it } else text = ZeppApi.market(session, path(key, n), asked)
                ends[key] = JSONObject(text).optInt("total_page"); Result.success(text)
            } catch (e: Exception) { rethrowIfCancelled(e); Result.failure(e) } finally { gate.release() } } }.map { it.await() }
        }
        val good = texts.mapNotNull { it.getOrNull() }
        if (good.isEmpty()) texts.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
        val found = good.flatMap { parse(it, false) }.sortedByDescending { it.id }
        pages[EVERY] = n
        state.update { it.copy(faces = it.faces + (EVERY to ((if (n == 1) emptyList() else it.faces[EVERY].orEmpty()) + found).distinctBy { f -> f.id }),
            more = if (ends.values.any { e -> e > n }) it.more + EVERY else it.more - EVERY) }
    }

    private fun load(key: String, block: suspend (ZeppSession) -> Unit) {
        if (key in state.value.loading) return
        state.update { it.copy(loading = it.loading + key, error = null) }
        scope.launch {
            try {
                newGuesses()
                val session = agps.session()
                state.update { it.copy(signedIn = session != null) }
                if (session != null) block(session)
            } catch (e: Exception) {
                rethrowIfCancelled(e)
                val say = when (e) {
                    is ZeppSignedOut -> "Zepp no longer accepts your sign-in. Sign in again under GPS assist."
                    is IOException -> "Couldn't reach Zepp's store. Check the phone's internet and try again."
                    else -> e.message ?: "Zepp's store didn't answer"
                }
                state.update { it.copy(error = say) }
            } finally { state.update { it.copy(loading = it.loading - key) } }
        }
    }

    private suspend fun answers(name: String, path: String, session: ZeppSession, again: Boolean, show: (String) -> Unit) {
        val kept = File(dir, "$country-" + name.replace('/', '-') + ".json").takeIf { !name.startsWith(SEARCH) }
        val old = kept?.takeIf { it.isFile }?.readText()?.also { runCatching { show(it) } }
        if (old != null && !again && System.currentTimeMillis() - kept.lastModified() < FRESH_MS) return
        val text = withoutUnbought(ZeppApi.market(session, path, asked))
        show(text)
        kept?.writeText(text)
    }

    /** [text] without the file addresses of faces that are sold and not bought, so they are never kept on the phone. */
    private fun withoutUnbought(text: String): String {
        fun clean(o: Any?) { when (o) {
            is JSONObject -> { if (o.has("download_url") && !owned(o)) o.remove("download_url"); o.keys().forEach { clean(o.opt(it)) } }
            is JSONArray -> for (i in 0 until o.length()) clean(o.opt(i))
        } }
        return JSONObject(text).also { clean(it) }.toString()
    }

    private fun showShelves(text: String) {
        val found = JSONObject(text).optJSONArray("categories").optObjects().mapNotNull { c ->
            val name = c.optString("category")
            // Zepp's own trying-out shelves, with a face or two in each.
            if (name.isBlank() || name in listOf("Test", "digtial", "Simplicity")) null else StoreShelf("category/${c.optInt("category_id")}", CATEGORY[name] ?: name.replaceFirstChar { it.uppercase() })
        }
        if (found.isNotEmpty()) state.update { it.copy(shelves = FIXED + found, total = JSONObject(text).optInt("total")) }
    }

    private fun path(key: String, page: Int) = when {
        key == ALL -> "$DEVICE/ranking/total?page=$page&per_page=100"
        key == WEEK -> "$DEVICE/ranking/week?page=$page&per_page=100"
        key == NEW -> HOME
        key == YOURS -> "$DEVICE/purchased-apps?page=$page&per_page=100"
        key == LIKED -> "$DEVICE/favorites?page=$page&per_page=100"
        // A search gives ten at a time however many are asked for.
        key.startsWith(SEARCH) -> "$DEVICE/search?keyword=${URLEncoder.encode(key.removePrefix(SEARCH), "UTF-8")}&page=$page&per_page=10"
        else -> "$DEVICE/category-apps/${key.substringAfter('/')}?page=$page&per_page=100"
    }

    private fun owned(o: JSONObject) = o.optBoolean("is_purchased") || o.optBoolean("is_free", true) && o.optDouble("price", 0.0) == 0.0

    private fun parse(text: String, home: Boolean): List<StoreFace> =
        JSONObject(text).optJSONArray(if (home) "new" else "data").optObjects().mapNotNull { o ->
            val id = o.optJSONObject("metas")?.optLong("builtin_id") ?: 0
            val owned = owned(o)
            val file = if (owned) o.optString("download_url") else ""; val picture = o.optString("image")
            if (id <= 0 || owned && !file.startsWith("https://") || !picture.startsWith("https://")) null
            else StoreFace(id, o.optString("name").trim().ifBlank { "Face $id" }, picture, file, o.optInt("size"),
                o.text("description"), o.optJSONObject("publisher")?.text("name"), if (owned) null else price(o.optDouble("price", 0.0), o.optString("currency_code")))
        }.distinctBy { it.id }

    private fun price(amount: Double, currency: String): String {
        val sign = runCatching { Currency.getInstance(currency).getSymbol(Locale("en", country)) }.getOrDefault(currency)
        return sign + if (amount % 1.0 == 0.0) "%,d".format(amount.toLong()) else "%,.2f".format(amount)
    }

    /** What the store knows of the faces [ids] on the watch; ones it no longer has are left out. Empty when signed out. */
    suspend fun official(ids: List<Long>): Map<Long, OfficialFace> {
        val session = agps.session() ?: return emptyMap()
        if (ids.isEmpty()) return emptyMap()
        return JSONArray(ZeppApi.market(session, "$DEVICE/builtin?builtin_ids=${ids.joinToString(",")}", asked)).optObjects().mapNotNull { o ->
            val picture = o.optString("image")
            if (!picture.startsWith("https://")) null
            // The watch's own ones are named in Chinese after its code name ("Lisbon 内置 2"): not a name to show.
            else OfficialFace(o.optLong("builtin_id"), o.optString("name").let { if (o.optBoolean("official_builtin")) "" else it.trim() }, picture, o.optBoolean("official_builtin"))
        }.associateBy { it.id }
    }

    /** The file of [face], checked to be the face it says it is. */
    suspend fun file(face: StoreFace): ByteArray {
        check(face.free) { "${face.name} is sold in Zepp. Buy it there first." }
        // One known only from the guesses has no address yet: the store is asked for it by name.
        val address = face.file.ifEmpty { found(face)?.takeIf { it.free }?.file ?: error("Zepp's store no longer gives ${face.name} for free") }
        val it = ZeppApi.file(address)
        check(WatchFaceFile.problem(it) == null && WatchFaceFile.faceId(it) == face.id) {
            "Zepp's store sent a file that isn't ${face.name}"
        }
        return it
    }

    private suspend fun found(face: StoreFace): StoreFace? {
        val session = agps.session() ?: error("Sign in to Zepp first, under GPS assist.")
        return parse(ZeppApi.market(session, path(SEARCH + face.name, 1), asked), false).firstOrNull { it.id == face.id }
    }

    companion object {
        const val GUESSES = "face-guesses.json"
        /** Every category together, sold faces too; [ALL] and [WEEK] rank only free ones. */
        const val EVERY = "every"
        const val ALL = "all"; const val WEEK = "week"; const val NEW = "new"; 
        /** The account's own, together the store's Pinned: what it got from the store, and what it marked with a heart in Zepp. */
        const val YOURS = "yours"; const val LIKED = "liked"
        val FIXED = listOf(StoreShelf(ALL, "Popular"), StoreShelf(EVERY, "Everything"), StoreShelf(NEW, "New"), StoreShelf(WEEK, "This week"))
        private const val SEARCH = "search/"
        private const val LIKES_KEY = "face_store_liked"
        const val SCORES_KEY = "face_store_scores"
        private const val DEVICE = "market/devices/209/watch"
        private const val HOME = "$DEVICE/homepage?list_new_ids="
        private const val FRESH_MS = 12 * 3600_000L
        /** Zepp's category names, translated from Chinese by a machine, in plainer words. */
        private val CATEGORY = mapOf("Photo Watch Face" to "Photo", "Realism" to "Realistic", "Sense of science" to "Sci-fi", "Mechanical punk" to "Mechanical",
            "Online watch face" to "Zepp's own", "Digital dashboard" to "Digital", "Traditional classic" to "Classic", "Art creativity" to "Art",
            "Simple and modern" to "Simple", "Trend Pioneer" to "Trendy", "interest" to "Fun", "Feature" to "Featured", "Sports Health" to "Sport", "Multi data" to "Lots of data")
        private fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key).trim().ifBlank { null }
    }
}
