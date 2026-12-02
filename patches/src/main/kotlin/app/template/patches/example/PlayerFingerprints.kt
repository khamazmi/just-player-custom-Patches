package app.template.patches.example

import app.morphe.patcher.Fingerprint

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
