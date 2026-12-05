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
import android.os.SystemClock;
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
    private static final double MICRODVD_DEFAULT_FPS = 23.976;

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
    private static final WeakHashMap<Activity, Object> ANALYTICS_PLAYERS = new WeakHashMap<>();
    private static final WeakHashMap<Activity, Object> ANALYTICS_LISTENERS = new WeakHashMap<>();
    private static final WeakHashMap<Activity, String> TRACK_VIDEO_KEYS = new WeakHashMap<>();
    private static final WeakHashMap<Activity, Object> RESTORED_PLAYERS = new WeakHashMap<>();
    private static final WeakHashMap<Activity, String> LAST_LOAD_ERROR = new WeakHashMap<>();
    private static final WeakHashMap<Activity, String> LAST_CUES_SUMMARY = new WeakHashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final Pattern SRT_TIMING_LINE = Pattern.compile(
            "^\\s*(\\d{1,3}:\\d{1,2}:\\d{1,2}(?:[.,:]\\d{1,3})?|\\d{1,2}:\\d{1,2}(?:[.,:]\\d{1,3})?)\\s*-->\\s*(\\d{1,3}:\\d{1,2}:\\d{1,2}(?:[.,:]\\d{1,3})?|\\d{1,2}:\\d{1,2}(?:[.,:]\\d{1,3})?)(?:\\s+.*)?$");
    private static final Pattern MICRODVD_LINE = Pattern.compile(
            "^\\s*\\{(\\d+)\\}\\{(\\d+)\\}(.*)$");
    private static final Pattern SUBVIEWER_TIMING = Pattern.compile(
            "^\\s*(\\d{1,2}:\\d{2}:\\d{2}[.,]\\d{1,3})\\s*,\\s*(\\d{1,2}:\\d{2}:\\d{2}[.,]\\d{1,3})\\s*$");
    private static final Pattern ASS_DIALOGUE = Pattern.compile(
            "(?i)^Dialogue:\\s*(?:\\d+|Marked=\\d+)\\s*,\\s*([^,]+)\\s*,\\s*([^,]+)\\s*,[^,]*,[^,]*,[^,]*,[^,]*,[^,]*,[^,]*,(.*)$");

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

        MAIN.postDelayed(() -> attachTrackObserver(activity, video, 0), 350L);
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
            Object playerView = getPlayerView(activity);
            if (playerView == null) return;
            Object player = getPlayerFromView(playerView);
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
                SubtitleTrack external = findExternalTextTrack(tracks);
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
        final String[] items = {
                "Search online subtitles",
                "Open subtitle file",
                "Turn subtitles off",
                "Subtitle delay",
                "Subtitle appearance",
                "Subtitle status & cues",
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
                        case 5: showSubtitleStatus(activity); break;
                        case 6: showApiSettings(activity); break;
                        case 7: restoreSavedSubtitle(activity); break;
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
            try {
                String sourceName = (result.provider == null ? "Online" : result.provider) + "_subtitle";
                base = writeSubtitle(activity, prepared.bytes, prepared.extension,
                        sourceName + "_original", result.language);
                if (base == null) throw new IllegalStateException("Could not save subtitle");

                String video = currentVideoKey(activity);
                long delay = video == null ? 0L : SubtitleNetwork.prefs(activity).getLong(PREFIX_DELAY + video, 0L);
                byte[] shifted = delay == 0L ? prepared.bytes
                        : shiftSubtitle(prepared.bytes, prepared.extension, delay);
                if (shifted == null) {
                    shifted = prepared.bytes;
                    if (video != null) {
                        SubtitleNetwork.prefs(activity).edit().putLong(PREFIX_DELAY + video, 0L).apply();
                    }
                }
                playable = writeSubtitle(activity, shifted, prepared.extension, sourceName, result.language);
                if (playable == null) throw new IllegalStateException("Could not prepare subtitle");
                cleanupOldSubtitles(activity, video, base, playable);
            } catch (Exception e) {
                error = safeMessage(e);
            }

            final Uri finalPlayable = playable;
            final Uri finalBase = base;
            final String finalError = error;
            final int cueCount = prepared.cues.size();
            MAIN.post(() -> {
                safeDismiss(progress);
                if (isActivityDead(activity)) return;
                if (finalPlayable == null) {
                    toast(activity, finalError == null ? "Could not save downloaded subtitle" : finalError);
                    return;
                }
                boolean hasActivePlayer = getPlayerFromView(getPlayerView(activity)) != null;
                String msg = cueCount > 0
                        ? "Subtitle loaded (" + cueCount + " cues)"
                        : "Subtitle loaded";
                attachPreparedSubtitle(activity, finalPlayable, finalBase, msg, hasActivePlayer);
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

    private static void showSubtitleStatus(Activity activity) {
        if (isActivityDead(activity)) return;
        String video = currentVideoKey(activity);
        Uri activeUri = currentSubtitleUri(activity);
        Object playerView = getPlayerView(activity);
        Object player = getPlayerFromView(playerView);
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
                Object sv = playerView.getClass().getMethod("getSubtitleView").invoke(playerView);
                if (sv instanceof View) {
                    View v = (View) sv;
                    String vis = v.getVisibility() == View.VISIBLE ? "VISIBLE"
                            : (v.getVisibility() == View.INVISIBLE ? "INVISIBLE" : "GONE");
                    playerSnapshot.append("SubtitleView: ").append(vis)
                            .append(" (").append(v.getWidth()).append("x").append(v.getHeight())
                            .append(", alpha=").append(v.getAlpha()).append(")\n");
                }
            } catch (Exception ignored) {
            }
        }
        boolean unselectedExternal = false;
        if (player != null) {
            try {
                List<SubtitleTrack> tracks = readTextTracks(player);
                playerSnapshot.append("\nMedia3 text tracks (").append(tracks.size()).append("):\n");
                SubtitleTrack ext = findExternalTextTrack(tracks);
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
        ProgressDialog progress = showProgress(activity, "Inspecting active subtitle…");
        new Thread(() -> {
            StringBuilder report = new StringBuilder();
            if (posMs >= 0) {
                report.append("Playback position: ").append(formatClock(posMs)).append("\n");
            }
            if (video != null) {
                long delay = SubtitleNetwork.prefs(activity).getLong(PREFIX_DELAY + video, 0L);
                report.append("Delay: ").append(new DecimalFormat("0.###").format(delay / 1000.0)).append(" s\n");
            }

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
                            SubtitleTrack ext = findExternalTextTrack(tracks);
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
                PreparedSubtitle prep = prepareSubtitleContent(readUri(activity, base), extension(activity, base));
                byte[] result = shiftSubtitle(prep.bytes, prep.extension, amount);
                if (result == null) {
                    throw new IllegalArgumentException(
                            "Delay only supports external SRT, VTT, ASS, or SSA subtitles");
                }
                String lang = extractLanguageFromUri(base);
                adjusted = writeSubtitle(activity, result, prep.extension, "delayed", lang);
                if (adjusted == null) throw new IllegalStateException("Could not write shifted subtitle");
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

    private static String extractLanguageFromUri(Uri uri) {
        if (uri == null || uri.getPath() == null) return null;
        String path = uri.getPath().toLowerCase(Locale.ROOT);
        int last = path.lastIndexOf('.');
        if (last <= 0) return null;
        int prev = path.lastIndexOf('.', last - 1);
        if (prev < 0) return null;
        int len = last - prev;
        if (len >= 2 && len <= 6) {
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
            RESTORED_PLAYERS.remove(activity);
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
        RESTORED_PLAYERS.remove(activity);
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
            int cueCount = 0;
            try {
                byte[] raw = readUri(activity, source);
                String hintExt = extension(activity, source);
                PreparedSubtitle prepared = prepareSubtitleContent(raw, hintExt);
                cueCount = prepared.cues.size();
                base = writeSubtitle(activity, prepared.bytes, prepared.extension,
                        sourceName + "_original", languageTag);
                if (base == null) throw new IllegalStateException("Could not copy subtitle");
                String video = currentVideoKey(activity);
                long delay = video == null ? 0L : SubtitleNetwork.prefs(activity).getLong(PREFIX_DELAY + video, 0L);
                byte[] shifted = delay == 0L ? prepared.bytes
                        : shiftSubtitle(prepared.bytes, prepared.extension, delay);
                if (shifted == null) {
                    shifted = prepared.bytes;
                    if (video != null) {
                        SubtitleNetwork.prefs(activity).edit().putLong(PREFIX_DELAY + video, 0L).apply();
                    }
                }
                playable = writeSubtitle(activity, shifted, prepared.extension, sourceName, languageTag);
                if (playable == null) throw new IllegalStateException("Could not prepare subtitle");
                cleanupOldSubtitles(activity, video, base, playable);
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
                    dialogBuilder(activity)
                            .setTitle("Could not load subtitle")
                            .setMessage(finalError == null ? "Could not prepare subtitle" : finalError)
                            .setPositiveButton("OK", null)
                            .show();
                    return;
                }
                boolean hasActivePlayer = getPlayerFromView(getPlayerView(activity)) != null;
                String msg = finalCueCount > 0
                        ? "Subtitle loaded (" + finalCueCount + " cues)"
                        : "Subtitle loaded";
                attachPreparedSubtitle(activity, finalPlayable, finalBase, msg, hasActivePlayer);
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

    /**
     * Normalizes charset/BOM/line endings, auto-detects actual subtitle format from content,
     * converts MicroDVD/SubViewer or non-strict SRT into Media3-compliant UTF-8 SRT, and verifies
     * that readable cues actually exist.
     */
    private static PreparedSubtitle prepareSubtitleContent(byte[] rawBytes, String hintExt) {
        if (rawBytes == null || rawBytes.length == 0) {
            throw new IllegalStateException("Subtitle file is empty.");
        }
        String text = decodeSubtitleText(rawBytes);
        if (text.indexOf('\u0000') >= 0) {
            throw new IllegalStateException("Subtitle file is binary or a compressed archive that could not be extracted.");
        }

        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalStateException("Subtitle file contains no text.");
        }

        String lowerHead = trimmed.substring(0, Math.min(trimmed.length(), 160)).toLowerCase(Locale.ROOT);
        if (lowerHead.startsWith("<!doctype") || lowerHead.startsWith("<html")
                || lowerHead.startsWith("<head") || lowerHead.startsWith("<body")) {
            throw new IllegalStateException("Provider returned an HTML page instead of a subtitle.\n\nPreview:\n"
                    + snippet(trimmed));
        }
        if (lowerHead.startsWith("{") && !MICRODVD_LINE.matcher(trimmed.split("\n", 2)[0]).matches()) {
            throw new IllegalStateException("Provider returned JSON instead of a subtitle.\n\nPreview:\n"
                    + snippet(trimmed));
        }
        if (lowerHead.startsWith("[")
                && !lowerHead.startsWith("[script info]")
                && !lowerHead.startsWith("[v4")
                && !lowerHead.startsWith("[information]")
                && !lowerHead.startsWith("[subtitle]")) {
            throw new IllegalStateException("Provider returned JSON instead of a subtitle.\n\nPreview:\n"
                    + snippet(trimmed));
        }

        // 1. ASS / SSA
        if (Pattern.compile("(?im)^\\[Script Info\\]").matcher(text).find()
                || Pattern.compile("(?im)^Dialogue:\\s*(?:\\d+|Marked=\\d+),").matcher(text).find()) {
            List<CueItem> assCues = parseAssCues(text);
            if (assCues.isEmpty()) {
                throw new IllegalStateException("ASS/SSA subtitle has 0 dialogue cues.");
            }
            boolean hasEventsHeader = Pattern.compile("(?im)^\\[Events\\]").matcher(text).find();
            if (!hasEventsHeader) {
                return new PreparedSubtitle(buildCanonicalSrt(assCues), "srt", assCues);
            }
            String ext = "ssa".equalsIgnoreCase(hintExt) ? "ssa" : "ass";
            return new PreparedSubtitle(text.getBytes(StandardCharsets.UTF_8), ext, assCues);
        }

        // 2. WebVTT
        if (Pattern.compile("(?im)^WEBVTT(?:\\b|$)").matcher(trimmed).find()) {
            List<CueItem> vttCues = parseArrowCues(text);
            if (vttCues.isEmpty()) {
                throw new IllegalStateException("WebVTT subtitle has 0 cues.");
            }
            return new PreparedSubtitle(text.getBytes(StandardCharsets.UTF_8), "vtt", vttCues);
        }

        // 3. TTML / DFXP
        if (lowerHead.startsWith("<") && (lowerHead.contains("<tt") || lowerHead.contains("ttml"))) {
            List<CueItem> ttmlCues = new ArrayList<>();
            Matcher pm = Pattern.compile("(?is)<p\\b[^>]*>(.*?)</p>").matcher(text);
            while (pm.find()) {
                String body = pm.group(1).replaceAll("<[^>]+>", " ").trim();
                if (!body.isEmpty()) ttmlCues.add(new CueItem(0L, 0L, body));
            }
            return new PreparedSubtitle(text.getBytes(StandardCharsets.UTF_8), "ttml", ttmlCues);
        }

        // 4. MicroDVD {startFrame}{endFrame}text -> convert to Media3 SRT
        List<CueItem> microCues = parseMicroDvdCues(text);
        if (microCues.size() >= 2) {
            byte[] srtBytes = buildCanonicalSrt(microCues);
            return new PreparedSubtitle(srtBytes, "srt", microCues);
        }

        // 5. SubViewer HH:MM:SS.cc,HH:MM:SS.cc -> convert to Media3 SRT
        List<CueItem> subViewerCues = parseSubViewerCues(text);
        if (subViewerCues.size() >= 2) {
            byte[] srtBytes = buildCanonicalSrt(subViewerCues);
            return new PreparedSubtitle(srtBytes, "srt", subViewerCues);
        }

        // 6. Standard / Lenient SRT -> canonicalize into strict Media3 SubripParser format
        List<CueItem> srtCues = parseArrowCues(text);
        if (srtCues.isEmpty()) {
            throw new IllegalStateException(
                    "Downloaded file has 0 readable subtitle cues.\n\nPreview:\n" + snippet(trimmed));
        }
        byte[] canonical = buildCanonicalSrt(srtCues);
        return new PreparedSubtitle(canonical, "srt", srtCues);
    }

    private static List<CueItem> parseArrowCues(String text) {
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
            if (startMs < 0 || endMs < 0) {
                i++;
                continue;
            }
            if (endMs <= startMs) endMs = startMs + 1500L;

            StringBuilder body = new StringBuilder();
            i++;
            while (i < lines.length) {
                String line = lines[i];
                if (line.trim().isEmpty()) break;
                if (SRT_TIMING_LINE.matcher(line).matches()) break;
                // Handle SRTs missing a blank separator line between cues.
                if (line.trim().matches("^\\d{1,6}$")
                        && i + 1 < lines.length
                        && SRT_TIMING_LINE.matcher(lines[i + 1]).matches()) {
                    break;
                }
                if (body.length() > 0) body.append('\n');
                body.append(line.replace("\r", ""));
                i++;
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

    private static String snippet(String text) {
        if (text == null) return "";
        String clean = text.replaceAll("\\s+", " ").trim();
        return clean.length() > 180 ? clean.substring(0, 180) + "…" : clean;
    }

    private static String decodeSubtitleText(byte[] bytes) {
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
        return text.replace("\uFEFF", "").replace("\r\n", "\n").replace("\r", "\n");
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
