
package app.template.patches.shared

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

object Constants {
    val COMPATIBILITY_EXAMPLE = Compatibility(
        name = "Just Player",
        packageName = "com.brouken.player",
        apkFileType = ApkFileType.APK,
        appIconColor = 0xFF000000.toInt(),
        targets = listOf(
            AppTarget(version = "0.220")
        )
    )
}
