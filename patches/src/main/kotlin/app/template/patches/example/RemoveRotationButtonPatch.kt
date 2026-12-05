package app.template.patches.example

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.patch
import app.template.patches.shared.Constants.COMPATIBILITY_EXAMPLE

private object RemoveRotationCreateFingerprint : Fingerprint(
    definingClass = "Lcom/brouken/player/PlayerActivity;",
    name = "onCreate",
    returnType = "V",
    parameters = listOf("Landroid/os/Bundle;")
)

@Suppress("unused")
val removeRotationButtonPatch = patch(
    name = "Remove Rotation Button",
    description = "Hides the rotation button from the player controls.",
    default = false
) {
    compatibleWith(COMPATIBILITY_EXAMPLE)
    extendWith("extensions/extension.mpe")

    execute {
        RemoveRotationCreateFingerprint.method.addInstructions(
            0,
            """
                invoke-static {p0}, Lapp/template/extension/extension/RemoveRotationButton;->hideRotationButton(Landroid/app/Activity;)V
            """
        )
    }
}
