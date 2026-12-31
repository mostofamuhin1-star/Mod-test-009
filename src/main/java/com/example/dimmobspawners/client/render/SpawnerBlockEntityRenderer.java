package com.example.dimmobspawners.client.render;

import com.example.dimmobspawners.blockentity.AbstractDimensionSpawnerBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * Lag-free spawner block renderer:
 * - Subtle rotating energy core & orbiting crystal motes above active spawner blocks (color-coded by tier).
 * - Still dim crystal when powered OFF.
 * - Compact floating status text (ON/OFF, limit progress, Auto-Kill countdown) within 12 blocks.
 */
public class SpawnerBlockEntityRenderer implements BlockEntityRenderer<AbstractDimensionSpawnerBlockEntity> {
    private static final double TEXT_DIST_SQ = 12.0 * 12.0;
    private static final double ANIM_DIST_SQ = 18.0 * 18.0;

    public SpawnerBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(AbstractDimensionSpawnerBlockEntity be, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;

        Vec3 center = Vec3.atCenterOf(be.getBlockPos());
        double distSq = mc.player.distanceToSqr(center);
        if (distSq > ANIM_DIST_SQ) {
            return;
        }

        // 1. Lightweight rotating energy core & orbiting motes
        int r, g, b;
        switch (be.getCategory()) {
            case NORMAL -> { r = 75; g = 240; b = 125; }   // Emerald green
            case CUSTOM -> { r = 205; g = 95; b = 255; }   // Mystic violet
            default -> { r = 255; g = 200; b = 65; }       // Golden amber
        }

        boolean active = be.isPowered();
        long gameTime = be.getLevel() != null ? be.getLevel().getGameTime() : 0L;
        float t = gameTime + partialTick;

        VertexConsumer vc = bufferSource.getBuffer(RenderType.debugQuads());

        poseStack.pushPose();
        poseStack.translate(0.5, 1.12, 0.5);
        if (active) {
            float spinSpeed = be.getWarmupRemainingTicks() == 0 ? 3.2f : 1.5f;
            poseStack.mulPose(Axis.YP.rotationDegrees(t * spinSpeed));
            poseStack.mulPose(Axis.XP.rotationDegrees(25.0f));
            drawCube(vc, poseStack.last().pose(), 0.08f, r, g, b, 235);

            // Two lightweight orbiting motes around the core
            poseStack.pushPose();
            poseStack.mulPose(Axis.XP.rotationDegrees(-25.0f));
            poseStack.mulPose(Axis.YP.rotationDegrees(t * 2.4f));
            drawCubeAt(vc, poseStack.last().pose(), 0.24f, 0.0f, 0.0f, 0.036f, Math.min(255, r + 40), Math.min(255, g + 40), Math.min(255, b + 40), 215);
            drawCubeAt(vc, poseStack.last().pose(), -0.24f, 0.0f, 0.0f, 0.036f, Math.min(255, r + 40), Math.min(255, g + 40), Math.min(255, b + 40), 215);
            poseStack.popPose();
        } else {
            // Still dim indicator when OFF (minimal GPU work)
            drawCube(vc, poseStack.last().pose(), 0.06f, 110, 115, 125, 160);
        }
        poseStack.popPose();

        // 2. Floating status text within 12 blocks
        if (distSq > TEXT_DIST_SQ) {
            return;
        }

        String status = active ? "§aON" : "§cOFF";
        String limitPart = be.getSpawnLimit() > 0
                ? " §7| §e" + be.getSpawnedThisCycle() + "/" + be.getSpawnLimit()
                : " §7| §b∞";
        String wavePart = be.isWaveMode() ? " §7| §dW" + Math.max(1, be.getCurrentWave()) : "";
        String line1 = status + limitPart + wavePart;

        String line2 = null;
        if (be.getAutoKillTicks() > 0) {
            int remTicks = Math.max(0, be.getAutoKillCountdownTicks() > 0 ? be.getAutoKillCountdownTicks() : be.getAutoKillTicks());
            int totalSec = remTicks / 20;
            int mins = totalSec / 60;
            int secs = totalSec % 60;
            line2 = String.format("§6Auto-Kill: %02d:%02d", mins, secs);
        }

        Font font = mc.font;
        poseStack.pushPose();
        poseStack.translate(0.5, 1.48, 0.5);
        poseStack.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
        float scale = 0.021f;
        poseStack.scale(scale, -scale, scale);
        Matrix4f matrix = poseStack.last().pose();

        int bg = 0x66000000;
        float x1 = -font.width(line1) / 2.0f;
        font.drawInBatch(line1, x1, 0, 0xFFFFFFFF, false, matrix, bufferSource, Font.DisplayMode.NORMAL, bg, packedLight);

        if (line2 != null) {
            float x2 = -font.width(line2) / 2.0f;
            font.drawInBatch(line2, x2, 10, 0xFFFFFFFF, false, matrix, bufferSource, Font.DisplayMode.NORMAL, bg, packedLight);
        }

        poseStack.popPose();
    }

    private static void drawCube(VertexConsumer vc, Matrix4f mat, float h, int r, int g, int b, int a) {
        drawCubeAt(vc, mat, 0f, 0f, 0f, h, r, g, b, a);
    }

    private static void drawCubeAt(VertexConsumer vc, Matrix4f mat, float cx, float cy, float cz, float h,
                                   int r, int g, int b, int a) {
        float x1 = cx - h, y1 = cy - h, z1 = cz - h;
        float x2 = cx + h, y2 = cy + h, z2 = cz + h;

        vc.addVertex(mat, x1, y2, z1).setColor(r, g, b, a);
        vc.addVertex(mat, x1, y2, z2).setColor(r, g, b, a);
        vc.addVertex(mat, x2, y2, z2).setColor(r, g, b, a);
        vc.addVertex(mat, x2, y2, z1).setColor(r, g, b, a);

        vc.addVertex(mat, x1, y1, z2).setColor(r, g, b, a);
        vc.addVertex(mat, x1, y1, z1).setColor(r, g, b, a);
        vc.addVertex(mat, x2, y1, z1).setColor(r, g, b, a);
        vc.addVertex(mat, x2, y1, z2).setColor(r, g, b, a);

        vc.addVertex(mat, x1, y1, z1).setColor(r, g, b, a);
        vc.addVertex(mat, x1, y2, z1).setColor(r, g, b, a);
        vc.addVertex(mat, x2, y2, z1).setColor(r, g, b, a);
        vc.addVertex(mat, x2, y1, z1).setColor(r, g, b, a);

        vc.addVertex(mat, x2, y1, z2).setColor(r, g, b, a);
        vc.addVertex(mat, x2, y2, z2).setColor(r, g, b, a);
        vc.addVertex(mat, x1, y2, z2).setColor(r, g, b, a);
        vc.addVertex(mat, x1, y1, z2).setColor(r, g, b, a);

        vc.addVertex(mat, x1, y1, z2).setColor(r, g, b, a);
        vc.addVertex(mat, x1, y2, z2).setColor(r, g, b, a);
        vc.addVertex(mat, x1, y2, z1).setColor(r, g, b, a);
        vc.addVertex(mat, x1, y1, z1).setColor(r, g, b, a);

        vc.addVertex(mat, x2, y1, z1).setColor(r, g, b, a);
        vc.addVertex(mat, x2, y2, z1).setColor(r, g, b, a);
        vc.addVertex(mat, x2, y2, z2).setColor(r, g, b, a);
        vc.addVertex(mat, x2, y1, z2).setColor(r, g, b, a);
    }
}
