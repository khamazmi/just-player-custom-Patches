package app.template.extension.extension;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Online subtitle providers for the Morphe Just Player extension.
 */
final class SubtitleNetwork {

    private static final String TAG = "MorpheSubtitles";

    static final String PREFS = "morphe_subtitles";
    static final String TMDB_KEY = "api_tmdb";
    static final String OPENSUBTITLES_KEY = "api_opensubtitles";
    static final String OPENSUBTITLES_USER = "api_opensubtitles_user";
    static final String OPENSUBTITLES_PASSWORD = "api_opensubtitles_password";
    static final String SUBDL_KEY = "api_subdl";
    static final String WYZIE_KEY = "api_wyzie";
    static final String ADDONS = "stremio_addons";

    static final String DEFAULT_ADDON = "https://opensubtitles-v3.strem.io";
    private static final String CINEMETA_BASE = "https://v3-cinemeta.strem.io";
    private static final String OPENSUBTITLES_API = "https://api.opensubtitles.com/api/v1";
    private static final String OPENSUBTITLES_USER_AGENT = "JustPlayerPro v1.0";
    private static final long OPENSUBTITLES_TOKEN_LIFETIME_MS = 23L * 60L * 60L * 1000L;
    private static final long OPENSUBTITLES_REFUSED_PAUSE_MS = 10L * 60L * 1000L;

    private static final int CONNECT_TIMEOUT_MS = 12000;
    private static final int READ_TIMEOUT_MS = 20000;
    private static final int MAX_REDIRECTS = 5;
    private static final int MAX_JSON_BYTES = 4 * 1024 * 1024;
    private static final int MAX_SUBTITLE_BYTES = 12 * 1024 * 1024;

    private static final Map<String, String> OS_ALIASES = new LinkedHashMap<>();
    private static final Map<String, String> SUBDL_CODES = new LinkedHashMap<>();
    private static final Map<String, String> OS_CODES = new LinkedHashMap<>();

    static {
        OS_ALIASES.put("eng", "en");
        OS_ALIASES.put("fre", "fr");
        OS_ALIASES.put("fra", "fr");
        OS_ALIASES.put("ger", "de");
        OS_ALIASES.put("deu", "de");
        OS_ALIASES.put("spa", "es");
        OS_ALIASES.put("spn", "es-ES");
        OS_ALIASES.put("spl", "es-419");
        OS_ALIASES.put("ita", "it");
        OS_ALIASES.put("por", "pt-pt");
        OS_ALIASES.put("pob", "pt-br");
        OS_ALIASES.put("rus", "ru");
        OS_ALIASES.put("jpn", "ja");
        OS_ALIASES.put("kor", "ko");
        OS_ALIASES.put("chi", "zh-cn");
        OS_ALIASES.put("zho", "zh-cn");
        OS_ALIASES.put("zht", "zh-tw");
        OS_ALIASES.put("ara", "ar");
        OS_ALIASES.put("hin", "hi");
        OS_ALIASES.put("urd", "ur");
        OS_ALIASES.put("tur", "tr");
        OS_ALIASES.put("pol", "pl");
        OS_ALIASES.put("dut", "nl");
        OS_ALIASES.put("nld", "nl");
        OS_ALIASES.put("swe", "sv");
        OS_ALIASES.put("nor", "no");
        OS_ALIASES.put("dan", "da");
        OS_ALIASES.put("fin", "fi");
        OS_ALIASES.put("cze", "cs");
        OS_ALIASES.put("ces", "cs");
        OS_ALIASES.put("hun", "hu");
        OS_ALIASES.put("rum", "ro");
        OS_ALIASES.put("ron", "ro");
        OS_ALIASES.put("gre", "el");
        OS_ALIASES.put("ell", "el");
        OS_ALIASES.put("heb", "he");
        OS_ALIASES.put("ind", "id");
        OS_ALIASES.put("may", "ms");
        OS_ALIASES.put("msa", "ms");
        OS_ALIASES.put("tha", "th");
        OS_ALIASES.put("vie", "vi");
        OS_ALIASES.put("ukr", "uk");
        OS_ALIASES.put("per", "fa");
        OS_ALIASES.put("fas", "fa");
        OS_ALIASES.put("ben", "bn");
        OS_ALIASES.put("tam", "ta");
        OS_ALIASES.put("tel", "te");
        OS_ALIASES.put("mal", "ml");
        OS_ALIASES.put("mar", "mr");
        OS_ALIASES.put("pan", "pa");
        OS_ALIASES.put("guj", "gu");
        OS_ALIASES.put("kan", "kn");

        OS_CODES.put("pt-br", "pt-br");
        OS_CODES.put("pt_br", "pt-br");
        OS_CODES.put("pob", "pt-br");
        OS_CODES.put("pt-pt", "pt-pt");
        OS_CODES.put("zh-cn", "zh-cn");
        OS_CODES.put("zh-tw", "zh-tw");
        OS_CODES.put("es-es", "es");
        OS_CODES.put("es-419", "ea");

        SUBDL_CODES.put("pt-br", "BR_PT");
        SUBDL_CODES.put("pt_br", "BR_PT");
        SUBDL_CODES.put("pob", "BR_PT");
        SUBDL_CODES.put("pt-pt", "PT");
        SUBDL_CODES.put("pt", "PT");
        SUBDL_CODES.put("zh-cn", "ZH");
        SUBDL_CODES.put("zh-tw", "ZH_BG");
        SUBDL_CODES.put("zh", "ZH");
    }

    private static String cachedOpenSubtitlesToken;
    private static String cachedOpenSubtitlesUser;
    private static String cachedOpenSubtitlesApiKey;
    private static String cachedOpenSubtitlesBase = OPENSUBTITLES_API;
    private static long cachedOpenSubtitlesTokenAt;
    private static long openSubtitlesLoginFailedAt;
    private static String lastOpenSubtitlesLoginError;

    private SubtitleNetwork() {
    }

    static synchronized void resetOpenSubtitlesSession() {
        cachedOpenSubtitlesToken = null;
        cachedOpenSubtitlesUser = null;
        cachedOpenSubtitlesApiKey = null;
        cachedOpenSubtitlesBase = OPENSUBTITLES_API;
        cachedOpenSubtitlesTokenAt = 0L;
        openSubtitlesLoginFailedAt = 0L;
        lastOpenSubtitlesLoginError = null;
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
                    .append(language == null || language.isEmpty()
                            ? "Unknown" : language.toUpperCase(Locale.ROOT));
            if (hearingImpaired) b.append("  ·  SDH");
            if (downloads > 0) b.append("  ·  ").append(downloads).append(" downloads");
            return b.toString();
        }
    }

    static final class SearchResponse {
        final List<Result> results = new ArrayList<>();
        final List<String> errors = new ArrayList<>();
    }

    static Identity identify(Context context, String filename, String searchTitle,
                             String language) throws Exception {
        Identity fileId = parseFilename(filename);
        Identity id;
        if (searchTitle != null && !searchTitle.trim().isEmpty()) {
            Identity typed = parseFilename(searchTitle.trim());
            id = typed;
            if (!typed.series && fileId.series) {
                id.series = true;
                id.season = fileId.season;
                id.episode = fileId.episode;
            }
            if (id.year == null) id.year = fileId.year;
            if (id.imdbId == null) id.imdbId = fileId.imdbId;
            if (id.parentImdbId == null) id.parentImdbId = fileId.parentImdbId;
        } else {
            id = fileId;
        }

        if (id.title == null || id.title.trim().isEmpty()) {
            return id;
        }

        SharedPreferences prefs = prefs(context);
        String tmdbKey = value(prefs, TMDB_KEY);
        if (tmdbKey != null) {
            resolveFromTmdb(id, tmdbKey);
        }

        String resolvedImdb = id.series ? id.parentImdbId : id.imdbId;
        if (resolvedImdb == null || resolvedImdb.isEmpty()) {
            resolveFromCinemeta(id);
        }
        return id;
    }

    private static void resolveFromTmdb(Identity id, String tmdbKey) {
        try {
            String kind = id.series ? "tv" : "movie";
            JSONArray results = null;
            if (!id.series && id.year != null) {
                JSONObject withYear = getJson("https://api.themoviedb.org/3/search/movie?api_key="
                        + enc(tmdbKey) + "&query=" + enc(id.title) + "&year=" + enc(id.year), null);
                results = withYear == null ? null : withYear.optJSONArray("results");
            }
            if (results == null || results.length() == 0) {
                JSONObject search = getJson("https://api.themoviedb.org/3/search/" + kind
                        + "?api_key=" + enc(tmdbKey) + "&query=" + enc(id.title), null);
                results = search == null ? null : search.optJSONArray("results");
            }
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

            if (results == null || results.length() == 0) return;

            JSONObject top = results.optJSONObject(0);
            if (top == null) return;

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
        } catch (Exception e) {
            Log.w(TAG, "TMDB identification failed", e);
        }
    }

    /**
     * Free no-key fallback via Stremio Cinemeta so Stremio addons, Wyzie, and SubDL IMDb lookups
     * still work when no TMDB key has been configured.
     */
    private static void resolveFromCinemeta(Identity id) {
        try {
            String querySegment = URLEncoder.encode(id.title.trim(), "UTF-8").replace("+", "%20");
            String kind = id.series ? "series" : "movie";
            JSONObject best = findBestCinemetaMatch(kind, querySegment, id);
            if (best == null && !id.series && id.season == null && id.episode == null) {
                JSONObject tvBest = findBestCinemetaMatch("series", querySegment, id);
                if (tvBest != null) {
                    best = tvBest;
                    id.series = true;
                }
            }
            if (best == null) return;

            String imdb = first(best, "imdb_id", "id");
            if (imdb == null || !imdb.matches("(?i)tt\\d{5,12}")) return;

            if (id.series) id.parentImdbId = imdb;
            else id.imdbId = imdb;

            String name = first(best, "name");
            if (name != null) id.title = name;
            String releaseInfo = first(best, "releaseInfo");
            if (id.year == null && releaseInfo != null) {
                Matcher ym = Pattern.compile("((?:19|20)\\d{2})").matcher(releaseInfo);
                if (ym.find()) id.year = ym.group(1);
            }
        } catch (Exception e) {
            Log.w(TAG, "Cinemeta identification failed", e);
        }
    }

    private static JSONObject findBestCinemetaMatch(String kind, String querySegment, Identity id)
            throws Exception {
        JSONObject json = getJson(
                CINEMETA_BASE + "/catalog/" + kind + "/top/search=" + querySegment + ".json", null);
        JSONArray metas = json == null ? null : json.optJSONArray("metas");
        if (metas == null || metas.length() == 0) return null;

        String targetTitle = normalizeForMatch(id.title);
        int wantedYear = parseYearInt(id.year);
        JSONObject best = null;
        int bestScore = Integer.MIN_VALUE;

        for (int i = 0; i < Math.min(metas.length(), 10); i++) {
            JSONObject meta = metas.optJSONObject(i);
            if (meta == null) continue;
            String imdb = first(meta, "imdb_id", "id");
            if (imdb == null || !imdb.matches("(?i)tt\\d{5,12}")) continue;

            String candidateTitle = normalizeForMatch(meta.optString("name", ""));
            if (candidateTitle.isEmpty()) continue;

            int score = 0;
            if (candidateTitle.equals(targetTitle)) {
                score += 100;
            } else if (candidateTitle.contains(targetTitle) || targetTitle.contains(candidateTitle)) {
                score += 45;
            } else {
                score += Math.round((float) (tokenOverlap(candidateTitle, targetTitle) * 40.0));
            }

            if (wantedYear > 0) {
                int candidateYear = parseYearInt(meta.optString("releaseInfo", ""));
                if (candidateYear == wantedYear) {
                    score += 35;
                } else if (candidateYear > 0 && Math.abs(candidateYear - wantedYear) == 1) {
                    score += 20;
                } else if (candidateYear > 0) {
                    score -= 35;
                }
            }

            if (i == 0) score += 5;
            if (score > bestScore) {
                bestScore = score;
                best = meta;
            }
        }
        return bestScore >= 40 ? best : null;
    }

    static SearchResponse searchAll(Context context, Identity id, String language) {
        return search(context, id, language);
    }
    static SearchResponse search(Context context, Identity id, String language) {
        SearchResponse response = new SearchResponse();
        SharedPreferences prefs = prefs(context);

        String osKey = value(prefs, OPENSUBTITLES_KEY);
        String osUser = value(prefs, OPENSUBTITLES_USER);
        String osPass = value(prefs, OPENSUBTITLES_PASSWORD);
        if (osKey != null) {
            try {
                response.results.addAll(searchOpenSubtitles(id, language, osKey));
            } catch (Exception e) {
                Log.w(TAG, "OpenSubtitles search failed", e);
                response.errors.add("OpenSubtitles: " + shortError(e));
            }
        } else if (osUser != null || osPass != null) {
            response.errors.add("OpenSubtitles: API key missing. Create one at opensubtitles.com (Profile -> API Consumers); username/password alone cannot be used.");
        }

        String subdlKey = value(prefs, SUBDL_KEY);
        if (subdlKey != null) {
            try {
                response.results.addAll(searchSubDL(id, language, subdlKey));
            } catch (Exception e) {
                Log.w(TAG, "SubDL search failed", e);
                response.errors.add("SubDL: " + shortError(e));
            }
        }

        String wyzieKey = value(prefs, WYZIE_KEY);
        if (wyzieKey != null) {
            try {
                response.results.addAll(searchWyzie(id, language, wyzieKey));
            } catch (Exception e) {
                Log.w(TAG, "Wyzie search failed", e);
                response.errors.add("Wyzie: " + shortError(e));
            }
        }

        try {
            response.results.addAll(searchAddons(prefs, id, language));
        } catch (Exception e) {
            Log.w(TAG, "Stremio addon search failed", e);
            response.errors.add("Addons: " + shortError(e));
        }

        final String wanted = canonicalLanguage(language == null ? "en" : language);
        Collections.sort(response.results, new Comparator<Result>() {
            @Override
            public int compare(Result a, Result b) {
                boolean am = sameLanguage(a.language, wanted);
                boolean bm = sameLanguage(b.language, wanted);
                if (am != bm) return am ? -1 : 1;
                if (a.trusted != b.trusted) return a.trusted ? -1 : 1;
                return b.downloads - a.downloads;
            }
        });
        return response;
    }

    private static List<Result> searchOpenSubtitles(Identity id, String language, String key)
            throws Exception {
        List<Result> out = new ArrayList<>();
        String lang = openSubtitlesLang(language);
        List<String> attempts = new ArrayList<>();
        if (!id.series) {
            if (id.imdbId != null) {
                attempts.add("imdb_id=" + enc(stripTt(id.imdbId)) + "&languages=" + enc(lang));
            }
            if (id.tmdbId > 0) {
                attempts.add("tmdb_id=" + id.tmdbId + "&languages=" + enc(lang));
            }
            if (id.year != null) {
                attempts.add("query=" + enc(id.title) + "&languages=" + enc(lang) + "&type=movie"
                        + "&year=" + enc(id.year));
            }
            attempts.add("query=" + enc(id.title) + "&languages=" + enc(lang) + "&type=movie");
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
            HttpResponse resp = requestResponse(OPENSUBTITLES_API + "/subtitles?" + params, "GET", null,
                    headers("Accept", "application/json",
                            "Api-Key", key,
                            "User-Agent", OPENSUBTITLES_USER_AGENT),
                    MAX_JSON_BYTES);
            if (!resp.isSuccessful()) {
                if (resp.code == 401 || resp.code == 403) {
                    throw new IOException("HTTP " + resp.code + " " + responseMessage(resp.body)
                            + " (check your opensubtitles.com API Consumer key, not your password)");
                }
                throw new IOException("HTTP " + resp.code + " " + responseMessage(resp.body));
            }
            JSONObject json = resp.json();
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
                result.extension = extensionFrom(file.optString("file_name", result.release));
                result.hearingImpaired = attrs.optBoolean("hearing_impaired", false);
                result.trusted = attrs.optBoolean("from_trusted", false);
                result.downloads = attrs.optInt("download_count", 0);
                out.add(result);
            }
            if (!out.isEmpty()) break;
        }
        return out;
    }

    private static List<Result> searchSubDL(Identity id, String language, String key)
            throws Exception {
        String lang = subdlLang(language);
        String base = "https://api.subdl.com/api/v1/subtitles?api_key=" + enc(key)
                + "&languages=" + enc(lang) + "&subs_per_page=30";
        List<String> attempts = new ArrayList<>();

        if (id.tmdbId > 0) {
            String byTmdb = base + "&tmdb_id=" + id.tmdbId
                    + "&type=" + (id.series ? "tv" : "movie");
            if (id.series && id.season != null) byTmdb += "&season_number=" + id.season;
            if (id.series && id.episode != null) byTmdb += "&episode_number=" + id.episode;
            attempts.add(byTmdb);
        }

        String imdb = id.series ? id.parentImdbId : id.imdbId;
        if (imdb != null) {
            String byImdb = base + "&imdb_id=" + enc(withTt(imdb))
                    + "&type=" + (id.series ? "tv" : "movie");
            if (id.series && id.season != null) byImdb += "&season_number=" + id.season;
            if (id.series && id.episode != null) byImdb += "&episode_number=" + id.episode;
            attempts.add(byImdb);
        }

        String byName = base + "&film_name=" + enc(id.title);
        if (id.series) {
            String seriesQuery = byName + "&type=tv"
                    + (id.season == null ? "" : "&season_number=" + id.season)
                    + (id.episode == null ? "" : "&episode_number=" + id.episode);
            attempts.add(seriesQuery);
        } else {
            if (id.year != null) {
                attempts.add(byName + "&type=movie&year=" + enc(id.year));
            }
            // Retry without year so +/-1 release year mismatches (e.g. festival vs theatrical) still match.
            attempts.add(byName + "&type=movie");
        }

        String lastApiError = null;
        for (String url : attempts) {
            JSONObject json = getJsonStrict(url, null);
            if (json != null && json.has("status") && !json.optBoolean("status", true)) {
                String msg = first(json, "message", "error");
                if (msg != null && !msg.toLowerCase(Locale.ROOT).contains("not found")
                        && !msg.toLowerCase(Locale.ROOT).contains("can't find")) {
                    lastApiError = msg;
                }
                continue;
            }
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
                result.extension = link.toLowerCase(Locale.ROOT).endsWith(".zip")
                        ? "zip" : extensionFrom(link);
                result.hearingImpaired = row.optBoolean("hi", false);
                out.add(result);
            }
            if (!out.isEmpty()) return out;
        }

        if (lastApiError != null) {
            throw new IOException(lastApiError);
        }
        return new ArrayList<>();
    }

    private static List<Result> searchWyzie(Identity id, String language, String key)
            throws Exception {
        List<Result> out = new ArrayList<>();
        String imdb = id.series ? id.parentImdbId : id.imdbId;
        if (imdb == null) return out;
        String lang = baseLanguage(canonicalLanguage(language == null ? "en" : language));
        String url = "https://sub.wyzie.io/search?id=" + enc(withTt(imdb))
                + "&language=" + enc(lang) + "&format=srt&key=" + enc(key);
        if (id.series && id.season != null) url += "&season=" + id.season;
        if (id.series && id.episode != null) url += "&episode=" + id.episode;
        JSONArray rows = getJsonArrayStrict(url, null);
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

    private static List<Result> searchAddons(SharedPreferences prefs, Identity id,
                                             String wantedLanguage) throws Exception {
        List<Result> out = new ArrayList<>();
        String imdb = id.series ? id.parentImdbId : id.imdbId;
        if (imdb == null || !imdb.matches("(?i)tt\\d{5,12}")) return out;

        String addonText = value(prefs, ADDONS);
        if (addonText == null) addonText = DEFAULT_ADDON;

        String path;
        if (!id.series) {
            path = "/subtitles/movie/" + imdb + ".json";
        } else {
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
            List<Result> matching = new ArrayList<>();
            List<Result> fallback = new ArrayList<>();
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null) continue;
                String link = first(row, "url");
                if (link == null || !(link.startsWith("http://") || link.startsWith("https://"))) {
                    continue;
                }
                Result result = new Result();
                result.provider = "Addon: " + (addonName == null ? base : addonName);
                result.release = first(row, "releaseName", "movieReleaseName",
                        "title", "fileName", "subtitleFileName", "label", "id");
                result.language = first(row, "lang", "lang_code", "language");
                result.url = link;
                result.extension = extensionFrom(
                        first(row, "fileName", "subtitleFileName", "filename", "url"));
                result.hearingImpaired = row.optBoolean("hearing_impaired", false)
                        || (result.release != null
                        && result.release.toUpperCase(Locale.ROOT).contains("SDH"));
                result.trusted = row.optBoolean("from_trusted", false);

                if (sameLanguage(result.language, wantedLanguage)) {
                    matching.add(result);
                } else {
                    fallback.add(result);
                }
            }
            out.addAll(matching.isEmpty() ? fallback : matching);
        }
        return out;
    }

    static String testAllSettings(String tmdbKey, String osKey, String osUser,
                                  String osPassword, String subdlKey, String wyzieKey,
                                  String addonsText) {
        StringBuilder report = new StringBuilder();
        String tmdb = trimToNull(tmdbKey);
        String osApi = trimToNull(osKey);
        String user = trimToNull(osUser);
        String pass = trimToNull(osPassword);
        String subdl = trimToNull(subdlKey);
        String wyzie = trimToNull(wyzieKey);

        // 1. TMDB
        if (tmdb == null) {
            report.append("• TMDB API key: Not set (optional; Stremio Cinemeta fallback is active)\n\n");
        } else {
            try {
                HttpResponse r = requestResponse(
                        "https://api.themoviedb.org/3/configuration?api_key=" + enc(tmdb),
                        "GET", null, null, MAX_JSON_BYTES);
                if (r.isSuccessful()) {
                    report.append("• TMDB API key: Valid\n\n");
                } else {
                    report.append("• TMDB API key: Rejected (HTTP ").append(r.code).append(")\n\n");
                }
            } catch (Exception e) {
                report.append("• TMDB API key: Network error (").append(shortError(e)).append(")\n\n");
            }
        }

        // 2. OpenSubtitles API key & optional account login
        boolean osKeyValid = false;
        if (osApi == null) {
            if (user != null || pass != null) {
                report.append("• OpenSubtitles API key: MISSING! Get a free consumer key at opensubtitles.com -> My Account -> API Consumers (username/password alone cannot access the API).\n\n");
            } else {
                report.append("• OpenSubtitles API key: Not set (Stremio OpenSubtitles addon works without a key)\n\n");
            }
        } else {
            try {
                HttpResponse r = requestResponse(
                        OPENSUBTITLES_API + "/infos/formats",
                        "GET",
                        null,
                        headers("Accept", "application/json",
                                "Api-Key", osApi,
                                "User-Agent", OPENSUBTITLES_USER_AGENT),
                        MAX_JSON_BYTES
                );
                if (r.isSuccessful()) {
                    osKeyValid = true;
                    report.append("• OpenSubtitles API key: Valid\n\n");
                } else if (r.code == 401 || r.code == 403) {
                    report.append("• OpenSubtitles API key: Rejected (HTTP ").append(r.code)
                            .append(" ").append(responseMessage(r.body))
                            .append("). Make sure you pasted the API Consumer key from opensubtitles.com (usually 32 chars), not your password or an .org key.\n\n");
                } else {
                    report.append("• OpenSubtitles API key: HTTP ").append(r.code).append(" ")
                            .append(responseMessage(r.body)).append("\n\n");
                }
            } catch (Exception e) {
                report.append("• OpenSubtitles API key: Network error (").append(shortError(e)).append(")\n\n");
            }
        }

        if (user == null && pass == null) {
            report.append("• OpenSubtitles account: Not set (optional, 5 downloads/day anonymous)\n\n");
        } else if (user == null || pass == null) {
            report.append("• OpenSubtitles account: Enter BOTH username and password\n\n");
        } else if (osApi == null || !osKeyValid) {
            report.append("• OpenSubtitles account: Cannot test login until OpenSubtitles API key above is valid\n\n");
        } else {
            try {
                JSONObject payload = new JSONObject();
                payload.put("username", user);
                payload.put("password", pass);
                HttpResponse r = requestResponse(
                        OPENSUBTITLES_API + "/login",
                        "POST",
                        payload.toString().getBytes(StandardCharsets.UTF_8),
                        headers("Accept", "application/json",
                                "Api-Key", osApi,
                                "Content-Type", "application/json",
                                "User-Agent", OPENSUBTITLES_USER_AGENT),
                        MAX_JSON_BYTES
                );
                JSONObject json = r.isSuccessful() ? r.json() : null;
                String token = json == null ? "" : json.optString("token", "").trim();
                if (r.isSuccessful() && !token.isEmpty()) {
                    report.append("• OpenSubtitles account: Signed in OK (20 downloads/day)\n\n");
                } else if (r.code == 401) {
                    report.append("• OpenSubtitles account: Wrong username or password (must be an opensubtitles.com account, not .org)\n\n");
                } else {
                    report.append("• OpenSubtitles account: Login failed (HTTP ").append(r.code)
                            .append(" ").append(responseMessage(r.body)).append(")\n\n");
                }
            } catch (Exception e) {
                report.append("• OpenSubtitles account: Network error (").append(shortError(e)).append(")\n\n");
            }
        }

        // 3. SubDL
        if (subdl == null) {
            report.append("• SubDL API key: Not set\n\n");
        } else {
            try {
                HttpResponse r = requestResponse(
                        "https://api.subdl.com/api/v1/subtitles?api_key=" + enc(subdl)
                                + "&film_name=Inception&languages=EN",
                        "GET", null, null, MAX_JSON_BYTES);
                JSONObject json = r.json();
                if (r.isSuccessful() && json != null && json.optBoolean("status", false)) {
                    report.append("• SubDL API key: Valid\n\n");
                } else {
                    report.append("• SubDL API key: Rejected (HTTP ").append(r.code)
                            .append(" ").append(responseMessage(r.body)).append(")\n\n");
                }
            } catch (Exception e) {
                report.append("• SubDL API key: Network error (").append(shortError(e)).append(")\n\n");
            }
        }

        // 4. Wyzie
        if (wyzie == null) {
            report.append("• Wyzie API key: Not set\n\n");
        } else {
            try {
                HttpResponse r = requestResponse(
                        "https://sub.wyzie.io/search?id=tt1375666&key=" + enc(wyzie),
                        "GET", null, null, MAX_JSON_BYTES);
                if (r.isSuccessful()) {
                    report.append("• Wyzie API key: Valid\n\n");
                } else {
                    report.append("• Wyzie API key: Rejected (HTTP ").append(r.code).append(")\n\n");
                }
            } catch (Exception e) {
                report.append("• Wyzie API key: Network error (").append(shortError(e)).append(")\n\n");
            }
        }

        // 5. Stremio addons
        String rawAddons = trimToNull(addonsText);
        if (rawAddons == null) rawAddons = DEFAULT_ADDON;
        String[] lines = rawAddons.split("[\\r\\n]+|,");
        int addonCount = 0;
        for (String line : lines) {
            if (addonCount >= 5) break;
            String base = normalizeAddon(line);
            if (base == null) continue;
            addonCount++;
            try {
                HttpResponse r = requestResponse(base + "/manifest.json", "GET", null, null, MAX_JSON_BYTES);
                JSONObject manifest = r.isSuccessful() ? r.json() : null;
                String name = manifest == null ? null : first(manifest, "name", "id");
                if (name != null) {
                    report.append("• Addon (").append(name).append("): Reachable\n");
                } else {
                    report.append("• Addon (").append(base).append("): HTTP ").append(r.code).append("\n");
                }
            } catch (Exception e) {
                report.append("• Addon (").append(base).append("): Error (").append(shortError(e)).append(")\n");
            }
        }
        return report.toString().trim();
    }

    private static final class HttpResponse {
        final int code;
        final byte[] body;

        HttpResponse(int code, byte[] body) {
            this.code = code;
            this.body = body == null ? new byte[0] : body;
        }

        boolean isSuccessful() {
            return code >= 200 && code < 300;
        }

        JSONObject json() {
            if (body.length == 0) return null;
            try {
                return new JSONObject(new String(body, StandardCharsets.UTF_8));
            } catch (Exception ignored) {
                return null;
            }
        }
    }

    static byte[] download(Context context, Result result) throws Exception {
        if (result == null) throw new IOException("No subtitle result was selected.");

        if ("OpenSubtitles".equals(result.provider)) {
            SharedPreferences preferences = prefs(context);
            String apiKey = value(preferences, OPENSUBTITLES_KEY);
            if (apiKey == null) {
                throw new IOException("OpenSubtitles API key is missing.");
            }
            if (result.fileId == null || result.fileId.trim().isEmpty()) {
                throw new IOException("OpenSubtitles did not provide a file ID.");
            }

            String token = openSubtitlesToken(preferences, apiKey);
            JSONObject payload = new JSONObject();
            try {
                payload.put("file_id", Integer.parseInt(result.fileId));
            } catch (NumberFormatException e) {
                throw new IOException("OpenSubtitles returned an invalid file ID.", e);
            }

            HttpResponse downloadResponse = openSubtitlesDownload(null, apiKey, token, payload);
            if (downloadResponse.code == 401 && token != null) {
                forgetOpenSubtitlesToken();
                token = openSubtitlesToken(preferences, apiKey);
                downloadResponse = openSubtitlesDownload(null, apiKey, token, payload);
            }

            if (downloadResponse.code >= 500) {
                String usedBase;
                synchronized (SubtitleNetwork.class) {
                    usedBase = token == null ? OPENSUBTITLES_API : cachedOpenSubtitlesBase;
                }
                if (!OPENSUBTITLES_API.equalsIgnoreCase(usedBase)) {
                    downloadResponse = openSubtitlesDownload(OPENSUBTITLES_API, apiKey, token, payload);
                }
                if (downloadResponse.code >= 500) {
                    sleepQuietly(1200L);
                    downloadResponse = openSubtitlesDownload(OPENSUBTITLES_API, apiKey, token, payload);
                }
                if (downloadResponse.code >= 500 && token != null) {
                    sleepQuietly(400L);
                    downloadResponse = openSubtitlesDownload(OPENSUBTITLES_API, apiKey, null, payload);
                }
            }

            if (!downloadResponse.isSuccessful()) {
                throw new IOException(openSubtitlesError(downloadResponse));
            }

            JSONObject responseJson = downloadResponse.json();
            String link = responseJson == null ? "" : responseJson.optString("link", "").trim();
            if (link.isEmpty()) {
                throw new IOException("OpenSubtitles returned no download link. Response: "
                        + responseMessage(downloadResponse.body));
            }

            HttpResponse fileResponse = requestResponse(
                    link,
                    "GET",
                    null,
                    headers("User-Agent", OPENSUBTITLES_USER_AGENT),
                    MAX_SUBTITLE_BYTES
            );
            if (fileResponse.code >= 500 || fileResponse.code == 429) {
                sleepQuietly(1200L);
                fileResponse = requestResponse(
                        link,
                        "GET",
                        null,
                        headers("User-Agent", OPENSUBTITLES_USER_AGENT),
                        MAX_SUBTITLE_BYTES
                );
            }
            if (!fileResponse.isSuccessful()) {
                throw new IOException("OpenSubtitles subtitle file download failed (HTTP "
                        + fileResponse.code + "). " + responseMessage(fileResponse.body));
            }

            byte[] subtitle = unwrap(fileResponse.body);
            if (subtitle == null || subtitle.length == 0) {
                throw new IOException("OpenSubtitles returned an empty or unsupported subtitle archive.");
            }
            if (looksLikeHtmlOrJson(subtitle)) {
                throw new IOException("OpenSubtitles returned a web/API response instead of a subtitle file.");
            }
            return subtitle;
        }

        if (result.url == null || result.url.trim().isEmpty()) {
            throw new IOException(result.provider + " did not provide a download URL.");
        }

        HttpResponse response = requestResponse(result.url, "GET", null, null, MAX_SUBTITLE_BYTES);
        if (!response.isSuccessful()) {
            throw new IOException(result.provider + " download failed (HTTP " + response.code + "). "
                    + responseMessage(response.body));
        }

        byte[] subtitle = unwrap(response.body);
        if (subtitle == null || subtitle.length == 0) {
            throw new IOException(result.provider + " returned an empty or unsupported subtitle archive.");
        }
        if (looksLikeHtmlOrJson(subtitle)) {
            throw new IOException(result.provider + " returned a web/API response instead of a subtitle file.");
        }
        return subtitle;
    }

    private static synchronized String openSubtitlesToken(SharedPreferences preferences, String apiKey) {
        String user = value(preferences, OPENSUBTITLES_USER);
        String password = value(preferences, OPENSUBTITLES_PASSWORD);
        if (user == null || password == null) return null;

        long now = SystemClock.elapsedRealtime();
        if (cachedOpenSubtitlesToken != null
                && user.equals(cachedOpenSubtitlesUser)
                && apiKey.equals(cachedOpenSubtitlesApiKey)
                && now - cachedOpenSubtitlesTokenAt < OPENSUBTITLES_TOKEN_LIFETIME_MS) {
            return cachedOpenSubtitlesToken;
        }

        if (user.equals(cachedOpenSubtitlesUser)
                && apiKey.equals(cachedOpenSubtitlesApiKey)
                && openSubtitlesLoginFailedAt != 0
                && now - openSubtitlesLoginFailedAt < OPENSUBTITLES_REFUSED_PAUSE_MS) {
            return null;
        }

        try {
            JSONObject login = new JSONObject();
            login.put("username", user);
            login.put("password", password);

            HttpResponse response = requestResponse(
                    OPENSUBTITLES_API + "/login",
                    "POST",
                    login.toString().getBytes(StandardCharsets.UTF_8),
                    headers("Accept", "application/json",
                            "Api-Key", apiKey,
                            "Content-Type", "application/json",
                            "User-Agent", OPENSUBTITLES_USER_AGENT),
                    MAX_JSON_BYTES
            );

            JSONObject json = response.isSuccessful() ? response.json() : null;
            String token = json == null ? "" : json.optString("token", "").trim();
            cachedOpenSubtitlesUser = user;
            cachedOpenSubtitlesApiKey = apiKey;

            if (token.isEmpty()) {
                lastOpenSubtitlesLoginError = "HTTP " + response.code + " " + responseMessage(response.body);
                Log.w(TAG, "OpenSubtitles login failed -> " + lastOpenSubtitlesLoginError);
                cachedOpenSubtitlesToken = null;
                cachedOpenSubtitlesTokenAt = 0L;
                openSubtitlesLoginFailedAt = now;
                return null;
            }

            cachedOpenSubtitlesBase = normalizeOpenSubtitlesBase(json.optString("base_url", ""));
            cachedOpenSubtitlesToken = token;
            cachedOpenSubtitlesTokenAt = now;
            openSubtitlesLoginFailedAt = 0L;
            lastOpenSubtitlesLoginError = null;
            return token;
        } catch (Exception e) {
            lastOpenSubtitlesLoginError = shortError(e);
            Log.w(TAG, "OpenSubtitles login error", e);
            return null;
        }
    }

    private static String normalizeOpenSubtitlesBase(String rawBase) {
        String base = rawBase == null ? "" : rawBase.trim();
        if (base.isEmpty() || "null".equalsIgnoreCase(base)) return OPENSUBTITLES_API;
        if (!base.startsWith("https://") && !base.startsWith("http://")) {
            base = "https://" + base;
        }
        base = base.replaceAll("/+$", "");
        if (!base.toLowerCase(Locale.ROOT).endsWith("/api/v1")) base += "/api/v1";
        return base;
    }
    static void clearOpenSubtitlesSession() {
        forgetOpenSubtitlesToken();
    }
    private static synchronized void forgetOpenSubtitlesToken() {
        cachedOpenSubtitlesToken = null;
        cachedOpenSubtitlesUser = null;
        cachedOpenSubtitlesApiKey = null;
        cachedOpenSubtitlesBase = OPENSUBTITLES_API;
        cachedOpenSubtitlesTokenAt = 0L;
        openSubtitlesLoginFailedAt = 0L;
    }

    private static HttpResponse openSubtitlesDownload(String baseOverride, String apiKey,
                                                      String token, JSONObject payload)
            throws Exception {
        Map<String, String> requestHeaders = headers(
                "Accept", "application/json",
                "Api-Key", apiKey,
                "Content-Type", "application/json",
                "User-Agent", OPENSUBTITLES_USER_AGENT
        );
        String base = baseOverride;
        if (base == null || base.isEmpty()) {
            synchronized (SubtitleNetwork.class) {
                base = token == null ? OPENSUBTITLES_API : cachedOpenSubtitlesBase;
            }
        }
        if (token != null && !token.isEmpty()) {
            requestHeaders.put("Authorization", "Bearer " + token);
        }
        return requestResponse(base + "/download", "POST",
                payload.toString().getBytes(StandardCharsets.UTF_8), requestHeaders, MAX_JSON_BYTES);
    }

    private static String openSubtitlesError(HttpResponse response) {
        String detail = responseMessage(response.body);
        if (response.code == 406) {
            String reset = jsonString(response.body, "reset_time");
            String message = "OpenSubtitles quota exhausted (HTTP 406).";
            if (reset != null && !reset.isEmpty()) message += " Resets in " + reset + ".";
            if (!detail.isEmpty() && !detail.equals(reset)) message += " " + detail;
            String loginErr;
            synchronized (SubtitleNetwork.class) {
                loginErr = lastOpenSubtitlesLoginError;
            }
            if (loginErr != null && !loginErr.isEmpty()) {
                message += " (OpenSubtitles account login failed: " + loginErr + ")";
            }
            return message;
        }
        if (response.code == 502 || response.code == 503 || response.code == 504) {
            return "OpenSubtitles servers are temporarily overloaded (HTTP " + response.code
                    + "). Try again in a moment, or pick a SubDL / Addon result.";
        }
        return "OpenSubtitles download failed (HTTP " + response.code + ")."
                + (detail.isEmpty() ? " Check your API key." : " " + detail);
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private static String responseMessage(byte[] body) {
        if (body == null || body.length == 0) {
            return "The server returned an empty response.";
        }
        String text = new String(body, StandardCharsets.UTF_8).trim();
        try {
            JSONObject json = new JSONObject(text);
            String message = first(json, "message", "error", "detail", "description");
            String reset = json.optString("reset_time", "").trim();
            if (message == null) message = "";
            if (!reset.isEmpty() && !message.contains(reset)) {
                message = message.isEmpty() ? "Quota reset: " + reset : message + " (reset: " + reset + ")";
            }
            return message.length() > 300 ? message.substring(0, 300) : message;
        } catch (Exception ignored) {
            if (text.startsWith("<")) {
                Matcher title = Pattern.compile("(?is)<title[^>]*>(.*?)</title>").matcher(text);
                if (title.find()) {
                    return "HTML error: " + title.group(1).replaceAll("\\s+", " ").trim();
                }
                String clean = text
                        .replaceAll("(?is)<script.*?</script>", " ")
                        .replaceAll("(?is)<style.*?</style>", " ")
                        .replaceAll("(?s)<[^>]+>", " ")
                        .replaceAll("&nbsp;", " ")
                        .replaceAll("&amp;", "&")
                        .replaceAll("\\s+", " ")
                        .trim();
                return clean.isEmpty()
                        ? "The server returned an HTML error page."
                        : clean.substring(0, Math.min(clean.length(), 300));
            }
            return text.length() > 300 ? text.substring(0, 300) : text;
        }
    }

    private static String jsonString(byte[] body, String key) {
        if (body == null) return null;
        try {
            String value = new JSONObject(new String(body, StandardCharsets.UTF_8))
                    .optString(key, "").trim();
            return value.isEmpty() || "null".equals(value) ? null : value;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static boolean looksLikeHtmlOrJson(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return true;
        int i = 0;
        while (i < bytes.length && Character.isWhitespace((char) (bytes[i] & 0xff))) i++;
        if (i >= bytes.length) return true;
        if (bytes[i] == '{' || bytes[i] == '[') return true;
        if (bytes[i] == '<') {
            String head = new String(bytes, i, Math.min(bytes.length - i, 128), StandardCharsets.UTF_8)
                    .toLowerCase(Locale.ROOT);
            return head.startsWith("<!doctype") || head.startsWith("<html")
                    || head.startsWith("<head") || head.startsWith("<body");
        }
        return false;
    }

    private static byte[] unwrap(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length < 2) return bytes;

        if (bytes[0] == (byte) 0x1F && bytes[1] == (byte) 0x8B) {
            try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
                return readLimited(gzip, MAX_SUBTITLE_BYTES);
            }
        }

        if (bytes.length >= 4 && bytes[0] == 0x50 && bytes[1] == 0x4B) {
            try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
                ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    if (entry.isDirectory()) continue;
                    String name = entry.getName().toLowerCase(Locale.ROOT);
                    if (name.startsWith("__macosx/")) continue;
                    if (!name.matches(".*\\.(srt|ass|ssa|vtt|sub|ttml|xml|dfxp)$")) continue;
                    byte[] extracted = readLimited(zip, MAX_SUBTITLE_BYTES);
                    if (extracted.length > 0) return extracted;
                }
            }
            return null;
        }

        return bytes;
    }

    static Identity parseFilename(String filename) {
        Identity id = new Identity();
        String name = filename == null ? "" : filename;
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);

        Matcher episode = Pattern.compile("(?i)(?:^|[ ._\\-])S(\\d{1,2})E(\\d{1,3})(?:$|[ ._\\-])")
                .matcher(name);
        if (episode.find()) {
            id.series = true;
            try {
                id.season = Integer.valueOf(episode.group(1));
                id.episode = Integer.valueOf(episode.group(2));
            } catch (Exception ignored) {
            }
        }

        Matcher year = Pattern.compile("(?:^|[ ._\\-(])((?:19|20)\\d{2})(?:$|[ ._\\-)])")
                .matcher(name);
        if (year.find()) id.year = year.group(1);

        String title = name;
        if (episode.find(0)) {
            title = name.substring(0, episode.start());
        } else if (id.year != null) {
            int y = title.indexOf(id.year);
            if (y > 0) title = title.substring(0, y);
        }

        title = title.replace('.', ' ').replace('_', ' ').replace('-', ' ');
        title = title.replaceAll(
                "(?i)\\b(2160p|1080p|720p|480p|4k|8k|web[- ]?dl|webrip|web|bluray|blu[- ]?ray|brrip|hdtv|dvdrip|x264|x265|h264|h265|hevc|aac|dts|proper|repack|hdr10\\+?|dv|remux)\\b.*$",
                ""
        );
        title = title.replaceAll("[()\\[\\]]", " ").replaceAll("\\s+", " ").trim();
        id.title = title.isEmpty() ? name.replace('.', ' ').trim() : title;

        Matcher imdb = Pattern.compile("(?i)\\b(tt\\d{5,12})\\b")
                .matcher(filename == null ? "" : filename);
        if (imdb.find()) {
            if (id.series) id.parentImdbId = imdb.group(1);
            else id.imdbId = imdb.group(1);
        }
        return id;
    }

    private static String normalizeForMatch(String text) {
        if (text == null) return "";
        return text.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static double tokenOverlap(String candidate, String target) {
        String[] targetTokens = target.split(" ");
        if (targetTokens.length == 0) return 0.0;
        int matched = 0;
        int total = 0;
        for (String word : targetTokens) {
            if (word.length() <= 1) continue;
            total++;
            if (candidate.contains(word)) matched++;
        }
        return total == 0 ? 0.0 : (double) matched / total;
    }

    private static int parseYearInt(String text) {
        if (text == null) return 0;
        Matcher m = Pattern.compile("((?:19|20)\\d{2})").matcher(text);
        if (!m.find()) return 0;
        try {
            return Integer.parseInt(m.group(1));
        } catch (Exception ignored) {
            return 0;
        }
    }

    private static String openSubtitlesLang(String language) {
        String key = (language == null ? "en" : language).trim().toLowerCase(Locale.ROOT).replace('_', '-');
        if (OS_CODES.containsKey(key)) return OS_CODES.get(key);
        if (OS_ALIASES.containsKey(key)) return OS_ALIASES.get(key);
        String base = baseLanguage(key);
        if (OS_ALIASES.containsKey(base)) return OS_ALIASES.get(base);
        return base.isEmpty() ? "en" : base;
    }

    private static String subdlLang(String language) {
        String key = (language == null ? "en" : language).trim().toLowerCase(Locale.ROOT).replace('_', '-');
        if (SUBDL_CODES.containsKey(key)) return SUBDL_CODES.get(key);
        String canonical = canonicalLanguage(key);
        if (SUBDL_CODES.containsKey(canonical)) return SUBDL_CODES.get(canonical);
        return baseLanguage(canonical).toUpperCase(Locale.ROOT);
    }

    static String canonicalLanguage(String language) {
        if (language == null) return "";
        String norm = language.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        if (norm.isEmpty()) return "";
        String mapped = OS_ALIASES.get(norm);
        return mapped != null ? mapped : norm;
    }

    static boolean sameLanguage(String resultLang, String wantedLang) {
        String a = canonicalLanguage(resultLang);
        String b = canonicalLanguage(wantedLang);
        if (a.isEmpty() || b.isEmpty()) return false;
        return a.equals(b) || baseLanguage(a).equals(baseLanguage(b));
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
        Matcher m = Pattern.compile("(?i)\\.(srt|ass|ssa|vtt|sub|ttml|xml|dfxp)(?:$|[?#])").matcher(value);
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

    private static String trimToNull(String value) {
        if (value == null) return null;
        String t = value.trim();
        return t.isEmpty() ? null : t;
    }

    private static String value(SharedPreferences p, String key) {
        return trimToNull(p.getString(key, null));
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s == null ? "" : s, "UTF-8");
    }

    private static Map<String, String> headers(String... pairs) {
        Map<String, String> out = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            if (pairs[i + 1] != null && !pairs[i + 1].isEmpty()) out.put(pairs[i], pairs[i + 1]);
        }
        return out;
    }

    private static JSONObject getJson(String url, Map<String, String> headers) throws Exception {
        byte[] bytes = request(url, "GET", null, headers, MAX_JSON_BYTES);
        if (bytes == null) return null;
        try {
            return new JSONObject(new String(bytes, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }

    private static JSONObject getJsonStrict(String url, Map<String, String> headers) throws Exception {
        HttpResponse response = requestResponse(url, "GET", null, headers, MAX_JSON_BYTES);
        if (!response.isSuccessful()) {
            throw new IOException("HTTP " + response.code + " " + responseMessage(response.body));
        }
        return response.json();
    }

    private static JSONArray getJsonArrayStrict(String url, Map<String, String> headers) throws Exception {
        HttpResponse response = requestResponse(url, "GET", null, headers, MAX_JSON_BYTES);
        if (!response.isSuccessful()) {
            throw new IOException("HTTP " + response.code + " " + responseMessage(response.body));
        }
        if (response.body.length == 0) return null;
        try {
            return new JSONArray(new String(response.body, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] request(String url, String method, byte[] body,
                                  Map<String, String> headers, int limit) throws Exception {
        HttpResponse response = requestResponse(url, method, body, headers, limit);
        if (!response.isSuccessful()) {
            Log.w(TAG, "HTTP " + response.code + " from " + url);
            return null;
        }
        return response.body;
    }

    private static HttpResponse requestResponse(String url, String method, byte[] body,
                                                Map<String, String> headers, int limit) throws Exception {
        String currentUrl = url;
        String currentMethod = method;
        byte[] currentBody = body;

        for (int redirect = 0; redirect <= MAX_REDIRECTS; redirect++) {
            HttpURLConnection connection = null;
            try {
                URL parsed = new URL(currentUrl);
                connection = (HttpURLConnection) parsed.openConnection();
                connection.setRequestMethod(currentMethod);
                connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                connection.setReadTimeout(READ_TIMEOUT_MS);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("Accept", "application/json, */*");
                connection.setRequestProperty("User-Agent", "JustPlayerMorphe/1.0 (Android)");
                if (headers != null) {
                    for (Map.Entry<String, String> e : headers.entrySet()) {
                        connection.setRequestProperty(e.getKey(), e.getValue());
                    }
                }
                if (currentBody != null && !"GET".equals(currentMethod)) {
                    connection.setDoOutput(true);
                    try (OutputStream out = connection.getOutputStream()) {
                        out.write(currentBody);
                    }
                }
                int code = connection.getResponseCode();
                if (code == HttpURLConnection.HTTP_MOVED_PERM
                        || code == HttpURLConnection.HTTP_MOVED_TEMP
                        || code == HttpURLConnection.HTTP_SEE_OTHER
                        || code == 307 || code == 308) {
                    String location = connection.getHeaderField("Location");
                    if (location == null || location.trim().isEmpty()) {
                        return new HttpResponse(code, new byte[0]);
                    }
                    URL next = new URL(parsed, location.trim());
                    currentUrl = next.toString();
                    if (code != 307 && code != 308) {
                        currentMethod = "GET";
                        currentBody = null;
                    }
                    continue;
                }

                InputStream in = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
                byte[] data;
                if (in == null) {
                    data = new byte[0];
                } else {
                    try (InputStream stream = in) {
                        data = readLimited(stream, limit);
                    }
                }
                return new HttpResponse(code, data);
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
        throw new IOException("Too many HTTP redirects");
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

    private static String shortError(Exception e) {
        String msg = e.getMessage();
        return msg == null || msg.trim().isEmpty() ? e.getClass().getSimpleName() : msg.trim();
    }
}
