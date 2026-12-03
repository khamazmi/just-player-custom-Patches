
package app.template.extension.extension;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ImageButton;
import android.widget.ImageView;

import java.lang.reflect.Field;

public class CustomRotationIcon {

    private static final String ROTATION_ICON_NAME = "zQ1";

    public static void install(Activity activity) {
        if (activity == null) return;

        View decor = activity.getWindow().getDecorView();

        applyToRotationButton(activity, decor);

        ViewTreeObserver observer = decor.getViewTreeObserver();

        observer.addOnPreDrawListener(
                new ViewTreeObserver.OnPreDrawListener() {
                    @Override
                    public boolean onPreDraw() {
                        if (activity.isFinishing()
                                || activity.isDestroyed()) {
                            if (decor.getViewTreeObserver().isAlive()) {
                                decor.getViewTreeObserver()
                                        .removeOnPreDrawListener(this);
                            }
                            return true;
                        }

                        applyToRotationButton(activity, decor);
                        return true;
                    }
                }
        );
    }

    private static Drawable getOriginalRotationIcon(Activity activity) {
        try {
            int id = activity.getResources().getIdentifier(
                    ROTATION_ICON_NAME,
                    "drawable",
                    activity.getPackageName()
            );

            if (id == 0) return null;

            return activity.getResources()
                    .getDrawable(id, activity.getTheme())
                    .mutate();

        } catch (Exception ignored) {
            return null;
        }
    }

    private static void applyToRotationButton(
            Activity activity,
            View decor
    ) {
        try {
            Field field = activity.getClass()
                    .getDeclaredField("buttonRotation");

            field.setAccessible(true);

            Object value = field.get(activity);

            if (value instanceof ImageButton) {
                applyIcon(activity, (ImageButton) value);
                return;
            }

        } catch (Exception ignored) {
        }

        int id = activity.getResources().getIdentifier(
                "button_rotate",
                "string",
                activity.getPackageName()
        );

        if (id != 0) {
            String label = activity.getString(id);
            findAndApply(activity, decor, label);
        }
    }

    private static void applyIcon(
            Activity activity,
            ImageButton button
    ) {
        Drawable original = getOriginalRotationIcon(activity);
        if (original == null) return;

        Drawable.ConstantState state = original.getConstantState();

        Drawable drawable = state != null
                ? state.newDrawable(activity.getResources()).mutate()
                : original.mutate();

        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        button.setImageDrawable(drawable);
        button.setImageAlpha(255);
        button.invalidate();
    }

    private static void findAndApply(
            Activity activity,
            View view,
            String label
    ) {
        if (view instanceof ImageButton) {
            ImageButton button = (ImageButton) view;
            CharSequence description = button.getContentDescription();

            if (description != null && label.contentEquals(description)) {
                applyIcon(activity, button);
                return;
            }
        }

        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;

            for (int i = 0; i < group.getChildCount(); i++) {
                findAndApply(activity, group.getChildAt(i), label);
            }
        }
    }
}
