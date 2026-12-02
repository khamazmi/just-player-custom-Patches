
package app.template.patches.example

import app.morphe.patcher.Fingerprint

object LongPressLockFingerprint : Fingerprint(
    name = "onLongPress",
    returnType = "V",
    parameters = listOf("Landroid/view/MotionEvent;")
)

object TouchEventFingerprint : Fingerprint(
    classFingerprint = LongPressLockFingerprint,
    name = "onTouchEvent",
    returnType = "Z",
    parameters = listOf("Landroid/view/MotionEvent;")
)
