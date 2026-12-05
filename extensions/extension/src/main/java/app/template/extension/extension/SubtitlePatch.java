package app.template.extension.extension;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.text.method.HideReturnsTransformationMethod;
import android.text.method.PasswordTransformationMethod;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Morphe subtitle feature integration for Just Player.
 * Uses Morphe PatchInterfaces (SubtitlePlayerBridge / SubtitlePrefsBridge) to avoid
 * hardcoded R8-obfuscated class/field/method names.
 */
@SuppressWarnings({"unused", "deprecation"})
public final class SubtitlePatch {

    private static final String TAG = "MorpheSubtitles";
    private static final int REQUEST_PICK_SUBTITLE = 0x5A31;
    private static final long MAX_FILE_BYTES = 12L * 1024L * 1024L;

    private static final String PREFIX_SUBTITLE_URI = "subtitle_uri_";
    private static final String PREFIX_SUBTITLE_BASE = "subtitle_base_";
    private static final String PREFIX_TRACK = "subtitle_track_";
    private static final String PREFIX_DELAY = "subtitle_delay_";

    // Global appearance keys so user customizations survive rotation, PiP, and across videos.
    private static final String KEY_STYLE_SIZE = "global_subtitle_size";
    private static final String KEY_STYLE_COLOR = "global_subtitle_color";
    private static final String KEY_STYLE_POSITION = "global_subtitle_position";

    private static final WeakHashMap<Activity, ImageButton> BUTTONS = new WeakHashMap<>();
    private static final WeakHashMap<Activity, Object> TRACK_PLAYERS = new WeakHashMap<>();
    private static final WeakHashMap<Activity, Object> TRACK_LISTENERS = new WeakHashMap<>();
    private static final WeakHashMap<Activity, String> TRACK_VIDEO_KEYS = new WeakHashMap<>();
    private static final WeakHashMap<Activity, String> RESTORED_TRACKS = new WeakHashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private SubtitlePatch() {
    }

    // Hooked at index 0 of PlayerActivity.onCreate(). Defer decor lookup until onCreate completes.
    public static void install(Activity activity) {
        if (isActivityDead(activity)) return;
        final int[] attempts = {0};
        Runnable attach = new Runnable() {
            @Override
            public void run() {
                if (isActivityDead(activity)) return;
                if (installButton(activity)) return;
                if (++attempts[0] < 35) MAIN.postDelayed(this, 350L);
            }
        };
        MAIN.post(attach);
    }

    private static boolean installButton(Activity activity) {
        ImageButton existing = BUTTONS.get(activity);
        if (existing != null && existing.getParent() != null) return true;
        if (activity.getWindow() == null) return false;

        int subtitleId = activity.getResources().getIdentifier(
                "exo_subtitle", "id", activity.getPackageName());
        if (subtitleId == 0) return false;
        View subtitleView = activity.getWindow().getDecorView().findViewById(subtitleId);
        if (!(subtitleView instanceof ImageButton)) return false;
        if (!(subtitleView.getParent() instanceof ViewGroup)) return false;

        ViewGroup row = (ViewGroup) subtitleView.getParent();
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if ("morphe_subtitle_search".equals(child.getTag())) {
                if (child instanceof ImageButton) BUTTONS.put(activity, (ImageButton) child);
                return true;
            }
        }

        ImageButton original = (ImageButton) subtitleView;
        ImageButton button = new ImageButton(activity);
        button.setTag("morphe_subtitle_search");
        button.setContentDescription("Search and manage subtitles");
        button.setImageResource(android.R.drawable.ic_menu_search);
        button.setScaleType(original.getScaleType());
        button.setPadding(original.getPaddingLeft(), original.getPaddingTop(),
                original.getPaddingRight(), original.getPaddingBottom());
        button.setMinimumWidth(original.getMinimumWidth());
        button.setMinimumHeight(original.getMinimumHeight());
        button.setBackground(cloneDrawable(original.getBackground(), activity));
        ColorStateList tint = original.getImageTintList();
        if (tint != null) button.setImageTintList(tint);
        button.setFocusable(true);
        button.setClickable(true);

        ViewGroup.LayoutParams old = original.getLayoutParams();
        ViewGroup.LayoutParams params;
        if (old instanceof LinearLayout.LayoutParams) {
            params = new LinearLayout.LayoutParams((LinearLayout.LayoutParams) old);
        } else if (old != null) {
            params = new ViewGroup.LayoutParams(old.width, old.height);
        } else {
            params = new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }

        int index = row.indexOfChild(original);
        row.addView(button, index < 0 ? row.getChildCount() : index + 1, params);
        button.setOnClickListener(v -> showMainMenu(activity));
        BUTTONS.put(activity, button);
        return true;
    }

    private static Drawable cloneDrawable(Drawable original, Context context) {
        if (original == null || original.getConstantState() == null) return null;
        try {
            return original.getConstantState().newDrawable(context.getResources()).mutate();
        } catch (Exception ignored) {
            return null;
        }
    }

    public static void onInitializePlayer(Activity activity) {
        if (isActivityDead(activity)) return;
        detachTrackObserver(activity);
        String video = currentVideoKey(activity);
        if (video == null) return;

        SharedPreferences prefs = SubtitleNetwork.prefs(activity);
        String savedUri = prefs.getString(PREFIX_SUBTITLE_URI + video, null);
        String savedTrack = prefs.getString(PREFIX_TRACK + video, null);
        if (savedUri != null && !savedUri.isEmpty()) {
            Uri uri = Uri.parse(savedUri);
            if (isReadableUri(activity, uri)) {
                if ("#none".equals(savedTrack)) {
                    if (currentSubtitleUri(activity) != null) updatePrefsSubtitle(activity, null);
                } else {
                    Uri current = currentSubtitleUri(activity);
                    if (current == null || !current.equals(uri)) updatePrefsSubtitle(activity, uri);
                    if (savedTrack == null) {
                        prefs.edit().putString(PREFIX_TRACK + video, "#external").apply();
                    }
                }
            } else {
                prefs.edit().remove(PREFIX_SUBTITLE_URI + video)
                        .remove(PREFIX_SUBTITLE_BASE + video)
                        .remove(PREFIX_TRACK + video).apply();
            }
        } else {
            Uri current = currentSubtitleUri(activity);
            if (current != null && isReadableUri(activity, current)
                    && !"#none".equals(savedTrack)) {
                prefs.edit().putString(PREFIX_SUBTITLE_URI + video, current.toString())
                        .putString(PREFIX_TRACK + video, "#external").apply();
            }
        }

        MAIN.postDelayed(() -> attachTrackObserver(activity, video, 0), 700L);
        MAIN.postDelayed(() -> applySubtitleStyle(activity), 900L);
    }

    // Hooked at index 0 of updateSubtitleStyle / setSubtitleTextSize; posts until stock update finishes.
    public static void onSubtitleStyleApplied(Activity activity) {
        if (isActivityDead(activity)) return;
        MAIN.post(() -> applySubtitleStyle(activity));
    }

    private static void detachTrackObserver(Activity activity) {
        Object player = TRACK_PLAYERS.remove(activity);
        Object listener = TRACK_LISTENERS.remove(activity);
        TRACK_VIDEO_KEYS.remove(activity);
        RESTORED_TRACKS.remove(activity);
        if (player == null || listener == null) return;
        try {
            Class<?> listenerType = Class.forName("androidx.media3.common.Player$Listener");
            player.getClass().getMethod("removeListener", listenerType).invoke(player, listener);
        } catch (Exception ignored) {
        }
    }

    private static void attachTrackObserver(Activity activity, String video, int attempt) {
        if (isActivityDead(activity)) return;
        try {
            Object playerView = getPlayerView(activity);
            if (playerView == null) return;
            Object player = getPlayerFromView(playerView);
            if (player == null) {
                if (attempt < 20) {
                    MAIN.postDelayed(() -> attachTrackObserver(activity, video, attempt + 1), 350L);
                }
                return;
            }

            Object oldPlayer = TRACK_PLAYERS.get(activity);
            Object oldListener = TRACK_LISTENERS.get(activity);
            String oldVideo = TRACK_VIDEO_KEYS.get(activity);
            if (oldPlayer == player && oldListener != null && video.equals(oldVideo)) {
                restoreTrackSelection(activity, player, video, 0);
                return;
            }
            if (oldPlayer != null && oldListener != null) {
                RESTORED_TRACKS.remove(activity);
                try {
                    Class<?> listenerType = Class.forName("androidx.media3.common.Player$Listener");
                    oldPlayer.getClass().getMethod("removeListener", listenerType).invoke(oldPlayer, oldListener);
                } catch (Exception ignored) {
                }
            }

            Class<?> listenerType = Class.forName("androidx.media3.common.Player$Listener");
            Object listener = Proxy.newProxyInstance(
                    activity.getClassLoader(), new Class<?>[]{listenerType},
                    (proxy, method, args) -> {
                        String name = method.getName();
                        if ("onTracksChanged".equals(name)) {
                            Object currentPlayer = TRACK_PLAYERS.get(activity);
                            String activeVideo = TRACK_VIDEO_KEYS.get(activity);
                            if (currentPlayer != null && video.equals(activeVideo)) {
                                String saved = SubtitleNetwork.prefs(activity)
                                        .getString(PREFIX_TRACK + video, null);
                                if (saved != null && !"#external".equals(saved)) {
                                    if (!restoreTrackSelection(activity, currentPlayer, video, 0)) return null;
                                }
                                captureSelectedTrack(activity, currentPlayer, video);
                            }
                        }
                        if ("toString".equals(name)) return "MorpheSubtitleTrackListener";
                        if ("hashCode".equals(name)) return System.identityHashCode(proxy);
                        if ("equals".equals(name)) return proxy == (args == null ? null : args[0]);
                        return primitiveDefault(method.getReturnType());
                    });
            player.getClass().getMethod("addListener", listenerType).invoke(player, listener);
            TRACK_PLAYERS.put(activity, player);
            TRACK_LISTENERS.put(activity, listener);
            TRACK_VIDEO_KEYS.put(activity, video);
            if (restoreTrackSelection(activity, player, video, 0)) {
                captureSelectedTrack(activity, player, video);
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not observe Media3 subtitle tracks", e);
        }
    }

    private static Object primitiveDefault(Class<?> type) {
        if (!type.isPrimitive() || type == Void.TYPE) return null;
        if (type == Boolean.TYPE) return false;
        if (type == Character.TYPE) return '\0';
        if (type == Byte.TYPE) return (byte) 0;
        if (type == Short.TYPE) return (short) 0;
        if (type == Integer.TYPE) return 0;
        if (type == Long.TYPE) return 0L;
        if (type == Float.TYPE) return 0f;
        if (type == Double.TYPE) return 0d;
        return null;
    }

    private static final class SubtitleTrack {
        Object mediaTrackGroup;
        int index;
        boolean selected;
        String key;
    }

    private static List<SubtitleTrack> readTextTracks(Object player) throws Exception {
        List<SubtitleTrack> result = new ArrayList<>();
        Object tracks = player.getClass().getMethod("getCurrentTracks").invoke(player);
        Object groupsObject = tracks.getClass().getMethod("getGroups").invoke(tracks);
        if (!(groupsObject instanceof Iterable)) return result;
        for (Object group : (Iterable<?>) groupsObject) {
            int type = ((Number) group.getClass().getMethod("getType").invoke(group)).intValue();
            if (type != 3) continue; // C.TRACK_TYPE_TEXT
            int length = getGroupLength(group);
            for (int i = 0; i < length; i++) {
                SubtitleTrack item = new SubtitleTrack();
                item.mediaTrackGroup = group.getClass().getMethod("getMediaTrackGroup").invoke(group);
                item.index = i;
                item.selected = Boolean.TRUE.equals(group.getClass()
                        .getMethod("isTrackSelected", int.class).invoke(group, i));
                Object format = group.getClass().getMethod("getTrackFormat", int.class).invoke(group, i);
                item.key = formatKey(format);
                result.add(item);
            }
        }
        return result;
    }

    private static String formatKey(Object format) {
        String id = stringField(format, "id");
        if (id != null && !id.isEmpty()) return "id:" + id;
        return "meta:" + nullToEmpty(stringField(format, "sampleMimeType")) + "|"
                + nullToEmpty(stringField(format, "language")) + "|"
                + nullToEmpty(stringField(format, "label"));
    }

    private static String stringField(Object object, String name) {
        try {
            Object value = getFieldValue(object, name);
            return value == null ? null : String.valueOf(value);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static int getIntField(Object object, String name, int fallback) {
        try {
            Object value = getFieldValue(object, name);
            return value instanceof Number ? ((Number) value).intValue() : fallback;
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static int getGroupLength(Object group) {
        try {
            Object value = group.getClass().getMethod("getLength").invoke(group);
            if (value instanceof Number) return ((Number) value).intValue();
        } catch (Exception ignored) {
        }
        return getIntField(group, "length", 0);
    }

    private static void captureSelectedTrack(Activity activity, Object player, String video) {
        if (activity == null || video == null) return;
        SharedPreferences prefs = SubtitleNetwork.prefs(activity);
        try {
            List<SubtitleTrack> tracks = readTextTracks(player);
            if (tracks.isEmpty()) return;
            String selected = "#none";
            for (SubtitleTrack track : tracks) {
                if (track.selected) {
                    selected = track.key;
                    break;
                }
            }
            prefs.edit().putString(PREFIX_TRACK + video, selected).apply();
        } catch (Exception e) {
            Log.w(TAG, "Could not remember selected subtitle track", e);
        }
    }

    private static boolean restoreTrackSelection(Activity activity, Object player,
                                                 String video, int attempt) {
        if (isActivityDead(activity) || player == null || video == null || attempt > 16) return false;
        String saved = SubtitleNetwork.prefs(activity).getString(PREFIX_TRACK + video, null);
        if (saved == null || "#external".equals(saved)) return true;
        if (saved.equals(RESTORED_TRACKS.get(activity))) return true;
        try {
            List<SubtitleTrack> tracks = readTextTracks(player);
            if (tracks.isEmpty()) {
                MAIN.postDelayed(() -> restoreTrackSelection(activity, player, video, attempt + 1), 350L);
                return false;
            }
            if ("#none".equals(saved)) {
                RESTORED_TRACKS.put(activity, saved);
                setTextTrackDisabled(player, true);
                return true;
            }
            for (SubtitleTrack track : tracks) {
                if (saved.equals(track.key)) {
                    RESTORED_TRACKS.put(activity, saved);
                    applyTrackOverride(player, track);
                    return true;
                }
            }
            return false;
        } catch (Exception e) {
            Log.w(TAG, "Could not restore embedded subtitle", e);
            RESTORED_TRACKS.remove(activity);
            return false;
        }
    }

    private static void setTextTrackDisabled(Object player, boolean disabled) throws Exception {
        Object parameters = player.getClass().getMethod("getTrackSelectionParameters").invoke(player);
        Object builder = parameters.getClass().getMethod("buildUpon").invoke(parameters);
        builder.getClass().getMethod("setTrackTypeDisabled", int.class, boolean.class)
                .invoke(builder, 3, disabled);
        Object updated = builder.getClass().getMethod("build").invoke(builder);
        setPlayerTrackSelectionParameters(player, updated);
    }

    private static void setPlayerTrackSelectionParameters(Object player, Object parameters)
            throws Exception {
        Class<?> parameterType = Class.forName("androidx.media3.common.TrackSelectionParameters");
        player.getClass().getMethod("setTrackSelectionParameters", parameterType)
                .invoke(player, parameters);
    }

    private static void applyTrackOverride(Object player, SubtitleTrack track) throws Exception {
        setTextTrackDisabled(player, false);
        Class<?> trackGroupClass = Class.forName("androidx.media3.common.TrackGroup");
        Class<?> overrideClass = Class.forName("androidx.media3.common.TrackSelectionOverride");
        Constructor<?> constructor = overrideClass.getConstructor(trackGroupClass, List.class);
        Object override = constructor.newInstance(
                track.mediaTrackGroup, Collections.singletonList(Integer.valueOf(track.index)));
        Object parameters = player.getClass().getMethod("getTrackSelectionParameters").invoke(player);
        Object builder = parameters.getClass().getMethod("buildUpon").invoke(parameters);
        try {
            builder.getClass().getMethod("setOverrideForType", overrideClass).invoke(builder, override);
        } catch (NoSuchMethodException ignored) {
            builder.getClass().getMethod("addOverride", overrideClass).invoke(builder, override);
        }
        Object updated = builder.getClass().getMethod("build").invoke(builder);
        setPlayerTrackSelectionParameters(player, updated);
    }

    public static boolean handleActivityResult(Activity activity, int requestCode,
                                               int resultCode, Intent data) {
        if (requestCode != REQUEST_PICK_SUBTITLE) return false;
        if (isActivityDead(activity)) return true;
        if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                activity.getContentResolver().takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            attachExternalSubtitle(activity, uri, "Local subtitle");
        }
        return true;
    }

    private static void showMainMenu(Activity activity) {
        if (isActivityDead(activity)) return;
        final String[] items = {
                "Search online subtitles",
                "Open subtitle file",
                "Turn subtitles off",
                "Subtitle delay",
                "Subtitle appearance",
                "API keys and Stremio addons",
                "Use saved subtitle for this video"
        };
        dialogBuilder(activity)
                .setTitle("Subtitles")
                .setItems(items, (dialog, which) -> {
                    switch (which) {
                        case 0: showSearchPrompt(activity); break;
                        case 1: openSubtitlePicker(activity); break;
                        case 2: turnSubtitlesOff(activity); break;
                        case 3: showDelayDialog(activity); break;
                        case 4: showAppearanceMenu(activity); break;
                        case 5: showApiSettings(activity); break;
                        case 6: restoreSavedSubtitle(activity); break;
                        default: break;
                    }
                }).show();
    }

    private static void openSubtitlePicker(Activity activity) {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                    "application/x-subrip", "text/plain", "text/vtt", "application/vtt",
                    "application/ass", "application/ssa", "text/x-ssa", "application/octet-stream",
                    "application/ttml+xml"
            });
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            activity.startActivityForResult(intent, REQUEST_PICK_SUBTITLE);
        } catch (Exception e) {
            toast(activity, "Could not open the subtitle picker");
        }
    }

    private static void showSearchPrompt(Activity activity) {
        LinearLayout layout = vertical(activity);
        TextView label = new TextView(activity);
        label.setText("Movie or series name (optional: S01E02, year)");
        layout.addView(label);
        EditText title = new EditText(activity);
        title.setSingleLine(true);
        title.setHint("Leave as detected from filename");
        String detected = detectedFilename(activity);
        title.setText(detected);
        layout.addView(title);

        TextView languageLabel = new TextView(activity);
        languageLabel.setText("Subtitle language code (en, pt-br, hi, ur, fr…)");
        languageLabel.setPadding(0, dp(activity, 10), 0, 0);
        layout.addView(languageLabel);
        EditText language = new EditText(activity);
        language.setSingleLine(true);
        language.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        String deviceLanguage = Locale.getDefault().getLanguage();
        language.setText(deviceLanguage == null || deviceLanguage.isEmpty() ? "en" : deviceLanguage);
        layout.addView(language);

        dialogBuilder(activity)
                .setTitle("Find subtitles")
                .setView(wrapScroll(activity, layout))
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Search", (d, w) -> {
                    String query = title.getText().toString().trim();
                    String lang = language.getText().toString().trim();
                    if (query.isEmpty()) query = detectedFilename(activity);
                    if (query.isEmpty()) {
                        toast(activity, "Could not identify the video filename");
                        return;
                    }
                    if (lang.isEmpty()) lang = "en";
                    searchOnline(activity, query, lang.toLowerCase(Locale.ROOT));
                }).show();
    }

    private static void searchOnline(Activity activity, String query, String language) {
        ProgressDialog progress = showProgress(activity, "Identifying video and searching subtitle providers…");
        final Activity owner = activity;
        new Thread(() -> {
            SubtitleNetwork.Identity identity;
            SubtitleNetwork.SearchResponse response = new SubtitleNetwork.SearchResponse();
            String failure = null;
            try {
                identity = SubtitleNetwork.identify(owner, detectedFilename(owner), query, language);
                response = SubtitleNetwork.search(owner, identity, language);
                if (response.results.isEmpty()) {
                    if (!response.errors.isEmpty()) {
                        StringBuilder sb = new StringBuilder("No subtitles found.\n\nProvider errors:\n");
                        for (String err : response.errors) sb.append("• ").append(err).append('\n');
                        failure = sb.toString().trim();
                    } else {
                        failure = "No subtitles found. Check your API keys, addon URLs, title and language.";
                    }
                }
            } catch (Exception e) {
                identity = SubtitleNetwork.parseFilename(query);
                failure = "Subtitle search failed: " + safeMessage(e);
                Log.e(TAG, "Search failed", e);
            }
            final SubtitleNetwork.Identity finalIdentity = identity;
            final List<SubtitleNetwork.Result> finalResults = response.results;
            final String finalFailure = failure;
            MAIN.post(() -> {
                safeDismiss(progress);
                if (isActivityDead(owner)) return;
                if (finalResults.isEmpty()) {
                    dialogBuilder(owner).setTitle("Subtitles")
                            .setMessage(finalFailure == null ? "No subtitles found." : finalFailure)
                            .setPositiveButton("OK", null)
                            .setNeutralButton("API settings", (d, w) -> showApiSettings(owner))
                            .show();
                    return;
                }
                showSearchResults(owner, finalIdentity, finalResults);
            });
        }, "MorpheSubtitleSearch").start();
    }

    private static void showSearchResults(Activity activity, SubtitleNetwork.Identity identity,
                                          List<SubtitleNetwork.Result> results) {
        CharSequence[] labels = new CharSequence[results.size()];
        for (int i = 0; i < results.size(); i++) labels[i] = results.get(i).label();
        String heading = identity == null ? "Subtitles" : identity.title
                + (identity.year == null ? "" : " (" + identity.year + ")")
                + (identity.series && identity.season != null && identity.episode != null
                ? " · S" + twoDigits(identity.season) + "E" + twoDigits(identity.episode) : "");
        dialogBuilder(activity)
                .setTitle(heading)
                .setItems(labels, (d, which) -> downloadAndAttach(activity, results.get(which)))
                .setNegativeButton("Close", null)
                .show();
    }

    private static void downloadAndAttach(Activity activity, SubtitleNetwork.Result result) {
        ProgressDialog progress = showProgress(activity, "Downloading subtitle from " + result.provider + "…");
        new Thread(() -> {
            byte[] bytes = null;
            String error = null;
            try {
                bytes = SubtitleNetwork.download(activity, result);
                if (bytes == null || bytes.length == 0) error = "The provider did not return a subtitle file.";
            } catch (Exception e) {
                error = "Download failed: " + safeMessage(e);
                Log.e(TAG, "Download failed", e);
            }
            final byte[] data = bytes;
            final String finalError = error;
            MAIN.post(() -> {
                safeDismiss(progress);
                if (isActivityDead(activity)) return;
                if (data == null) {
                    toast(activity, finalError == null ? "Download failed" : finalError);
                    return;
                }
                String ext = result.extension == null || "zip".equalsIgnoreCase(result.extension)
                        ? "srt" : result.extension;
                Uri uri = writeSubtitle(activity, data, ext, result.release, result.language);
                if (uri == null) {
                    toast(activity, "Could not save downloaded subtitle");
                    return;
                }
                attachExternalSubtitle(activity, uri, result.provider + " subtitle", result.language);
            });
        }, "MorpheSubtitleDownload").start();
    }

    private static void showApiSettings(Activity activity) {
        SharedPreferences prefs = SubtitleNetwork.prefs(activity);
        LinearLayout layout = vertical(activity);

        CheckBox showSecrets = new CheckBox(activity);
        showSecrets.setText("Show API keys and password");
        showSecrets.setChecked(false);
        showSecrets.setPadding(0, dp(activity, 2), 0, dp(activity, 6));
        layout.addView(showSecrets);

        EditText opens = addSettingField(activity, layout,
                "OpenSubtitles API key",
                "Free from opensubtitles.com -> My Account -> API Consumers (not your password)",
                "32-char API Consumer key",
                prefs.getString(SubtitleNetwork.OPENSUBTITLES_KEY, ""), true);

        EditText osUser = addSettingField(activity, layout,
                "OpenSubtitles username (optional)",
                "Optional opensubtitles.com account for 20 downloads/day (still requires API key above)",
                "opensubtitles.com username",
                prefs.getString(SubtitleNetwork.OPENSUBTITLES_USER, ""), false);

        EditText osPassword = addSettingField(activity, layout,
                "OpenSubtitles password (optional)",
                null,
                "opensubtitles.com password",
                prefs.getString(SubtitleNetwork.OPENSUBTITLES_PASSWORD, ""), true);

        EditText tmdb = addSettingField(activity, layout,
                "TMDB API key (optional)",
                "Free from themoviedb.org -> Settings -> API (improves matching; Cinemeta works without a key)",
                "TMDB API key (v3 auth)",
                prefs.getString(SubtitleNetwork.TMDB_KEY, ""), true);

        EditText subdl = addSettingField(activity, layout,
                "SubDL API key",
                "Free from subdl.com/panel/api",
                "SubDL API key",
                prefs.getString(SubtitleNetwork.SUBDL_KEY, ""), true);

        EditText wyzie = addSettingField(activity, layout,
                "Wyzie API key",
                "Free from sub.wyzie.io/redeem",
                "Wyzie API key",
                prefs.getString(SubtitleNetwork.WYZIE_KEY, ""), true);

        final EditText[] secretInputs = {opens, osPassword, tmdb, subdl, wyzie};
        showSecrets.setOnCheckedChangeListener((buttonView, isChecked) -> {
            for (EditText field : secretInputs) {
                int selStart = field.getSelectionStart();
                int selEnd = field.getSelectionEnd();
                field.setTransformationMethod(isChecked
                        ? HideReturnsTransformationMethod.getInstance()
                        : PasswordTransformationMethod.getInstance());
                if (selStart >= 0 && selEnd >= selStart) {
                    field.setSelection(selStart, selEnd);
                }
            }
        });

        TextView addonLabel = new TextView(activity);
        addonLabel.setText("Stremio addon URLs (one per line, max 5). Default OpenSubtitles addon needs no API key:");
        addonLabel.setPadding(0, dp(activity, 10), 0, dp(activity, 4));
        layout.addView(addonLabel);
        EditText addons = new EditText(activity);
        addons.setMinLines(2);
        addons.setMaxLines(5);
        addons.setGravity(Gravity.TOP | Gravity.START);
        addons.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        addons.setText(prefs.getString(SubtitleNetwork.ADDONS, SubtitleNetwork.DEFAULT_ADDON));
        layout.addView(addons);

        AlertDialog dialog = dialogBuilder(activity)
                .setTitle("Subtitle providers and API keys")
                .setView(wrapScroll(activity, layout))
                .setNeutralButton("Test keys", null)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> {
                    SharedPreferences.Editor e = prefs.edit();
                    putOrRemove(e, SubtitleNetwork.TMDB_KEY, tmdb.getText().toString());
                    putOrRemove(e, SubtitleNetwork.OPENSUBTITLES_KEY, opens.getText().toString());
                    putOrRemove(e, SubtitleNetwork.OPENSUBTITLES_USER, osUser.getText().toString());
                    putOrRemove(e, SubtitleNetwork.OPENSUBTITLES_PASSWORD, osPassword.getText().toString());
                    putOrRemove(e, SubtitleNetwork.SUBDL_KEY, subdl.getText().toString());
                    putOrRemove(e, SubtitleNetwork.WYZIE_KEY, wyzie.getText().toString());
                    putOrRemove(e, SubtitleNetwork.ADDONS, addons.getText().toString());
                    e.apply();
                    SubtitleNetwork.resetOpenSubtitlesSession();
                    toast(activity, "Subtitle provider settings saved");
                })
                .create();
        dialog.show();

        // Keep settings dialog open while testing the entered keys/credentials.
        dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener(v -> {
            final String tmdbVal = tmdb.getText().toString();
            final String osKeyVal = opens.getText().toString();
            final String osUserVal = osUser.getText().toString();
            final String osPassVal = osPassword.getText().toString();
            final String subdlVal = subdl.getText().toString();
            final String wyzieVal = wyzie.getText().toString();
            final String addonsVal = addons.getText().toString();

            ProgressDialog progress = showProgress(activity, "Testing API keys and logins…");
            new Thread(() -> {
                String result = SubtitleNetwork.testAllSettings(
                        tmdbVal, osKeyVal, osUserVal, osPassVal, subdlVal, wyzieVal, addonsVal);
                MAIN.post(() -> {
                    safeDismiss(progress);
                    if (isActivityDead(activity)) return;
                    dialogBuilder(activity)
                            .setTitle("Provider check")
                            .setMessage(result)
                            .setPositiveButton("OK", null)
                            .show();
                });
            }, "MorpheSubtitleKeyCheck").start();
        });
    }

    private static EditText addSettingField(Activity activity, LinearLayout layout,
                                            String label, String helper, String hint,
                                            String initial, boolean secret) {
        TextView text = new TextView(activity);
        text.setText(label);
        text.setPadding(0, dp(activity, 8), 0, 0);
        layout.addView(text);
        if (helper != null && !helper.isEmpty()) {
            TextView sub = new TextView(activity);
            sub.setText(helper);
            sub.setTextSize(12f);
            sub.setTextColor(0xFFB0B0B0);
            sub.setPadding(0, dp(activity, 2), 0, 0);
            layout.addView(sub);
        }
        EditText input = new EditText(activity);
        input.setSingleLine(true);
        if (hint != null) input.setHint(hint);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        if (secret) {
            input.setTransformationMethod(PasswordTransformationMethod.getInstance());
        }
        input.setText(initial == null ? "" : initial);
        layout.addView(input);
        return input;
    }

    private static void showDelayDialog(Activity activity) {
        String video = currentVideoKey(activity);
        if (video == null) {
            toast(activity, "No video is active");
            return;
        }
        SharedPreferences prefs = SubtitleNetwork.prefs(activity);
        long current = prefs.getLong(PREFIX_DELAY + video, 0L);
        EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setHint("For example: 1.5 or -0.5");
        input.setText(new DecimalFormat("0.###").format(current / 1000.0));
        dialogBuilder(activity)
                .setTitle("Subtitle delay (seconds)")
                .setMessage("Positive values display subtitles later; negative values display them earlier. Adjusts external SRT/VTT/ASS/SSA files.")
                .setView(input)
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Reset", (d, w) -> applyDelay(activity, 0L))
                .setPositiveButton("Apply", (d, w) -> {
                    try {
                        double seconds = Double.parseDouble(input.getText().toString().trim());
                        long ms = Math.max(-600000L, Math.min(600000L, Math.round(seconds * 1000.0)));
                        applyDelay(activity, ms);
                    } catch (Exception e) {
                        toast(activity, "Enter a valid number of seconds");
                    }
                }).show();
    }

    private static void applyDelay(Activity activity, long delayMs) {
        String video = currentVideoKey(activity);
        if (video == null) return;
        SharedPreferences prefs = SubtitleNetwork.prefs(activity);
        String baseString = prefs.getString(PREFIX_SUBTITLE_BASE + video, null);
        if (baseString == null) {
            Uri current = currentSubtitleUri(activity);
            if (current == null) {
                toast(activity, "Select an external subtitle first. Embedded subtitles cannot be shifted.");
                return;
            }
            baseString = current.toString();
        }
        Uri base = Uri.parse(baseString);
        final long amount = delayMs;
        ProgressDialog progress = showProgress(activity, "Applying subtitle delay…");
        new Thread(() -> {
            Uri adjusted = null;
            String error = null;
            try {
                byte[] original = normalizeSubtitleText(readUri(activity, base));
                String ext = extension(activity, base);
                byte[] result = shiftSubtitle(original, ext, amount);
                if (result == null) {
                    throw new IllegalArgumentException(
                            "Delay only supports external SRT, VTT, ASS, or SSA subtitles");
                }
                adjusted = writeSubtitle(activity, result, ext, "delayed_subtitle", null);
                if (adjusted == null) throw new IllegalStateException("Could not save adjusted subtitle");
                cleanupOldSubtitles(activity, video, base, adjusted);
            } catch (Exception e) {
                error = safeMessage(e);
            }
            final Uri finalUri = adjusted;
            final String finalError = error;
            MAIN.post(() -> {
                safeDismiss(progress);
                if (isActivityDead(activity)) return;
                if (finalUri == null) {
                    toast(activity, finalError == null ? "Could not apply delay" : finalError);
                    return;
                }
                prefs.edit().putLong(PREFIX_DELAY + video, amount).apply();
                attachPreparedSubtitle(activity, finalUri, base, "Subtitle delay applied", true);
            });
        }, "MorpheSubtitleDelay").start();
    }

    private static void showAppearanceMenu(Activity activity) {
        String[] items = {"Text size", "Text colour", "Vertical position", "Reset appearance"};
        dialogBuilder(activity).setTitle("Subtitle appearance")
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0: chooseSize(activity); break;
                        case 1: chooseColor(activity); break;
                        case 2: choosePosition(activity); break;
                        case 3: resetAppearance(activity); break;
                        default: break;
                    }
                }).show();
    }

    private static void chooseSize(Activity activity) {
        SharedPreferences prefs = SubtitleNetwork.prefs(activity);
        int current = prefs.getInt(KEY_STYLE_SIZE, 100);
        String[] values = {"75%", "90%", "100%", "110%", "125%", "140%", "160%"};
        int[] numbers = {75, 90, 100, 110, 125, 140, 160};
        int selected = 2;
        for (int i = 0; i < numbers.length; i++) if (numbers[i] == current) selected = i;
        dialogBuilder(activity).setTitle("Subtitle text size")
                .setSingleChoiceItems(values, selected, (d, w) -> {
                    prefs.edit().putInt(KEY_STYLE_SIZE, numbers[w]).apply();
                    d.dismiss();
                    applySubtitleStyle(activity);
                }).setNegativeButton("Cancel", null).show();
    }

    private static void chooseColor(Activity activity) {
        SharedPreferences prefs = SubtitleNetwork.prefs(activity);
        String[] labels = {"White", "Yellow", "Cyan", "Green"};
        int[] colors = {Color.WHITE, Color.YELLOW, Color.CYAN, Color.GREEN};
        int current = prefs.getInt(KEY_STYLE_COLOR, Color.WHITE);
        int selected = 0;
        for (int i = 0; i < colors.length; i++) if (colors[i] == current) selected = i;
        dialogBuilder(activity).setTitle("Subtitle text colour")
                .setSingleChoiceItems(labels, selected, (d, w) -> {
                    prefs.edit().putInt(KEY_STYLE_COLOR, colors[w]).apply();
                    d.dismiss();
                    applySubtitleStyle(activity);
                }).setNegativeButton("Cancel", null).show();
    }

    private static void choosePosition(Activity activity) {
        SharedPreferences prefs = SubtitleNetwork.prefs(activity);
        int current = prefs.getInt(KEY_STYLE_POSITION, 8);
        String[] labels = {"Near bottom", "Low", "Middle", "High"};
        int[] values = {4, 8, 16, 25};
        int selected = 1;
        for (int i = 0; i < values.length; i++) if (values[i] == current) selected = i;
        dialogBuilder(activity).setTitle("Subtitle vertical position")
                .setSingleChoiceItems(labels, selected, (d, w) -> {
                    prefs.edit().putInt(KEY_STYLE_POSITION, values[w]).apply();
                    d.dismiss();
                    applySubtitleStyle(activity);
                }).setNegativeButton("Cancel", null).show();
    }

    private static void resetAppearance(Activity activity) {
        SubtitleNetwork.prefs(activity).edit()
                .remove(KEY_STYLE_SIZE)
                .remove(KEY_STYLE_COLOR)
                .remove(KEY_STYLE_POSITION)
                .apply();
        applySubtitleStyle(activity);
    }

    private static void applySubtitleStyle(Activity activity) {
        if (isActivityDead(activity)) return;
        SharedPreferences prefs = SubtitleNetwork.prefs(activity);
        boolean hasCustom = prefs.contains(KEY_STYLE_SIZE)
                || prefs.contains(KEY_STYLE_COLOR)
                || prefs.contains(KEY_STYLE_POSITION);
        if (!hasCustom) return;

        try {
            Object playerView = getPlayerView(activity);
            if (playerView == null) return;
            Method getSubtitleView = playerView.getClass().getMethod("getSubtitleView");
            Object subtitleView = getSubtitleView.invoke(playerView);
            if (subtitleView == null) return;

            int size = prefs.getInt(KEY_STYLE_SIZE, 100);
            int color = prefs.getInt(KEY_STYLE_COLOR, Color.WHITE);
            int position = prefs.getInt(KEY_STYLE_POSITION, 8);

            try {
                Field baseField = subtitleView.getClass().getField("DEFAULT_TEXT_SIZE_FRACTION");
                float base = baseField.getFloat(null);
                subtitleView.getClass().getMethod("setFractionalTextSize", float.class)
                        .invoke(subtitleView, base * (size / 100.0f));
            } catch (Exception ignored) {
            }
            try {
                subtitleView.getClass().getMethod("setBottomPaddingFraction", float.class)
                        .invoke(subtitleView, Math.max(0.02f, Math.min(0.35f, position / 100.0f)));
            } catch (Exception ignored) {
            }
            try {
                subtitleView.getClass().getMethod("setApplyEmbeddedStyles", boolean.class)
                        .invoke(subtitleView, false);
                subtitleView.getClass().getMethod("setApplyEmbeddedFontSizes", boolean.class)
                        .invoke(subtitleView, false);
            } catch (Exception ignored) {
            }
            try {
                Class<?> styleClass = Class.forName("androidx.media3.ui.CaptionStyleCompat");
                Constructor<?> constructor = styleClass.getConstructor(
                        int.class, int.class, int.class, int.class, int.class, Typeface.class);
                int outlineType = styleClass.getField("EDGE_TYPE_OUTLINE").getInt(null);
                Object style = constructor.newInstance(color, Color.TRANSPARENT,
                        Color.TRANSPARENT, outlineType, Color.BLACK, Typeface.DEFAULT_BOLD);
                subtitleView.getClass().getMethod("setStyle", styleClass).invoke(subtitleView, style);
            } catch (Exception ignored) {
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not apply subtitle appearance", e);
        }
    }

    private static void turnSubtitlesOff(Activity activity) {
        String video = currentVideoKey(activity);
        if (video != null) {
            SubtitleNetwork.prefs(activity).edit()
                    .putString(PREFIX_TRACK + video, "#none")
                    .apply();
        }
        try {
            reloadWithSubtitle(activity, null, true);
        } catch (Exception e) {
            toast(activity, "Could not disable the subtitle track");
        }
    }

    private static void restoreSavedSubtitle(Activity activity) {
        String video = currentVideoKey(activity);
        if (video == null) return;
        SharedPreferences prefs = SubtitleNetwork.prefs(activity);
        String value = prefs.getString(PREFIX_SUBTITLE_URI + video, null);
        if (value == null) {
            toast(activity, "No subtitle has been saved for this video");
            return;
        }
        Uri uri = Uri.parse(value);
        if (!isReadableUri(activity, uri)) {
            toast(activity, "Saved subtitle file is no longer available");
            return;
        }
        prefs.edit().putString(PREFIX_TRACK + video, "#external").apply();
        reloadWithSubtitle(activity, uri, true);
    }

    private static void attachExternalSubtitle(Activity activity, Uri source, String sourceName) {
        attachExternalSubtitle(activity, source, sourceName, null);
    }

    private static void attachExternalSubtitle(Activity activity, Uri source,
                                               String sourceName, String languageTag) {
        if (source == null || isActivityDead(activity)) return;
        ProgressDialog progress = showProgress(activity, "Preparing subtitle…");
        new Thread(() -> {
            Uri playable = null;
            Uri base = null;
            String error = null;
            try {
                byte[] bytes = normalizeSubtitleText(readUri(activity, source));
                String ext = extension(activity, source);
                base = writeSubtitle(activity, bytes, ext, sourceName + "_original", languageTag);
                if (base == null) throw new IllegalStateException("Could not copy subtitle");
                String video = currentVideoKey(activity);
                long delay = video == null ? 0L : SubtitleNetwork.prefs(activity).getLong(PREFIX_DELAY + video, 0L);
                byte[] shifted = delay == 0L ? bytes : shiftSubtitle(bytes, ext, delay);
                if (shifted == null) {
                    shifted = bytes;
                    if (video != null) {
                        SubtitleNetwork.prefs(activity).edit().putLong(PREFIX_DELAY + video, 0L).apply();
                    }
                }
                playable = writeSubtitle(activity, shifted, ext, sourceName, languageTag);
                if (playable == null) throw new IllegalStateException("Could not prepare subtitle");
                cleanupOldSubtitles(activity, video, base, playable);
            } catch (Exception e) {
                error = safeMessage(e);
            }
            final Uri finalPlayable = playable;
            final Uri finalBase = base;
            final String finalError = error;
            MAIN.post(() -> {
                safeDismiss(progress);
                if (isActivityDead(activity)) return;
                if (finalPlayable == null) {
                    toast(activity, finalError == null ? "Could not prepare subtitle" : finalError);
                    return;
                }
                boolean hasActivePlayer = getPlayerFromView(getPlayerView(activity)) != null;
                attachPreparedSubtitle(activity, finalPlayable, finalBase, "Subtitle loaded", hasActivePlayer);
            });
        }, "MorpheSubtitleFile").start();
    }

    private static void attachPreparedSubtitle(Activity activity, Uri playable, Uri base,
                                               String message, boolean reloadNow) {
        String video = currentVideoKey(activity);
        if (video != null) {
            SharedPreferences.Editor e = SubtitleNetwork.prefs(activity).edit()
                    .putString(PREFIX_SUBTITLE_URI + video, playable.toString())
                    .putString(PREFIX_TRACK + video, "#external");
            if (base != null) e.putString(PREFIX_SUBTITLE_BASE + video, base.toString());
            e.apply();
        }
        reloadWithSubtitle(activity, playable, reloadNow);
        toast(activity, message);
    }

    private static void reloadWithSubtitle(Activity activity, Uri uri, boolean reloadNow) {
        if (!(activity instanceof SubtitlePlayerBridge)) {
            updatePrefsSubtitle(activity, uri);
            return;
        }
        SubtitlePlayerBridge bridge = (SubtitlePlayerBridge) activity;
        try {
            if (reloadNow) {
                Object player = getPlayerFromView(bridge.patch_getPlayerView());
                if (player != null) {
                    bridge.patch_releasePlayer(true);
                }
                updatePrefsSubtitle(activity, uri);
                bridge.patch_initializePlayer();
                MAIN.postDelayed(() -> applySubtitleStyle(activity), 900L);
            } else {
                updatePrefsSubtitle(activity, uri);
            }
        } catch (Exception e) {
            Log.e(TAG, "Could not reload player with subtitle", e);
            toast(activity, "Subtitle saved; reopen the video to apply it");
        }
    }

    private static void updatePrefsSubtitle(Activity activity, Uri uri) {
        try {
            SubtitlePrefsBridge prefs = getPrefsBridge(activity);
            if (prefs != null) {
                prefs.patch_setSubtitleUri(uri);
            }
        } catch (Exception e) {
            Log.e(TAG, "Could not attach subtitle to PlayerActivity", e);
        }
    }

    private static Uri writeSubtitle(Context context, byte[] data, String extension,
                                     String preferredName, String languageTag) {
        if (data == null || data.length == 0 || data.length > MAX_FILE_BYTES) return null;
        String ext = extension == null ? "srt" : extension.toLowerCase(Locale.ROOT);
        if ("zip".equals(ext)) ext = "srt";
        if (!ext.matches("srt|ass|ssa|vtt|sub|ttml|xml|dfxp")) ext = "srt";
        String video = currentVideoKey(context);
        if (video == null) video = "current";
        File dir = new File(new File(context.getFilesDir(), "morphe_subtitles"), video);
        if (!dir.exists() && !dir.mkdirs()) return null;

        String base = preferredName == null ? "subtitle" : preferredName;
        base = base.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (base.isEmpty()) base = "subtitle";
        if (base.length() > 60) base = base.substring(0, 60);

        String langSuffix = "";
        if (languageTag != null && !languageTag.trim().isEmpty()) {
            String cleanLang = SubtitleNetwork.canonicalLanguage(languageTag)
                    .replaceAll("[^a-zA-Z0-9_-]", "");
            if (!cleanLang.isEmpty()) langSuffix = "." + cleanLang;
        }

        File file = new File(dir, base + "_" + System.currentTimeMillis() + langSuffix + "." + ext);
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(data);
            out.flush();
            return Uri.fromFile(file);
        } catch (Exception e) {
            Log.e(TAG, "Could not write subtitle file", e);
            return null;
        }
    }

    private static void cleanupOldSubtitles(Context context, String video, Uri keepA, Uri keepB) {
        if (context == null || video == null) return;
        File dir = new File(new File(context.getFilesDir(), "morphe_subtitles"), video);
        File[] files = dir.listFiles();
        if (files == null) return;
        String pathA = keepA != null && "file".equals(keepA.getScheme()) ? keepA.getPath() : null;
        String pathB = keepB != null && "file".equals(keepB.getScheme()) ? keepB.getPath() : null;
        for (File file : files) {
            String path = file.getAbsolutePath();
            if (path.equals(pathA) || path.equals(pathB)) continue;
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    private static byte[] readUri(Context context, Uri uri) throws Exception {
        InputStream in;
        if ("file".equals(uri.getScheme())) {
            in = new FileInputStream(new File(uri.getPath()));
        } else {
            in = context.getContentResolver().openInputStream(uri);
        }
        if (in == null) throw new IllegalStateException("Cannot open subtitle file");
        try (InputStream input = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int n;
            int total = 0;
            while ((n = input.read(buffer)) != -1) {
                total += n;
                if (total > MAX_FILE_BYTES) throw new IllegalStateException("Subtitle file is too large");
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        }
    }

    private static byte[] shiftSubtitle(byte[] data, String extension, long offsetMs) {
        if (data == null) return null;
        String ext = extension == null ? "srt" : extension.toLowerCase(Locale.ROOT);
        if (!("srt".equals(ext) || "vtt".equals(ext) || "ass".equals(ext) || "ssa".equals(ext))) {
            return null;
        }
        if (offsetMs == 0L) return data;
        String text = new String(data, StandardCharsets.UTF_8);
        if (text.indexOf('\u0000') >= 0) return null;

        if ("ass".equals(ext) || "ssa".equals(ext)) {
            StringBuilder output = new StringBuilder();
            String[] lines = text.split("\\r?\\n", -1);
            Pattern dialogue = Pattern.compile(
                    "^(Dialogue:[^,]*,)([^,]+),([^,]+)(,.*)$", Pattern.CASE_INSENSITIVE);
            for (int i = 0; i < lines.length; i++) {
                Matcher m = dialogue.matcher(lines[i]);
                if (m.matches()) {
                    String start = shiftAssTime(m.group(2), offsetMs);
                    String end = shiftAssTime(m.group(3), offsetMs);
                    lines[i] = m.group(1) + start + "," + end + m.group(4);
                }
                if (i > 0) output.append('\n');
                output.append(lines[i]);
            }
            return output.toString().getBytes(StandardCharsets.UTF_8);
        }

        Pattern time = Pattern.compile(
                "(?m)(\\d{1,2}:\\d{2}:\\d{2}[,.]\\d{3}|\\d{2}:\\d{2}[,.]\\d{3})\\s*-->\\s*(\\d{1,2}:\\d{2}:\\d{2}[,.]\\d{3}|\\d{2}:\\d{2}[,.]\\d{3})");
        Matcher matcher = time.matcher(text);
        StringBuffer output = new StringBuffer();
        while (matcher.find()) {
            String a = shiftClockTime(matcher.group(1), offsetMs);
            String b = shiftClockTime(matcher.group(2), offsetMs);
            matcher.appendReplacement(output, Matcher.quoteReplacement(a + " --> " + b));
        }
        matcher.appendTail(output);
        return output.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String shiftAssTime(String time, long offsetMs) {
        try {
            String[] h = time.trim().split(":");
            int hours = Integer.parseInt(h[0]);
            int minutes = Integer.parseInt(h[1]);
            String[] sec = h[2].split("\\.");
            int seconds = Integer.parseInt(sec[0]);
            int centis = Integer.parseInt(sec[1]);
            long total = ((hours * 3600L + minutes * 60L + seconds) * 1000L) + centis * 10L + offsetMs;
            if (total < 0) total = 0;
            long hh = total / 3600000L;
            long mm = (total / 60000L) % 60;
            long ss = (total / 1000L) % 60;
            long cc = (total % 1000L) / 10L;
            return String.format(Locale.ROOT, "%d:%02d:%02d.%02d", hh, mm, ss, cc);
        } catch (Exception e) {
            return time;
        }
    }

    private static String shiftClockTime(String time, long offsetMs) {
        try {
            char separator = time.indexOf(',') >= 0 ? ',' : '.';
            String normalized = time.replace(',', '.');
            String[] parts = normalized.split(":");
            long total;
            if (parts.length == 3) {
                total = (Long.parseLong(parts[0]) * 3600L + Long.parseLong(parts[1]) * 60L) * 1000L
                        + Math.round(Double.parseDouble(parts[2]) * 1000.0);
            } else {
                total = Long.parseLong(parts[0]) * 60000L + Math.round(Double.parseDouble(parts[1]) * 1000.0);
            }
            total = Math.max(0L, total + offsetMs);
            long hours = total / 3600000L;
            long minutes = (total / 60000L) % 60;
            long seconds = (total / 1000L) % 60;
            long millis = total % 1000L;
            if (parts.length == 3 || hours > 0) {
                return String.format(Locale.ROOT, "%02d:%02d:%02d%c%03d",
                        hours, minutes, seconds, separator, millis);
            }
            return String.format(Locale.ROOT, "%02d:%02d%c%03d", minutes, seconds, separator, millis);
        } catch (Exception e) {
            return time;
        }
    }

    private static String extension(Context context, Uri uri) {
        String name = displayName(context, uri);
        if (name == null) name = uri == null ? null : uri.getPath();
        if (name == null) return "srt";
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) return "srt";
        String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        return ext.matches("srt|ass|ssa|vtt|sub|ttml|xml|dfxp") ? ext : "srt";
    }

    private static byte[] normalizeSubtitleText(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return bytes;
        try {
            String text;
            if (bytes.length >= 2 && ((bytes[0] == (byte) 0xFF && bytes[1] == (byte) 0xFE)
                    || (bytes[0] == (byte) 0xFE && bytes[1] == (byte) 0xFF))) {
                text = new String(bytes, StandardCharsets.UTF_16);
            } else {
                int offset = bytes.length >= 3 && bytes[0] == (byte) 0xEF
                        && bytes[1] == (byte) 0xBB && bytes[2] == (byte) 0xBF ? 3 : 0;
                byte[] content = offset == 0 ? bytes : Arrays.copyOfRange(bytes, offset, bytes.length);
                try {
                    text = StandardCharsets.UTF_8.newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(content)).toString();
                } catch (Exception invalidUtf8) {
                    text = new String(content, Charset.forName("windows-1252"));
                }
            }
            return text.getBytes(StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return bytes;
        }
    }

    private static boolean isReadableUri(Context context, Uri uri) {
        if (uri == null) return false;
        try {
            if ("file".equals(uri.getScheme())) return new File(uri.getPath()).isFile();
            try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                return in != null;
            }
        } catch (Exception e) {
            return false;
        }
    }

    private static View getPlayerView(Activity activity) {
        if (activity instanceof SubtitlePlayerBridge) {
            return ((SubtitlePlayerBridge) activity).patch_getPlayerView();
        }
        return null;
    }

    private static Object getPlayerFromView(Object playerView) {
        if (playerView == null) return null;
        try {
            return playerView.getClass().getMethod("getPlayer").invoke(playerView);
        } catch (Exception e) {
            return null;
        }
    }

    private static SubtitlePrefsBridge getPrefsBridge(Activity activity) {
        if (!(activity instanceof SubtitlePlayerBridge)) return null;
        Object prefs = ((SubtitlePlayerBridge) activity).patch_getPrefs();
        return prefs instanceof SubtitlePrefsBridge ? (SubtitlePrefsBridge) prefs : null;
    }

    private static Uri currentSubtitleUri(Activity activity) {
        SubtitlePrefsBridge prefs = getPrefsBridge(activity);
        return prefs == null ? null : prefs.patch_getSubtitleUri();
    }

    private static Uri currentVideoUri(Activity activity) {
        SubtitlePrefsBridge prefs = getPrefsBridge(activity);
        return prefs == null ? null : prefs.patch_getMediaUri();
    }

    private static String currentVideoKey(Context context) {
        if (!(context instanceof Activity)) return null;
        Uri media = currentVideoUri((Activity) context);
        if (media == null) return null;

        String raw = media.toString();
        String scheme = media.getScheme();
        if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
            String path = media.getPath();
            if (path != null && path.length() > 1) {
                raw = scheme.toLowerCase(Locale.ROOT) + "://"
                        + nullToEmpty(media.getAuthority()) + path;
            }
        }

        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < 12; i++) out.append(String.format(Locale.ROOT, "%02x", digest[i]));
            return out.toString();
        } catch (Exception e) {
            return Integer.toHexString(raw.hashCode());
        }
    }

    private static String detectedFilename(Activity activity) {
        Uri uri = currentVideoUri(activity);
        if (uri == null) return "";
        String name = displayName(activity, uri);
        if (name != null && !name.isEmpty()) return name;
        String path = uri.getLastPathSegment();
        return path == null ? "" : Uri.decode(path);
    }

    private static String displayName(Context context, Uri uri) {
        if (uri == null) return null;
        try (android.database.Cursor cursor = context.getContentResolver().query(
                uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) return cursor.getString(0);
        } catch (Exception ignored) {
        }
        return uri.getLastPathSegment();
    }

    private static Object getFieldValue(Object object, String name) throws Exception {
        if (object == null) return null;
        Class<?> c = object.getClass();
        while (c != null) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(object);
            } catch (NoSuchFieldException ignored) {
                c = c.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static boolean isActivityDead(Activity activity) {
        if (activity == null || activity.isFinishing()) return true;
        return Build.VERSION.SDK_INT >= 17 && activity.isDestroyed();
    }

    private static AlertDialog.Builder dialogBuilder(Activity activity) {
        return new AlertDialog.Builder(activity, AlertDialog.THEME_DEVICE_DEFAULT_DARK);
    }

    private static ProgressDialog showProgress(Activity activity, String message) {
        ProgressDialog progress = new ProgressDialog(activity, AlertDialog.THEME_DEVICE_DEFAULT_DARK);
        progress.setMessage(message);
        progress.setCancelable(false);
        progress.show();
        return progress;
    }

    private static void safeDismiss(ProgressDialog dialog) {
        if (dialog == null) return;
        try {
            if (dialog.isShowing()) dialog.dismiss();
        } catch (Exception ignored) {
        }
    }

    private static void putOrRemove(SharedPreferences.Editor editor, String key, String value) {
        if (value == null || value.trim().isEmpty()) editor.remove(key);
        else editor.putString(key, value.trim());
    }

    private static LinearLayout vertical(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(context, 20), dp(context, 8), dp(context, 20), dp(context, 8));
        return layout;
    }

    private static ScrollView wrapScroll(Context context, View child) {
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.addView(child);
        return scroll;
    }

    private static int dp(Context context, float value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    private static void toast(Context context, String message) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
    }

    private static String safeMessage(Exception e) {
        String m = e.getMessage();
        return m == null || m.trim().isEmpty() ? e.getClass().getSimpleName() : m;
    }

    private static String twoDigits(Integer n) {
        if (n == null) return "00";
        return n < 10 ? "0" + n : String.valueOf(n);
    }
}
