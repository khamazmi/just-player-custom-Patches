
package app.template.extension.extension;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.Toast;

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

    private static void message(View view, String text) {
        Toast.makeText(
                view.getContext(),
                text,
                Toast.LENGTH_LONG
        ).show();
    }

    public static void handleTouch(View view, MotionEvent event) {
        int action = event.getActionMasked();

        if (action == MotionEvent.ACTION_DOWN) {
            finish(view);

            HoldState state = new HoldState();
            state.startX = event.getX();
            state.startY = event.getY();

            state.runnable = () -> {
                message(view, "Diagnostic: hold detected");

                try {
                    Method getPlayer = view.getClass()
                            .getMethod("getPlayer");

                    Object player = getPlayer.invoke(view);

                    if (player == null) {
                        message(view, "Diagnostic: player is NULL");
                        return;
                    }

                    // Obtain the actual Player interface from getPlayer().
                    Class<?> playerClass = getPlayer.getReturnType();

                    if (!playerClass.isInstance(player)) {
                        message(view, "Diagnostic: Player type mismatch");
                        return;
                    }

                    boolean playing = (Boolean) playerClass
                            .getMethod("isPlaying")
                            .invoke(player);

                    if (!playing) {
                        message(view, "Diagnostic: player not playing");
                        return;
                    }

                    Object parameters = playerClass
                            .getMethod("getPlaybackParameters")
                            .invoke(player);

                    Class<?> parametersClass = parameters.getClass();

                    float speed = parametersClass
                            .getField("speed")
                            .getFloat(parameters);

                    float pitch = parametersClass
                            .getField("pitch")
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

                    message(view, "Diagnostic: 2x speed applied");

                } catch (Exception error) {
                    Throwable cause = error;

                    while (cause.getCause() != null) {
                        cause = cause.getCause();
                    }

                    String detail = cause.getClass().getSimpleName();

                    if (cause.getMessage() != null) {
                        detail += ": " + cause.getMessage();
                    }

                    message(view, "Diagnostic error: " + detail);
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

                message(view, "Diagnostic: original speed restored");

            } catch (Exception error) {
                Throwable cause = error;

                while (cause.getCause() != null) {
                    cause = cause.getCause();
                }

                message(view, "Restore error: "
                        + cause.getClass().getSimpleName());
            }
        }
    }

    public static void showAds() {
    }
}
