
package app.template.patches.example

import app.morphe.patcher.Fingerprint

object LongPressLockFingerprint : Fingerprint(
    definingClass = "Lcom/brouken/player/CustomPlayerView;",
    name = "onLongPress",
    returnType = "V",
    parameters = listOf("Landroid/view/MotionEvent;")
)
