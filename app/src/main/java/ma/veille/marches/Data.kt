package ma.veille.marches

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.util.Locale

/** One consultation (appel d'offres or bon de commande). */
data class Cons(
    val uid: String,
    val type: String,          // "AO" or "BC"
    val text: String,
    val link: String,
    val firstSeen: Long,       // 0 = was already published when the watch started
    val lastSeen: Long,
    val matched: Boolean,
    val deadline: Long,        // 0 = unknown
    val fav: Boolean,
    val reminded: Boolean,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("uid", uid).put("type", type).put("text", text).put("link", link)
        .put("firstSeen", firstSeen).put("lastSeen", lastSeen).put("matched", matched)
        .put("deadline", deadline).put("fav", fav).put("reminded", reminded)

    companion object {
        fun fromJson(o: JSONObject) = Cons(
            o.optString("uid"), o.optString("type", "AO"), o.optString("text"), o.optString("link"),
            o.optLong("firstSeen"), o.optLong("lastSeen"), o.optBoolean("matched"),
            o.optLong("deadline"), o.optBoolean("fav"), o.optBoolean("reminded"),
        )
    }
}

object Store {
    private fun file(c: Context) = File(c.filesDir, "consultations.json")

    @Synchronized
    fun load(c: Context): List<Cons> = try {
        val arr = JSONArray(file(c).readText())
        List(arr.length()) { Cons.fromJson(arr.getJSONObject(it)) }
    } catch (e: Exception) { emptyList() }

    @Synchronized
    fun save(c: Context, items: List<Cons>) {
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        val tmp = File(c.filesDir, "consultations.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(file(c))
    }

    @Synchronized
    fun toggleFav(c: Context, uid: String) {
        save(c, load(c).map { if (it.uid == uid) it.copy(fav = !it.fav, reminded = false) else it })
    }

    /** Recompute matches after the keywords change. */
    @Synchronized
    fun rematch(c: Context) {
        val kws = Prefs.keywords(c); val exc = Prefs.exclude(c)
        save(c, load(c).map { it.copy(matched = Match.matches(it.text, kws, exc)) })
    }
}

object Match {
    fun norm(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
            .replace(Regex("\\s+"), " ").trim().lowercase(Locale.ROOT)

    fun matches(text: String, kws: List<String>, exc: List<String>): Boolean {
        val t = norm(text)
        if (exc.any { it.isNotBlank() && t.contains(norm(it)) }) return false
        if (kws.isEmpty()) return true
        return kws.any { t.contains(norm(it)) }
    }
}

object Prefs {
    fun p(c: Context): SharedPreferences = c.getSharedPreferences("veille", Context.MODE_PRIVATE)
    private fun lines(s: String) = s.split('\n', ',', ';').map { it.trim() }.filter { it.isNotEmpty() }

    fun keywordsRaw(c: Context) = p(c).getString("keywords", "") ?: ""
    fun excludeRaw(c: Context) = p(c).getString("exclude", "") ?: ""
    fun keywords(c: Context) = lines(keywordsRaw(c))
    fun exclude(c: Context) = lines(excludeRaw(c))
    fun interval(c: Context) = p(c).getInt("interval", 30)
    fun notifyAo(c: Context) = p(c).getBoolean("notifyAo", true)
    fun notifyBc(c: Context) = p(c).getBoolean("notifyBc", true)
    fun remindDays(c: Context) = p(c).getInt("remindDays", 2)
    fun lang(c: Context) = p(c).getString("lang", "fr") ?: "fr"
    fun active(c: Context) = p(c).getBoolean("active", false)
    fun firstDone(c: Context) = p(c).getBoolean("firstDone", false)
    fun lastCheck(c: Context) = p(c).getLong("lastCheck", 0L)
    fun lastTotal(c: Context) = p(c).getInt("lastTotal", -1)
    fun lastError(c: Context) = p(c).getString("lastError", "") ?: ""
}
