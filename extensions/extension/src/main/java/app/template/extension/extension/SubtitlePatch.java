package app.template.extension.extension;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Context;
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
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.text.method.HideReturnsTransformationMethod;
import android.text.method.PasswordTransformationMethod;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Morphe subtitle feature integration for Just Player.
 * Uses Morphe PatchInterfaces (SubtitlePlayerBridge / SubtitlePrefsBridge) and patch-time
 * resolved method names to avoid hardcoded R8-obfuscated class/field/method names.
 */
@SuppressWarnings({"unused", "deprecation"})
public final class SubtitlePatch {

    private static final String TAG = "MorpheSubtitles";
    private static final int REQUEST_PICK_SUBTITLE = 0x5A31;
    private static final long MAX_FILE_BYTES = 12L * 1024L * 1024L;
    private static final double MICRODVD_DEFAULT_FPS = 23.976;

    private static final String PREFIX_SUBTITLE_URI = "subtitle_uri_";
    private static final String PREFIX_SUBTITLE_BASE = "subtitle_base_";
    private static final String PREFIX_SUBTITLE_LIST = "subtitle_list_";
    private static final String PREFIX_ACTIVE_SUB_ID = "subtitle_active_id_";
    private static final String PREFIX_TRACK = "subtitle_track_";
    private static final String PREFIX_DELAY = "subtitle_delay_";

    // Global appearance keys so user customizations survive rotation, PiP, and across videos.
    private static final String KEY_STYLE_SIZE = "global_subtitle_size";
    private static final String KEY_STYLE_COLOR = "global_subtitle_color";
    private static final String KEY_STYLE_POSITION = "global_subtitle_position";

    private static final WeakHashMap<Activity, ImageButton> BUTTONS = new WeakHashMap<>();
    private static final WeakHashMap<Activity, Object> TRACK_PLAYERS = new WeakHashMap<>();
    private static final WeakHashMap<Activity, Object> TRACK_LISTENERS = new WeakHashMap<>();
    private static final WeakHashMap<Activity, Object> ANALYTICS_PLAYERS = new WeakHashMap<>();
    private static final WeakHashMap<Activity, Object> ANALYTICS_LISTENERS = new WeakHashMap<>();
    private static final WeakHashMap<Activity, String> TRACK_VIDEO_KEYS = new WeakHashMap<>();
    private static final WeakHashMap<Activity, Object> RESTORED_PLAYERS = new WeakHashMap<>();
    private static final WeakHashMap<Activity, String> LAST_LOAD_ERROR = new WeakHashMap<>();
    private static final WeakHashMap<Activity, String> LAST_CUES_SUMMARY = new WeakHashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static volatile String runtimeSubtitleUtilsClass;
    private static volatile String runtimeBuildSubtitleMethod;
    private static volatile String runtimeSetSubConfigsMethod;

    private static final Pattern SRT_TIMING_LINE = Pattern.compile(
            "^\\s*(\\d{1,3}:\\d{1,2}:\\d{1,2}(?:[.,:]\\d{1,3})?|\\d{1,2}:\\d{1,2}(?:[.,:]\\d{1,3})?)\\s*-->\\s*(\\d{1,3}:\\d{1,2}:\\d{1,2}(?:[.,:]\\d{1,3})?|\\d{1,2}:\\d{1,2}(?:[.,:]\\d{1,3})?)(?:\\s+.*)?$");
    private static final Pattern MICRODVD_LINE = Pattern.compile(
            "^\\s*\\{(\\d+)\\}\\{(\\d+)\\}(.*)$");
    private static final Pattern SUBVIEWER_TIMING = Pattern.compile(
            "^\\s*(\\d{1,2}:\\d{2}:\\d{2}[.,]\\d{1,3})\\s*,\\s*(\\d{1,2}:\\d{2}:\\d{2}[.,]\\d{1,3})\\s*$");
    private static final Pattern ASS_DIALOGUE = Pattern.compile(
            "(?i)^Dialogue:\\s*(?:\\d+|Marked=\\d+)\\s*,\\s*([^,]+)\\s*,\\s*([^,]+)\\s*,[^,]*,[^,]*,[^,]*,[^,]*,[^,]*,[^,]*,(.*)$");

    private static final class SavedSubtitle {
        String id;
        String baseUri;
        String playableUri;
        String label;
        String language;
        int cues;
        long delayMs;
    }

    private SubtitlePatch() {
    }

    public static void configureRuntimeMethods(String encoded) {
        if (encoded == null || encoded.isEmpty()) return;
        String[] parts = encoded.split("\\|", -1);
        if (parts.length >= 3) {
            if (!parts[0].isEmpty()) runtimeSubtitleUtilsClass = parts[0];
            if (!parts[1].isEmpty()) runtimeBuildSubtitleMethod = parts[1];
            if (!parts[2].isEmpty()) runtimeSetSubConfigsMethod = parts[2];
        }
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
        List<SavedSubtitle> saved = loadReadableSubtitles(activity, video);
        String savedTrack = prefs.getString(PREFIX_TRACK + video, null);
        SavedSubtitle active = getActiveEntry(activity, video, saved);

        if (active != null && isReadableUri(activity, Uri.parse(active.playableUri))) {
            Uri activeUri = Uri.parse(active.playableUri);
            if ("#none".equals(savedTrack)) {
                if (currentSubtitleUri(activity) != null) updatePrefsSubtitle(activity, null);
            } else {
                captureStockSubtitleIfNeeded(activity, video, saved, activeUri);
                Uri current = currentSubtitleUri(activity);
                if (current == null || !current.equals(activeUri)) {
                    updatePrefsSubtitle(activity, activeUri);
                }
                if (savedTrack == null) {
                    prefs.edit().putString(PREFIX_TRACK + video, "#external").apply();
                }
            }
        } else {
            Uri current = currentSubtitleUri(activity);
            if (current != null && isReadableUri(activity, current)
                    && !"#none".equals(savedTrack)) {
                captureStockSubtitleIfNeeded(activity, video, saved, null);
            }
        }

        MAIN.postDelayed(() -> attachTrackObserver(activity, video, 0), 350L);
        MAIN.postDelayed(() -> applySubtitleStyle(activity), 900L);
    }

    // Injected right before MediaItem.Builder.build() inside PlayerActivity.initializePlayer().
    // Combines any Intent apiSubs, stock local subtitle, and all saved external subtitles so
    // adding a new subtitle creates a separate selectable track instead of replacing old ones.
    public static void applySubtitleConfigurations(Activity activity, Object mediaItemBuilder) {
        if (isActivityDead(activity) || mediaItemBuilder == null) return;
        String video = currentVideoKey(activity);
        if (video == null) return;

        try {
            List<?> apiSubs = getApiSubs(activity);
            List<SavedSubtitle> saved = loadReadableSubtitles(activity, video);
            Uri stockUri = currentSubtitleUri(activity);
            if (stockUri != null && !isReadableUri(activity, stockUri)) stockUri = null;
            boolean hasUnlistedStock = stockUri != null && !containsUri(saved, stockUri);

            // Nothing custom to merge when no saved multi-subtitles exist and stock path already ran.
            if (saved.isEmpty() && (!hasUnlistedStock || apiSubs == null || apiSubs.isEmpty())) {
                return;
            }

            SharedPreferences prefs = SubtitleNetwork.prefs(activity);
            String savedTrack = prefs.getString(PREFIX_TRACK + video, null);
            SavedSubtitle active = getActiveEntry(activity, video, saved);
            String activeId = active == null ? null : active.id;

            List<Object> combined = new ArrayList<>();
            if (apiSubs != null && !apiSubs.isEmpty()) {
                combined.addAll(apiSubs);
            }
            if (hasUnlistedStock) {
                Object stockConfig = buildSubtitleConfiguration(
                        activity, stockUri, null, saved.isEmpty() && !"#none".equals(savedTrack));
                if (stockConfig != null) combined.add(stockConfig);
            }
            for (SavedSubtitle entry : saved) {
                Uri uri = Uri.parse(entry.playableUri);
                boolean isSelected = entry.id.equals(activeId) && !"#none".equals(savedTrack);
                Object config = buildSubtitleConfiguration(activity, uri, entry.label, isSelected);
                if (config != null) combined.add(config);
            }

            if (!combined.isEmpty()) {
                setBuilderSubtitleConfigurations(mediaItemBuilder, combined);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Could not merge subtitle configurations", t);
        }
    }

    private static Object buildSubtitleConfiguration(Activity activity, Uri uri, String label,
                                                     boolean selected) {
        if (uri == null) return null;
        if (runtimeSubtitleUtilsClass != null && runtimeBuildSubtitleMethod != null) {
            try {
                Class<?> utilsClass = Class.forName(runtimeSubtitleUtilsClass, false,
                        activity.getClassLoader());
                Method m = utilsClass.getDeclaredMethod(runtimeBuildSubtitleMethod,
                        Context.class, Uri.class, String.class, boolean.class);
                m.setAccessible(true);
                Object config = m.invoke(null, activity, uri, label, selected);
                if (config != null) return config;
            } catch (Throwable t) {
                Log.w(TAG, "Runtime buildSubtitle failed, trying Media3 Builder fallback", t);
            }
        }
        try {
            Class<?> builderClass = Class.forName(
                    "androidx.media3.common.MediaItem$SubtitleConfiguration$Builder",
                    false, activity.getClassLoader());
            Object builder = builderClass.getConstructor(Uri.class).newInstance(uri);
            String mime = guessMimeFromUri(uri);
            String lang = extractLanguageFromUri(uri);
            String resolvedLabel = label != null ? label
                    : (lang == null ? displayName(activity, uri) : null);
            invokeBuilderIfPresent(builderClass, builder, "setMimeType", String.class, mime);
            if (lang != null) {
                invokeBuilderIfPresent(builderClass, builder, "setLanguage", String.class, lang);
            }
            invokeBuilderIfPresent(builderClass, builder, "setRoleFlags", int.class, 128);
            if (resolvedLabel != null) {
                invokeBuilderIfPresent(builderClass, builder, "setLabel", String.class, resolvedLabel);
            }
            if (selected) {
                invokeBuilderIfPresent(builderClass, builder, "setSelectionFlags", int.class, 1);
            }
            return builderClass.getMethod("build").invoke(builder);
        } catch (Throwable t) {
            Log.w(TAG, "Fallback SubtitleConfiguration.Builder failed", t);
            return null;
        }
    }

    private static void invokeBuilderIfPresent(Class<?> cls, Object instance, String name,
                                               Class<?> argType, Object value) {
        try {
            Method m = cls.getMethod(name, argType);
            m.setAccessible(true);
            m.invoke(instance, value);
        } catch (Throwable ignored) {
        }
    }

    private static String guessMimeFromUri(Uri uri) {
        String path = uri == null || uri.getPath() == null
                ? "" : uri.getPath().toLowerCase(Locale.ROOT);
        if (path.endsWith(".ssa") || path.endsWith(".ass")) return "text/x-ssa";
        if (path.endsWith(".vtt")) return "text/vtt";
        if (path.endsWith(".ttml") || path.endsWith(".xml") || path.endsWith(".dfxp")) {
            return "application/ttml+xml";
        }
        return "application/x-subrip";
    }

    private static void setBuilderSubtitleConfigurations(Object builder, List<Object> configs)
            throws Exception {
        String methodName = runtimeSetSubConfigsMethod;
        if (methodName != null && !methodName.isEmpty()) {
            try {
                Method m = findListArgMethod(builder.getClass(), methodName);
                if (m != null) {
                    m.setAccessible(true);
                    m.invoke(builder, configs);
                    return;
                }
            } catch (Throwable t) {
                Log.w(TAG, "Resolved setSubtitleConfigurations failed, trying un-obfuscated name", t);
            }
        }
        Method fallback = findListArgMethod(builder.getClass(), "setSubtitleConfigurations");
        if (fallback != null) {
            fallback.setAccessible(true);
            fallback.invoke(builder, configs);
        }
    }

    private static Method findListArgMethod(Class<?> cls, String name) {
        Class<?> cur = cls;
        while (cur != null) {
            for (Method m : cur.getDeclaredMethods()) {
                if (name.equals(m.getName())) {
                    Class<?>[] params = m.getParameterTypes();
                    if (params.length == 1 && params[0].isAssignableFrom(List.class)) {
                        return m;
                    }
                }
            }
            cur = cur.getSuperclass();
        }
        return null;
    }

    // Hooked at index 0 of updateSubtitleStyle / setSubtitleTextSize; posts until stock update finishes.
    public static void onSubtitleStyleApplied(Activity activity) {
        if (isActivityDead(activity)) return;
        MAIN.post(() -> applySubtitleStyle(activity));
    }

    private static void detachTrackObserver(Activity activity) {
        Object player = TRACK_PLAYERS.remove(activity);
        Object listener = TRACK_LISTENERS.remove(activity);
        Object analyticsPlayer = ANALYTICS_PLAYERS.remove(activity);
        Object analyticsListener = ANALYTICS_LISTENERS.remove(activity);
        TRACK_VIDEO_KEYS.remove(activity);
        RESTORED_PLAYERS.remove(activity);
        LAST_LOAD_ERROR.remove(activity);
        LAST_CUES_SUMMARY.remove(activity);
        if (player != null && listener != null) {
            try {
                Class<?> listenerType = Class.forName("androidx.media3.common.Player$Listener");
                player.getClass().getMethod("removeListener", listenerType).invoke(player, listener);
            } catch (Exception ignored) {
            }
        }
        if (analyticsPlayer != null && analyticsListener != null) {
            try {
                Class<?> analyticsType = Class.forName("androidx.media3.exoplayer.analytics.AnalyticsListener");
                analyticsPlayer.getClass().getMethod("removeAnalyticsListener", analyticsType)
                        .invoke(analyticsPlayer, analyticsListener);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void attachTrackObserver(Activity activity, String video, int attempt) {
        if (isActivityDead(activity)) return;
        try {
            Object player = findPlayer(activity);
            if (player == null) {
                if (attempt < 30) {
                    MAIN.postDelayed(() -> attachTrackObserver(activity, video, attempt + 1), 300L);
                }
                return;
            }

            Object oldPlayer = TRACK_PLAYERS.get(activity);
            Object oldListener = TRACK_LISTENERS.get(activity);
            String oldVideo = TRACK_VIDEO_KEYS.get(activity);
            if (oldPlayer == player && oldListener != null && video.equals(oldVideo)) {
                if (RESTORED_PLAYERS.get(activity) != player) {
                    restoreTrackSelection(activity, player, video, attempt);
                }
                return;
            }
            if (oldPlayer != null && oldListener != null) {
                detachTrackObserver(activity);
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
                                if (RESTORED_PLAYERS.get(activity) != currentPlayer) {
                                    restoreTrackSelection(activity, currentPlayer, video, 0);
                                } else {
                                    captureSelectedTrack(activity, currentPlayer, video);
                                }
                            }
                        } else if ("onCues".equals(name) && args != null && args.length >= 1) {
                            recordCues(activity, args[0]);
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
            attachAnalyticsObserver(activity, player);
            restoreTrackSelection(activity, player, video, 0);
        } catch (Exception e) {
            Log.w(TAG, "Could not observe Media3 subtitle tracks", e);
        }
    }

    private static void attachAnalyticsObserver(Activity activity, Object player) {
        if (player == null || ANALYTICS_PLAYERS.get(activity) == player) return;
        try {
            Class<?> analyticsType = Class.forName("androidx.media3.exoplayer.analytics.AnalyticsListener");
            Method addMethod = player.getClass().getMethod("addAnalyticsListener", analyticsType);
            Object listener = Proxy.newProxyInstance(
                    activity.getClassLoader(), new Class<?>[]{analyticsType},
                    (proxy, method, args) -> {
                        String name = method.getName();
                        if ("onLoadError".equals(name) && args != null && args.length >= 5) {
                            boolean wasCanceled = Boolean.TRUE.equals(args[4]);
                            if (!wasCanceled) {
                                Object loadEventInfo = args[1];
                                Object mediaLoadData = args[2];
                                Object errObj = args[3];
                                int trackType = getIntField(mediaLoadData, "trackType", -1);
                                Uri failedUri = null;
                                try {
                                    Object u = getFieldValue(loadEventInfo, "uri");
                                    if (u instanceof Uri) failedUri = (Uri) u;
                                } catch (Exception ignored) {
                                }
                                Uri currentSub = currentSubtitleUri(activity);
                                boolean isSubtitleError = trackType == 3
                                        || (failedUri != null && currentSub != null
                                        && failedUri.toString().equals(currentSub.toString()));
                                if (isSubtitleError) {
                                    String errMsg = errObj instanceof Throwable
                                            ? safeThrowable((Throwable) errObj)
                                            : String.valueOf(errObj);
                                    MAIN.post(() -> {
                                        if (!isActivityDead(activity)) {
                                            LAST_LOAD_ERROR.put(activity, errMsg);
                                            toast(activity, "Subtitle failed to load: " + errMsg);
                                        }
                                    });
                                }
                            }
                        }
                        if ("toString".equals(name)) return "MorpheSubtitleAnalyticsListener";
                        if ("hashCode".equals(name)) return System.identityHashCode(proxy);
                        if ("equals".equals(name)) return proxy == (args == null ? null : args[0]);
                        return primitiveDefault(method.getReturnType());
                    });
            addMethod.invoke(player, listener);
            ANALYTICS_PLAYERS.put(activity, player);
            ANALYTICS_LISTENERS.put(activity, listener);
        } catch (Throwable ignored) {
            // Optional diagnostic hook; ignore cleanly if R8 stripped AnalyticsListener.
        }
    }

    private static void recordCues(Activity activity, Object arg) {
        if (activity == null || arg == null) return;
        try {
            List<?> cues = null;
            if (arg instanceof List) {
                cues = (List<?>) arg;
            } else {
                Object c = getFieldValue(arg, "cues");
                if (c instanceof List) cues = (List<?>) c;
            }
            if (cues == null) return;
            int count = cues.size();
            if (count > 0) {
                Object first = cues.get(0);
                Object textObj = null;
                try {
                    textObj = getFieldValue(first, "text");
                } catch (Exception ignored) {
                }
                String preview = textObj == null ? "[bitmap/cue]" : String.valueOf(textObj)
                        .replaceAll("\\s+", " ").trim();
                if (preview.length() > 80) preview = preview.substring(0, 80) + "…";
                LAST_CUES_SUMMARY.put(activity,
                        count + " cue(s) at " + formatElapsed(SystemClock.elapsedRealtime())
                                + ": \"" + preview + "\"");
            }
        } catch (Exception ignored) {
        }
    }

    private static String formatElapsed(long elapsedMs) {
        long s = (elapsedMs / 1000L) % 60L;
        long m = (elapsedMs / 60000L) % 60L;
        return String.format(Locale.ROOT, "%02d:%02d", m, s);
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
        String id;
        String mime;
        String codecs;
        String language;
        String label;
        int selectionFlags;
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
                item.id = stringField(format, "id");
                item.mime = stringField(format, "sampleMimeType");
                item.codecs = stringField(format, "codecs");
                item.language = stringField(format, "language");
                item.label = stringField(format, "label");
                item.selectionFlags = getIntField(format, "selectionFlags", 0);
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
                + nullToEmpty(stringField(format, "codecs")) + "|"
                + nullToEmpty(stringField(format, "language")) + "|"
                + nullToEmpty(stringField(format, "label"));
    }

    private static boolean isBitmapTrack(SubtitleTrack track) {
        String m = (nullToEmpty(track.mime) + " " + nullToEmpty(track.codecs)).toLowerCase(Locale.ROOT);
        return m.contains("pgs") || m.contains("dvb") || m.contains("vobsub");
    }

    private static SubtitleTrack findExternalTextTrack(List<SubtitleTrack> tracks) {
        if (tracks == null || tracks.isEmpty()) return null;
        SubtitleTrack byColonId = null;
        SubtitleTrack byDefaultNonBitmap = null;
        SubtitleTrack lastNonBitmap = null;
        for (SubtitleTrack track : tracks) {
            if (track.id != null && track.id.endsWith(":")) {
                byColonId = track;
            }
            if (!isBitmapTrack(track)) {
                lastNonBitmap = track;
                if ((track.selectionFlags & 1) != 0) {
                    byDefaultNonBitmap = track;
                }
            }
        }
        if (byColonId != null) return byColonId;
        if (byDefaultNonBitmap != null) return byDefaultNonBitmap;
        return lastNonBitmap;
    }

    private static SubtitleTrack findMatchingExternalTrack(Activity activity, String video,
                                                           List<SubtitleTrack> tracks) {
        if (tracks == null || tracks.isEmpty()) return null;
        List<SavedSubtitle> saved = loadReadableSubtitles(activity, video);
        SavedSubtitle active = getActiveEntry(activity, video, saved);
        if (active != null) {
            if (active.label != null && !active.label.isEmpty()) {
                for (SubtitleTrack track : tracks) {
                    if (track.label != null && (track.label.equals(active.label)
                            || track.label.contains(active.label))) {
                        return track;
                    }
                }
            }
            // MergingMediaSource appends our saved subtitle configurations at the end in list order,
            // so matching by reverse index among non-bitmap tracks works even if Format.label is minified.
            int activeIdx = -1;
            for (int i = 0; i < saved.size(); i++) {
                if (active.id.equals(saved.get(i).id)) {
                    activeIdx = i;
                    break;
                }
            }
            if (activeIdx >= 0) {
                List<SubtitleTrack> nonBitmap = new ArrayList<>();
                for (SubtitleTrack t : tracks) {
                    if (!isBitmapTrack(t)) nonBitmap.add(t);
                }
                int reverseOffset = (saved.size() - 1) - activeIdx;
                int targetIndex = nonBitmap.size() - 1 - reverseOffset;
                if (targetIndex >= 0 && targetIndex < nonBitmap.size()) {
                    return nonBitmap.get(targetIndex);
                }
            }
        }
        return findExternalTextTrack(tracks);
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
            SubtitleTrack selectedTrack = null;
            for (SubtitleTrack track : tracks) {
                if (track.selected) {
                    selected = track.key;
                    selectedTrack = track;
                    break;
                }
            }
            SharedPreferences.Editor editor = prefs.edit().putString(PREFIX_TRACK + video, selected);
            if (selectedTrack != null) {
                List<SavedSubtitle> saved = loadReadableSubtitles(activity, video);
                SavedSubtitle matched = matchTrackToSavedEntry(tracks, selectedTrack, saved);
                if (matched != null) {
                    editor.putString(PREFIX_ACTIVE_SUB_ID + video, matched.id);
                    editor.putString(PREFIX_SUBTITLE_URI + video, matched.playableUri);
                    if (matched.baseUri != null) {
                        editor.putString(PREFIX_SUBTITLE_BASE + video, matched.baseUri);
                    }
                    editor.putLong(PREFIX_DELAY + video, matched.delayMs);
                }
            }
            editor.apply();
        } catch (Exception e) {
            Log.w(TAG, "Could not remember selected subtitle track", e);
        }
    }

    private static SavedSubtitle matchTrackToSavedEntry(List<SubtitleTrack> allTracks,
                                                      SubtitleTrack selected,
                                                      List<SavedSubtitle> saved) {
        if (selected == null || saved == null || saved.isEmpty()) return null;
        if (selected.label != null && !selected.label.isEmpty()) {
            for (SavedSubtitle entry : saved) {
                if (entry.label != null && (entry.label.equals(selected.label)
                        || selected.label.contains(entry.label))) {
                    return entry;
                }
            }
        }
        List<SubtitleTrack> nonBitmap = new ArrayList<>();
        for (SubtitleTrack t : allTracks) {
            if (!isBitmapTrack(t)) nonBitmap.add(t);
        }
        int selectedPos = nonBitmap.indexOf(selected);
        int startOfSaved = nonBitmap.size() - saved.size();
        if (selectedPos >= startOfSaved && startOfSaved >= 0) {
            int savedIdx = selectedPos - startOfSaved;
            if (savedIdx >= 0 && savedIdx < saved.size()) {
                return saved.get(savedIdx);
            }
        }
        return null;
    }

    private static boolean restoreTrackSelection(Activity activity, Object player,
                                                 String video, int attempt) {
        if (isActivityDead(activity) || player == null || video == null) return false;
        if (player.equals(RESTORED_PLAYERS.get(activity))) return true;
        if (attempt > 24) {
            RESTORED_PLAYERS.put(activity, player);
            return true;
        }
        String saved = SubtitleNetwork.prefs(activity).getString(PREFIX_TRACK + video, null);
        if (saved == null) {
            RESTORED_PLAYERS.put(activity, player);
            return true;
        }
        try {
            List<SubtitleTrack> tracks = readTextTracks(player);
            if (tracks.isEmpty()) {
                MAIN.postDelayed(() -> restoreTrackSelection(activity, player, video, attempt + 1), 300L);
                return false;
            }
            if ("#none".equals(saved)) {
                RESTORED_PLAYERS.put(activity, player);
                setTextTrackDisabled(player, true);
                return true;
            }
            if ("#external".equals(saved)) {
                SubtitleTrack external = findMatchingExternalTrack(activity, video, tracks);
                if (external == null) {
                    if (attempt < 24) {
                        MAIN.postDelayed(() -> restoreTrackSelection(activity, player, video, attempt + 1), 300L);
                        return false;
                    }
                    RESTORED_PLAYERS.put(activity, player);
                    return true;
                }
                RESTORED_PLAYERS.put(activity, player);
                if (!external.selected) {
                    applyTrackOverride(player, external);
                } else {
                    ensureTextEnabled(player);
                }
                SubtitleNetwork.prefs(activity).edit()
                        .putString(PREFIX_TRACK + video, external.key)
                        .apply();
                return true;
            }
            for (SubtitleTrack track : tracks) {
                if (saved.equals(track.key)) {
                    RESTORED_PLAYERS.put(activity, player);
                    if (!track.selected) {
                        applyTrackOverride(player, track);
                    } else {
                        ensureTextEnabled(player);
                    }
                    return true;
                }
            }
            if (attempt < 6) {
                MAIN.postDelayed(() -> restoreTrackSelection(activity, player, video, attempt + 1), 350L);
                return false;
            }
            RESTORED_PLAYERS.put(activity, player);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "Could not restore subtitle track", e);
            RESTORED_PLAYERS.put(activity, player);
            return true;
        }
    }

    private static void ensureTextEnabled(Object player) {
        try {
            Object parameters = player.getClass().getMethod("getTrackSelectionParameters").invoke(player);
            Object builder = parameters.getClass().getMethod("buildUpon").invoke(parameters);
            builder.getClass().getMethod("setTrackTypeDisabled", int.class, boolean.class)
                    .invoke(builder, 3, false);
            try {
                builder.getClass().getMethod("setDisabledTextTrackSelectionFlags", int.class).invoke(builder, 0);
            } catch (Exception ignored) {
            }
            try {
                builder.getClass().getMethod("setIgnoredTextSelectionFlags", int.class).invoke(builder, 0);
            } catch (Exception ignored) {
            }
            Object updated = builder.getClass().getMethod("build").invoke(builder);
            setPlayerTrackSelectionParameters(player, updated);
        } catch (Exception ignored) {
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
        Class<?> trackGroupClass = Class.forName("androidx.media3.common.TrackGroup");
        Class<?> overrideClass = Class.forName("androidx.media3.common.TrackSelectionOverride");
        Constructor<?> constructor = overrideClass.getConstructor(trackGroupClass, List.class);
        Object override = constructor.newInstance(
                track.mediaTrackGroup, Collections.singletonList(Integer.valueOf(track.index)));
        Object parameters = player.getClass().getMethod("getTrackSelectionParameters").invoke(player);
        Object builder = parameters.getClass().getMethod("buildUpon").invoke(parameters);
        builder.getClass().getMethod("setTrackTypeDisabled", int.class, boolean.class)
                .invoke(builder, 3, false);
        try {
            builder.getClass().getMethod("setDisabledTextTrackSelectionFlags", int.class).invoke(builder, 0);
        } catch (Exception ignored) {
        }
        try {
            builder.getClass().getMethod("setIgnoredTextSelectionFlags", int.class).invoke(builder, 0);
        } catch (Exception ignored) {
        }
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
            attachExternalSubtitle(activity, uri, "Local_subtitle");
        }
        return true;
    }

    private static void showMainMenu(Activity activity) {
        if (isActivityDead(activity)) return;
        String video = currentVideoKey(activity);
        int savedCount = video == null ? 0 : loadReadableSubtitles(activity, video).size();
        String savedItemLabel = savedCount > 0
                ? "Added subtitles for this video (" + savedCount + ")"
                : "Added subtitles for this video";
        final String[] items = {
                "Search online subtitles",
                "Open subtitle file",
                "Turn subtitles off",
                "Subtitle delay",
                "Subtitle appearance",
                "Subtitle status & cues",
                "API keys and Stremio addons",
                savedItemLabel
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
                        case 5: showSubtitleStatus(activity); break;
                        case 6: showApiSettings(activity); break;
                        case 7: showSavedSubtitlesMenu(activity); break;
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
                .setTitle("Search online subtitles")
                .setView(wrapScroll(activity, layout))
                .setNegativeButton("Cancel", null)
                .setNeutralButton("API keys", (d, w) -> showApiSettings(activity))
                .setPositiveButton("Search", (d, w) -> startSearch(activity,
                        title.getText().toString().trim(),
                        language.getText().toString().trim()))
                .show();
    }

    private static void startSearch(Activity activity, String queryTitle, String language) {
        ProgressDialog progress = showProgress(activity, "Identifying video and searching subtitles…");
        String filename = detectedFilename(activity);
        new Thread(() -> {
            SubtitleNetwork.Identity identity = null;
            SubtitleNetwork.SearchResponse response = null;
            String error = null;
            try {
                identity = SubtitleNetwork.identify(activity, filename, queryTitle, language);
                response = SubtitleNetwork.searchAll(activity, identity, language);
            } catch (Exception e) {
                error = safeMessage(e);
                Log.e(TAG, "Online subtitle search failed", e);
            }

            final SubtitleNetwork.Identity finalIdentity = identity;
            final SubtitleNetwork.SearchResponse finalResponse = response;
            final String finalError = error;
            MAIN.post(() -> {
                safeDismiss(progress);
                if (isActivityDead(activity)) return;
                if (finalError != null) {
                    dialogBuilder(activity)
                            .setTitle("Search failed")
                            .setMessage(finalError)
                            .setPositiveButton("OK", null)
                            .setNeutralButton("API keys", (d, w) -> showApiSettings(activity))
                            .show();
                    return;
                }
                if (finalResponse == null || finalResponse.results.isEmpty()) {
                    StringBuilder empty = new StringBuilder("No matching subtitles were found.");
                    if (finalResponse != null && !finalResponse.errors.isEmpty()) {
                        empty.append("\n\nProvider messages:\n");
                        for (String item : finalResponse.errors) {
                            empty.append("• ").append(item).append('\n');
                        }
                    }
                    dialogBuilder(activity)
                            .setTitle("No subtitles found")
                            .setMessage(empty.toString().trim())
                            .setPositiveButton("Try again", (d, w) -> showSearchPrompt(activity))
                            .setNeutralButton("API keys", (d, w) -> showApiSettings(activity))
                            .setNegativeButton("Close", null)
                            .show();
                    return;
                }
                showSearchResults(activity, finalIdentity, finalResponse.results);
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
            PreparedSubtitle prepared = null;
            String error = null;
            try {
                byte[] bytes = SubtitleNetwork.download(activity, result);
                if (bytes == null || bytes.length == 0) {
                    throw new IllegalStateException("The provider did not return a subtitle file.");
                }
                String hintExt = result.extension == null || "zip".equalsIgnoreCase(result.extension)
                        ? "srt" : result.extension;
                prepared = prepareSubtitleContent(bytes, hintExt);
            } catch (Exception e) {
                error = safeMessage(e);
                Log.e(TAG, "Download/prepare failed", e);
            }

            if (prepared == null) {
                final String finalError = error == null ? "Download failed." : error;
                MAIN.post(() -> {
                    safeDismiss(progress);
                    if (isActivityDead(activity)) return;
                    dialogBuilder(activity)
                            .setTitle("Could not load subtitle")
                            .setMessage(finalError)
                            .setPositiveButton("OK", null)
                            .show();
                });
                return;
            }

            Uri playable = null;
            Uri base = null;
            int cueCount = prepared.cues.size();
            try {
                String sourceName = (result.provider == null ? "Online" : result.provider) + "_subtitle";
                base = writeSubtitle(activity, prepared.bytes, prepared.extension,
                        sourceName + "_original", result.language);
                if (base == null) throw new IllegalStateException("Could not save subtitle");

                playable = writeSubtitle(activity, prepared.bytes, prepared.extension,
                        sourceName, result.language);
                if (playable == null) throw new IllegalStateException("Could not prepare subtitle");
            } catch (Exception e) {
                error = safeMessage(e);
            }

            final Uri finalPlayable = playable;
            final Uri finalBase = base;
            final String finalError = error;
            final int finalCueCount = cueCount;
            MAIN.post(() -> {
                safeDismiss(progress);
                if (isActivityDead(activity)) return;
                if (finalPlayable == null) {
                    toast(activity, finalError == null ? "Could not save downloaded subtitle" : finalError);
                    return;
                }
                String baseLabel = buildResultLabel(result, finalCueCount);
                String msg = finalCueCount > 0
                        ? "Subtitle added (" + finalCueCount + " cues)"
                        : "Subtitle added";
                attachPreparedSubtitle(activity, finalPlayable, finalBase,
                        baseLabel, result.language, finalCueCount, 0L, msg, true);
            });
        }, "MorpheSubtitleDownload").start();
    }

    private static String buildResultLabel(SubtitleNetwork.Result result, int cueCount) {
        String provider = result.provider == null || result.provider.trim().isEmpty()
                ? "Online" : result.provider.trim();
        StringBuilder sb = new StringBuilder(provider);
        if (result.hearingImpaired) sb.append(" SDH");
        if (cueCount > 0) sb.append(" (").append(cueCount).append(" cues)");
        return sb.toString();
    }

    private static String buildLocalLabel(Activity activity, Uri source, String sourceName, int cueCount) {
        String name = displayName(activity, source);
        if (name == null || name.trim().isEmpty()) {
            name = sourceName == null ? "Local" : sourceName;
        } else {
            name = name.trim();
            int dot = name.lastIndexOf('.');
            if (dot > 0) name = name.substring(0, dot);
            if (name.length() > 26) name = name.substring(0, 26) + "…";
        }
        return cueCount > 0 ? name + " (" + cueCount + " cues)" : name;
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
                "Improves title matching; Cinemeta is used automatically without it",
                "TMDB v3 API key",
                prefs.getString(SubtitleNetwork.TMDB_KEY, ""), true);

        EditText subdl = addSettingField(activity, layout,
                "SubDL API key (optional)",
                "From subdl.com/panel/api",
                "SubDL key",
                prefs.getString(SubtitleNetwork.SUBDL_KEY, ""), true);

        EditText wyzie = addSettingField(activity, layout,
                "Wyzie API key (optional)",
                "From sub.wyzie.ru",
                "Wyzie key",
                prefs.getString(SubtitleNetwork.WYZIE_KEY, ""), true);

        EditText addons = addSettingField(activity, layout,
                "Stremio subtitle addon URLs (one per line)",
                "Included default works with no API key",
                SubtitleNetwork.DEFAULT_ADDON,
                prefs.getString(SubtitleNetwork.ADDONS, SubtitleNetwork.DEFAULT_ADDON), false);
        addons.setSingleLine(false);
        addons.setMinLines(2);

        showSecrets.setOnCheckedChangeListener((buttonView, isChecked) -> {
            toggleSecretVisibility(opens, isChecked);
            toggleSecretVisibility(osPassword, isChecked);
            toggleSecretVisibility(tmdb, isChecked);
            toggleSecretVisibility(subdl, isChecked);
            toggleSecretVisibility(wyzie, isChecked);
        });

        dialogBuilder(activity)
                .setTitle("Subtitle providers & API keys")
                .setView(wrapScroll(activity, layout))
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Reset default addon", (d, w) -> {
                    prefs.edit().putString(SubtitleNetwork.ADDONS, SubtitleNetwork.DEFAULT_ADDON).apply();
                    toast(activity, "Default Stremio addon restored");
                })
                .setPositiveButton("Save", (d, w) -> {
                    String apiKeyVal = opens.getText().toString().trim();
                    String userVal = osUser.getText().toString().trim();
                    String passVal = osPassword.getText().toString().trim();

                    SharedPreferences.Editor editor = prefs.edit();
                    putOrRemove(editor, SubtitleNetwork.OPENSUBTITLES_KEY, apiKeyVal);
                    putOrRemove(editor, SubtitleNetwork.OPENSUBTITLES_USER, userVal);
                    putOrRemove(editor, SubtitleNetwork.OPENSUBTITLES_PASSWORD, passVal);
                    putOrRemove(editor, SubtitleNetwork.TMDB_KEY, tmdb.getText().toString());
                    putOrRemove(editor, SubtitleNetwork.SUBDL_KEY, subdl.getText().toString());
                    putOrRemove(editor, SubtitleNetwork.WYZIE_KEY, wyzie.getText().toString());
                    String addonText = addons.getText().toString().trim();
                    editor.putString(SubtitleNetwork.ADDONS,
                            addonText.isEmpty() ? SubtitleNetwork.DEFAULT_ADDON : addonText);
                    editor.apply();
                    SubtitleNetwork.clearOpenSubtitlesSession();

                    if (apiKeyVal.isEmpty() && (!userVal.isEmpty() || !passVal.isEmpty())) {
                        toast(activity, "Saved (add your OpenSubtitles API Consumer key too — login requires an API key)");
                    } else {
                        toast(activity, "Subtitle settings saved");
                    }
                })
                .show();
    }

    private static void toggleSecretVisibility(EditText field, boolean visible) {
        int selStart = field.getSelectionStart();
        int selEnd = field.getSelectionEnd();
        field.setTransformationMethod(visible
                ? HideReturnsTransformationMethod.getInstance()
                : PasswordTransformationMethod.getInstance());
        if (selStart >= 0 && selEnd >= 0) {
            field.setSelection(selStart, selEnd);
        }
    }

    private static EditText addSettingField(Activity activity, LinearLayout layout,
                                            String titleText, String helperText,
                                            String hint, String value, boolean secret) {
        TextView label = new TextView(activity);
        label.setText(titleText);
        label.setPadding(0, dp(activity, 10), 0, dp(activity, 2));
        layout.addView(label);
        if (helperText != null && !helperText.isEmpty()) {
            TextView helper = new TextView(activity);
            helper.setText(helperText);
            helper.setTextSize(12f);
            helper.setAlpha(0.75f);
            helper.setPadding(0, 0, 0, dp(activity, 4));
            layout.addView(helper);
        }
        EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setHint(hint);
        if (secret) {
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            input.setTransformationMethod(PasswordTransformationMethod.getInstance());
        } else {
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        }
        input.setText(value);
        layout.addView(input);
        return input;
    }

    private static void showSubtitleStatus(Activity activity) {
        if (isActivityDead(activity)) return;
        String video = currentVideoKey(activity);
        List<SavedSubtitle> saved = video == null ? Collections.emptyList()
                : loadReadableSubtitles(activity, video);
        SavedSubtitle activeEntry = video == null ? null : getActiveEntry(activity, video, saved);
        Uri activeUri = activeEntry != null ? Uri.parse(activeEntry.playableUri)
                : currentSubtitleUri(activity);
        Object playerView = getPlayerView(activity);
        Object player = findPlayer(activity);
        long positionMs = -1L;
        if (player != null) {
            try {
                Object pos = player.getClass().getMethod("getCurrentPosition").invoke(player);
                if (pos instanceof Number) positionMs = ((Number) pos).longValue();
            } catch (Exception ignored) {
            }
        }

        final StringBuilder playerSnapshot = new StringBuilder();
        final String loadErr = LAST_LOAD_ERROR.get(activity);
        if (loadErr != null && !loadErr.isEmpty()) {
            playerSnapshot.append("\nMedia3 load error: ").append(loadErr).append("\n");
        }
        final String cuesSeen = LAST_CUES_SUMMARY.get(activity);
        if (cuesSeen != null && !cuesSeen.isEmpty()) {
            playerSnapshot.append("Last rendered cue event: ").append(cuesSeen).append("\n");
        }
        if (playerView != null) {
            try {
                View sv = getSubtitleView(activity, playerView);
                if (sv != null) {
                    String vis = sv.getVisibility() == View.VISIBLE ? "VISIBLE"
                            : (sv.getVisibility() == View.INVISIBLE ? "INVISIBLE" : "GONE");
                    playerSnapshot.append("SubtitleView: ").append(vis)
                            .append(" (").append(sv.getWidth()).append("x").append(sv.getHeight())
                            .append(", alpha=").append(sv.getAlpha()).append(")\n");
                }
            } catch (Exception ignored) {
            }
        }
        boolean unselectedExternal = false;
        if (player != null) {
            try {
                List<SubtitleTrack> tracks = readTextTracks(player);
                playerSnapshot.append("\nMedia3 text tracks (").append(tracks.size()).append("):\n");
                SubtitleTrack ext = findMatchingExternalTrack(activity, video, tracks);
                for (SubtitleTrack t : tracks) {
                    playerSnapshot.append(t.selected ? "• [SELECTED] " : "• [ ] ");
                    playerSnapshot.append(t.language == null ? "?" : t.language);
                    if (t.label != null && !t.label.isEmpty()) playerSnapshot.append(" · ").append(t.label);
                    playerSnapshot.append(" (").append(nullToEmpty(t.codecs).isEmpty()
                            ? nullToEmpty(t.mime) : t.codecs);
                    if (t.id != null) playerSnapshot.append(", id=").append(t.id);
                    playerSnapshot.append(")\n");
                }
                if (ext != null && !ext.selected) unselectedExternal = true;
            } catch (Exception e) {
                playerSnapshot.append("\nTracks unavailable: ").append(safeMessage(e)).append("\n");
            }
        }

        final long posMs = positionMs;
        final String uiReportTail = playerSnapshot.toString();
        final boolean showSelectExternal = unselectedExternal && player != null;
        final int totalAdded = saved.size();
        final long activeDelayMs = activeEntry != null ? activeEntry.delayMs
                : (video == null ? 0L : SubtitleNetwork.prefs(activity).getLong(PREFIX_DELAY + video, 0L));
        final String activeLabel = activeEntry != null ? activeEntry.label : null;
        ProgressDialog progress = showProgress(activity, "Inspecting active subtitle…");
        new Thread(() -> {
            StringBuilder report = new StringBuilder();
            if (posMs >= 0) {
                report.append("Playback position: ").append(formatClock(posMs)).append("\n");
            }
            report.append("Added external tracks: ").append(totalAdded).append("\n");
            if (activeLabel != null) {
                report.append("Active external track: ").append(activeLabel).append("\n");
            }
            report.append("Delay: ").append(new DecimalFormat("0.###").format(activeDelayMs / 1000.0)).append(" s\n");

            if (activeUri == null) {
                report.append("Attached file: None\n");
            } else {
                String name = displayName(activity, activeUri);
                report.append("Attached file: ").append(name == null ? activeUri.toString() : name).append("\n");
                report.append("Readable: ").append(isReadableUri(activity, activeUri) ? "Yes" : "NO").append("\n");
                try {
                    byte[] raw = readUri(activity, activeUri);
                    report.append("Size: ").append(raw.length).append(" bytes\n");
                    PreparedSubtitle prep = prepareSubtitleContent(raw, extension(activity, activeUri));
                    report.append("Format: ").append(prep.extension.toUpperCase(Locale.ROOT))
                            .append(" · ").append(prep.cues.size()).append(" cues\n");
                    if (!prep.cues.isEmpty()) {
                        long first = prep.cues.get(0).startMs;
                        long last = prep.cues.get(prep.cues.size() - 1).endMs;
                        report.append("Time span: ").append(formatClock(first))
                                .append(" – ").append(formatClock(last)).append("\n");
                        if (posMs >= 0) {
                            appendNearestCues(report, prep.cues, posMs);
                        }
                    }
                } catch (Exception e) {
                    report.append("Parse error: ").append(safeMessage(e)).append("\n");
                }
            }
            report.append(uiReportTail);

            final String finalReport = report.toString().trim();
            MAIN.post(() -> {
                safeDismiss(progress);
                if (isActivityDead(activity)) return;
                AlertDialog.Builder b = dialogBuilder(activity)
                        .setTitle("Subtitle status & cues")
                        .setMessage(finalReport)
                        .setPositiveButton("OK", null)
                        .setNegativeButton("Adjust delay", (d, w) -> showDelayDialog(activity));
                if (showSelectExternal) {
                    b.setNeutralButton("Select external track", (d, w) -> {
                        try {
                            List<SubtitleTrack> tracks = readTextTracks(player);
                            SubtitleTrack ext = findMatchingExternalTrack(activity, video, tracks);
                            if (ext != null) {
                                applyTrackOverride(player, ext);
                                RESTORED_PLAYERS.put(activity, player);
                                if (video != null) {
                                    SubtitleNetwork.prefs(activity).edit()
                                            .putString(PREFIX_TRACK + video, ext.key)
                                            .apply();
                                }
                                toast(activity, "External subtitle track selected");
                            }
                        } catch (Exception e) {
                            toast(activity, "Could not select track: " + safeMessage(e));
                        }
                    });
                }
                b.show();
            });
        }, "MorpheSubtitleStatus").start();
    }

    private static void appendNearestCues(StringBuilder sb, List<CueItem> cues, long posMs) {
        if (cues == null || cues.isEmpty()) return;
        int nearest = 0;
        long bestDist = Long.MAX_VALUE;
        for (int i = 0; i < cues.size(); i++) {
            CueItem c = cues.get(i);
            long dist;
            if (posMs >= c.startMs && posMs <= c.endMs) {
                dist = 0L;
            } else {
                dist = Math.min(Math.abs(posMs - c.startMs), Math.abs(posMs - c.endMs));
            }
            if (dist < bestDist) {
                bestDist = dist;
                nearest = i;
            }
        }
        int from = Math.max(0, nearest - 1);
        int to = Math.min(cues.size() - 1, nearest + 1);
        sb.append("\nCues near ").append(formatClock(posMs)).append(":\n");
        for (int i = from; i <= to; i++) {
            CueItem c = cues.get(i);
            String clean = c.text.replaceAll("\\s+", " ").trim();
            if (clean.length() > 70) clean = clean.substring(0, 70) + "…";
            sb.append("  [").append(formatClock(c.startMs)).append(" -> ")
                    .append(formatClock(c.endMs)).append("] ").append(clean).append('\n');
        }
    }

    private static void showDelayDialog(Activity activity) {
        String video = currentVideoKey(activity);
        if (video == null) {
            toast(activity, "No video is active");
            return;
        }
        List<SavedSubtitle> saved = loadReadableSubtitles(activity, video);
        SavedSubtitle active = getActiveEntry(activity, video, saved);
        long current = active != null ? active.delayMs
                : SubtitleNetwork.prefs(activity).getLong(PREFIX_DELAY + video, 0L);

        EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setHint("For example: 1.5 or -0.5");
        input.setText(new DecimalFormat("0.###").format(current / 1000.0));
        String targetLine = active != null && active.label != null
                ? "\n\nAdjusting: " + active.label : "";
        dialogBuilder(activity)
                .setTitle("Subtitle delay (seconds)")
                .setMessage("Positive values display subtitles later; negative values display them earlier. Adjusts external SRT/VTT/ASS/SSA files." + targetLine)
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
        List<SavedSubtitle> saved = loadReadableSubtitles(activity, video);
        SavedSubtitle active = getActiveEntry(activity, video, saved);

        Uri base;
        if (active != null) {
            String baseStr = active.baseUri != null ? active.baseUri : active.playableUri;
            base = baseStr == null ? null : Uri.parse(baseStr);
        } else {
            String legacyBase = prefs.getString(PREFIX_SUBTITLE_BASE + video, null);
            if (legacyBase != null) {
                base = Uri.parse(legacyBase);
            } else {
                base = currentSubtitleUri(activity);
            }
        }
        if (base == null || !isReadableUri(activity, base)) {
            toast(activity, "Select an external subtitle first. Embedded subtitles cannot be shifted.");
            return;
        }

        final String targetId = active != null ? active.id : null;
        final String targetLabel = active != null ? active.label : buildLocalLabel(activity, base, "Subtitle", 0);
        final String targetLang = active != null && active.language != null
                ? active.language : extractLanguageFromUri(base);
        final long amount = delayMs;
        ProgressDialog progress = showProgress(activity, "Applying subtitle delay…");
        new Thread(() -> {
            Uri adjusted = null;
            int cueCount = active != null ? active.cues : 0;
            String error = null;
            try {
                PreparedSubtitle prep = prepareSubtitleContent(readUri(activity, base), extension(activity, base));
                cueCount = prep.cues.size();
                byte[] result = shiftSubtitle(prep.bytes, prep.extension, amount);
                if (result == null) {
                    throw new IllegalArgumentException(
                            "Delay only supports external SRT, VTT, ASS, or SSA subtitles");
                }
                adjusted = writeSubtitle(activity, result, prep.extension, "delayed", targetLang);
                if (adjusted == null) throw new IllegalStateException("Could not write shifted subtitle");
            } catch (Exception e) {
                error = safeMessage(e);
            }
            final Uri finalUri = adjusted;
            final int finalCueCount = cueCount;
            final String finalError = error;
            MAIN.post(() -> {
                safeDismiss(progress);
                if (isActivityDead(activity)) return;
                if (finalUri == null) {
                    toast(activity, finalError == null ? "Could not apply delay" : finalError);
                    return;
                }
                List<SavedSubtitle> latest = loadReadableSubtitles(activity, video);
                SavedSubtitle updatedEntry = null;
                if (targetId != null) {
                    for (SavedSubtitle e : latest) {
                        if (targetId.equals(e.id)) {
                            e.playableUri = finalUri.toString();
                            e.delayMs = amount;
                            if (finalCueCount > 0) e.cues = finalCueCount;
                            updatedEntry = e;
                            break;
                        }
                    }
                }
                if (updatedEntry == null) {
                    updatedEntry = new SavedSubtitle();
                    updatedEntry.id = nextEntryId();
                    updatedEntry.baseUri = base.toString();
                    updatedEntry.playableUri = finalUri.toString();
                    updatedEntry.label = ensureUniqueLabel(targetLabel, latest);
                    updatedEntry.language = targetLang;
                    updatedEntry.cues = finalCueCount;
                    updatedEntry.delayMs = amount;
                    latest.add(updatedEntry);
                }
                saveSubtitlesList(activity, video, latest);
                cleanupUnusedSubtitleFiles(activity, video, latest);
                prefs.edit()
                        .putString(PREFIX_ACTIVE_SUB_ID + video, updatedEntry.id)
                        .putString(PREFIX_SUBTITLE_URI + video, updatedEntry.playableUri)
                        .putString(PREFIX_SUBTITLE_BASE + video, updatedEntry.baseUri)
                        .putLong(PREFIX_DELAY + video, amount)
                        .putString(PREFIX_TRACK + video, "#external")
                        .apply();
                RESTORED_PLAYERS.remove(activity);
                LAST_LOAD_ERROR.remove(activity);
                reloadWithSubtitle(activity, finalUri, true);
                toast(activity, "Subtitle delay applied");
            });
        }, "MorpheSubtitleDelay").start();
    }

    private static String extractLanguageFromUri(Uri uri) {
        if (uri == null || uri.getPath() == null) return null;
        String path = uri.getPath().toLowerCase(Locale.ROOT);
        int last = path.lastIndexOf('.');
        if (last <= 0) return null;
        int prev = path.lastIndexOf('.', last - 1);
        if (prev < 0) return null;
        int len = last - prev - 1;
        if (len >= 2 && len <= 5) {
            return path.substring(prev + 1, last);
        }
        return null;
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

    private static View getSubtitleView(Activity activity, Object playerView) {
        if (activity == null || playerView == null) return null;
        if (playerView instanceof View) {
            int exoSubtitlesId = activity.getResources().getIdentifier(
                    "exo_subtitles", "id", activity.getPackageName());
            if (exoSubtitlesId != 0) {
                View found = ((View) playerView).findViewById(exoSubtitlesId);
                if (found != null) return found;
            }
        }
        try {
            Object sv = playerView.getClass().getMethod("getSubtitleView").invoke(playerView);
            if (sv instanceof View) return (View) sv;
        } catch (Exception ignored) {
        }
        return null;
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
            View subtitleView = getSubtitleView(activity, playerView);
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
            RESTORED_PLAYERS.remove(activity);
            Object player = findPlayer(activity);
            if (player != null) {
                setTextTrackDisabled(player, true);
                RESTORED_PLAYERS.put(activity, player);
                toast(activity, "Subtitles turned off");
                return;
            }
            reloadWithSubtitle(activity, null, true);
        } catch (Exception e) {
            try {
                reloadWithSubtitle(activity, null, true);
            } catch (Exception ignored) {
                toast(activity, "Could not disable the subtitle track");
            }
        }
    }

    private static void showSavedSubtitlesMenu(Activity activity) {
        String video = currentVideoKey(activity);
        if (video == null) return;
        List<SavedSubtitle> saved = loadReadableSubtitles(activity, video);
        if (saved.isEmpty()) {
            toast(activity, "No subtitles have been added for this video");
            return;
        }
        SavedSubtitle active = getActiveEntry(activity, video, saved);
        String activeId = active == null ? null : active.id;
        String savedTrack = SubtitleNetwork.prefs(activity).getString(PREFIX_TRACK + video, null);
        boolean disabled = "#none".equals(savedTrack);

        String[] items = new String[saved.size() + 1];
        for (int i = 0; i < saved.size(); i++) {
            SavedSubtitle e = saved.get(i);
            StringBuilder row = new StringBuilder();
            if (!disabled && e.id.equals(activeId)) row.append("✓ ");
            row.append(e.label == null ? "External subtitle" : e.label);
            if (e.language != null && !e.language.isEmpty()) {
                row.append(" · ").append(e.language.toUpperCase(Locale.ROOT));
            }
            if (e.delayMs != 0L) {
                row.append(" · ").append(new DecimalFormat("0.###").format(e.delayMs / 1000.0)).append("s");
            }
            items[i] = row.toString();
        }
        items[saved.size()] = "Remove all added subtitles";

        dialogBuilder(activity)
                .setTitle("Added subtitles (" + saved.size() + ")")
                .setItems(items, (d, which) -> {
                    if (which == saved.size()) {
                        clearAllSavedSubtitles(activity, video);
                    } else {
                        showSavedEntryActions(activity, video, saved.get(which));
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private static void showSavedEntryActions(Activity activity, String video, SavedSubtitle entry) {
        String[] actions = {"Use this subtitle", "Remove this subtitle"};
        dialogBuilder(activity)
                .setTitle(entry.label == null ? "External subtitle" : entry.label)
                .setItems(actions, (d, which) -> {
                    if (which == 0) {
                        Uri uri = Uri.parse(entry.playableUri);
                        if (!isReadableUri(activity, uri)) {
                            toast(activity, "Saved subtitle file is no longer available");
                            return;
                        }
                        SubtitleNetwork.prefs(activity).edit()
                                .putString(PREFIX_ACTIVE_SUB_ID + video, entry.id)
                                .putString(PREFIX_SUBTITLE_URI + video, entry.playableUri)
                                .putString(PREFIX_SUBTITLE_BASE + video,
                                        entry.baseUri != null ? entry.baseUri : entry.playableUri)
                                .putLong(PREFIX_DELAY + video, entry.delayMs)
                                .putString(PREFIX_TRACK + video, "#external")
                                .apply();
                        RESTORED_PLAYERS.remove(activity);
                        LAST_LOAD_ERROR.remove(activity);
                        reloadWithSubtitle(activity, uri, true);
                        toast(activity, "Switched to " + (entry.label == null ? "subtitle" : entry.label));
                    } else {
                        removeSavedSubtitle(activity, video, entry.id);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static void removeSavedSubtitle(Activity activity, String video, String entryId) {
        List<SavedSubtitle> saved = loadReadableSubtitles(activity, video);
        List<SavedSubtitle> remaining = new ArrayList<>();
        for (SavedSubtitle e : saved) {
            if (!entryId.equals(e.id)) remaining.add(e);
        }
        saveSubtitlesList(activity, video, remaining);
        cleanupUnusedSubtitleFiles(activity, video, remaining);

        SharedPreferences prefs = SubtitleNetwork.prefs(activity);
        SharedPreferences.Editor editor = prefs.edit();
        SavedSubtitle nextActive = remaining.isEmpty() ? null : remaining.get(remaining.size() - 1);
        Uri nextUri = nextActive == null ? null : Uri.parse(nextActive.playableUri);
        if (nextActive != null) {
            editor.putString(PREFIX_ACTIVE_SUB_ID + video, nextActive.id)
                    .putString(PREFIX_SUBTITLE_URI + video, nextActive.playableUri)
                    .putString(PREFIX_SUBTITLE_BASE + video,
                            nextActive.baseUri != null ? nextActive.baseUri : nextActive.playableUri)
                    .putLong(PREFIX_DELAY + video, nextActive.delayMs)
                    .putString(PREFIX_TRACK + video, "#external");
        } else {
            editor.remove(PREFIX_ACTIVE_SUB_ID + video)
                    .remove(PREFIX_SUBTITLE_URI + video)
                    .remove(PREFIX_SUBTITLE_BASE + video)
                    .remove(PREFIX_DELAY + video)
                    .remove(PREFIX_TRACK + video);
        }
        editor.apply();
        RESTORED_PLAYERS.remove(activity);
        reloadWithSubtitle(activity, nextUri, true);
        toast(activity, "Subtitle removed");
    }

    private static void clearAllSavedSubtitles(Activity activity, String video) {
        saveSubtitlesList(activity, video, Collections.emptyList());
        cleanupUnusedSubtitleFiles(activity, video, Collections.emptyList());
        SubtitleNetwork.prefs(activity).edit()
                .remove(PREFIX_ACTIVE_SUB_ID + video)
                .remove(PREFIX_SUBTITLE_URI + video)
                .remove(PREFIX_SUBTITLE_BASE + video)
                .remove(PREFIX_DELAY + video)
                .remove(PREFIX_TRACK + video)
                .apply();
        RESTORED_PLAYERS.remove(activity);
        reloadWithSubtitle(activity, null, true);
        toast(activity, "All added subtitles removed");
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
            int cueCount = 0;
            try {
                byte[] raw = readUri(activity, source);
                String hintExt = extension(activity, source);
                PreparedSubtitle prepared = prepareSubtitleContent(raw, hintExt);
                cueCount = prepared.cues.size();
                String lang = languageTag != null ? languageTag : extractLanguageFromUri(source);
                base = writeSubtitle(activity, prepared.bytes, prepared.extension,
                        sourceName + "_original", lang);
                if (base == null) throw new IllegalStateException("Could not copy subtitle");
                playable = writeSubtitle(activity, prepared.bytes, prepared.extension,
                        sourceName, lang);
                if (playable == null) throw new IllegalStateException("Could not prepare subtitle");
            } catch (Exception e) {
                error = safeMessage(e);
            }
            final Uri finalPlayable = playable;
            final Uri finalBase = base;
            final String finalError = error;
            final int finalCueCount = cueCount;
            final String resolvedLang = languageTag != null ? languageTag : extractLanguageFromUri(source);
            MAIN.post(() -> {
                safeDismiss(progress);
                if (isActivityDead(activity)) return;
                if (finalPlayable == null) {
                    dialogBuilder(activity)
                            .setTitle("Could not load subtitle")
                            .setMessage(finalError == null ? "Could not prepare subtitle" : finalError)
                            .setPositiveButton("OK", null)
                            .show();
                    return;
                }
                String label = buildLocalLabel(activity, source, sourceName, finalCueCount);
                String msg = finalCueCount > 0
                        ? "Subtitle added (" + finalCueCount + " cues)"
                        : "Subtitle added";
                attachPreparedSubtitle(activity, finalPlayable, finalBase,
                        label, resolvedLang, finalCueCount, 0L, msg, true);
            });
        }, "MorpheSubtitleFile").start();
    }

    private static void attachPreparedSubtitle(Activity activity, Uri playable, Uri base,
                                               String label, String language, int cueCount,
                                               long delayMs, String message, boolean reloadNow) {
        String video = currentVideoKey(activity);
        if (video != null) {
            List<SavedSubtitle> saved = loadReadableSubtitles(activity, video);
            captureStockSubtitleIfNeeded(activity, video, saved, playable);

            SavedSubtitle entry = new SavedSubtitle();
            entry.id = nextEntryId();
            entry.playableUri = playable.toString();
            entry.baseUri = base != null ? base.toString() : playable.toString();
            entry.label = ensureUniqueLabel(label, saved);
            entry.language = language;
            entry.cues = cueCount;
            entry.delayMs = delayMs;
            saved.add(entry);

            saveSubtitlesList(activity, video, saved);
            cleanupUnusedSubtitleFiles(activity, video, saved);

            SubtitleNetwork.prefs(activity).edit()
                    .putString(PREFIX_ACTIVE_SUB_ID + video, entry.id)
                    .putString(PREFIX_SUBTITLE_URI + video, entry.playableUri)
                    .putString(PREFIX_SUBTITLE_BASE + video, entry.baseUri)
                    .putLong(PREFIX_DELAY + video, delayMs)
                    .putString(PREFIX_TRACK + video, "#external")
                    .apply();
        }
        RESTORED_PLAYERS.remove(activity);
        LAST_LOAD_ERROR.remove(activity);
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
                // PlayerActivity.releasePlayer(true) safely checks `if (player != null)`.
                bridge.patch_releasePlayer(true);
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

    private static List<SavedSubtitle> loadReadableSubtitles(Activity activity, String video) {
        List<SavedSubtitle> result = new ArrayList<>();
        if (activity == null || video == null) return result;
        SharedPreferences prefs = SubtitleNetwork.prefs(activity);
        String rawJson = prefs.getString(PREFIX_SUBTITLE_LIST + video, null);
        boolean dirty = false;

        if (rawJson != null && !rawJson.isEmpty()) {
            try {
                JSONArray array = new JSONArray(rawJson);
                for (int i = 0; i < array.length(); i++) {
                    JSONObject obj = array.optJSONObject(i);
                    if (obj == null) continue;
                    String pUri = obj.optString("playableUri", "");
                    if (pUri.isEmpty() || !isReadableUri(activity, Uri.parse(pUri))) {
                        dirty = true;
                        continue;
                    }
                    SavedSubtitle e = new SavedSubtitle();
                    e.id = obj.optString("id", nextEntryId());
                    e.playableUri = pUri;
                    String bUri = obj.optString("baseUri", pUri);
                    e.baseUri = bUri.isEmpty() ? pUri : bUri;
                    e.label = obj.optString("label", "External subtitle");
                    String lang = obj.optString("language", "");
                    e.language = lang.isEmpty() ? null : lang;
                    e.cues = obj.optInt("cues", 0);
                    e.delayMs = obj.optLong("delayMs", 0L);
                    result.add(e);
                }
            } catch (Exception e) {
                Log.w(TAG, "Could not parse saved subtitles list", e);
            }
        } else {
            // Migrate legacy single-subtitle entry seamlessly.
            String legacyUri = prefs.getString(PREFIX_SUBTITLE_URI + video, null);
            if (legacyUri != null && !legacyUri.isEmpty() && isReadableUri(activity, Uri.parse(legacyUri))) {
                String legacyBase = prefs.getString(PREFIX_SUBTITLE_BASE + video, legacyUri);
                SavedSubtitle migrated = new SavedSubtitle();
                migrated.id = nextEntryId();
                migrated.playableUri = legacyUri;
                migrated.baseUri = legacyBase != null && !legacyBase.isEmpty() ? legacyBase : legacyUri;
                migrated.label = buildLocalLabel(activity, Uri.parse(legacyUri), "Saved subtitle", 0);
                migrated.language = extractLanguageFromUri(Uri.parse(legacyUri));
                migrated.cues = 0;
                migrated.delayMs = prefs.getLong(PREFIX_DELAY + video, 0L);
                result.add(migrated);
                saveSubtitlesList(activity, video, result);
                prefs.edit().putString(PREFIX_ACTIVE_SUB_ID + video, migrated.id).apply();
            }
        }

        if (dirty) {
            saveSubtitlesList(activity, video, result);
        }
        return result;
    }

    private static void saveSubtitlesList(Context context, String video, List<SavedSubtitle> list) {
        if (context == null || video == null) return;
        JSONArray array = new JSONArray();
        if (list != null) {
            for (SavedSubtitle e : list) {
                try {
                    JSONObject obj = new JSONObject();
                    obj.put("id", e.id);
                    obj.put("playableUri", e.playableUri);
                    obj.put("baseUri", e.baseUri == null ? e.playableUri : e.baseUri);
                    obj.put("label", e.label == null ? "External subtitle" : e.label);
                    if (e.language != null) obj.put("language", e.language);
                    obj.put("cues", e.cues);
                    obj.put("delayMs", e.delayMs);
                    array.put(obj);
                } catch (Exception ignored) {
                }
            }
        }
        SubtitleNetwork.prefs(context).edit()
                .putString(PREFIX_SUBTITLE_LIST + video, array.toString())
                .apply();
    }

    private static SavedSubtitle getActiveEntry(Context context, String video, List<SavedSubtitle> saved) {
        if (saved == null || saved.isEmpty()) return null;
        String activeId = SubtitleNetwork.prefs(context).getString(PREFIX_ACTIVE_SUB_ID + video, null);
        if (activeId != null) {
            for (SavedSubtitle e : saved) {
                if (activeId.equals(e.id)) return e;
            }
        }
        return saved.get(saved.size() - 1);
    }

    private static void captureStockSubtitleIfNeeded(Activity activity, String video,
                                                     List<SavedSubtitle> saved, Uri skipUri) {
        Uri stock = currentSubtitleUri(activity);
        if (stock == null) return;
        if (skipUri != null && stock.equals(skipUri)) return;
        if (containsUri(saved, stock)) return;
        if (!isReadableUri(activity, stock)) return;

        SavedSubtitle entry = new SavedSubtitle();
        entry.id = nextEntryId();
        entry.playableUri = stock.toString();
        entry.baseUri = stock.toString();
        entry.label = ensureUniqueLabel(buildLocalLabel(activity, stock, "Local subtitle", 0), saved);
        entry.language = extractLanguageFromUri(stock);
        entry.cues = 0;
        entry.delayMs = 0L;
        saved.add(entry);
        saveSubtitlesList(activity, video, saved);
    }

    private static boolean containsUri(List<SavedSubtitle> saved, Uri uri) {
        if (saved == null || uri == null) return false;
        String target = uri.toString();
        for (SavedSubtitle e : saved) {
            if (target.equals(e.playableUri) || target.equals(e.baseUri)) return true;
        }
        return false;
    }

    private static String ensureUniqueLabel(String desired, List<SavedSubtitle> existing) {
        String base = desired == null || desired.trim().isEmpty() ? "External subtitle" : desired.trim();
        if (existing == null || existing.isEmpty()) return base;
        boolean conflict = false;
        for (SavedSubtitle e : existing) {
            if (base.equals(e.label)) {
                conflict = true;
                break;
            }
        }
        if (!conflict) return base;
        for (int n = 2; n < 100; n++) {
            String candidate = base + " #" + n;
            boolean used = false;
            for (SavedSubtitle e : existing) {
                if (candidate.equals(e.label)) {
                    used = true;
                    break;
                }
            }
            if (!used) return candidate;
        }
        return base;
    }

    private static String nextEntryId() {
        return System.currentTimeMillis() + "_" + Long.toHexString(System.nanoTime() & 0xFFFFL);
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
        base = base.replaceAll("[\\\\/:*?\"<>|.\\s\\p{Cntrl}]+", "_").trim();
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

    private static void cleanupUnusedSubtitleFiles(Context context, String video,
                                                   List<SavedSubtitle> activeEntries) {
        if (context == null || video == null) return;
        File dir = new File(new File(context.getFilesDir(), "morphe_subtitles"), video);
        File[] files = dir.listFiles();
        if (files == null) return;
        Set<String> keepPaths = new HashSet<>();
        if (activeEntries != null) {
            for (SavedSubtitle e : activeEntries) {
                addFilePath(keepPaths, e.playableUri);
                addFilePath(keepPaths, e.baseUri);
            }
        }
        for (File file : files) {
            if (keepPaths.contains(file.getAbsolutePath())) continue;
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    private static void addFilePath(Set<String> paths, String rawUri) {
        if (rawUri == null || rawUri.isEmpty()) return;
        Uri u = Uri.parse(rawUri);
        if ("file".equals(u.getScheme()) && u.getPath() != null) {
            paths.add(new File(u.getPath()).getAbsolutePath());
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

    private static final class CueItem {
        final long startMs;
        final long endMs;
        final String text;

        CueItem(long startMs, long endMs, String text) {
            this.startMs = startMs;
            this.endMs = endMs;
            this.text = text;
        }
    }

    private static final class PreparedSubtitle {
        final byte[] bytes;
        final String extension;
        final List<CueItem> cues;

        PreparedSubtitle(byte[] bytes, String extension, List<CueItem> cues) {
            this.bytes = bytes;
            this.extension = extension;
            this.cues = cues;
        }
    }

    private static PreparedSubtitle prepareSubtitleContent(byte[] raw, String hintExtension) {
        if (raw == null || raw.length == 0) {
            throw new IllegalStateException("Subtitle file is empty");
        }
        String text = decodeTextBestEffort(raw);
        String trimmed = stripBom(text).trim();
        if (trimmed.isEmpty()) {
            throw new IllegalStateException("Subtitle file contains no text");
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("<!doctype") || lower.startsWith("<html") || lower.contains("<html")) {
            throw new IllegalStateException("Provider returned an HTML error page instead of a subtitle file");
        }

        String normalized = normalizeLineEndings(stripBom(text));
        String ext = hintExtension == null ? "srt" : hintExtension.toLowerCase(Locale.ROOT);

        // Native XML / TTML / WebVTT / ASS / SSA can play directly when valid,
        // while SRT and ambiguous text formats are canonicalized into strict UTF-8 SubRip.
        if (lower.contains("<tt") || "ttml".equals(ext) || "dfxp".equals(ext) || "xml".equals(ext)) {
            return new PreparedSubtitle(normalized.getBytes(StandardCharsets.UTF_8), "ttml", Collections.emptyList());
        }
        if (trimmed.startsWith("WEBVTT")) {
            List<CueItem> vttCues = parseSrtOrVttCues(normalized);
            if (!vttCues.isEmpty()) {
                return new PreparedSubtitle(buildCanonicalSrt(vttCues), "srt", vttCues);
            }
            return new PreparedSubtitle(normalized.getBytes(StandardCharsets.UTF_8), "vtt", Collections.emptyList());
        }
        if (lower.contains("[script info]") || lower.contains("dialogue:")) {
            List<CueItem> assCues = parseAssCues(normalized);
            String assExt = "ssa".equals(ext) ? "ssa" : "ass";
            return new PreparedSubtitle(normalized.getBytes(StandardCharsets.UTF_8), assExt, assCues);
        }

        List<CueItem> cues = parseSrtOrVttCues(normalized);
        if (!cues.isEmpty()) {
            return new PreparedSubtitle(buildCanonicalSrt(cues), "srt", cues);
        }

        cues = parseMicroDvdCues(normalized);
        if (!cues.isEmpty()) {
            return new PreparedSubtitle(buildCanonicalSrt(cues), "srt", cues);
        }

        cues = parseSubViewerCues(normalized);
        if (!cues.isEmpty()) {
            return new PreparedSubtitle(buildCanonicalSrt(cues), "srt", cues);
        }

        throw new IllegalStateException("Downloaded file is not a valid SRT, VTT, ASS, or SUB subtitle");
    }

    private static String decodeTextBestEffort(byte[] raw) {
        if (raw.length >= 2) {
            if ((raw[0] & 0xFF) == 0xFF && (raw[1] & 0xFF) == 0xFE) {
                return new String(raw, 2, raw.length - 2, StandardCharsets.UTF_16LE);
            }
            if ((raw[0] & 0xFF) == 0xFE && (raw[1] & 0xFF) == 0xFF) {
                return new String(raw, 2, raw.length - 2, StandardCharsets.UTF_16BE);
            }
        }
        int start = 0;
        if (raw.length >= 3 && (raw[0] & 0xFF) == 0xEF
                && (raw[1] & 0xFF) == 0xBB && (raw[2] & 0xFF) == 0xBF) {
            start = 3;
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(raw, start, raw.length - start))
                    .toString();
        } catch (Exception ignored) {
        }
        try {
            return Charset.forName("windows-1252").decode(ByteBuffer.wrap(raw, start, raw.length - start)).toString();
        } catch (Exception ignored) {
        }
        return new String(raw, start, raw.length - start, StandardCharsets.UTF_8);
    }

    private static String stripBom(String text) {
        if (text != null && !text.isEmpty() && text.charAt(0) == '\uFEFF') {
            return text.substring(1);
        }
        return text == null ? "" : text;
    }

    private static String normalizeLineEndings(String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static List<CueItem> parseSrtOrVttCues(String text) {
        List<CueItem> cues = new ArrayList<>();
        String[] lines = text.split("\n", -1);
        int i = 0;
        while (i < lines.length) {
            Matcher m = SRT_TIMING_LINE.matcher(lines[i]);
            if (!m.matches()) {
                i++;
                continue;
            }
            long startMs = parseClockMs(m.group(1));
            long endMs = parseClockMs(m.group(2));
            i++;
            StringBuilder body = new StringBuilder();
            while (i < lines.length) {
                String line = lines[i];
                if (line.trim().isEmpty()) {
                    break;
                }
                if (SRT_TIMING_LINE.matcher(line).matches()) {
                    break;
                }
                if (line.trim().matches("\\d+") && i + 1 < lines.length
                        && SRT_TIMING_LINE.matcher(lines[i + 1]).matches()) {
                    break;
                }
                if (body.length() > 0) body.append('\n');
                body.append(line.trim());
                i++;
            }
            if (startMs < 0) {
                continue;
            }
            if (endMs <= startMs) {
                endMs = startMs + 1500L;
            }
            String content = body.toString().trim();
            if (!content.isEmpty()) {
                cues.add(new CueItem(startMs, endMs, content));
            }
        }
        return cues;
    }

    private static List<CueItem> parseMicroDvdCues(String text) {
        List<CueItem> cues = new ArrayList<>();
        String[] lines = text.split("\n");
        double fps = MICRODVD_DEFAULT_FPS;
        for (String line : lines) {
            Matcher m = MICRODVD_LINE.matcher(line);
            if (!m.matches()) continue;
            try {
                long fStart = Long.parseLong(m.group(1));
                long fEnd = Long.parseLong(m.group(2));
                String rawBody = m.group(3) == null ? "" : m.group(3).trim();
                // MicroDVD {1}{1}23.976 fps header line
                if (fStart == 1 && fEnd == 1 && rawBody.matches("\\d{2}(?:\\.\\d+)?")) {
                    double parsedFps = Double.parseDouble(rawBody);
                    if (parsedFps > 10.0 && parsedFps < 120.0) fps = parsedFps;
                    continue;
                }
                String clean = rawBody.replace("|", "\n").replaceAll("\\{[^}]*\\}", "").trim();
                if (clean.isEmpty()) continue;
                long startMs = Math.round(fStart * 1000.0 / fps);
                long endMs = Math.round(fEnd * 1000.0 / fps);
                if (endMs <= startMs) endMs = startMs + 1500L;
                cues.add(new CueItem(startMs, endMs, clean));
            } catch (Exception ignored) {
            }
        }
        return cues;
    }

    private static List<CueItem> parseSubViewerCues(String text) {
        List<CueItem> cues = new ArrayList<>();
        String[] lines = text.split("\n", -1);
        int i = 0;
        while (i < lines.length) {
            Matcher m = SUBVIEWER_TIMING.matcher(lines[i]);
            if (!m.matches()) {
                i++;
                continue;
            }
            long startMs = parseClockMs(m.group(1));
            long endMs = parseClockMs(m.group(2));
            i++;
            StringBuilder body = new StringBuilder();
            while (i < lines.length) {
                String line = lines[i];
                if (line.trim().isEmpty()) break;
                if (SUBVIEWER_TIMING.matcher(line).matches()) break;
                if (body.length() > 0) body.append('\n');
                body.append(line.replace("[br]", "\n").replace("[BR]", "\n"));
                i++;
            }
            String content = body.toString().trim();
            if (startMs >= 0 && endMs >= 0 && !content.isEmpty()) {
                if (endMs <= startMs) endMs = startMs + 1500L;
                cues.add(new CueItem(startMs, endMs, content));
            }
        }
        return cues;
    }

    private static List<CueItem> parseAssCues(String text) {
        List<CueItem> cues = new ArrayList<>();
        String[] lines = text.split("\n");
        for (String line : lines) {
            Matcher m = ASS_DIALOGUE.matcher(line);
            if (!m.matches()) continue;
            long startMs = parseAssMs(m.group(1));
            long endMs = parseAssMs(m.group(2));
            String body = m.group(3) == null ? ""
                    : m.group(3).replaceAll("\\{[^}]*\\}", "").replace("\\N", "\n").replace("\\n", "\n").trim();
            if (startMs >= 0 && endMs >= 0 && !body.isEmpty()) {
                cues.add(new CueItem(startMs, endMs, body));
            }
        }
        return cues;
    }

    private static byte[] buildCanonicalSrt(List<CueItem> cues) {
        StringBuilder out = new StringBuilder();
        int index = 1;
        for (CueItem cue : cues) {
            if (cue.text == null || cue.text.trim().isEmpty()) continue;
            if (index > 1) out.append('\n');
            out.append(index++).append('\n');
            out.append(formatSrtTime(cue.startMs)).append(" --> ")
                    .append(formatSrtTime(cue.endMs)).append('\n');
            out.append(cue.text.trim()).append('\n');
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static long parseAssMs(String raw) {
        if (raw == null) return -1L;
        try {
            String[] parts = raw.trim().split(":");
            if (parts.length != 3) return -1L;
            long h = Long.parseLong(parts[0].trim());
            long m = Long.parseLong(parts[1].trim());
            String[] sec = parts[2].trim().replace(',', '.').split("\\.");
            long s = Long.parseLong(sec[0]);
            long ms = 0L;
            if (sec.length > 1) {
                String frac = sec[1];
                if (frac.length() == 1) ms = Long.parseLong(frac) * 100L;
                else if (frac.length() == 2) ms = Long.parseLong(frac) * 10L;
                else ms = Long.parseLong(frac.substring(0, 3));
            }
            return (h * 3600L + m * 60L + s) * 1000L + ms;
        } catch (Exception ignored) {
            return -1L;
        }
    }

    private static long parseClockMs(String raw) {
        if (raw == null) return -1L;
        try {
            String t = raw.trim().replace(',', '.');
            String[] colonParts = t.split(":");
            if (colonParts.length == 4) {
                t = colonParts[0] + ":" + colonParts[1] + ":" + colonParts[2] + "." + colonParts[3];
                colonParts = t.split(":");
            }
            long h = 0L;
            long m;
            String secPart;
            if (colonParts.length == 3) {
                h = Long.parseLong(colonParts[0].trim());
                m = Long.parseLong(colonParts[1].trim());
                secPart = colonParts[2].trim();
            } else if (colonParts.length == 2) {
                m = Long.parseLong(colonParts[0].trim());
                secPart = colonParts[1].trim();
            } else {
                return -1L;
            }
            String[] secDot = secPart.split("\\.");
            long s = Long.parseLong(secDot[0]);
            long ms = 0L;
            if (secDot.length > 1 && !secDot[1].isEmpty()) {
                String frac = secDot[1];
                if (frac.length() == 1) ms = Long.parseLong(frac) * 100L;
                else if (frac.length() == 2) ms = Long.parseLong(frac) * 10L;
                else ms = Long.parseLong(frac.substring(0, 3));
            }
            return Math.max(0L, (h * 3600L + m * 60L + s) * 1000L + ms);
        } catch (Exception ignored) {
            return -1L;
        }
    }

    private static String formatSrtTime(long ms) {
        long clamped = Math.max(0L, ms);
        long hours = clamped / 3600000L;
        long minutes = (clamped / 60000L) % 60L;
        long seconds = (clamped / 1000L) % 60L;
        long millis = clamped % 1000L;
        return String.format(Locale.ROOT, "%02d:%02d:%02d,%03d", hours, minutes, seconds, millis);
    }

    private static String formatClock(long ms) {
        long clamped = Math.max(0L, ms);
        long hours = clamped / 3600000L;
        long minutes = (clamped / 60000L) % 60L;
        long seconds = (clamped / 1000L) % 60L;
        return String.format(Locale.ROOT, "%02d:%02d:%02d", hours, minutes, seconds);
    }

    private static byte[] shiftSubtitle(byte[] data, String extension, long offsetMs) {
        String text = new String(data, StandardCharsets.UTF_8);
        String ext = extension == null ? "" : extension.toLowerCase(Locale.ROOT);
        if ("ttml".equals(ext) || "xml".equals(ext) || "dfxp".equals(ext)) return null;

        if ("ass".equals(ext) || "ssa".equals(ext)
                || text.toLowerCase(Locale.ROOT).contains("dialogue:")) {
            Pattern dialogue = Pattern.compile(
                    "(?i)(Dialogue:\\s*\\d+\\s*,\\s*)(\\d+:\\d{2}:\\d{2}\\.\\d{2})(\\s*,\\s*)(\\d+:\\d{2}:\\d{2}\\.\\d{2})(.*)");
            String[] lines = text.split("\n", -1);
            StringBuilder output = new StringBuilder();
            for (int i = 0; i < lines.length; i++) {
                Matcher m = dialogue.matcher(lines[i]);
                if (m.matches()) {
                    String start = shiftAssTime(m.group(2), offsetMs);
                    String end = shiftAssTime(m.group(4), offsetMs);
                    lines[i] = m.group(1) + start + m.group(3) + end + m.group(5);
                }
                if (i > 0) output.append('\n');
                output.append(lines[i]);
            }
            return output.toString().getBytes(StandardCharsets.UTF_8);
        }

        if ("sub".equals(ext)) {
            Pattern sub = Pattern.compile("(\\d{2}:\\d{2}:\\d{2}\\.\\d{2}),(\\d{2}:\\d{2}:\\d{2}\\.\\d{2})(.*)");
            String[] lines = text.split("\n", -1);
            StringBuilder output = new StringBuilder();
            for (int i = 0; i < lines.length; i++) {
                Matcher m = sub.matcher(lines[i]);
                if (m.matches()) {
                    String start = shiftAssTime(m.group(1), offsetMs);
                    String end = shiftAssTime(m.group(2), offsetMs);
                    lines[i] = m.group(1) + start + "," + end + m.group(4);
                }
                if (i > 0) output.append('\n');
                output.append(lines[i]);
            }
            return output.toString().getBytes(StandardCharsets.UTF_8);
        }

        Pattern time = Pattern.compile(
                "(?m)(\\d{1,3}:\\d{2}:\\d{2}[,.]\\d{3}|\\d{2}:\\d{2}[,.]\\d{3})\\s*-->\\s*(\\d{1,3}:\\d{2}:\\d{2}[,.]\\d{3}|\\d{2}:\\d{2}[,.]\\d{3})");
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
            long base = parseClockMs(time);
            if (base < 0) return time;
            long total = Math.max(0L, base + offsetMs);
            long hours = total / 3600000L;
            long minutes = (total / 60000L) % 60;
            long seconds = (total / 1000L) % 60;
            long millis = total % 1000L;
            if (time.split(":").length == 3 || hours > 0) {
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
        } catch (Exception ignored) {
        }
        try {
            Class<?> playerType = Class.forName("androidx.media3.common.Player");
            Class<?> cur = playerView.getClass();
            while (cur != null) {
                for (Field f : cur.getDeclaredFields()) {
                    if (playerType.isAssignableFrom(f.getType())) {
                        f.setAccessible(true);
                        Object val = f.get(playerView);
                        if (val != null) return val;
                    }
                }
                cur = cur.getSuperclass();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Object findPlayer(Activity activity) {
        Object fromView = getPlayerFromView(getPlayerView(activity));
        if (fromView != null || activity == null) return fromView;
        try {
            Class<?> playerType = Class.forName("androidx.media3.common.Player");
            for (Field f : activity.getClass().getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) && playerType.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    Object val = f.get(null);
                    if (val != null) return val;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static List<?> getApiSubs(Activity activity) {
        if (!(activity instanceof SubtitlePlayerBridge)) return null;
        try {
            Object subs = ((SubtitlePlayerBridge) activity).patch_getApiSubs();
            return subs instanceof List ? (List<?>) subs : null;
        } catch (Throwable ignored) {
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

    private static String safeThrowable(Throwable t) {
        if (t == null) return "Unknown error";
        String m = t.getMessage();
        return m == null || m.trim().isEmpty() ? t.getClass().getSimpleName() : m;
    }

    private static String twoDigits(Integer n) {
        if (n == null) return "00";
        return n < 10 ? "0" + n : String.valueOf(n);
    }
}
