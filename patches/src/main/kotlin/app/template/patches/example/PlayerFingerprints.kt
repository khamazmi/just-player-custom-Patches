
package app.template.patches.example

import app.morphe.patcher.Fingerprint

object LongPressLockFingerprint : Fingerprint(
    superclass = "Landroidx/media3/ui/PlayerView;",
    name = "onLongPress",
    returnType = "V",
    parameters = listOf("Landroid/view/MotionEvent;")
)

object TouchEventFingerprint : Fingerprint(
    superclass = "Landroidx/media3/ui/PlayerView;",
    name = "onTouchEvent",
    returnType = "Z",
    parameters = listOf("Landroid/view/MotionEvent;")
)
