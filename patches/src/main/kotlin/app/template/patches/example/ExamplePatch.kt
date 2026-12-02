    // Verify literal Smali method injection.
package app.template.patches.example

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.patch
import app.template.patches.shared.Constants.COMPATIBILITY_EXAMPLE

@Suppress("unused")
val examplePatch = patch(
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
                invoke-static {p0, p1}, Lapp/template/extension/extension/ExamplePatch;->handleTouch(Landroid/view/View;Landroid/view/MotionEvent;)V
            """
        )

        LongPressLockFingerprint.method.addInstructions(
            0,
            """
                return-void
            """
        )
    }
}
