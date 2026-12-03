package app.template.extension.extension;

import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.TouchDelegate;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;


import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

@SuppressWarnings("unused")
public class ExamplePatch {

    private static final long HOLD_DELAY_MS = 500L;
    private static final long LOCK_FADE_MS = 500L;
    private static final long UNLOCK_HINT_MS = 1500L;
    private static final long UNLOCK_TRANSITION_MS = 300L;

    // The centre of the temporary unlock control, measured from the top
    // of the PlayerView. Adjust this fraction if you want it higher/lower.
    private static final float UNLOCK_BUTTON_CENTER_Y = 0.27f;

    private static final WeakHashMap<View, HoldState> STATES = new WeakHashMap<>();
    private static final WeakHashMap<View, TextView> INDICATORS = new WeakHashMap<>();
    private static final WeakHashMap<View, ImageButton> LOCK_BUTTONS = new WeakHashMap<>();
    private static final WeakHashMap<View, Boolean> LOCKED = new WeakHashMap<>();
    private static final WeakHashMap<View, FrameLayout> LOCK_OVERLAYS = new WeakHashMap<>();
    private static final WeakHashMap<View, ImageButton> UNLOCK_BUTTONS = new WeakHashMap<>();
    private static final WeakHashMap<View, Runnable> LOCK_HIDE_RUNNABLES = new WeakHashMap<>();

    private static class HoldState {
        Runnable runnable;
        Object player;
        Class<?> playerClass;
        Class<?> parametersClass;
        float previousSpeed;
        float previousPitch;
        float startX;
        float startY;
        boolean active;
    }

    private static int dp(View view, float value) {
        return (int) (value * view.getResources().getDisplayMetrics().density + 0.5f);
    }

    private static int getResourceId(View view, String name, String type) {
        return view.getResources().getIdentifier(
                name, type, view.getContext().getPackageName()
        );
    }

    // --------------------------------------------------
    // ORIGINAL JUST PLAYER LOCK VECTORS, INCLUDED IN THIS EXTENSION
    // --------------------------------------------------

    private static Drawable getLockDrawable(View view, boolean unlocked) {
        try {
            return unlocked
                    ? OriginalIcons.openLock(view.getResources())
                    : OriginalIcons.closedLock(view.getResources());
        } catch (Exception ignored) {
            return null;
        }
    }

    // --------------------------------------------------
    // 2X SPEED INDICATOR
    // --------------------------------------------------

    private static TextView getIndicator(View view) {
        TextView indicator = INDICATORS.get(view);
        if (indicator != null) return indicator;
        if (!(view instanceof FrameLayout)) return null;

        indicator = new TextView(view.getContext());
        indicator.setText("2×");
        indicator.setTextColor(Color.WHITE);
        indicator.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        indicator.setTypeface(null, android.graphics.Typeface.BOLD);
        indicator.setGravity(Gravity.CENTER);
        indicator.setPadding(
                dp(view, 16), dp(view, 7),
                dp(view, 16), dp(view, 7)
        );

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xCC292929);
        bg.setCornerRadius(dp(view, 28));
        indicator.setBackground(bg);
        indicator.setClickable(false);
        indicator.setFocusable(false);
        indicator.setVisibility(View.GONE);
        indicator.setElevation(dp(view, 8));

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL
        );
        params.topMargin = dp(view, 18);

        ((FrameLayout) view).addView(indicator, params);
        INDICATORS.put(view, indicator);
        return indicator;
    }

    private static void showIndicator(View view) {
        TextView indicator = getIndicator(view);
        if (indicator != null) {
            indicator.bringToFront();
            indicator.setVisibility(View.VISIBLE);
        }
    }

    private static void hideIndicator(View view) {
        TextView indicator = INDICATORS.get(view);
        if (indicator != null) indicator.setVisibility(View.GONE);
    }

    // --------------------------------------------------
    // HOLD TO PLAY AT 2X
    // --------------------------------------------------

    public static boolean handleSpeedTouch(View view, MotionEvent event) {
        if (Boolean.TRUE.equals(LOCKED.get(view))) return true;

        int action = event.getActionMasked();

        if (action == MotionEvent.ACTION_DOWN) {
            finish(view);

            HoldState state = new HoldState();
            state.startX = event.getX();
            state.startY = event.getY();

            state.runnable = () -> {
                try {
                    Method getPlayer = view.getClass().getMethod("getPlayer");
                    Object player = getPlayer.invoke(view);
                    if (player == null) return;

                    Class<?> playerClass = getPlayer.getReturnType();
                    Method getParameters = playerClass.getMethod(
                            "getPlaybackParameters"
                    );
                    Object parameters = getParameters.invoke(player);
                    Class<?> parametersClass = parameters.getClass();

                    float speed = parametersClass.getField("a").getFloat(parameters);
                    float pitch = parametersClass.getField("b").getFloat(parameters);

                    state.player = player;
                    state.playerClass = playerClass;
                    state.parametersClass = parametersClass;
                    state.previousSpeed = speed;
                    state.previousPitch = pitch;

                    Constructor<?> constructor = parametersClass.getConstructor(
                            float.class, float.class
                    );
                    Object fastParameters = constructor.newInstance(2.0f, pitch);

                    playerClass.getMethod(
                            "setPlaybackParameters", parametersClass
                    ).invoke(player, fastParameters);

                    state.active = true;
                    showIndicator(view);
                } catch (Exception ignored) {
                }
            };

            STATES.put(view, state);
            view.postDelayed(state.runnable, HOLD_DELAY_MS);

        } else if (action == MotionEvent.ACTION_MOVE) {
            HoldState state = STATES.get(view);

            if (state != null) {
                float dx = event.getX() - state.startX;
                float dy = event.getY() - state.startY;
                int slop = ViewConfiguration.get(view.getContext())
                        .getScaledTouchSlop();

                if (Math.abs(dx) > slop || Math.abs(dy) > slop) {
                    finish(view);
                }
            }

        } else if (action == MotionEvent.ACTION_UP
                || action == MotionEvent.ACTION_CANCEL
                || action == MotionEvent.ACTION_POINTER_DOWN) {
            finish(view);
        }

        return false;
    }

    private static void finish(View view) {
        HoldState state = STATES.remove(view);
        if (state == null) return;

        view.removeCallbacks(state.runnable);
        hideIndicator(view);

        if (state.active && state.player != null) {
            try {
                Constructor<?> constructor = state.parametersClass.getConstructor(
                        float.class, float.class
                );
                Object originalParameters = constructor.newInstance(
                        state.previousSpeed, state.previousPitch
                );

                state.playerClass.getMethod(
                        "setPlaybackParameters", state.parametersClass
                ).invoke(state.player, originalParameters);
            } catch (Exception ignored) {
            }
        }
    }

    // --------------------------------------------------
    // LOCK / UNLOCK CONTROLS
    // --------------------------------------------------

    private static void updateLockButton(View playerView) {
        ImageButton button = LOCK_BUTTONS.get(playerView);
        if (button == null) return;

        // This controller button is the action to lock playback, so it
        // always displays the closed-lock icon. The overlay has its own state.
        Drawable icon = getLockDrawable(playerView, false);
        if (icon != null) {
            button.setImageDrawable(icon);
            button.setImageAlpha(255);
        }

        button.setContentDescription("Lock playback");
        button.invalidate();
    }

    private static View findController(View playerView) {
        int id = getResourceId(playerView, "exo_controller", "id");
        return id == 0 ? null
                : playerView.getRootView().findViewById(id);
    }

    private static void fadeOut(View target) {
        if (target == null || target.getVisibility() != View.VISIBLE) return;

        target.animate().cancel();
        target.setAlpha(1f);
        target.animate()
                .alpha(0f)
                .setDuration(LOCK_FADE_MS)
                .withEndAction(() -> {
                    target.setVisibility(View.GONE);
                    target.setAlpha(1f);
                })
                .start();
    }

    private static void hidePlayerControls(View playerView) {
        try {
            Method hide = playerView.getClass().getMethod("hideController");
            hide.invoke(playerView);
        } catch (Exception ignored) {
        }

        fadeOut(findController(playerView));

        int backgroundId = getResourceId(
                playerView, "exo_controls_background", "id"
        );
        View background = backgroundId == 0
                ? null
                : playerView.getRootView().findViewById(backgroundId);

        if (background instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) background;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child instanceof TextView) fadeOut(child);
            }
        }
    }

    private static void restorePlayerControls(View playerView) {
        View controller = findController(playerView);
        if (controller != null) {
            controller.animate().cancel();
            controller.setAlpha(1f);
            controller.setVisibility(View.VISIBLE);
        }

        int backgroundId = getResourceId(
                playerView, "exo_controls_background", "id"
        );
        View background = backgroundId == 0
                ? null
                : playerView.getRootView().findViewById(backgroundId);

        if (background instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) background;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child instanceof TextView) {
                    child.animate().cancel();
                    child.setAlpha(1f);
                    child.setVisibility(View.VISIBLE);
                }
            }
        }

        try {
            Method show = playerView.getClass().getMethod("showController");
            show.invoke(playerView);
        } catch (Exception ignored) {
        }
    }

    private static void unlockPlayer(View playerView) {
        if (!Boolean.TRUE.equals(LOCKED.get(playerView))) return;

        removeLockOverlay(playerView);
        LOCKED.remove(playerView);
        updateLockButton(playerView);
        restorePlayerControls(playerView);
    }

    // --------------------------------------------------
    // CENTRAL UNLOCK BUTTON AND TOUCH TARGET
    // --------------------------------------------------

    private static int getUnlockButtonTop(View playerView) {
        int desiredCenter = Math.round(
                playerView.getHeight() * UNLOCK_BUTTON_CENTER_Y
        );
        return Math.max(
                dp(playerView, 8),
                desiredCenter - dp(playerView, 23)
        );
    }

    private static void positionUnlockButton(View playerView, ImageButton button) {
        if (button.getParent() == null) return;

        FrameLayout.LayoutParams params =
                (FrameLayout.LayoutParams) button.getLayoutParams();
        params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        params.topMargin = getUnlockButtonTop(playerView);
        button.setLayoutParams(params);
    }

    private static void showUnlockHint(View playerView) {
        ImageButton button = UNLOCK_BUTTONS.get(playerView);
        if (button == null) return;

        Runnable old = LOCK_HIDE_RUNNABLES.get(playerView);
        if (old != null) button.removeCallbacks(old);

        button.setImageDrawable(getLockDrawable(playerView, false));
        button.setImageAlpha(128);
        button.setAlpha(1f);
        button.setVisibility(View.VISIBLE);
        button.bringToFront();
        positionUnlockButton(playerView, button);

        Runnable hide = () -> {
            if (Boolean.TRUE.equals(LOCKED.get(playerView))) {
                button.setVisibility(View.INVISIBLE);
            }
        };

        LOCK_HIDE_RUNNABLES.put(playerView, hide);
        button.postDelayed(hide, UNLOCK_HINT_MS);
    }

    private static void installUnlockTouchArea(
            View playerView,
            FrameLayout overlay,
            ImageButton unlock
    ) {
        overlay.post(() -> {
            if (unlock.getParent() != overlay) return;

            Rect hitRect = new Rect();
            unlock.getHitRect(hitRect);
            int extra = dp(playerView, 27);
            hitRect.inset(-extra, -extra);

            overlay.setTouchDelegate(new TouchDelegate(hitRect, unlock));
        });
    }

    private static void showLockOverlay(View playerView) {
        if (LOCK_OVERLAYS.containsKey(playerView)) {
            showUnlockHint(playerView);
            return;
        }

        if (!(playerView instanceof ViewGroup)) return;

        ViewGroup parent = (ViewGroup) playerView;
        FrameLayout overlay = new FrameLayout(playerView.getContext());
        overlay.setBackgroundColor(Color.TRANSPARENT);
        overlay.setClickable(true);
        overlay.setFocusable(false);

        ImageButton unlock = new ImageButton(playerView.getContext());
        unlock.setImageDrawable(getLockDrawable(playerView, false));
        unlock.setImageAlpha(128);
        unlock.setContentDescription("Unlock playback");
        unlock.setScaleType(ImageButton.ScaleType.FIT_CENTER);
        unlock.setPadding(
                dp(playerView, 11), dp(playerView, 11),
                dp(playerView, 11), dp(playerView, 11)
        );

        GradientDrawable background = new GradientDrawable();
        background.setColor(0x66000000);
        background.setCornerRadius(dp(playerView, 24));
        unlock.setBackground(background);
        unlock.setAlpha(1f); // Do not fade the background with the icon.
        unlock.setClickable(true);
        unlock.setFocusable(true);
        unlock.setVisibility(View.VISIBLE);

        FrameLayout.LayoutParams buttonParams =
                new FrameLayout.LayoutParams(
                        dp(playerView, 46),
                        dp(playerView, 46),
                        Gravity.TOP | Gravity.CENTER_HORIZONTAL
                );
        buttonParams.topMargin = getUnlockButtonTop(playerView);
        overlay.addView(unlock, buttonParams);

        unlock.setOnClickListener(v -> {
            if (!Boolean.TRUE.equals(LOCKED.get(playerView))) return;

            unlock.setImageDrawable(getLockDrawable(playerView, true));
            unlock.setImageAlpha(128);
            unlock.setContentDescription("Unlocking playback");
            unlock.setClickable(false);

            unlock.postDelayed(
                    () -> unlockPlayer(playerView),
                    UNLOCK_TRANSITION_MS
            );
        });

        unlock.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.setPressed(true);
                    return true;
                case MotionEvent.ACTION_UP:
                    v.setPressed(false);
                    v.performClick();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    v.setPressed(false);
                    return true;
                default:
                    return true;
            }
        });

        overlay.setOnTouchListener((v, event) -> {
            if (Boolean.TRUE.equals(LOCKED.get(playerView))
                    && event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                showUnlockHint(playerView);
            }
            return true;
        });

        ViewGroup.LayoutParams overlayParams = new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        );

        parent.addView(overlay, overlayParams);
        overlay.bringToFront();

        LOCK_OVERLAYS.put(playerView, overlay);
        UNLOCK_BUTTONS.put(playerView, unlock);

        // Recalculate after layout so the control is placed relative to the
        // actual video PlayerView, not the activity decor/status bar.
        overlay.post(() -> positionUnlockButton(playerView, unlock));
        installUnlockTouchArea(playerView, overlay, unlock);
        showUnlockHint(playerView);
    }

    private static void removeLockOverlay(View playerView) {
        FrameLayout overlay = LOCK_OVERLAYS.remove(playerView);
        ImageButton button = UNLOCK_BUTTONS.remove(playerView);
        Runnable hide = LOCK_HIDE_RUNNABLES.remove(playerView);

        if (button != null && hide != null) {
            button.removeCallbacks(hide);
        }

        if (overlay == null) return;

        overlay.setTouchDelegate(null);
        ViewParent parent = overlay.getParent();
        if (parent instanceof ViewGroup) {
            ((ViewGroup) parent).removeView(overlay);
        }
    }

    // --------------------------------------------------
    // ADD LOCK CONTROL NEXT TO SETTINGS
    // --------------------------------------------------

    private static void addLockButton(View view) {
        ImageButton existing = LOCK_BUTTONS.get(view);
        if (existing != null && existing.getParent() != null) return;

        LOCK_BUTTONS.remove(view);

        int settingsId = getResourceId(view, "exo_settings", "id");
        if (settingsId == 0) return;

        View settingsView = view.getRootView().findViewById(settingsId);
        if (!(settingsView instanceof ImageButton)) return;
        if (!(settingsView.getParent() instanceof LinearLayout)) return;

        ImageButton settings = (ImageButton) settingsView;
        LinearLayout row = (LinearLayout) settings.getParent();
        ImageButton button = new ImageButton(view.getContext());

        if (settings.getBackground() != null
                && settings.getBackground().getConstantState() != null) {
            button.setBackground(
                    settings.getBackground().getConstantState()
                            .newDrawable(view.getResources()).mutate()
            );
        }

        button.setPadding(
                settings.getPaddingLeft(), settings.getPaddingTop(),
                settings.getPaddingRight(), settings.getPaddingBottom()
        );
        button.setScaleType(ImageButton.ScaleType.FIT_CENTER);
        button.setMinimumWidth(settings.getMinimumWidth());
        button.setMinimumHeight(settings.getMinimumHeight());
        button.setImageDrawable(getLockDrawable(view, false));
        button.setImageAlpha(255);
        button.setContentDescription("Lock playback");
        button.setFocusable(true);
        button.setClickable(true);

        ViewGroup.LayoutParams originalParams = settings.getLayoutParams();
        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(originalParams);
        int index = row.indexOfChild(settings);
        if (index < 0) return;

        row.addView(button, index, params);
        LOCK_BUTTONS.put(view, button);

        button.setOnClickListener(v -> {
            if (Boolean.TRUE.equals(LOCKED.get(view))) return;

            finish(view);
            LOCKED.put(view, true);
            hidePlayerControls(view);
            showLockOverlay(view);
        });
    }

    public static boolean handleLockTouch(View view, MotionEvent event) {
        addLockButton(view);

        if (Boolean.TRUE.equals(LOCKED.get(view))) {
            finish(view);
            return true;
        }

        return false;
    }

    public static void showAds() {
    }
}
