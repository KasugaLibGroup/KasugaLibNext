package test.lattice.modelling;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/** Client-only action-bar feedback for the IK arm demo; isolated so the BE never loads client classes on a server. */
final class IkArmClientFeedback {

    private IkArmClientFeedback() {}

    static void announce(String chain, int poseIndex, boolean ikOn, boolean enableOk, boolean targetOk,
                         @Nullable IkSolveResult result) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        String label = IkArmPoses.POSES.get(poseIndex).label();
        StringBuilder text = new StringBuilder()
                .append("IK arm ").append(poseIndex + 1).append('/').append(IkArmBlock.POSE_COUNT)
                .append(" [").append(label).append("] · IK ").append(ikOn ? "ON" : "OFF");
        ChatFormatting color;
        if (!enableOk || !targetOk) {
            text.append(" · chain '").append(chain).append("' not found / target rejected");
            color = ChatFormatting.RED;
        } else if (result == null) {
            text.append(" · no result yet");
            color = ChatFormatting.YELLOW;
        } else {
            text.append(" · ").append(chain).append(' ').append(result.status());
            if (result.positionResidualBlocks().isPresent()) {
                text.append(" · pos ")
                        .append(String.format(Locale.ROOT, "%.3f", result.positionResidualBlocks().getAsDouble()))
                        .append(" blk");
            }
            if (result.orientationResidualRadians().isPresent()) {
                text.append(" · ori ")
                        .append(String.format(Locale.ROOT, "%.3f", result.orientationResidualRadians().getAsDouble()))
                        .append(" rad");
            }
            if (result.status() != IkSolveStatus.SATISFIED && result.status() != IkSolveStatus.DISABLED) {
                if (!result.diagnostics().isEmpty()) {
                    text.append(" · ").append(result.diagnostics().getFirst().message());
                } else {
                    text.append(" · target unreachable / solver did not converge");
                }
                color = result.status() == IkSolveStatus.STALLED ? ChatFormatting.GOLD : ChatFormatting.RED;
            } else if (result.status() == IkSolveStatus.SATISFIED) {
                color = ChatFormatting.GREEN;
            } else {
                color = ChatFormatting.GRAY;
            }
        }
        mc.player.displayClientMessage(Component.literal(text.toString()).withStyle(color), true);
    }
}
