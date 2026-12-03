
package app.template.extension.extension;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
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
    private static final long LOCK_CONFIRM_MS = 600L;
    private static final long UNLOCK_HINT_MS = 1500L;

    private static final WeakHashMap<View, HoldState> STATES = new WeakHashMap<>();
    private static final WeakHashMap<View, TextView> INDICATORS = new WeakHashMap<>();
    private static final WeakHashMap<View, ImageButton> LOCK_BUTTONS = new WeakHashMap<>();
    private static final WeakHashMap<View, View> CONTROLLERS = new WeakHashMap<>();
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

    private static class LockIconDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean unlocked;

        LockIconDrawable(boolean unlocked) {
            this.unlocked = unlocked;
            paint.setColor(Color.WHITE);
            paint.setStyle(Paint.Style.FILL);
        }

        @Override
        public void draw(Canvas canvas) {
            android.graphics.Rect bounds = getBounds();
            int save = canvas.save();

            canvas.translate(bounds.left, bounds.top);
            canvas.scale(bounds.width() / 24f, bounds.height() / 24f);

            canvas.drawRoundRect(new RectF(4, 10, 20, 21), 2, 2, paint);

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.2f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);

            Path path = new Path();

            if (unlocked) {
                path.moveTo(8, 10);
                path.lineTo(8, 7);
                path.cubicTo(8, 1.5f, 17, 1.5f, 17, 7);
            } else {
                path.moveTo(7, 10);
                path.lineTo(7, 7);
                path.cubicTo(7, 1.5f, 17, 1.5f, 17, 7);
                path.lineTo(17, 10);
            }

            canvas.drawPath(path, paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(12, 14, 1.3f, paint);
            canvas.drawRect(11.4f, 14, 12.6f, 17, paint);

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

    private static int getResourceId(View view, String name, String type) {
        return view.getResources().getIdentifier(
                name, type, view.getContext().getPackageName()
        );
    }

    // ---------------- 2x INDICATOR ----------------

    private static TextView getIndicator(View view) {
        TextView indicator = INDICATORS.get(view);
        if (indicator != null) return indicator;
        if (!(view instanceof FrameLayout)) return null;

        indicator = new TextView(view.getContext());
        indicator.setText("2× ⏩︎");
        indicator.setTextColor(Color.WHITE);
        indicator.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        indicator.setTypeface(null, android.graphics.Typeface.BOLD);
        indicator.setGravity(Gravity.CENTER);
        indicator.setPadding(dp(view, 16), dp(view, 7), dp(view, 16), dp(view, 7));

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

    // ---------------- LOCK BUTTON ----------------

    private static void updateLockButton(View view) {
        ImageButton button = LOCK_BUTTONS.get(view);
        if (button == null) return;

        boolean locked = Boolean.TRUE.equals(LOCKED.get(view));
        LockIconDrawable icon = (LockIconDrawable) button.getDrawable();

        if (icon != null) icon.unlocked = locked;

        button.setContentDescription(locked ? "Playback locked" : "Lock playback");
        button.invalidate();
    }

    private static void hideController(View playerView) {
        try {
            playerView.getClass().getMethod("hideController").invoke(playerView);
        } catch (Exception ignored) {
        }
    }

    // ---------------- TEMPORARY UNLOCK INDICATOR ----------------

    private static void showUnlockHint(View playerView) {
        ImageButton button = UNLOCK_BUTTONS.get(playerView);
        if (button == null) return;

        Runnable old = LOCK_HIDE_RUNNABLES.get(playerView);
        if (old != null) button.removeCallbacks(old);

        button.setVisibility(View.VISIBLE);
        button.bringToFront();

        Runnable hide = () -> {
            if (Boolean.TRUE.equals(LOCKED.get(playerView))) {
                button.setVisibility(View.GONE);
            }
        };

        LOCK_HIDE_RUNNABLES.put(playerView, hide);
        button.postDelayed(hide, UNLOCK_HINT_MS);
    }

    // ---------------- LOCK OVERLAY ----------------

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
        unlock.setImageDrawable(new LockIconDrawable(true));
        unlock.setContentDescription("Unlock playback");
        unlock.setScaleType(ImageButton.ScaleType.CENTER_INSIDE);
        unlock.setPadding(dp(playerView, 11), dp(playerView, 11),
                dp(playerView, 11), dp(playerView, 11));

        GradientDrawable background = new GradientDrawable();
        background.setColor(0x66000000);
        background.setCornerRadius(dp(playerView, 24));
        unlock.setBackground(background);

        unlock.setAlpha(0.5f);
        unlock.setClickable(true);
        unlock.setFocusable(true);
        unlock.setVisibility(View.GONE);

        FrameLayout.LayoutParams buttonParams = new FrameLayout.LayoutParams(
                dp(playerView, 46),
                dp(playerView, 46),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL
        );
        buttonParams.topMargin = dp(playerView, 12);
        overlay.addView(unlock, buttonParams);

        unlock.setOnClickListener(v -> {
            removeLockOverlay(playerView);
            LOCKED.remove(playerView);
            updateLockButton(playerView);
        });

        // A touch outside the icon only reveals the temporary unlock hint.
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

        // Brief confirmation after locking, then a completely clean screen.
        showUnlockHint(playerView);
        Runnable confirmationHide = () -> {
            if (Boolean.TRUE.equals(LOCKED.get(playerView))) {
                unlock.setVisibility(View.GONE);
            }
        };
        unlock.removeCallbacks(confirmationHide);
        unlock.postDelayed(confirmationHide, LOCK_CONFIRM_MS);
    }

    private static void removeLockOverlay(View playerView) {
        FrameLayout overlay = LOCK_OVERLAYS.remove(playerView);
        ImageButton button = UNLOCK_BUTTONS.remove(playerView);

        Runnable hide = LOCK_HIDE_RUNNABLES.remove(playerView);
        if (button != null && hide != null) button.removeCallbacks(hide);

        if (overlay == null) return;

        ViewParent parent = overlay.getParent();
        if (parent instanceof ViewGroup) {
            ((ViewGroup) parent).removeView(overlay);
        }
    }

    // ---------------- ADD LOCK BUTTON BESIDE SETTINGS ----------------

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

        button.setPadding(settings.getPaddingLeft(), settings.getPaddingTop(),
                settings.getPaddingRight(), settings.getPaddingBottom());
        button.setScaleType(settings.getScaleType());
        button.setImageTintList(settings.getImageTintList());
        button.setMinimumWidth(settings.getMinimumWidth());
        button.setMinimumHeight(settings.getMinimumHeight());
        button.setImageDrawable(new LockIconDrawable(false));
        button.setContentDescription("Lock playback");
        button.setFocusable(true);
        button.setClickable(true);

        ViewGroup.LayoutParams originalParams = settings.getLayoutParams();
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(originalParams);

        int index = row.indexOfChild(settings);
        if (index < 0) return;

        row.addView(button, index, params);
        LOCK_BUTTONS.put(view, button);

        button.setOnClickListener(v -> {
            if (Boolean.TRUE.equals(LOCKED.get(view))) return;

            finish(view);
            hideController(view);

            LOCKED.put(view, true);
            updateLockButton(view);
            showLockOverlay(view);
        });
    }

    // ---------------- TOUCH HANDLING ----------------

    public static boolean handleTouch(View view, MotionEvent event) {
        addLockButton(view);

        if (Boolean.TRUE.equals(LOCKED.get(view))) {
            finish(view);
            return true;
        }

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

    // ---------------- RESTORE PLAYBACK SPEED ----------------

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

                state.playerClass.getMethod("setPlaybackParameters",
                        state.parametersClass).invoke(state.player, originalParameters);

            } catch (Exception ignored) {
            }
        }
    }

    public static void showAds() {
    }
}
