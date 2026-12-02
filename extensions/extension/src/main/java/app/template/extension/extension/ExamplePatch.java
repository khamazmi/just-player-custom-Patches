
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
        Toast.makeText(view.getContext(), text, Toast.LENGTH_LONG).show();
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
                    Object player = view.getClass()
                            .getMethod("getPlayer")
                            .invoke(view);

                    if (player == null) {
                        message(view, "Diagnostic: player is NULL");
                        return;
                    }

                    Class<?> playerClass = Class.forName(
                            "androidx.media3.common.Player"
                    );

                    Method isPlaying = playerClass.getMethod("isPlaying");

                    if (!(Boolean) isPlaying.invoke(player)) {
                        message(view, "Diagnostic: player not playing");
                        return;
                    }

                    Class<?> parametersClass = Class.forName(
                            "androidx.media3.common.PlaybackParameters"
                    );

                    Object parameters = playerClass
                            .getMethod("getPlaybackParameters")
                            .invoke(player);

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
                                    float.class, float.class
                            );

                    Object fastParameters = constructor.newInstance(
                            2.0f, pitch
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

                    message(view, "Diagnostic error: "
                            + cause.getClass().getSimpleName()
                            + (cause.getMessage() == null
                            ? "" : ": " + cause.getMessage()));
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
                                float.class, float.class
                        );

                Object original = constructor.newInstance(
                        state.previousSpeed,
                        state.previousPitch
                );

                state.playerClass.getMethod(
                        "setPlaybackParameters",
                        state.parametersClass
                ).invoke(state.player, original);

                message(view, "Diagnostic: original speed restored");

            } catch (Exception error) {
                message(view, "Restore error: "
                        + error.getClass().getSimpleName());
            }
        }
    }

    public static void showAds() {
    }
}
