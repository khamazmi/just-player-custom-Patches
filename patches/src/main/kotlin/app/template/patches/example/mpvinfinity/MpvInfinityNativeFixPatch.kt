package app.template.patches.mpvinfinity

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.getFreeRegisterProvider
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

val COMPATIBILITY_MPV_INFINITY = Compatibility(
    name = "Mpv∞",
    packageName = "app.infinity.mpvz",
    targets = listOf(AppTarget(version = null)),
)

private val extensionRendererModeFingerprint = Fingerprint(
    filters = listOf(
        methodCall(
            definingClass = "Landroidx/media3/exoplayer/DefaultRenderersFactory;",
            name = "setExtensionRendererMode",
        ),
    ),
)

private val backBufferFingerprint = Fingerprint(
    filters = listOf(
        methodCall(
            definingClass = "Landroidx/media3/exoplayer/DefaultLoadControl\$Builder;",
            name = "setBackBuffer",
        ),
    ),
)

private val extractorsFactoryFingerprint = Fingerprint(
    filters = listOf(
        methodCall(
            definingClass = "Landroidx/media3/extractor/DefaultExtractorsFactory;",
            name = "setSubtitleParserFactory",
        ),
    ),
)

@Suppress("unused")
val mpvInfinityPreferFfmpegPatch = patch(
    name = "Native Mode: Prefer FFmpeg Decoders",
    description = "Switches Mpv∞ Native Media3 from EXTENSION_RENDERER_MODE_ON to PREFER so bundled FFmpeg handles stubborn audio/video tracks like Just Player.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_MPV_INFINITY)

    execute {
        val method = extensionRendererModeFingerprint.method
        val callIndex = method.instructions.indexOfFirst { instruction ->
            if (instruction.opcode != Opcode.INVOKE_VIRTUAL) return@indexOfFirst false
            val methodRef = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                ?: return@indexOfFirst false
            methodRef.definingClass == "Landroidx/media3/exoplayer/DefaultRenderersFactory;" &&
                methodRef.getName() == "setExtensionRendererMode"
        }

        val modeReg = (method.getInstruction(callIndex) as FiveRegisterInstruction).registerD
        method.addInstructions(
            callIndex,
            "const/4 v$modeReg, 0x2",
        )
    }
}

@Suppress("unused")
val mpvInfinityBackBufferPatch = patch(
    name = "Native Mode: 30s Keyframe Back Buffer",
    description = "Upgrades Mpv∞ Native Media3 back buffer from (10s, false) to (30s, true) for faster, smoother scrubbing.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_MPV_INFINITY)

    execute {
        val method = backBufferFingerprint.method
        val callIndex = method.instructions.indexOfFirst { instruction ->
            if (instruction.opcode != Opcode.INVOKE_VIRTUAL) return@indexOfFirst false
            val methodRef = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                ?: return@indexOfFirst false
            methodRef.definingClass == "Landroidx/media3/exoplayer/DefaultLoadControl\$Builder;" &&
                methodRef.getName() == "setBackBuffer"
        }

        val callInst = method.getInstruction(callIndex) as FiveRegisterInstruction
        val durationReg = callInst.registerD
        val retainReg = callInst.registerE

        method.addInstructions(
            callIndex,
            """
                const v$durationReg, 0x7530
                const/4 v$retainReg, 0x1
            """.trimIndent(),
        )
    }
}

@Suppress("unused")
val mpvInfinityCbrSeekPatch = patch(
    name = "Native Mode: Enable CBR Seeking",
    description = "Enables constant-bitrate seeking on DefaultExtractorsFactory so files without full seek tables can scrub in Native mode like Just Player.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_MPV_INFINITY)

    execute {
        val method = extractorsFactoryFingerprint.method
        val callIndex = method.instructions.indexOfFirst { instruction ->
            if (instruction.opcode != Opcode.INVOKE_VIRTUAL) return@indexOfFirst false
            val methodRef = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                ?: return@indexOfFirst false
            methodRef.definingClass == "Landroidx/media3/extractor/DefaultExtractorsFactory;" &&
                methodRef.getName() == "setSubtitleParserFactory"
        }

        val callInst = method.getInstruction(callIndex) as FiveRegisterInstruction
        val factoryReg = callInst.registerC
        val parserReg = callInst.registerD
        val trueReg = method
            .getFreeRegisterProvider(callIndex, 1, listOf(factoryReg, parserReg))
            .getFreeRegister4Bit()

        method.addInstructions(
            callIndex,
            """
                const/4 v$trueReg, 0x1
                invoke-virtual { v$factoryReg, v$trueReg }, Landroidx/media3/extractor/DefaultExtractorsFactory;->setConstantBitrateSeekingEnabled(Z)Landroidx/media3/extractor/DefaultExtractorsFactory;
                invoke-virtual { v$factoryReg, v$trueReg }, Landroidx/media3/extractor/DefaultExtractorsFactory;->setConstantBitrateSeekingAlwaysEnabled(Z)Landroidx/media3/extractor/DefaultExtractorsFactory;
            """.trimIndent(),
        )
    }
}
