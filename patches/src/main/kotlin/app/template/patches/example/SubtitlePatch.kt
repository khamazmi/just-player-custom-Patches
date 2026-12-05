package app.template.patches.example

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.patch
import app.morphe.patcher.resourceLiteral
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.string
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.addPatchInterface
import app.morphe.patcher.util.getReference
import app.template.patches.shared.Constants.COMPATIBILITY_EXAMPLE
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

private const val PLAYER_BRIDGE = "Lapp/template/extension/extension/SubtitlePlayerBridge;"
private const val PREFS_BRIDGE = "Lapp/template/extension/extension/SubtitlePrefsBridge;"

private object SubtitlePlayerActivityCreateFingerprint : Fingerprint(
    definingClass = "Lcom/brouken/player/PlayerActivity;",
    name = "onCreate",
    returnType = "V",
    parameters = listOf("Landroid/os/Bundle;"),
    filters = listOf(
        resourceLiteral(ResourceType.ID, "video_view"),
        methodCall(
            name = "findViewById",
            location = InstructionLocation.MatchAfterWithin(6)
        ),
        fieldAccess(
            definingClass = "this",
            opcode = Opcode.IPUT_OBJECT,
            location = InstructionLocation.MatchAfterWithin(5)
        )
    )
)

private object PlayerInitializeFingerprint : Fingerprint(
    definingClass = "Lcom/brouken/player/PlayerActivity;",
    returnType = "V",
    parameters = emptyList(),
    filters = listOf(
        string("captioning"),
        methodCall(
            definingClass = "Ljava/util/Locale;",
            name = "getISO3Language"
        ),
        string("Authorization")
    )
)

private object PlayerReleaseFingerprint : Fingerprint(
    definingClass = "Lcom/brouken/player/PlayerActivity;",
    returnType = "V",
    parameters = listOf("Z"),
    filters = listOf(
        fieldAccess(
            definingClass = "this",
            type = "Landroid/widget/TextView;",
            opcode = Opcode.IGET_OBJECT
        ),
        methodCall(
            definingClass = "Landroid/widget/TextView;",
            name = "setVisibility"
        )
    )
)

private object PlayerUpdateSubtitleStyleFingerprint : Fingerprint(
    definingClass = "Lcom/brouken/player/PlayerActivity;",
    returnType = "V",
    parameters = listOf("Landroid/content/Context;"),
    filters = listOf(
        string("captioning"),
        methodCall(
            definingClass = "Landroid/view/accessibility/CaptioningManager;",
            name = "getFontScale"
        )
    )
)

private object PlayerSetSubtitleTextSizeFingerprint : Fingerprint(
    definingClass = "Lcom/brouken/player/PlayerActivity;",
    returnType = "V",
    parameters = listOf("I"),
    filters = listOf(
        fieldAccess(definingClass = "Landroid/util/DisplayMetrics;", name = "heightPixels"),
        fieldAccess(definingClass = "Landroid/util/DisplayMetrics;", name = "widthPixels")
    )
)

private object PlayerActivityResultFingerprint : Fingerprint(
    definingClass = "Lcom/brouken/player/PlayerActivity;",
    name = "onActivityResult",
    returnType = "V",
    parameters = listOf("I", "I", "Landroid/content/Intent;")
)

private object PrefsUpdateSubtitleFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("Landroid/net/Uri;"),
    filters = listOf(
        fieldAccess(
            definingClass = "this",
            type = "Landroid/net/Uri;",
            opcode = Opcode.IPUT_OBJECT
        ),
        string("subtitleUri"),
        string("subtitleTrackId")
    )
)

private object PrefsUriFieldsFingerprint : Fingerprint(
    classFingerprint = PrefsUpdateSubtitleFingerprint,
    returnType = "V",
    filters = listOf(
        string("mediaUri"),
        fieldAccess(
            definingClass = "this",
            type = "Landroid/net/Uri;",
            opcode = Opcode.IPUT_OBJECT,
            location = InstructionLocation.MatchAfterWithin(15)
        ),
        string("subtitleUri"),
        fieldAccess(
            definingClass = "this",
            type = "Landroid/net/Uri;",
            opcode = Opcode.IPUT_OBJECT,
            location = InstructionLocation.MatchAfterWithin(15)
        )
    )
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
        val createMatch = SubtitlePlayerActivityCreateFingerprint
        val playerActivityClass = createMatch.classDef
        val playerViewField = createMatch.instructionMatches
            .last()
            .instruction
            .getReference<FieldReference>()!!

        val prefsClass = PrefsUpdateSubtitleFingerprint.classDef
        val prefsField = playerActivityClass.fields.single { it.type == prefsClass.type }

        val uriFieldsMatches = PrefsUriFieldsFingerprint.instructionMatches
        val mediaUriField = uriFieldsMatches[1].instruction.getReference<FieldReference>()!!
        val subtitleUriField = uriFieldsMatches[3].instruction.getReference<FieldReference>()!!

        // Expose obfuscated Prefs members cleanly without hardcoded field/method names.
        prefsClass.addPatchInterface(PREFS_BRIDGE, "patch_getMediaUri", mediaUriField)
        prefsClass.addPatchInterface(PREFS_BRIDGE, "patch_getSubtitleUri", subtitleUriField)
        prefsClass.addPatchInterface(PREFS_BRIDGE, "patch_setSubtitleUri", PrefsUpdateSubtitleFingerprint.method)

        // Expose obfuscated PlayerActivity members cleanly without hardcoded field/method names.
        playerActivityClass.addPatchInterface(PLAYER_BRIDGE, "patch_initializePlayer", PlayerInitializeFingerprint.method)
        playerActivityClass.addPatchInterface(PLAYER_BRIDGE, "patch_releasePlayer", PlayerReleaseFingerprint.method)
        playerActivityClass.addPatchInterface(PLAYER_BRIDGE, "patch_getPlayerView", playerViewField)
        playerActivityClass.addPatchInterface(PLAYER_BRIDGE, "patch_getPrefs", prefsField)

        // Install the subtitle search button after onCreate finishes inflating player controls.
        val onCreateMethod = createMatch.method
        onCreateMethod.addInstructionsAtControlFlowLabel(
            onCreateMethod.instructions.lastIndex,
            """
                invoke-static {p0}, Lapp/template/extension/extension/SubtitlePatch;->install(Landroid/app/Activity;)V
            """
        )

        // Restore a remembered external subtitle before the stock MediaItem is built.
        PlayerInitializeFingerprint.method.addInstructions(
            0,
            """
                invoke-static {p0}, Lapp/template/extension/extension/SubtitlePatch;->onInitializePlayer(Landroid/app/Activity;)V
            """
        )

        // Keep user-customized subtitle size, colour, and position after stock style updates.
        listOf(
            PlayerUpdateSubtitleStyleFingerprint.method,
            PlayerSetSubtitleTextSizeFingerprint.method
        ).forEach { targetMethod ->
            targetMethod.instructions
                .withIndex()
                .filter { it.value.opcode == Opcode.RETURN_VOID }
                .map { it.index }
                .reversed()
                .forEach { returnIndex ->
                    targetMethod.addInstructionsAtControlFlowLabel(
                        returnIndex,
                        """
                            invoke-static {p0}, Lapp/template/extension/extension/SubtitlePatch;->onSubtitleStyleApplied(Landroid/app/Activity;)V
                        """
                    )
                }
        }

        // Handle the subtitle document picker opened by the new menu.
        PlayerActivityResultFingerprint.method.addInstructions(
            0,
            """
                invoke-static {p0, p1, p2, p3}, Lapp/template/extension/extension/SubtitlePatch;->handleActivityResult(Landroid/app/Activity;IILandroid/content/Intent;)Z
                move-result t0
                if-eqz t0, :morphe_subtitle_result_continue
                return-void
                :morphe_subtitle_result_continue
                nop
            """
        )
    }
}
