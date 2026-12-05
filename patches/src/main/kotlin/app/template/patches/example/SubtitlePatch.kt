package app.template.patches.example

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.patch
import app.morphe.patcher.resourceLiteral
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.string
import app.morphe.patcher.util.addPatchInterface
import app.morphe.patcher.util.getReference
import app.template.patches.shared.Constants.COMPATIBILITY_EXAMPLE
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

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

private object PlayerInitializeMediaItemBuildFingerprint : Fingerprint(
    classFingerprint = PlayerInitializeFingerprint,
    returnType = "V",
    parameters = emptyList(),
    filters = listOf(
        methodCall(
            definingClass = "Ljava/util/Collections;",
            name = "singletonList"
        ),
        methodCall(
            parameters = listOf("Ljava/util/List;"),
            location = InstructionLocation.MatchAfterWithin(15)
        ),
        methodCall(
            parameters = emptyList(),
            location = InstructionLocation.MatchAfterWithin(50)
        )
    )
)

private object BuildSubtitleFingerprint : Fingerprint(
    parameters = listOf(
        "Landroid/content/Context;",
        "Landroid/net/Uri;",
        "Ljava/lang/String;",
        "Z"
    ),
    filters = listOf(
        methodCall(parameters = listOf("Landroid/net/Uri;"))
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
        methodCall(name = "setVisibility")
    )
)

private object PlayerUpdateSubtitleStyleFingerprint : Fingerprint(
    definingClass = "Lcom/brouken/player/PlayerActivity;",
    returnType = "V",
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
        fieldAccess(definingClass = "Landroid/util/DisplayMetrics;", name = "heightPixels")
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
    description = "Adds online subtitle search (OpenSubtitles, SubDL, Wyzie and Stremio addons), TMDB identification, local subtitle loading, per-video multi-subtitle tracks, delay and appearance controls.",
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
        val apiSubsField = playerActivityClass.fields.single {
            it.type == "Ljava/util/List;" || it.type == "Ljava/util/ArrayList;"
        }

        val uriFieldsMatches = PrefsUriFieldsFingerprint.instructionMatches
        val mediaUriField = uriFieldsMatches[1].instruction.getReference<FieldReference>()!!
        val subtitleUriField = uriFieldsMatches[3].instruction.getReference<FieldReference>()!!

        val mediaItemMatches = PlayerInitializeMediaItemBuildFingerprint.instructionMatches
        val setSubConfigsRef = mediaItemMatches[1].instruction.getReference<MethodReference>()!!
        val buildMediaItemMatch = mediaItemMatches[2]
        val buildMediaItemIdx = buildMediaItemMatch.index
        val buildInsn = buildMediaItemMatch.instruction
        val builderReg = when (buildInsn) {
            is FiveRegisterInstruction -> buildInsn.registerC
            is RegisterRangeInstruction -> buildInsn.startRegister
            else -> error("Unexpected MediaItem.Builder.build() instruction: ${buildInsn.opcode}")
        }

        val buildSubtitleMethod = BuildSubtitleFingerprint.method
        val subtitleUtilsDotName = buildSubtitleMethod.definingClass
            .removePrefix("L")
            .removeSuffix(";")
            .replace('/', '.')
        val runtimeConfig = "$subtitleUtilsDotName|${buildSubtitleMethod.getName()}|${setSubConfigsRef.getName()}"

        // Expose obfuscated Prefs members cleanly without hardcoded field/method names.
        prefsClass.addPatchInterface(PREFS_BRIDGE, "patch_getMediaUri", mediaUriField)
        prefsClass.addPatchInterface(PREFS_BRIDGE, "patch_getSubtitleUri", subtitleUriField)
        prefsClass.addPatchInterface(PREFS_BRIDGE, "patch_setSubtitleUri", PrefsUpdateSubtitleFingerprint.method)

        // Expose obfuscated PlayerActivity members cleanly without hardcoded field/method names.
        playerActivityClass.addPatchInterface(PLAYER_BRIDGE, "patch_initializePlayer", PlayerInitializeFingerprint.method)
        playerActivityClass.addPatchInterface(PLAYER_BRIDGE, "patch_releasePlayer", PlayerReleaseFingerprint.method)
        playerActivityClass.addPatchInterface(PLAYER_BRIDGE, "patch_getPlayerView", playerViewField)
        playerActivityClass.addPatchInterface(PLAYER_BRIDGE, "patch_getPrefs", prefsField)
        playerActivityClass.addPatchInterface(PLAYER_BRIDGE, "patch_getApiSubs", apiSubsField)

        // Configure resolved R8 names and defer decor view button attachment until onCreate finishes.
        createMatch.method.addInstructions(
            0,
            """
                const-string t0, "$runtimeConfig"
                invoke-static {t0}, Lapp/template/extension/extension/SubtitlePatch;->configureRuntimeMethods(Ljava/lang/String;)V
                invoke-static {p0}, Lapp/template/extension/extension/SubtitlePatch;->install(Landroid/app/Activity;)V
            """
        )

        // Inject combined external subtitles before MediaItem.Builder.build() FIRST so buildMediaItemIdx stays exact,
        // then hook index 0 to restore/sync per-video subtitle state before the stock player initialization runs.
        val initializeMethod = PlayerInitializeFingerprint.method
        val regCount = initializeMethod.implementation!!.registerCount
        val p0Reg = regCount - 1
        val applyCall = if (p0Reg <= 15 && builderReg <= 15) {
            """
                invoke-static {p0, v$builderReg}, Lapp/template/extension/extension/SubtitlePatch;->applySubtitleConfigurations(Landroid/app/Activity;Ljava/lang/Object;)V
            """
        } else {
            """
                move-object/from16 t0, p0
                move-object/from16 t1, v$builderReg
                invoke-static {t0, t1}, Lapp/template/extension/extension/SubtitlePatch;->applySubtitleConfigurations(Landroid/app/Activity;Ljava/lang/Object;)V
            """
        }
        initializeMethod.addInstructions(buildMediaItemIdx, applyCall)
        initializeMethod.addInstructions(
            0,
            """
                invoke-static {p0}, Lapp/template/extension/extension/SubtitlePatch;->onInitializePlayer(Landroid/app/Activity;)V
            """
        )

        // Hook at index 0 and post custom style application until after the stock update finishes.
        PlayerUpdateSubtitleStyleFingerprint.method.addInstructions(
            0,
            """
                invoke-static {p0}, Lapp/template/extension/extension/SubtitlePatch;->onSubtitleStyleApplied(Landroid/app/Activity;)V
            """
        )
        PlayerSetSubtitleTextSizeFingerprint.method.addInstructions(
            0,
            """
                invoke-static {p0}, Lapp/template/extension/extension/SubtitlePatch;->onSubtitleStyleApplied(Landroid/app/Activity;)V
            """
        )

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
