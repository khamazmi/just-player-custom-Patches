package app.template.patches.example

import app.morphe.patcher.Fingerprint
// Match the obfuscated CustomPlayerView class in Just Player v0.220.
object LongPressLockFingerprint : Fingerprint(
    definingClass = "Lqp;",
    name = "onLongPress",
    returnType = "V",
    parameters = listOf("Landroid/view/MotionEvent;")
)

object TouchEventFingerprint : Fingerprint(
    definingClass = "Lqp;",
    name = "onTouchEvent",
    returnType = "Z",
    parameters = listOf("Landroid/view/MotionEvent;")
)
