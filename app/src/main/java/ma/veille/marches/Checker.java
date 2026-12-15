package ma.veille.marches;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.CookieHandler;
import java.net.CookieManager;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fetches marchespublics.gov.ma, finds new consultations matching keywords, notifies. */
public class Checker {
    public static final String BASE = "https://www.marchespublics.gov.ma/";
    static final String[][] SOURCES = {
        {"Appel d'offres", BASE + "index.php?page=entreprise.EntrepriseAdvancedSearch&AllCons"},
        {"Bon de commande", BASE + "bdc/entreprise/consultation/"},
    };
    static final String CHANNEL = "marches";
    static final String UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36";
    static final Pattern HREF = Pattern.compile("<a\\b[^>]*href\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    static final Pattern DETAIL = Pattern.compile("refConsultation=|EntrepriseDetail|/bdc/.*(consultation|show|detail).*\\d", Pattern.CASE_INSENSITIVE);
    static final Pattern REF = Pattern.compile("refConsultation=(\\d+)", Pattern.CASE_INSENSITIVE);

    public static class Item { String type, id, text, link; }

    public static SharedPreferences prefs(Context c) { return c.getSharedPreferences("veille", Context.MODE_PRIVATE); }

    /** Runs one check. Returns a status line. */
    public static synchronized String run(Context ctx, boolean manual) {
        SharedPreferences p = prefs(ctx);
        List<String> kws = lines(p.getString("keywords", ""));
        List<String> exc = lines(p.getString("exclude", ""));
        Set<String> seen = new HashSet<>(p.getStringSet("seen", new HashSet<>()));
        boolean first = !p.getBoolean("firstDone", false);
        if (CookieHandler.getDefault() == null) CookieHandler.setDefault(new CookieManager());

        int total = 0, errors = 0;
        List<Item> hits = new ArrayList<>();
        StringBuilder err = new StringBuilder();
        for (String[] s : SOURCES) {
            try {
                String html = fetch(s[1]);
                List<Item> items = extract(html, s[0]);
                total += items.size();
                for (Item it : items) {
                    String uid = it.type + ":" + it.id;
                    boolean ok = matches(it.text, kws, exc);
                    if (seen.contains(uid)) continue;
                    seen.add(uid);
                    if (ok) hits.add(it);
                }
            } catch (Exception e) {
                errors++;
                err.append(s[0]).append(": ").append(e.getClass().getSimpleName()).append(' ').append(e.getMessage()).append('\n');
            }
        }

        if (first && total > 0) {
            notify(ctx, 1, "Veille activée ✅", total + " consultations lues, " + hits.size()
                    + " correspondent à vos mots-clés. Vous serez notifié des nouvelles publications.", SOURCES[0][1]);
        } else {
            int n = 0;
            for (Item it : hits) {
                if (n++ >= 15) break;
                notify(ctx, (it.type + it.id).hashCode(), "🔔 Nouveau " + it.type, it.text, it.link);
            }
            if (hits.size() > 15) notify(ctx, 2, "🔔 Marchés publics", "+" + (hits.size() - 15) + " autres nouvelles consultations", SOURCES[0][1]);
        }
        if (total == 0 && errors > 0 && manual) notify(ctx, 3, "⚠️ Portail inaccessible", err.toString(), BASE);

        // Keep recent matches for the app screen
        StringBuilder recent = new StringBuilder();
        for (Item it : hits) recent.append("• [").append(it.type).append("] ").append(trim(it.text, 200)).append("\n\n");
        recent.append(p.getString("recent", ""));

        if (seen.size() > 6000) seen = new HashSet<>(new ArrayList<>(seen).subList(seen.size() - 6000, seen.size()));
        String time = new SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE).format(new Date());
        String status = time + " — " + total + " consultations lues, " + hits.size() + " nouvelles correspondances"
                + (errors > 0 ? "\nErreurs:\n" + err : "");
        p.edit().putStringSet("seen", seen).putBoolean("firstDone", first ? total > 0 : true)
                .putString("status", status).putString("recent", trim(recent.toString(), 6000)).apply();
        return status;
    }

    static List<String> lines(String s) {
        List<String> out = new ArrayList<>();
        for (String l : s.split("[\\n,;]")) if (!l.trim().isEmpty()) out.add(norm(l));
        return out;
    }

    static String norm(String s) {
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
    }

    static boolean matches(String text, List<String> kws, List<String> exc) {
        String t = norm(text);
        for (String e : exc) if (t.contains(e)) return false;
        if (kws.isEmpty()) return true;
        for (String k : kws) if (t.contains(k)) return true;
        return false;
    }

    static String trim(String s, int n) { return s.length() <= n ? s : s.substring(0, n) + "…"; }

    static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(30000);
        c.setReadTimeout(90000);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept-Language", "fr-FR,fr;q=0.9,ar;q=0.8");
        c.setInstanceFollowRedirects(true);
        return c;
    }

    static String read(HttpURLConnection c) throws Exception {
        int code = c.getResponseCode();
        if (code >= 400) throw new Exception("HTTP " + code);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) > 0) b.write(buf, 0, r);
            return b.toString("UTF-8");
        }
    }

    /** GET the page; if it is an ATEXO/PRADO list with a page-size selector, post back for the largest page. */
    static String fetch(String url) throws Exception {
        String html = read(open(url));
        try {
            Matcher sel = Pattern.compile("<select[^>]*name=\"([^\"]*[Pp]age[Ss]ize[^\"]*)\"[^>]*>(.*?)</select>", Pattern.DOTALL).matcher(html);
            Matcher form = Pattern.compile("<form[^>]*action=\"([^\"]*)\"", Pattern.CASE_INSENSITIVE).matcher(html);
            if (sel.find() && form.find()) {
                String selName = sel.group(1);
                int best = 0;
                Matcher opt = Pattern.compile("value=\"(\\d+)\"").matcher(sel.group(2));
                while (opt.find()) best = Math.max(best, Integer.parseInt(opt.group(1)));
                if (best > 0) {
                    Map<String, String> data = new LinkedHashMap<>();
                    Matcher inp = Pattern.compile("<input[^>]*>", Pattern.CASE_INSENSITIVE).matcher(html);
                    while (inp.find()) {
                        String tag = inp.group();
                        String type = attr(tag, "type");
                        String name = attr(tag, "name");
                        if (name == null) continue;
                        if (type == null || type.equalsIgnoreCase("hidden") || type.equalsIgnoreCase("text"))
                            data.put(name, unescape(attr(tag, "value") == null ? "" : attr(tag, "value")));
                    }
                    data.put(selName, String.valueOf(best));
                    data.put("PRADO_POSTBACK_TARGET", selName);
                    data.put("PRADO_POSTBACK_PARAMETER", "");
                    StringBuilder body = new StringBuilder();
                    for (Map.Entry<String, String> e : data.entrySet()) {
                        if (body.length() > 0) body.append('&');
                        body.append(URLEncoder.encode(e.getKey(), "UTF-8")).append('=').append(URLEncoder.encode(e.getValue(), "UTF-8"));
                    }
                    String action = new URL(new URL(url), unescape(form.group(1))).toString();
                    HttpURLConnection c = open(action);
                    c.setRequestMethod("POST");
                    c.setDoOutput(true);
                    c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                    try (OutputStream o = c.getOutputStream()) { o.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
                    String big = read(c);
                    if (big.length() > html.length() / 2) html = big;
                }
            }
        } catch (Exception ignored) { }
        return html;
    }

    static String attr(String tag, String name) {
        Matcher m = Pattern.compile("\\b" + name + "\\s*=\\s*[\"']([^\"']*)[\"']", Pattern.CASE_INSENSITIVE).matcher(tag);
        return m.find() ? m.group(1) : null;
    }

    static String unescape(String s) {
        return s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#039;", "'").replace("&#39;", "'")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ");
    }

    static String stripTags(String s) {
        s = s.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", " ").replaceAll("<[^>]+>", " ");
        return unescape(s).replaceAll("\\s+", " ").trim();
    }

    /** Finds detail links; text = enclosing table row (or nearby HTML). */
    static List<Item> extract(String html, String type) throws Exception {
        List<Item> out = new ArrayList<>();
        Set<String> done = new HashSet<>();
        Matcher m = HREF.matcher(html);
        String lower = html.toLowerCase(Locale.ROOT);
        while (m.find()) {
            String href = unescape(m.group(1));
            if (!DETAIL.matcher(href).find()) continue;
            String link = new URL(new URL(BASE), href).toString();
            Matcher r = REF.matcher(href);
            String id = r.find() ? r.group(1) : Integer.toHexString(link.hashCode());
            if (!done.add(id)) continue;
            int pos = m.start();
            int start = lower.lastIndexOf("<tr", pos);
            int end = lower.indexOf("</tr>", pos);
            String chunk;
            if (start >= 0 && end > pos && pos - start < 8000) chunk = html.substring(start, end);
            else chunk = html.substring(Math.max(0, pos - 1500), Math.min(html.length(), pos + 800));
            Item it = new Item();
            it.type = type; it.id = id; it.link = link;
            it.text = trim(stripTags(chunk), 600);
            out.add(it);
        }
        return out;
    }

    static void notify(Context ctx, int id, String title, String text, String link) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Nouvelles consultations", NotificationManager.IMPORTANCE_HIGH));
            b = new Notification.Builder(ctx, CHANNEL);
        } else {
            b = new Notification.Builder(ctx).setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL);
        }
        Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(link));
        PendingIntent pi = PendingIntent.getActivity(ctx, id, view, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        b.setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title).setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text)).setContentIntent(pi).setAutoCancel(true);
        nm.notify(id, b.build());
    }
}
