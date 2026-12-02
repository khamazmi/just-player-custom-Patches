
package app.template.extension.extension;

import android.view.MotionEvent;
import android.view.View;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

@SuppressWarnings("unused")
public class ExamplePatch {

    private static final long HOLD_DELAY_MS = 500L;
    private static final WeakHashMap<View, HoldState> STATES = new WeakHashMap<>();

    private static class HoldState {
        Runnable runnable;
        Object player;
        float previousSpeed;
        boolean active;
    }

    public static void handleTouch(View view, MotionEvent event) {
        int action = event.getActionMasked();

        if (action == MotionEvent.ACTION_DOWN) {
            finish(view);

            HoldState state = new HoldState();
            state.runnable = () -> {
                try {
                    Object player = view.getClass()
                            .getMethod("getPlayer").invoke(view);

                    if (player == null ||
                            !(Boolean) player.getClass()
                                    .getMethod("isPlaying").invoke(player)) {
                        return;
                    }

                    Object parameters = player.getClass()
                            .getMethod("getPlaybackParameters").invoke(player);

                    Field speedField = parameters.getClass().getField("speed");
                    state.previousSpeed = speedField.getFloat(parameters);
                    state.player = player;

                    player.getClass()
                            .getMethod("setPlaybackSpeed", float.class)
                            .invoke(player, 2.0f);

                    state.active = true;
                } catch (Exception ignored) {
                }
            };

            STATES.put(view, state);
            view.postDelayed(state.runnable, HOLD_DELAY_MS);

        } else if (action == MotionEvent.ACTION_UP ||
                action == MotionEvent.ACTION_CANCEL) {
            finish(view);
        }
    }

    private static void finish(View view) {
        HoldState state = STATES.remove(view);

        if (state == null) return;

        view.removeCallbacks(state.runnable);

        if (state.active && state.player != null) {
            try {
                state.player.getClass()
                        .getMethod("setPlaybackSpeed", float.class)
                        .invoke(state.player, state.previousSpeed);
            } catch (Exception ignored) {
            }
        }
    }

    public static void showAds() {
    }
}
