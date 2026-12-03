
package app.template.patches.example

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.patch
import app.template.patches.shared.Constants.COMPATIBILITY_EXAMPLE

@Suppress("unused")
val customRotationIconPatch = patch(
    name = "Custom Rotation Button Icon",
    description = "Replaces the original rotation button icon with a custom tilted-phone rotation icon.",
    default = false
) {
    compatibleWith(COMPATIBILITY_EXAMPLE)

    extendWith("extensions/extension.mpe")

    execute {
        PlayerActivityOnCreateFingerprint.method.addInstructions(
            0,
            """
                invoke-static {p0}, Lapp/template/extension/extension/CustomRotationIcon;->install(Landroid/app/Activity;)V
            """
        )
    }
}

