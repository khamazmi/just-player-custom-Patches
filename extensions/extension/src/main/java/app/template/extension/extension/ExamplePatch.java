
package app.template.extension.extension;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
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

    // ---------------- LOCK / UNLOCK ICON ----------------

    private static class LockIconDrawable extends Drawable {

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean unlocked;

        LockIconDrawable(boolean unlocked) {
            this.unlocked = unlocked;
            paint.setColor(Color.WHITE);
            paint.setStrokeWidth(2.0f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            int save = canvas.save();

            canvas.translate(bounds.left, bounds.top);
            canvas.scale(
                    bounds.width() / 24f,
                    bounds.height() / 24f
            );

            // Transparent lock body with white outline.
            paint.setStyle(Paint.Style.STROKE);
            canvas.drawRoundRect(
                    new RectF(5, 10, 19, 21),
                    1.8f, 1.8f, paint
            );

            // White outline of the shackle.
            Path shackle = new Path();

            if (unlocked) {
                // Open lock.
                shackle.moveTo(7, 10);
                shackle.lineTo(7, 7);
                shackle.cubicTo(7, 1.5f, 17, 1.5f, 17, 7);
            } else {
                // Closed lock.
                shackle.moveTo(7, 10);
                shackle.lineTo(7, 7);
                shackle.cubicTo(7, 1.5f, 17, 1.5f, 17, 7);
                shackle.lineTo(17, 10);
            }

            canvas.drawPath(shackle, paint);

            // Keyhole.
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(12, 14, 1.1f, paint);
            canvas.drawRect(11.5f, 14, 12.5f, 17, paint);

            paint.setStyle(Paint.Style.STROKE);

            canvas.restoreToCount(save);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter filter) {
            paint.setColorFilter(filter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    // ---------------- 2X SPEED INDICATOR ----------------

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

    // ---------------- SPEED PATCH ----------------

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
                    Method getParameters = playerClass.getMethod("getPlaybackParameters");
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

                    playerClass.getMethod("setPlaybackParameters", parametersClass)
                            .invoke(player, fastParameters);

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

    // ---------------- PLAYER LOCK ----------------

    private static void updateLockButton(View view) {
        ImageButton button = LOCK_BUTTONS.get(view);
        if (button == null) return;

        boolean locked = Boolean.TRUE.equals(LOCKED.get(view));

        // The main control remains a closed lock.
        LockIconDrawable icon = (LockIconDrawable) button.getDrawable();
        if (icon != null) {
            icon.unlocked = false;
            icon.invalidateSelf();
        }

        button.setContentDescription(
                locked ? "Playback locked" : "Lock playback"
        );
        button.invalidate();
    }

    private static View findController(View playerView) {
        int id = getResourceId(playerView, "exo_controller", "id");
        return id == 0 ? null : playerView.getRootView().findViewById(id);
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

        View controller = findController(playerView);
        fadeOut(controller);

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
                    fadeOut(child);
                }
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

    private static void showUnlockHint(View playerView) {
        ImageButton button = UNLOCK_BUTTONS.get(playerView);
        if (button == null) return;

        Runnable old = LOCK_HIDE_RUNNABLES.get(playerView);
        if (old != null) button.removeCallbacks(old);

        button.setVisibility(View.VISIBLE);
        button.bringToFront();
        button.setAlpha(0.5f);

        Runnable hide = () -> {
            if (Boolean.TRUE.equals(LOCKED.get(playerView))) {
                button.setAlpha(0f);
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

            // Expand the 46dp button to approximately 100dp.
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

        View root = playerView.getRootView();
        if (!(root instanceof ViewGroup)) return;

        FrameLayout overlay = new FrameLayout(playerView.getContext());
        overlay.setBackgroundColor(Color.TRANSPARENT);
        overlay.setClickable(true);
        overlay.setFocusable(true);

        ImageButton unlock = new ImageButton(playerView.getContext());
        LockIconDrawable icon = new LockIconDrawable(false);
        unlock.setImageDrawable(icon);
        unlock.setContentDescription("Unlock playback");
        unlock.setScaleType(ImageButton.ScaleType.CENTER_INSIDE);
        unlock.setPadding(
                dp(playerView, 11), dp(playerView, 11),
                dp(playerView, 11), dp(playerView, 11)
        );

        GradientDrawable background = new GradientDrawable();
        background.setColor(0x66000000);
        background.setCornerRadius(dp(playerView, 24));
        unlock.setBackground(background);

        unlock.setAlpha(0.5f);
        unlock.setClickable(true);
        unlock.setFocusable(true);
        unlock.setVisibility(View.VISIBLE);

        FrameLayout.LayoutParams buttonParams = new FrameLayout.LayoutParams(
                dp(playerView, 46),
                dp(playerView, 46),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL
        );
        buttonParams.topMargin = dp(playerView, 12);
        overlay.addView(unlock, buttonParams);

        unlock.setOnClickListener(v -> {
            if (!Boolean.TRUE.equals(LOCKED.get(playerView))) return;

            // Briefly show the open-lock state before unlocking.
            icon.unlocked = true;
            icon.invalidateSelf();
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

        ((ViewGroup) root).addView(overlay, overlayParams);
        overlay.bringToFront();

        LOCK_OVERLAYS.put(playerView, overlay);
        UNLOCK_BUTTONS.put(playerView, unlock);

        installUnlockTouchArea(playerView, overlay, unlock);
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

    private static void addLockButton(View view) {
        if (LOCK_BUTTONS.containsKey(view)) return;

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
            button.setBackground(settings.getBackground()
                    .getConstantState()
                    .newDrawable(view.getResources())
                    .mutate());
        }

        button.setPadding(
                settings.getPaddingLeft(), settings.getPaddingTop(),
                settings.getPaddingRight(), settings.getPaddingBottom()
        );
        button.setScaleType(settings.getScaleType());
        button.setImageTintList(settings.getImageTintList());
        button.setMinimumWidth(settings.getMinimumWidth());
        button.setMinimumHeight(settings.getMinimumHeight());
        button.setImageDrawable(new LockIconDrawable(false));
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
            updateLockButton(view);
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
