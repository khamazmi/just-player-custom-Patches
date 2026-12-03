
package app.template.extension.extension;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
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

    private static final WeakHashMap<View, ImageButton> LOCK_BUTTONS =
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

    // Draws a monochrome lock icon instead of using a coloured emoji.
    private static class LockIconDrawable extends Drawable {

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean unlocked;

        LockIconDrawable(boolean unlocked) {
            this.unlocked = unlocked;
            paint.setColor(Color.WHITE);
            paint.setStyle(Paint.Style.FILL);
        }

        void setUnlocked(boolean value) {
            unlocked = value;
            invalidateSelf();
        }

        @Override
        public void draw(Canvas canvas) {
            android.graphics.Rect bounds = getBounds();

            int save = canvas.save();
            canvas.translate(bounds.left, bounds.top);
            canvas.scale(
                    bounds.width() / 24f,
                    bounds.height() / 24f
            );

            // Lock body
            canvas.drawRoundRect(
                    new RectF(4, 10, 20, 21),
                    2, 2, paint
            );

            // Shackle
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

            // Keyhole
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
        public void setColorFilter(
                android.graphics.ColorFilter filter) {
            paint.setColorFilter(filter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    private static int getResourceId(
            View view, String name, String type) {
        return view.getResources().getIdentifier(
                name,
                type,
                view.getContext().getPackageName()
        );
    }

    private static TextView getIndicator(View view) {
        TextView indicator = INDICATORS.get(view);

        if (indicator != null) return indicator;
        if (!(view instanceof FrameLayout)) return null;

        indicator = new TextView(view.getContext());
        indicator.setText("2× ⏩︎");
        indicator.setTextColor(Color.WHITE);
        indicator.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        indicator.setTypeface(
                null, android.graphics.Typeface.BOLD
        );
        indicator.setGravity(Gravity.CENTER);
        indicator.setPadding(
                dp(view, 16), dp(view, 7),
                dp(view, 16), dp(view, 7)
        );

        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xCC292929);
        bg.setCornerRadius(dp(view, 28));

        indicator.setBackground(bg);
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

        if (indicator != null) {
            indicator.setVisibility(View.GONE);
        }
    }

    private static void updateLockButton(View view) {
        ImageButton button = LOCK_BUTTONS.get(view);

        if (button == null) return;

        boolean locked = Boolean.TRUE.equals(LOCKED.get(view));

        LockIconDrawable icon =
                (LockIconDrawable) button.getDrawable();

        if (icon != null) {
            icon.setUnlocked(locked);
        }

        button.setContentDescription(
                locked
                        ? "Unlock playback controls"
                        : "Lock playback controls"
        );
    }

    private static void addLockButton(View view) {
        if (LOCK_BUTTONS.containsKey(view)) return;

        int settingsId = getResourceId(
                view, "exo_settings", "id"
        );

        if (settingsId == 0) return;

        View settingsView =
                view.getRootView().findViewById(settingsId);

        if (!(settingsView instanceof ImageButton)) return;

        if (!(settingsView.getParent() instanceof LinearLayout)) {
            return;
        }

        ImageButton settings = (ImageButton) settingsView;
        LinearLayout row = (LinearLayout) settings.getParent();

        ImageButton button = new ImageButton(view.getContext());

        if (settings.getBackground() != null
                && settings.getBackground().getConstantState() != null) {
            button.setBackground(
                    settings.getBackground().getConstantState()
                            .newDrawable(view.getResources())
                            .mutate()
            );
        }

        button.setPadding(
                settings.getPaddingLeft(),
                settings.getPaddingTop(),
                settings.getPaddingRight(),
                settings.getPaddingBottom()
        );

        button.setScaleType(settings.getScaleType());
        button.setImageTintList(settings.getImageTintList());
        button.setMinimumWidth(settings.getMinimumWidth());
        button.setMinimumHeight(settings.getMinimumHeight());

        button.setImageDrawable(new LockIconDrawable(false));
        button.setContentDescription("Lock playback controls");
        button.setFocusable(true);
        button.setClickable(true);

        ViewGroup.LayoutParams originalParams =
                settings.getLayoutParams();

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(originalParams);

        int index = row.indexOfChild(settings);

        if (index < 0) return;

        row.addView(button, index, params);

        LOCK_BUTTONS.put(view, button);

        button.setOnClickListener(v -> {
            boolean locked =
                    Boolean.TRUE.equals(LOCKED.get(view));

            if (locked) {
                LOCKED.remove(view);
            } else {
                finish(view);
                LOCKED.put(view, true);
            }

            updateLockButton(view);
        });
    }

    public static boolean handleTouch(
            View view, MotionEvent event) {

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

                    Class<?> playerClass =
                            getPlayer.getReturnType();

                    Method getParameters = playerClass
                            .getMethod("getPlaybackParameters");

                    Object parameters =
                            getParameters.invoke(player);

                    Class<?> parametersClass =
                            parameters.getClass();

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

                int slop = ViewConfiguration.get(
                        view.getContext()
                ).getScaledTouchSlop();

                if (Math.abs(dx) > slop
                        || Math.abs(dy) > slop) {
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

                Object originalParameters =
                        constructor.newInstance(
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
