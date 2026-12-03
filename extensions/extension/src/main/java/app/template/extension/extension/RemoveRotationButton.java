
package app.template.extension.extension;

import android.app.Activity;
import android.content.res.Resources;
import android.view.View;
import android.view.ViewGroup;

public class RemoveRotationButton {

    public static void hideRotationButton(Activity activity) {
        View decor = activity.getWindow().getDecorView();

        decor.post(() -> {
            Resources resources = activity.getResources();

            int resourceId = resources.getIdentifier(
                "button_rotate",
                "string",
                activity.getPackageName()
            );

            if (resourceId == 0) return;

            String rotationLabel = resources.getString(resourceId);

            hideButton(decor, rotationLabel);
        });
    }

    private static void hideButton(View view, String label) {
        CharSequence description = view.getContentDescription();

        if (description != null && label.contentEquals(description)) {
            view.setVisibility(View.GONE);
            return;
        }

        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;

            for (int i = 0; i < group.getChildCount(); i++) {
                hideButton(group.getChildAt(i), label);
            }
        }
    }
}

