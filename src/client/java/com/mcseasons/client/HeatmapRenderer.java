package com.mcseasons.client;

import com.mcseasons.net.HeatmapPayload;
import com.mcseasons.world.Temperature;
import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Draws the /seasons heatmap numbers in the world, one per block, seen through walls. */
public final class HeatmapRenderer {
    private HeatmapRenderer() {}

    private static long[] positions = new long[0];
    private static float[] temps = new float[0];

    public static void receive(HeatmapPayload p) {
        positions = p.positions();
        temps = p.celsius();
    }

    public static void reset() {
        positions = new long[0];
        temps = new float[0];
    }

    public static void render(LevelSubmitContext ctx) {
        if (positions.length == 0) return;
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        var cam = ctx.levelState().cameraRenderState;
        Vec3 cp = cam.pos;
        PoseStack ps = ctx.poseStack();
        for (int i = 0; i < positions.length; i++) {
            long k = positions[i];
            double dx = BlockPos.getX(k) + 0.5 - cp.x, dy = BlockPos.getY(k) + 0.5 - cp.y, dz = BlockPos.getZ(k) + 0.5 - cp.z;
            if (dx * dx + dy * dy + dz * dz > 48 * 48) continue;
            String s = String.valueOf(Math.round(Temperature.display(temps[i])));
            ps.pushPose();
            ps.translate(dx, dy, dz);
            ps.last().pose().rotate(cam.orientation);
            ps.scale(0.04f, -0.04f, 0.04f);
            ctx.submitNodeCollector().submitText(ps, -font.width(s) / 2f, -4,
                    net.minecraft.util.FormattedCharSequence.forward(s, net.minecraft.network.chat.Style.EMPTY), false,
                    Font.DisplayMode.SEE_THROUGH, net.minecraft.util.LightCoordsUtil.FULL_BRIGHT,
                    0xFF000000 | ClientTemperature.color(temps[i]), 0x50000000, 0);
            ps.popPose();
        }
    }
}
