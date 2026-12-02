
package app.template.patches.example

import app.morphe.patcher.Fingerprint

object LongPressLockFingerprint : Fingerprint(
    definingClass = "Lcom/brouken/player/CustomPlayerView;",
    name = "onLongPress",
    returnType = "V",
    parameters = listOf("Landroid/view/MotionEvent;")
)

object TouchEventFingerprint : Fingerprint(
    definingClass = "Lcom/brouken/player/CustomPlayerView;",
    name = "onTouchEvent",
    returnType = "Z",
    parameters = listOf("Landroid/view/MotionEvent;")
)
