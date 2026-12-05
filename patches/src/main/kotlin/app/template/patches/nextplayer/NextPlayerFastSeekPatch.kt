package app.template.patches.nextplayer

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.getFreeRegisterProvider
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import [invalid URL].smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

val COMPATIBILITY_NEXT_PLAYER = Compatibility(
    name = "Next Player",
    packageName = "dev.anilbeesetti.nextplayer",
    // Empty list allows patching any version of Next Player, including future updates
    targets = listOf(),
)

private val exoPlayerBuildFingerprint = Fingerprint(
    filters = listOf(
        methodCall(
            definingClass = "Landroidx/media3/exoplayer/ExoPlayer\$Builder;",
            name = "build",
        ),
    ),
)

private val loadControlBuildFingerprint = Fingerprint(
    filters = listOf(
        methodCall(
            definingClass = "Landroidx/media3/exoplayer/DefaultLoadControl\$Builder;",
            name = "build",
        ),
    ),
)

@Suppress("unused")
val nextPlayerFastSeekPatch = bytecodePatch(
    name = "Fast Seek (Closest Sync)",
    description = "Forces Media3 keyframe seeking (CLOSEST_SYNC) in Next Player to prevent loading circles while scrubbing.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_NEXT_PLAYER)

    execute {
        val method = exoPlayerBuildFingerprint.method
        val buildIndex = method.instructions.indexOfFirst { instruction ->
            instruction.opcode == Opcode.INVOKE_VIRTUAL &&
                (instruction as? ReferenceInstruction)?.reference.let { ref ->
                    ref is MethodReference &&
                        ref.definingClass == "Landroidx/media3/exoplayer/ExoPlayer\$Builder;" &&
                        [invalid URL] == "build"
                }
        }

        val moveResultIndex = buildIndex + 1
        val playerRegister = method.getInstruction<OneRegisterInstruction>(moveResultIndex).registerA
        val seekParamRegister = method
            .getFreeRegisterProvider(moveResultIndex + 1, 1, listOf(playerRegister))
            .getFreeRegister4Bit()

        method.addInstructions(
            moveResultIndex + 1,
            """
                sget-object v$seekParamRegister, Landroidx/media3/exoplayer/SeekParameters;->CLOSEST_SYNC:Landroidx/media3/exoplayer/SeekParameters;
                invoke-interface { v$playerRegister, v$seekParamRegister }, Landroidx/media3/exoplayer/ExoPlayer;->setSeekParameters(Landroidx/media3/exoplayer/SeekParameters;)V
            """.trimIndent(),
        )
    }
}

@Suppress("unused")
val nextPlayerBackBufferPatch = bytecodePatch(
    name = "Back Buffer (30s)",
    description = "Keeps 30 seconds of played video in memory so scrubbing backward does not re-buffer.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_NEXT_PLAYER)

    execute {
        val method = loadControlBuildFingerprint.method
        val buildIndex = method.instructions.indexOfFirst { instruction ->
            instruction.opcode == Opcode.INVOKE_VIRTUAL &&
                (instruction as? ReferenceInstruction)?.reference.let { ref ->
                    ref is MethodReference &&
                        ref.definingClass == "Landroidx/media3/exoplayer/DefaultLoadControl\$Builder;" &&
                        [invalid URL] == "build"
                }
        }

        val builderRegister = method.getInstruction<FiveRegisterInstruction>(buildIndex).registerC
        val freeRegs = method.getFreeRegisterProvider(buildIndex, 2, listOf(builderRegister))
        val durationReg = freeRegs.getFreeRegister4Bit()
        val retainReg = freeRegs.getFreeRegister4Bit()

        // 0x7530 = 30,000 ms (30 seconds), 0x1 = true (retain back buffer from keyframe)
        method.addInstructions(
            buildIndex,
            """
                const v$durationReg, 0x7530
                const/4 v$retainReg, 0x1
                invoke-virtual { v$builderRegister, v$durationReg, v$retainReg }, Landroidx/media3/exoplayer/DefaultLoadControl${'$'}Builder;->setBackBuffer(IZ)Landroidx/media3/exoplayer/DefaultLoadControl${'$'}Builder;
            """.trimIndent(),
        )
    }
}
