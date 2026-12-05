package app.template.extension.extension;

import android.view.View;

public interface SubtitlePlayerBridge {
    void patch_initializePlayer();
    void patch_releasePlayer(boolean save);
    View patch_getPlayerView();
    Object patch_getPrefs();
    Object patch_getApiSubs();
}
