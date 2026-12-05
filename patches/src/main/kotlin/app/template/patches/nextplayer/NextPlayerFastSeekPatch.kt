package app.template.patches.nextplayer

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

val COMPATIBILITY_NEXT_PLAYER = Compatibility(
    name = "Next Player",
    packageName = "dev.anilbeesetti.nextplayer",
    targets = listOf(AppTarget(version = null)),
)

private object SeekParametersResolveFingerprint : Fingerprint(
    returnType = "J",
    parameters = listOf("J", "J", "J"),
    filters = listOf(
        methodCall(definingClass = "Ljava/lang/Math;", name = "abs"),
        methodCall(definingClass = "Ljava/lang/Math;", name = "abs"),
    ),
)

private object SeekParametersClinitFingerprint : Fingerprint(
    classFingerprint = SeekParametersResolveFingerprint,
    name = "<clinit>",
    returnType = "V",
    parameters = emptyList(),
)

private object DefaultLoadControlInitFingerprint : Fingerprint(
    name = "<init>",
    returnType = "V",
    parameters = emptyList(),
    filters = listOf(
        string("backBufferDurationMs"),
        string("bufferForPlaybackMs"),
    ),
)

@Suppress("unused")
val nextPlayerFastSeekPatch = patch(
    name = "Fast Seek (Closest Sync)",
    description = "Sets Media3 SeekParameters.DEFAULT to CLOSEST_SYNC in Next Player so scrubbing snaps to keyframes without loading circles.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_NEXT_PLAYER)

    execute {
        val method = SeekParametersClinitFingerprint.method
        val sputIndices = method.instructions.withIndex()
            .filter { it.value.opcode == Opcode.SPUT_OBJECT }
            .map { it.index }

        val firstSput = sputIndices.first()
        val lastSput = sputIndices.last()

        val closestSyncReg = (method.getInstruction(firstSput) as OneRegisterInstruction).registerA
        val defaultField = (method.getInstruction(lastSput) as ReferenceInstruction).reference as FieldReference

        method.replaceInstruction(lastSput, "sput-object v$closestSyncReg, $defaultField")
    }
}

@Suppress("unused")
val nextPlayerBackBufferPatch = patch(
    name = "Back Buffer (30s)",
    description = "Changes Media3 DefaultLoadControl backBufferDurationMs from 0ms to 30,000ms so backward scrubbing is instant.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_NEXT_PLAYER)

    execute {
        val method = DefaultLoadControlInitFingerprint.method
        val zeroIndex = method.instructions.indexOfFirst { instruction ->
            instruction.opcode == Opcode.CONST_WIDE_16 &&
                (instruction as? WideLiteralInstruction)?.wideLiteral == 0L
        }

        val reg = (method.getInstruction(zeroIndex) as OneRegisterInstruction).registerA
        method.replaceInstruction(zeroIndex, "const-wide/32 v$reg, 0x7530")
    }
}
