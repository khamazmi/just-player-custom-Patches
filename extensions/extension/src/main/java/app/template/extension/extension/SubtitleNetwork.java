package app.template.extension.extension;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Online subtitle providers for the Morphe Just Player extension.
 *
 * This is an independently written adapter for the public provider APIs used by
 * Just Player Pro. Provider endpoints and response fields follow the documented
 * API shapes and the publicly available Pro implementation.
 */
final class SubtitleNetwork {

    static final String PREFS = "morphe_subtitles";
    static final String TMDB_KEY = "api_tmdb";
    static final String OPENSUBTITLES_KEY = "api_opensubtitles";
    static final String OPENSUBTITLES_USER = "api_opensubtitles_user";
    static final String OPENSUBTITLES_PASSWORD = "api_opensubtitles_password";
    static final String SUBDL_KEY = "api_subdl";
    static final String WYZIE_KEY = "api_wyzie";
    static final String ADDONS = "stremio_addons";

    private static final int CONNECT_TIMEOUT_MS = 12000;
    private static final int READ_TIMEOUT_MS = 20000;
    private static final int MAX_JSON_BYTES = 4 * 1024 * 1024;
    private static final int MAX_SUBTITLE_BYTES = 12 * 1024 * 1024;

    private SubtitleNetwork() {
    }

    static final class Identity {
        String title;
        String year;
        boolean series;
        Integer season;
        Integer episode;
        int tmdbId;
        String imdbId;
        String parentImdbId;
    }

    static final class Result {
        String provider;
        String release;
        String language;
        String url;
        String fileId;
        String extension = "srt";
        int downloads;
        boolean hearingImpaired;
        boolean trusted;

        String label() {
            StringBuilder b = new StringBuilder();
            b.append(release == null || release.trim().isEmpty() ? "Subtitle" : release.trim());
            b.append("\n").append(provider).append("  ·  ")
                    .append(language == null || language.isEmpty() ? "Unknown" : language.toUpperCase(Locale.ROOT));
            if (hearingImpaired) b.append("  ·  SDH");
            if (downloads > 0) b.append("  ·  ").append(downloads).append(" downloads");
            return b.toString();
        }
    }

    static Identity identify(Context context, String filename, String searchTitle,
                             String language) throws Exception {
        Identity id = parseFilename(filename);
        if (searchTitle != null && !searchTitle.trim().isEmpty()) {
            id.title = searchTitle.trim();
        }

        SharedPreferences prefs = prefs(context);
        String tmdbKey = value(prefs, TMDB_KEY);
        if (tmdbKey == null || id.title == null || id.title.trim().isEmpty()) {
            return id;
        }

        String kind = id.series ? "tv" : "movie";
        JSONObject search = getJson("https://api.themoviedb.org/3/search/" + kind
                + "?api_key=" + enc(tmdbKey)
                + "&query=" + enc(id.title)
                + (id.year != null && !id.series ? "&year=" + enc(id.year) : ""), null);
        JSONArray results = search == null ? null : search.optJSONArray("results");

        // If the filename's SxxExx parser guessed the wrong type, try the other TMDB index.
        if ((results == null || results.length() == 0) && !id.series) {
            JSONObject tvSearch = getJson("https://api.themoviedb.org/3/search/tv?api_key="
                    + enc(tmdbKey) + "&query=" + enc(id.title), null);
            JSONArray tvResults = tvSearch == null ? null : tvSearch.optJSONArray("results");
            if (tvResults != null && tvResults.length() > 0) {
                id.series = true;
                results = tvResults;
                kind = "tv";
            }
        }

        if (results == null || results.length() == 0) return id;

        JSONObject top = results.optJSONObject(0);
        if (top == null) return id;

        id.tmdbId = top.optInt("id", 0);
        String resolvedTitle = top.optString(id.series ? "name" : "title", "");
        if (!resolvedTitle.isEmpty()) id.title = resolvedTitle;
        String date = top.optString(id.series ? "first_air_date" : "release_date", "");
        if (date.length() >= 4) id.year = date.substring(0, 4);

        if (id.tmdbId > 0) {
            JSONObject external = getJson("https://api.themoviedb.org/3/" + kind + "/"
                    + id.tmdbId + "/external_ids?api_key=" + enc(tmdbKey), null);
            if (external != null) {
                String imdb = external.optString("imdb_id", "");
                if (!imdb.isEmpty() && !"null".equals(imdb)) {
                    if (id.series) id.parentImdbId = imdb;
                    else id.imdbId = imdb;
                }
            }
        }
        return id;
    }

    static List<Result> search(Context context, Identity id, String language) throws Exception {
        List<Result> all = new ArrayList<>();
        SharedPreferences prefs = prefs(context);

        String osKey = value(prefs, OPENSUBTITLES_KEY);
        if (osKey != null) {
            try { all.addAll(searchOpenSubtitles(context, id, language, osKey)); }
            catch (Exception e) { android.util.Log.w("MorpheSubtitles", "OpenSubtitles search failed", e); }
        }

        String subdlKey = value(prefs, SUBDL_KEY);
        if (subdlKey != null) {
            try { all.addAll(searchSubDL(id, language, subdlKey)); }
            catch (Exception e) { android.util.Log.w("MorpheSubtitles", "SubDL search failed", e); }
        }

        String wyzieKey = value(prefs, WYZIE_KEY);
        if (wyzieKey != null) {
            try { all.addAll(searchWyzie(id, language, wyzieKey)); }
            catch (Exception e) { android.util.Log.w("MorpheSubtitles", "Wyzie search failed", e); }
        }

        try { all.addAll(searchAddons(prefs, id)); }
        catch (Exception e) { android.util.Log.w("MorpheSubtitles", "Stremio addon search failed", e); }

        final String wanted = baseLanguage(language == null ? "en" : language);
        Collections.sort(all, new Comparator<Result>() {
            @Override public int compare(Result a, Result b) {
                boolean am = wanted.equals(baseLanguage(a.language));
                boolean bm = wanted.equals(baseLanguage(b.language));
                if (am != bm) return am ? -1 : 1;
                if (a.trusted != b.trusted) return a.trusted ? -1 : 1;
                return b.downloads - a.downloads;
            }
        });
        return all;
    }

    private static List<Result> searchOpenSubtitles(Context context, Identity id,
                                                     String language, String key) throws Exception {
        List<Result> out = new ArrayList<>();
        String lang = language == null || language.trim().isEmpty() ? "en" : language.trim();
        List<String> attempts = new ArrayList<>();
        if (!id.series) {
            if (id.imdbId != null) attempts.add("imdb_id=" + enc(stripTt(id.imdbId)) + "&languages=" + enc(lang));
            if (id.tmdbId > 0) attempts.add("tmdb_id=" + id.tmdbId + "&languages=" + enc(lang));
            attempts.add("query=" + enc(id.title) + "&languages=" + enc(lang) + "&type=movie"
                    + (id.year == null ? "" : "&year=" + enc(id.year)));
        } else {
            String parent = id.parentImdbId;
            if (parent != null && id.season != null && id.episode != null) {
                attempts.add("parent_imdb_id=" + enc(stripTt(parent))
                        + "&season_number=" + id.season + "&episode_number=" + id.episode
                        + "&languages=" + enc(lang));
            }
            if (id.tmdbId > 0 && id.season != null && id.episode != null) {
                attempts.add("parent_tmdb_id=" + id.tmdbId + "&season_number=" + id.season
                        + "&episode_number=" + id.episode + "&languages=" + enc(lang));
            }
            attempts.add("query=" + enc(id.title) + "&languages=" + enc(lang) + "&type=episode"
                    + (id.season == null ? "" : "&season_number=" + id.season)
                    + (id.episode == null ? "" : "&episode_number=" + id.episode));
        }

        for (String params : attempts) {
            JSONObject json = getJson("https://api.opensubtitles.com/api/v1/subtitles?" + params,
                    headers("Api-Key", key, "User-Agent", "JustPlayerMorphe/1.0"));
            JSONArray data = json == null ? null : json.optJSONArray("data");
            if (data == null) continue;
            for (int i = 0; i < data.length(); i++) {
                JSONObject row = data.optJSONObject(i);
                JSONObject attrs = row == null ? null : row.optJSONObject("attributes");
                if (attrs == null) continue;
                JSONArray files = attrs.optJSONArray("files");
                if (files == null || files.length() == 0) continue;
                JSONObject file = files.optJSONObject(0);
                if (file == null) continue;
                String fileId = file.optString("file_id", "");
                if (fileId.isEmpty() || "0".equals(fileId)) continue;
                Result result = new Result();
                result.provider = "OpenSubtitles";
                result.release = attrs.optString("release", "");
                result.language = attrs.optString("language", lang);
                result.fileId = fileId;
                result.extension = "srt";
                result.hearingImpaired = attrs.optBoolean("hearing_impaired", false);
                result.trusted = attrs.optBoolean("from_trusted", false);
                result.downloads = attrs.optInt("download_count", 0);
                out.add(result);
            }
            if (!out.isEmpty()) break;
        }
        return out;
    }

    private static List<Result> searchSubDL(Identity id, String language, String key) throws Exception {
        String lang = language == null ? "EN" : language.toUpperCase(Locale.ROOT);
        String base = "https://api.subdl.com/api/v1/subtitles?api_key=" + enc(key)
                + "&languages=" + enc(lang) + "&subs_per_page=30";
        List<String> attempts = new ArrayList<>();

        if (id.tmdbId > 0) {
            String byTmdb = base + "&tmdb_id=" + id.tmdbId
                    + "&type=" + (id.series ? "tv" : "movie");
            if (id.series && id.season != null) byTmdb += "&season_number=" + id.season;
            if (id.series && id.episode != null) byTmdb += "&episode_number=" + id.episode;
            if (!id.series && id.year != null) byTmdb += "&year=" + enc(id.year);
            attempts.add(byTmdb);
        }

        String imdb = id.series ? id.parentImdbId : id.imdbId;
        if (imdb != null) {
            String byImdb = base + "&imdb_id=" + enc(withTt(imdb))
                    + "&type=" + (id.series ? "tv" : "movie");
            if (id.series && id.season != null) byImdb += "&season_number=" + id.season;
            if (id.series && id.episode != null) byImdb += "&episode_number=" + id.episode;
            if (!id.series && id.year != null) byImdb += "&year=" + enc(id.year);
            attempts.add(byImdb);
        }

        attempts.add(base + "&film_name=" + enc(id.title));

        for (String url : attempts) {
            JSONObject json = getJson(url, null);
            JSONArray rows = json == null ? null : json.optJSONArray("subtitles");
            if (rows == null || rows.length() == 0) continue;

            List<Result> out = new ArrayList<>();
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null) continue;
                String link = row.optString("url", "");
                if (link.isEmpty()) continue;
                if (link.startsWith("/")) link = "https://dl.subdl.com" + link;
                Result result = new Result();
                result.provider = "SubDL";
                result.release = row.optString("release_name", row.optString("name", ""));
                result.language = row.optString("lang", language == null ? "en" : language);
                result.url = link;
                result.extension = link.toLowerCase(Locale.ROOT).endsWith(".zip") ? "zip" : extensionFrom(link);
                result.hearingImpaired = row.optBoolean("hi", false);
                out.add(result);
            }
            if (!out.isEmpty()) return out;
        }
        return new ArrayList<>();
    }

    private static List<Result> searchWyzie(Identity id, String language, String key) throws Exception {
        List<Result> out = new ArrayList<>();
        String imdb = id.series ? id.parentImdbId : id.imdbId;
        if (imdb == null) return out;
        String lang = language == null ? "en" : baseLanguage(language);
        String url = "https://sub.wyzie.io/search?id=" + enc(withTt(imdb))
                + "&language=" + enc(lang) + "&format=srt&key=" + enc(key);
        if (id.series && id.season != null) url += "&season=" + id.season;
        if (id.series && id.episode != null) url += "&episode=" + id.episode;
        JSONArray rows = getJsonArray(url, null);
        if (rows == null) return out;
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            String link = row.optString("url", "");
            if (link.isEmpty()) continue;
            Result result = new Result();
            result.provider = "Wyzie";
            result.release = row.optString("release", row.optString("media", ""));
            result.language = row.optString("language", lang);
            result.url = link;
            result.extension = row.optString("format", "srt");
            result.hearingImpaired = row.optBoolean("isHearingImpaired", false);
            out.add(result);
        }
        return out;
    }

    private static List<Result> searchAddons(SharedPreferences prefs, Identity id) throws Exception {
        List<Result> out = new ArrayList<>();
        String imdb = id.series ? id.parentImdbId : id.imdbId;
        if (imdb == null || !imdb.matches("(?i)tt\\d{5,12}")) return out;
        String addonText = value(prefs, ADDONS);
        if (addonText == null) addonText = "https://opensubtitles-v3.strem.io";
        String path;
        if (!id.series) path = "/subtitles/movie/" + imdb + ".json";
        else {
            if (id.season == null || id.episode == null) return out;
            path = "/subtitles/series/" + imdb + ":" + id.season + ":" + id.episode + ".json";
        }

        String[] lines = addonText.split("[\\r\\n]+|,");
        int count = 0;
        for (String line : lines) {
            if (count++ >= 5) break;
            String base = normalizeAddon(line);
            if (base == null) continue;
            JSONObject json = getJson(base + path, null);
            JSONArray rows = json == null ? null : json.optJSONArray("subtitles");
            if (rows == null) continue;
            String addonName = Uri.parse(base).getHost();
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null) continue;
                String link = first(row, "url");
                if (link == null || !(link.startsWith("http://") || link.startsWith("https://"))) continue;
                Result result = new Result();
                result.provider = "Addon: " + (addonName == null ? base : addonName);
                result.release = first(row, "releaseName", "movieReleaseName", "title", "fileName", "subtitleFileName", "label", "id");
                result.language = first(row, "lang", "lang_code", "language");
                result.url = link;
                result.extension = extensionFrom(first(row, "fileName", "subtitleFileName", "filename", "url"));
                result.hearingImpaired = row.optBoolean("hearing_impaired", false)
                        || (result.release != null && result.release.toUpperCase(Locale.ROOT).contains("SDH"));
                result.trusted = row.optBoolean("from_trusted", false);
                out.add(result);
            }
        }
        return out;
    }

    static byte[] download(Context context, Result result) throws Exception {
        byte[] bytes;
        if ("OpenSubtitles".equals(result.provider)) {
            SharedPreferences p = prefs(context);
            String key = value(p, OPENSUBTITLES_KEY);
            if (key == null || result.fileId == null) return null;

            JSONObject payload = new JSONObject();
            payload.put("file_id", Integer.parseInt(result.fileId));
            String auth = openSubtitlesToken(p, key);
            JSONObject response = postJson("https://api.opensubtitles.com/api/v1/download",
                    payload, headers("Api-Key", key, "User-Agent", "JustPlayerMorphe/1.0",
                            "Authorization", auth == null ? "" : "Bearer " + auth));
            if (response == null) return null;
            String link = response.optString("link", "");
            if (link.isEmpty()) return null;
            bytes = getBytes(link, null, MAX_SUBTITLE_BYTES);
        } else {
            if (result.url == null) return null;
            bytes = getBytes(result.url, null, MAX_SUBTITLE_BYTES);
        }
        return unwrap(bytes);
    }

    private static String openSubtitlesToken(SharedPreferences prefs, String apiKey) {
        String user = value(prefs, OPENSUBTITLES_USER);
        String password = value(prefs, OPENSUBTITLES_PASSWORD);
        if (user == null || password == null) return null;
        try {
            JSONObject payload = new JSONObject();
            payload.put("username", user);
            payload.put("password", password);
            JSONObject response = postJson("https://api.opensubtitles.com/api/v1/login", payload,
                    headers("Api-Key", apiKey, "User-Agent", "JustPlayerMorphe/1.0"));
            return response == null ? null : response.optString("token", null);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static byte[] unwrap(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length < 4) return bytes;
        if (bytes[0] != 0x50 || bytes[1] != 0x4B) return bytes;
        try (ZipInputStream zip = new ZipInputStream(new java.io.ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String name = entry.getName().toLowerCase(Locale.ROOT);
                if (!name.matches(".*\\.(srt|ass|ssa|vtt|sub|ttml)$")) continue;
                return readLimited(zip, MAX_SUBTITLE_BYTES);
            }
        }
        return null;
    }

    static Identity parseFilename(String filename) {
        Identity id = new Identity();
        String name = filename == null ? "" : filename;
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        Matcher episode = Pattern.compile("(?i)(?:^|[ ._\\-])S(\\d{1,2})E(\\d{1,3})(?:$|[ ._\\-])").matcher(name);
        if (episode.find()) {
            id.series = true;
            try {
                id.season = Integer.valueOf(episode.group(1));
                id.episode = Integer.valueOf(episode.group(2));
            } catch (Exception ignored) { }
        }
        Matcher year = Pattern.compile("(?:^|[ ._\\-])((?:19|20)\\d{2})(?:$|[ ._\\-])").matcher(name);
        if (year.find()) id.year = year.group(1);
        String title = name;
        if (episode.find(0)) title = name.substring(0, episode.start());
        else if (id.year != null) {
            int y = title.indexOf(id.year);
            if (y > 0) title = title.substring(0, y);
        }
        title = title.replace('.', ' ').replace('_', ' ').replace('-', ' ');
        title = title.replaceAll("(?i)\\b(2160p|1080p|720p|480p|4k|8k|web[- ]?dl|webrip|web|bluray|blu[- ]?ray|brrip|hdtv|dvdrip|x264|x265|h264|h265|hevc|aac|dts|proper|repack|hdr10\\+?|dv|remux)\\b.*$", "");
        title = title.replaceAll("\\s+", " ").trim();
        id.title = title.isEmpty() ? name.replace('.', ' ').trim() : title;
        Matcher imdb = Pattern.compile("(?i)\\b(tt\\d{5,12})\\b").matcher(filename == null ? "" : filename);
        if (imdb.find()) {
            if (id.series) id.parentImdbId = imdb.group(1);
            else id.imdbId = imdb.group(1);
        }
        return id;
    }

    private static String normalizeAddon(String raw) {
        if (raw == null) return null;
        String base = raw.trim();
        if (base.isEmpty()) return null;
        if (base.regionMatches(true, 0, "stremio://", 0, 10)) base = "https://" + base.substring(10);
        if (!(base.startsWith("https://") || base.startsWith("http://"))) return null;
        base = base.replaceAll("(?i)/manifest\\.json$", "");
        base = base.replaceAll("(?i)/subtitles/(movie|series)/[^/]*$", "");
        return base.replaceAll("/+$", "");
    }

    private static String extensionFrom(String value) {
        if (value == null) return "srt";
        Matcher m = Pattern.compile("(?i)\\.(srt|ass|ssa|vtt|sub|ttml)(?:$|[?#])").matcher(value);
        return m.find() ? m.group(1).toLowerCase(Locale.ROOT) : "srt";
    }

    private static String first(JSONObject row, String... keys) {
        for (String key : keys) {
            String value = row.optString(key, "").trim();
            if (!value.isEmpty() && !"null".equals(value)) return value;
        }
        return null;
    }

    private static String baseLanguage(String language) {
        if (language == null) return "";
        String l = language.toLowerCase(Locale.ROOT).replace('_', '-');
        int dash = l.indexOf('-');
        return dash > 0 ? l.substring(0, dash) : l;
    }

    private static String stripTt(String imdb) {
        return imdb == null ? "" : imdb.replaceFirst("(?i)^tt", "").replaceFirst("^0+", "");
    }

    private static String withTt(String imdb) {
        return imdb != null && imdb.toLowerCase(Locale.ROOT).startsWith("tt") ? imdb : "tt" + imdb;
    }

    private static String value(SharedPreferences p, String key) {
        String s = p.getString(key, null);
        return s == null || s.trim().isEmpty() ? null : s.trim();
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s == null ? "" : s, "UTF-8");
    }

    private static java.util.Map<String, String> headers(String... pairs) {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            if (pairs[i + 1] != null && !pairs[i + 1].isEmpty()) out.put(pairs[i], pairs[i + 1]);
        }
        return out;
    }

    private static JSONObject getJson(String url, java.util.Map<String, String> headers) throws Exception {
        byte[] bytes = request(url, "GET", null, headers, MAX_JSON_BYTES);
        if (bytes == null) return null;
        try { return new JSONObject(new String(bytes, StandardCharsets.UTF_8)); }
        catch (Exception e) { return null; }
    }

    private static JSONArray getJsonArray(String url, java.util.Map<String, String> headers) throws Exception {
        byte[] bytes = request(url, "GET", null, headers, MAX_JSON_BYTES);
        if (bytes == null) return null;
        try { return new JSONArray(new String(bytes, StandardCharsets.UTF_8)); }
        catch (Exception e) { return null; }
    }

    private static JSONObject postJson(String url, JSONObject payload,
                                       java.util.Map<String, String> headers) throws Exception {
        byte[] bytes = request(url, "POST", payload.toString().getBytes(StandardCharsets.UTF_8),
                headers(headers, "Content-Type", "application/json"), MAX_JSON_BYTES);
        if (bytes == null) return null;
        try { return new JSONObject(new String(bytes, StandardCharsets.UTF_8)); }
        catch (Exception e) { return null; }
    }

    private static java.util.Map<String, String> headers(java.util.Map<String, String> original,
                                                          String name, String value) {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
        if (original != null) out.putAll(original);
        out.put(name, value);
        return out;
    }

    private static byte[] getBytes(String url, java.util.Map<String, String> headers, int limit) throws Exception {
        return request(url, "GET", null, headers, limit);
    }

    private static byte[] request(String url, String method, byte[] body,
                                  java.util.Map<String, String> headers, int limit) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setRequestMethod(method);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Accept", "application/json, */*");
            connection.setRequestProperty("User-Agent", "JustPlayerMorphe/1.0 (Android)");
            if (headers != null) {
                for (java.util.Map.Entry<String, String> e : headers.entrySet()) {
                    connection.setRequestProperty(e.getKey(), e.getValue());
                }
            }
            if (body != null) {
                connection.setDoOutput(true);
                try (OutputStream out = connection.getOutputStream()) { out.write(body); }
            }
            int code = connection.getResponseCode();
            InputStream in = code >= 200 && code < 400
                    ? connection.getInputStream() : connection.getErrorStream();
            if (in == null) return null;
            byte[] data = readLimited(in, limit);
            if (code < 200 || code >= 300) {
                android.util.Log.w("MorpheSubtitles", "HTTP " + code + " from " + url);
                return null;
            }
            return data;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static byte[] readLimited(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        int total = 0;
        while ((read = in.read(buffer)) != -1) {
            total += read;
            if (total > limit) throw new IOException("Subtitle response exceeds size limit");
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }
}
