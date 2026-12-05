package app.template.extension.extension;

import android.net.Uri;

public interface SubtitlePrefsBridge {
    Uri patch_getMediaUri();

    Uri patch_getSubtitleUri();

    void patch_setSubtitleUri(Uri uri);
}
