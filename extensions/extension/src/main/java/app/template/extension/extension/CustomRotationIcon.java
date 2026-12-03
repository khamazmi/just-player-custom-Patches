
package app.template.extension.extension;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ImageButton;
import android.widget.ImageView;

import java.lang.reflect.Field;

public class CustomRotationIcon {

    private static Drawable icon;

    public static void install(Activity activity) {
        if (icon == null) {
            icon = new RotationIcon();
        }

        View decor = activity.getWindow().getDecorView();

        decor.getViewTreeObserver().addOnPreDrawListener(
            new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    boolean found = false;

                    // Find the original rotation button.
                    try {
                        Field field = activity.getClass()
                                .getDeclaredField("buttonRotation");
                        field.setAccessible(true);

                        Object value = field.get(activity);

                        if (value instanceof ImageButton) {
                            applyIcon((ImageButton) value);
                            found = true;
                        }
                    } catch (Exception ignored) {
                    }

                    // Fallback: find by accessibility description.
                    if (!found) {
                        int id = activity.getResources().getIdentifier(
                            "button_rotate",
                            "string",
                            activity.getPackageName()
                        );

                        if (id != 0) {
                            String label = activity.getString(id);
                            findAndApply(decor, label);
                        }
                    }

                    return true;
                }
            }
        );
    }

    private static void applyIcon(ImageButton button) {
        if (button.getDrawable() != icon) {
            button.setScaleType(ImageView.ScaleType.FIT_CENTER);
            button.setImageDrawable(icon);
            button.invalidate();
        }
    }

    private static void findAndApply(View view, String label) {
        if (view instanceof ImageButton) {
            ImageButton button = (ImageButton) view;
            CharSequence description = button.getContentDescription();

            if (description != null && label.contentEquals(description)) {
                applyIcon(button);
                return;
            }
        }

        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;

            for (int i = 0; i < group.getChildCount(); i++) {
                findAndApply(group.getChildAt(i), label);
            }
        }
    }

    private static class RotationIcon extends Drawable {

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        RotationIcon() {
            paint.setColor(Color.WHITE);
            paint.setStrokeWidth(2.6f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        public int getIntrinsicWidth() {
            return 36;
        }

        @Override
        public int getIntrinsicHeight() {
            return 36;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();

            int save = canvas.save();

            canvas.translate(bounds.left, bounds.top);

            // Use a 36 x 36 drawable instead of 24 x 24.
            canvas.scale(
                bounds.width() / 36f,
                bounds.height() / 36f
            );

            // Centre the artwork and enlarge it.
            canvas.translate(6f, 6f);
            canvas.scale(1.4f, 1.4f, 12f, 12f);

            canvas.save();
            canvas.rotate(-43f, 12f, 12f);

            // Tilted phone
            canvas.drawRoundRect(5, 3, 19, 21, 2, 2, paint);
            canvas.drawLine(9, 6, 15, 6, paint);
            canvas.drawLine(10, 18, 14, 18, paint);

            canvas.restore();

            // Rotation arrows
            Path arrow = new Path();

            arrow.moveTo(3, 8);
            arrow.lineTo(3, 4);
            arrow.lineTo(7, 4);
            canvas.drawPath(arrow, paint);

            arrow.reset();

            arrow.moveTo(21, 16);
            arrow.lineTo(21, 20);
            arrow.lineTo(17, 20);
            canvas.drawPath(arrow, paint);

            canvas.restoreToCount(save);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(
            android.graphics.ColorFilter filter
        ) {
            paint.setColorFilter(filter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
