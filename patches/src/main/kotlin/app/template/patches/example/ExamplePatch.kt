
package app.template.patches.example

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.patch
import app.template.patches.shared.Constants.COMPATIBILITY_EXAMPLE

@Suppress("unused")
val speedPatch = patch(
    name = "Hold for 2x Speed",
    description = "Temporarily plays at 2x speed while holding the video.",
    default = true
) {
    compatibleWith(COMPATIBILITY_EXAMPLE)

    extendWith("extensions/extension.mpe")

    execute {
        TouchEventFingerprint.method.addInstructions(
            0,
            """
                invoke-static {p0, p1}, Lapp/template/extension/extension/ExamplePatch;->handleSpeedTouch(Landroid/view/View;Landroid/view/MotionEvent;)Z
                move-result v0
                if-eqz v0, :morphe_speed_continue
                const/4 v0, 0x1
                return v0
                :morphe_speed_continue
            """
        )

        // Disable the original long-press lock automatically.
        LongPressLockFingerprint.method.addInstructions(
            0,
            """
                return-void
            """
        )
    }
}

@Suppress("unused")
val playerLockPatch = patch(
    name = "Player Lock",
    description = "Adds an independent player lock with hidden controls and a temporary unlock button.",
    default = false
) {
    compatibleWith(COMPATIBILITY_EXAMPLE)

    extendWith("extensions/extension.mpe")

    execute {
        TouchEventFingerprint.method.addInstructions(
            0,
            """
                invoke-static {p0, p1}, Lapp/template/extension/extension/ExamplePatch;->handleLockTouch(Landroid/view/View;Landroid/view/MotionEvent;)Z
                move-result v0
                if-eqz v0, :morphe_playerlock_continue
                const/4 v0, 0x1
                return v0
                :morphe_playerlock_continue
            """
        )
    }
}
