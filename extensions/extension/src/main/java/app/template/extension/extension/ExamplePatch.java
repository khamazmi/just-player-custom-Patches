
package app.template.extension.extension;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

@SuppressWarnings("unused")
public class ExamplePatch {

    private static final long HOLD_DELAY_MS = 500L;

    private static final WeakHashMap<View, HoldState> STATES =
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

    public static void handleTouch(View view, MotionEvent event) {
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
                            .getField("a")
                            .getFloat(parameters);

                    float pitch = parametersClass
                            .getField("b")
                            .getFloat(parameters);

                    state.player = player;
                    state.playerClass = playerClass;
                    state.parametersClass = parametersClass;
                    state.previousSpeed = speed;
                    state.previousPitch = pitch;

                    Constructor<?> constructor =
                            parametersClass.getConstructor(
                                    float.class,
                                    float.class
                            );

                    Object fastParameters = constructor.newInstance(
                            2.0f,
                            pitch
                    );

                    playerClass.getMethod(
                            "setPlaybackParameters",
                            parametersClass
                    ).invoke(player, fastParameters);

                    state.active = true;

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
    }

    private static void finish(View view) {
        HoldState state = STATES.remove(view);

        if (state == null) return;

        view.removeCallbacks(state.runnable);

        if (state.active && state.player != null) {
            try {
                Constructor<?> constructor =
                        state.parametersClass.getConstructor(
                                float.class,
                                float.class
                        );

                Object originalParameters = constructor.newInstance(
                        state.previousSpeed,
                        state.previousPitch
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
