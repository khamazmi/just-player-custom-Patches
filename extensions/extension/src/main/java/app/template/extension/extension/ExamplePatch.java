package app.template.extension.extension;

import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.util.TypedValue;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

@SuppressWarnings("unused")
public class ExamplePatch {

    private static final long HOLD_DELAY_MS = 500L;

    private static final WeakHashMap<View, HoldState> STATES =
            new WeakHashMap<>();

    private static final WeakHashMap<View, TextView> INDICATORS =
            new WeakHashMap<>();

    private static final WeakHashMap<View, TextView> LOCK_BUTTONS =
            new WeakHashMap<>();

    private static final WeakHashMap<View, Boolean> LOCKED =
            new WeakHashMap<>();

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
        return (int) (value * view.getResources()
                .getDisplayMetrics().density + 0.5f);
    }

    private static GradientDrawable roundedBackground(
            View view, int color) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(view, 28));
        return bg;
    }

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
        indicator.setPadding(
                dp(view, 16), dp(view, 7),
                dp(view, 16), dp(view, 7)
        );
        indicator.setBackground(roundedBackground(view, 0xCC292929));
        indicator.setClickable(false);
        indicator.setFocusable(false);
        indicator.setVisibility(View.GONE);
        indicator.setElevation(dp(view, 8));

        FrameLayout.LayoutParams params =
                new FrameLayout.LayoutParams(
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

    private static void updateLockButton(View view) {
        TextView button = LOCK_BUTTONS.get(view);
        if (button == null) return;

        boolean locked = Boolean.TRUE.equals(LOCKED.get(view));
        button.setText(locked ? "🔓︎" : "🔒︎");
        button.setContentDescription(
                locked ? "Unlock playback controls" : "Lock playback controls"
        );
    }

    private static void addLockButton(View view) {
        if (!(view instanceof FrameLayout)) return;
        if (LOCK_BUTTONS.containsKey(view)) return;

        TextView button = new TextView(view.getContext());
        button.setText("🔒︎");
        button.setTextColor(Color.WHITE);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        button.setGravity(Gravity.CENTER);
        button.setBackground(roundedBackground(view, 0xCC292929));
        button.setPadding(
                dp(view, 13), dp(view, 9),
                dp(view, 13), dp(view, 9)
        );
        button.setElevation(dp(view, 12));
        button.setClickable(true);
        button.setFocusable(true);
        button.setContentDescription("Lock playback controls");

        FrameLayout.LayoutParams params =
                new FrameLayout.LayoutParams(
                        dp(view, 52),
                        dp(view, 48),
                        Gravity.BOTTOM | Gravity.END
                );

        params.setMargins(
                dp(view, 8), dp(view, 8),
                dp(view, 18), dp(view, 18)
        );

        ((FrameLayout) view).addView(button, params);
        LOCK_BUTTONS.put(view, button);

        button.setOnClickListener(v -> {
            boolean locked = Boolean.TRUE.equals(LOCKED.get(view));

            if (locked) {
                LOCKED.remove(view);
            } else {
                finish(view);
                LOCKED.put(view, true);
            }

            updateLockButton(view);
        });
    }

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
                    Method getPlayer = view.getClass()
                            .getMethod("getPlayer");

                    Object player = getPlayer.invoke(view);
                    if (player == null) return;

                    Class<?> playerClass = getPlayer.getReturnType();

                    Method getParameters = playerClass
                            .getMethod("getPlaybackParameters");

                    Object parameters = getParameters.invoke(player);
                    Class<?> parametersClass = parameters.getClass();

                    float speed = parametersClass
                            .getField("a").getFloat(parameters);

                    float pitch = parametersClass
                            .getField("b").getFloat(parameters);

                    state.player = player;
                    state.playerClass = playerClass;
                    state.parametersClass = parametersClass;
                    state.previousSpeed = speed;
                    state.previousPitch = pitch;

                    Constructor<?> constructor =
                            parametersClass.getConstructor(
                                    float.class, float.class
                            );

                    Object fastParameters =
                            constructor.newInstance(2.0f, pitch);

                    playerClass.getMethod(
                            "setPlaybackParameters",
                            parametersClass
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
                Constructor<?> constructor =
                        state.parametersClass.getConstructor(
                                float.class, float.class
                        );

                Object originalParameters = constructor.newInstance(
                        state.previousSpeed, state.previousPitch
                );

                state.playerClass.getMethod(
                        "setPlaybackParameters",
                        state.parametersClass
                ).invoke(state.player, originalParameters);

            } catch (Exception ignored) {
            }
        }
    }

    public static void showAds() {
    }
}
