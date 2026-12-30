package `in`.home.tvremote

import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** A TV this phone is paired with. The key is the TV's own and never changes; its address and name can. */
data class SavedTv(val key: String, val name: String, val address: String, /** Its name was chosen on this phone. */ val named: Boolean = false, /** Which of this phone's own keys it knows. */ val knows: String = OWN_NAME) {
    companion object {
        /** A key every phone gave the same name, so a TV kept only the last phone it was paired with. TVs paired then still use it. */
        const val SHARED_NAME = "tv"
        /** The key with a name of its own, used for pairing now. */
        const val OWN_NAME = "phone"
    }
}

/** Every TV this phone is paired with. The first is the one in use, or used last. */
class SavedTvs(private val saved: SharedPreferences) {
    init {
        // Earlier versions kept a single TV.
        val key = saved.getString("tvKey", "").orEmpty()
        if (key.isNotEmpty() && !saved.contains("tvs")) write(listOf(SavedTv(key, "", saved.getString("address", "").orEmpty(), knows = SavedTv.SHARED_NAME)))
        if (saved.contains("tvKey")) saved.edit { remove("tvKey"); remove("address") }
    }

    @get:Synchronized val all: List<SavedTv> get() = JSONArray(saved.getString("tvs", "[]")).let { list ->
        (0 until list.length()).map(list::getJSONObject).map { SavedTv(it.getString("key"), it.getString("name"), it.getString("address"), it.optBoolean("named"), it.optString("knows", SavedTv.SHARED_NAME)) }
    }

    /** Puts this TV first, adding it if it's new. An empty name or address leaves the one it had. */
    @Synchronized fun use(key: String, name: String = "", address: String = "") {
        val before = all
        val old = before.find { it.key == key }
        write(listOf(SavedTv(key, if (name.isEmpty() || old?.named == true) old?.name.orEmpty() else name, address.ifEmpty { old?.address.orEmpty() }, old?.named == true, old?.knows ?: SavedTv.OWN_NAME)) + before.filter { it.key != key })
    }

    /** This phone has just paired with it, using its own name. */
    @Synchronized fun paired(key: String) = write(all.map { if (it.key == key) it.copy(knows = SavedTv.OWN_NAME) else it })

    @Synchronized fun rename(key: String, name: String) = write(all.map { if (it.key == key) it.copy(name = name, named = name.isNotEmpty()) else it })

    private fun write(tvs: List<SavedTv>) = saved.edit {
        putString("tvs", JSONArray(tvs.map { JSONObject().put("key", it.key).put("name", it.name).put("address", it.address).put("named", it.named).put("knows", it.knows) }).toString())
    }
}

fun interface Connect<T> { @Throws(Exception::class) fun to(tv: SavedTv): T }

/**
 * Tries all these TVs at once, as only those in this home will answer. If several do, the first in the list wins,
 * even if it answers up to [grace] milliseconds later. If none does, the first one's problem is thrown.
 */
@Throws(Exception::class)
fun <T : Any> connectToOne(tvs: List<SavedTv>, connect: Connect<T>, discard: (T) -> Unit, grace: Long = 1500): T {
    val answers = LinkedBlockingQueue<Pair<SavedTv, Result<T>>>()
    var over = false
    val lock = Any()
    for (tv in tvs) thread(isDaemon = true, name = "tv-connect") {
        val answer = try { Result.success(connect.to(tv)) } catch (e: Exception) { Result.failure(e) }
        val late = synchronized(lock) { if (!over) answers.add(tv to answer); over }
        if (late) answer.getOrNull()?.let(discard)
    }
    var other: T? = null
    var problem: Throwable = IOException("no TV answered")
    try {
        var until = System.nanoTime() + 20_000_000_000
        repeat(tvs.size) {
            val (tv, answer) = answers.poll(until - System.nanoTime(), TimeUnit.NANOSECONDS) ?: return@repeat
            val linked = answer.getOrNull()
            when {
                linked == null -> if (tv == tvs[0]) problem = answer.exceptionOrNull()!!
                tv == tvs[0] -> { other?.let(discard); other = null; return linked }
                other == null -> { other = linked; until = minOf(until, System.nanoTime() + grace * 1_000_000) }
                else -> discard(linked)
            }
        }
        return other.also { other = null } ?: throw problem
    } finally {
        synchronized(lock) { over = true }
        other?.let(discard)
        generateSequence { answers.poll() }.forEach { (_, answer) -> answer.getOrNull()?.let(discard) }
    }
}
