package app.template.extension.extension;

import android.app.Activity;
import android.content.res.Resources;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

public class RemoveRotationButton {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static void hideRotationButton(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        final int[] attempts = {0};
        Runnable hideTask = new Runnable() {
            @Override
            public void run() {
                if (activity.isFinishing() || (Build.VERSION.SDK_INT >= 17 && activity.isDestroyed())) {
                    return;
                }
                Window window = activity.getWindow();
                View decor = window == null ? null : window.getDecorView();
                if (decor != null && hideIfFound(activity, decor)) {
                    return;
                }
                if (++attempts[0] < 20) {
                    MAIN.postDelayed(this, 250L);
                }
            }
        };
        MAIN.post(hideTask);
    }

    private static boolean hideIfFound(Activity activity, View decor) {
        Resources resources = activity.getResources();
        int resourceId = resources.getIdentifier(
                "button_rotate",
                "string",
                activity.getPackageName()
        );
        if (resourceId == 0) return false;
        String rotationLabel = resources.getString(resourceId);
        return hideButton(decor, rotationLabel);
    }

    private static boolean hideButton(View view, String label) {
        CharSequence description = view.getContentDescription();
        if (description != null && label.contentEquals(description)) {
            view.setVisibility(View.GONE);
            return true;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (hideButton(group.getChildAt(i), label)) {
                    return true;
                }
            }
        }
        return false;
    }
}
