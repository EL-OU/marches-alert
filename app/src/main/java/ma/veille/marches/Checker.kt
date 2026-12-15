package ma.veille.marches

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.net.CookieHandler
import java.net.CookieManager
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Calendar
import java.util.concurrent.TimeUnit

object Checker {
    const val BASE = "https://www.marchespublics.gov.ma/"
    private val SOURCES = listOf(
        "AO" to BASE + "index.php?page=entreprise.EntrepriseAdvancedSearch&AllCons",
        "BC" to BASE + "bdc/entreprise/consultation/",
    )
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
    private val HREF = Regex("<a\\b[^>]*href\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val DETAIL = Regex("refConsultation=|EntrepriseDetail|/bdc/.*(consultation|show|detail).*\\d", RegexOption.IGNORE_CASE)
    private val REF = Regex("refConsultation=(\\d+)", RegexOption.IGNORE_CASE)
    private val DATE = Regex("(\\d{1,2})/(\\d{1,2})/(\\d{4})(?:\\D{0,6}(\\d{1,2})[:h](\\d{2}))?")
    const val DAY = 24 * 3600 * 1000L

    data class Raw(val type: String, val id: String, val text: String, val link: String, val deadline: Long)

    /** One full check. Returns the number of new matches. */
    @Synchronized
    fun run(ctx: Context, manual: Boolean): Int {
        val s = Strings.of(Prefs.lang(ctx))
        val kws = Prefs.keywords(ctx); val exc = Prefs.exclude(ctx)
        val first = !Prefs.firstDone(ctx)
        val now = System.currentTimeMillis()
        if (CookieHandler.getDefault() == null) CookieHandler.setDefault(CookieManager())

        val map = LinkedHashMap<String, Cons>()
        Store.load(ctx).forEach { map[it.uid] = it }
        val newHits = ArrayList<Cons>()
        var total = 0
        val err = StringBuilder()

        for ((type, url) in SOURCES) {
            try {
                val raws = extract(fetch(url), type)
                total += raws.size
                for (r in raws) {
                    val uid = "$type:${r.id}"
                    val matched = Match.matches(r.text, kws, exc)
                    val old = map[uid]
                    if (old != null) {
                        map[uid] = old.copy(text = r.text, link = r.link, lastSeen = now, matched = matched,
                            deadline = if (r.deadline > 0) r.deadline else old.deadline)
                    } else {
                        val c = Cons(uid, type, r.text, r.link, if (first) 0L else now, now, matched, r.deadline, false, false)
                        map[uid] = c
                        if (matched && !first) newHits.add(c)
                    }
                }
            } catch (e: Exception) {
                err.append(type).append(": ").append(e.javaClass.simpleName).append(' ').append(e.message ?: "").append('\n')
            }
        }

        // Notifications for new publications
        if (first && total > 0) {
            val m = map.values.count { it.matched }
            notify(ctx, 1, s.notifStartTitle, s.notifStartBody(total, m), BASE)
        } else {
            val wanted = newHits.filter { (it.type == "AO" && Prefs.notifyAo(ctx)) || (it.type == "BC" && Prefs.notifyBc(ctx)) }
            wanted.take(15).forEach { notify(ctx, it.uid.hashCode(), s.notifNew(s.typeName(it.type)), it.text, it.link) }
            if (wanted.size > 15) notify(ctx, 2, s.appName, s.more(wanted.size - 15), BASE)
        }

        // Deadline reminders for favorites
        val remind = Prefs.remindDays(ctx) * DAY
        for (c in map.values.toList()) {
            if (c.fav && !c.reminded && c.deadline > now && c.deadline - now <= remind) {
                val days = ((c.deadline - now) / DAY).toInt()
                notify(ctx, ("r" + c.uid).hashCode(), s.notifRemindTitle, s.notifRemindBody(days, c.text), c.link)
                map[c.uid] = c.copy(reminded = true)
            }
        }

        if (total == 0 && err.isNotEmpty() && manual) notify(ctx, 3, s.portalDown, err.toString(), BASE)

        // Prune: drop non-favorites not seen on the portal for 14 days, keep at most 4000
        val kept = map.values.filter { it.fav || it.lastSeen > now - 14 * DAY }
            .sortedByDescending { it.lastSeen }.take(4000)
        Store.save(ctx, kept)
        Prefs.p(ctx).edit()
            .putBoolean("firstDone", if (first) total > 0 else true)
            .putLong("lastCheck", now).putInt("lastTotal", total)
            .putString("lastError", err.toString().trim()).apply()
        return newHits.size
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30000; readTimeout = 90000
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Accept-Language", "fr-FR,fr;q=0.9,ar;q=0.8")
            instanceFollowRedirects = true
        }

    private fun read(c: HttpURLConnection): String {
        val code = c.responseCode
        if (code >= 400) throw Exception("HTTP $code")
        return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
    }

    private fun attr(tag: String, name: String): String? =
        Regex("\\b$name\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)

    private fun unescape(s: String) = s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#039;", "'")
        .replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")

    private fun stripTags(s: String) = unescape(
        s.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ").replace(Regex("<[^>]+>"), " ")
    ).replace(Regex("\\s+"), " ").trim()

    /** GET the page; on ATEXO/PRADO lists, post back to show the largest page size. */
    private fun fetch(url: String): String {
        var html = read(open(url))
        try {
            val sel = Regex("<select[^>]*name=\"([^\"]*[Pp]age[Ss]ize[^\"]*)\"[^>]*>(.*?)</select>", RegexOption.DOT_MATCHES_ALL).find(html)
            val form = Regex("<form[^>]*action=\"([^\"]*)\"", RegexOption.IGNORE_CASE).find(html)
            if (sel != null && form != null) {
                val best = Regex("value=\"(\\d+)\"").findAll(sel.groupValues[2]).map { it.groupValues[1].toInt() }.maxOrNull() ?: 0
                if (best > 0) {
                    val data = LinkedHashMap<String, String>()
                    Regex("<input[^>]*>", RegexOption.IGNORE_CASE).findAll(html).forEach { m ->
                        val tag = m.value
                        val name = attr(tag, "name") ?: return@forEach
                        val type = attr(tag, "type")?.lowercase()
                        if (type == null || type == "hidden" || type == "text") data[name] = unescape(attr(tag, "value") ?: "")
                    }
                    val selName = sel.groupValues[1]
                    data[selName] = best.toString()
                    data["PRADO_POSTBACK_TARGET"] = selName
                    data["PRADO_POSTBACK_PARAMETER"] = ""
                    val body = data.entries.joinToString("&") { URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8") }
                    val c = open(URL(URL(url), unescape(form.groupValues[1])).toString())
                    c.requestMethod = "POST"; c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    c.outputStream.use { it.write(body.toByteArray()) }
                    val big = read(c)
                    if (big.length > html.length / 2) html = big
                }
            }
        } catch (_: Exception) { }
        return html
    }

    /** The latest date found in the row is taken as the date limite. */
    private fun deadlineOf(text: String): Long {
        var best = 0L
        for (m in DATE.findAll(text)) {
            val (d, mo, y) = Triple(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
            if (mo !in 1..12 || d !in 1..31 || y < 2000) continue
            val cal = Calendar.getInstance().apply {
                clear()
                set(y, mo - 1, d, m.groupValues[4].toIntOrNull() ?: 23, m.groupValues[5].toIntOrNull() ?: 59)
            }
            if (cal.timeInMillis > best) best = cal.timeInMillis
        }
        return best
    }

    private fun extract(html: String, type: String): List<Raw> {
        val out = ArrayList<Raw>()
        val done = HashSet<String>()
        val lower = html.lowercase()
        for (m in HREF.findAll(html)) {
            val href = unescape(m.groupValues[1])
            if (!DETAIL.containsMatchIn(href)) continue
            val link = URL(URL(BASE), href).toString()
            val id = REF.find(href)?.groupValues?.get(1) ?: Integer.toHexString(link.hashCode())
            if (!done.add(id)) continue
            val pos = m.range.first
            val start = lower.lastIndexOf("<tr", pos)
            val end = lower.indexOf("</tr>", pos)
            val chunk = if (start >= 0 && end > pos && pos - start < 8000) html.substring(start, end)
            else html.substring(maxOf(0, pos - 1500), minOf(html.length, pos + 800))
            val text = stripTags(chunk).let { if (it.length > 600) it.take(600) + "…" else it }
            out.add(Raw(type, id, text, link, deadlineOf(text)))
        }
        return out
    }

    fun notify(ctx: Context, id: Int, title: String, text: String, link: String) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("marches", "Veille Marchés", NotificationManager.IMPORTANCE_HIGH))
        val pi = PendingIntent.getActivity(ctx, id, Intent(Intent.ACTION_VIEW, Uri.parse(link)),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, "marches")
            .setSmallIcon(R.drawable.ic_notif)
            .setColor(0xFF7B7FF6.toInt())
            .setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pi).setAutoCancel(true).build()
        try { nm.notify(id, n) } catch (_: SecurityException) { }
    }
}

class CheckWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        Checker.run(applicationContext, false)
        return Result.success()
    }
}

object Work {
    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<CheckWorker>(Prefs.interval(ctx).toLong(), TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("veille", ExistingPeriodicWorkPolicy.UPDATE, req)
    }
}
