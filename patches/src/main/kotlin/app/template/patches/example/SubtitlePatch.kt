package app.template.patches.example

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.patch
import app.template.patches.shared.Constants.COMPATIBILITY_EXAMPLE

private object SubtitlePlayerActivityCreateFingerprint : Fingerprint(
    definingClass = "Lcom/brouken/player/PlayerActivity;",
    name = "onCreate",
    returnType = "V",
    parameters = listOf("Landroid/os/Bundle;")
)

private object PlayerInitializeFingerprint : Fingerprint(
    definingClass = "Lcom/brouken/player/PlayerActivity;",
    name = "h", // Obfuscated PlayerActivity.initializePlayer() in Just Player 0.220
    returnType = "V",
    parameters = emptyList()
)

private object PlayerActivityResultFingerprint : Fingerprint(
    definingClass = "Lcom/brouken/player/PlayerActivity;",
    name = "onActivityResult",
    returnType = "V",
    parameters = listOf("I", "I", "Landroid/content/Intent;")
)

@Suppress("unused")
val subtitlePatch = patch(
    name = "Online Subtitles",
    description = "Adds online subtitle search (OpenSubtitles, SubDL, Wyzie and Stremio addons), TMDB identification, local subtitle loading, per-video subtitle memory, delay and appearance controls.",
    default = false
) {
    compatibleWith(COMPATIBILITY_EXAMPLE)

    extendWith("extensions/extension.mpe")

    execute {
        // Add the subtitle search control after PlayerActivity has inflated its controller.
        SubtitlePlayerActivityCreateFingerprint.method.addInstructions(
            0,
            """
                invoke-static {p0}, Lapp/template/extension/extension/SubtitlePatch;->install(Landroid/app/Activity;)V
            """
        )

        // Restore a remembered external subtitle / track before the stock MediaItem is built.
        PlayerInitializeFingerprint.method.addInstructions(
            0,
            """
                invoke-static {p0}, Lapp/template/extension/extension/SubtitlePatch;->onInitializePlayer(Landroid/app/Activity;)V
            """
        )

        // Handle the subtitle document picker opened by the new menu.
        PlayerActivityResultFingerprint.method.addInstructions(
            0,
            """
                invoke-static {p0, p1, p2, p3}, Lapp/template/extension/extension/SubtitlePatch;->handleActivityResult(Landroid/app/Activity;IILandroid/content/Intent;)Z
                move-result v0
                if-eqz v0, :morphe_subtitle_result_continue
                return-void
                :morphe_subtitle_result_continue
            """
        )
    }
}
