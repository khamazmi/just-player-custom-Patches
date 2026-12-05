package app.template.patches.example

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.methodCall

object TouchEventFingerprint : Fingerprint(
    name = "onTouchEvent",
    returnType = "Z",
    parameters = listOf("Landroid/view/MotionEvent;"),
    filters = listOf(
        methodCall(
            definingClass = "Landroid/view/ScaleGestureDetector;",
            name = "onTouchEvent"
        ),
        methodCall(name = "getActionMasked")
    )
)

object LongPressLockFingerprint : Fingerprint(
    classFingerprint = TouchEventFingerprint,
    name = "onLongPress",
    returnType = "V",
    parameters = listOf("Landroid/view/MotionEvent;")
)
