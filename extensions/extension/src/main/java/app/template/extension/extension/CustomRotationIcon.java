package app.template.extension.extension;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ImageButton;
import android.widget.ImageView;


import java.lang.reflect.Field;
import java.util.WeakHashMap;

public class CustomRotationIcon {

    private static final WeakHashMap<ImageButton, Boolean> APPLIED =
            new WeakHashMap<>();

    public static void install(Activity activity) {
        if (activity == null) return;

        View decor = activity.getWindow().getDecorView();
        applyToRotationButton(activity, decor);

        ViewTreeObserver observer = decor.getViewTreeObserver();
        observer.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (activity.isFinishing() || activity.isDestroyed()) {
                    ViewTreeObserver current = decor.getViewTreeObserver();
                    if (current.isAlive()) {
                        current.removeOnPreDrawListener(this);
                    }
                    return true;
                }

                applyToRotationButton(activity, decor);
                return true;
            }
        });
    }

    private static Drawable getOriginalRotationIcon(Activity activity) {
        try {
            return OriginalIcons.rotation(activity.getResources());
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void applyToRotationButton(Activity activity, View decor) {
        ImageButton button = getRotationButton(activity);

        if (button != null) {
            applyIcon(activity, button);
            return;
        }

        int labelId = activity.getResources().getIdentifier(
                "button_rotate",
                "string",
                activity.getPackageName()
        );

        if (labelId != 0) {
            String label = activity.getString(labelId);
            findAndApply(activity, decor, label);
        }
    }

    private static ImageButton getRotationButton(Activity activity) {
        Class<?> type = activity.getClass();

        while (type != null && type != Object.class) {
            try {
                Field field = type.getDeclaredField("buttonRotation");
                field.setAccessible(true);
                Object value = field.get(activity);
                if (value instanceof ImageButton) {
                    return (ImageButton) value;
                }
            } catch (NoSuchFieldException ignored) {
                // Try the parent class.
            } catch (Exception ignored) {
                return null;
            }

            type = type.getSuperclass();
        }

        return null;
    }

    private static void applyIcon(Activity activity, ImageButton button) {
        if (button == null || Boolean.TRUE.equals(APPLIED.get(button))) return;

        Drawable drawable = getOriginalRotationIcon(activity);
        if (drawable == null) return;

        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        button.setImageDrawable(drawable);
        button.setImageAlpha(255);
        button.invalidate();

        APPLIED.put(button, Boolean.TRUE);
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
