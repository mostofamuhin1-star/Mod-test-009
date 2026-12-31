package com.example.dimmobspawners.client.render;

import com.example.dimmobspawners.blockentity.XpTankBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * Create-style multi-fluid tank renderer (NO distance culling — animates at any size/distance):
 * - Flat, calm liquid level colored by fluid: XP (green), Water (blue), Lava (orange).
 * - Automatic XP intake: continuous raindrops fall from top to surface while XP is actively increasing,
 *   scaling dynamically with incoming XP rate and stopping immediately when intake stops.
 * - Pipez / fluid pipe intake: pours from the exact connected pipe side and stops once submerged.
 */
public class XpTankBlockEntityRenderer implements BlockEntityRenderer<XpTankBlockEntity> {
    private static final double TEXT_DIST_SQ = 12.0 * 12.0;
    private static final float MIN = 0.14f;
    private static final float MAX = 0.86f;

    public XpTankBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(XpTankBlockEntity be, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        int kind = be.getNetworkFluidKind();
        float fill = be.getFillRatio();
        float top = MIN + (MAX - MIN) * fill;

        Matrix4f mat = poseStack.last().pose();
        VertexConsumer vc = bufferSource.getBuffer(RenderType.debugQuads());

        int r, g, b, a, topR, topG, topB, topA;
        switch (kind) {
            case XpTankBlockEntity.FLUID_WATER -> {
                r = 40; g = 125; b = 240; a = 195;
                topR = 95; topG = 175; topB = 255; topA = 215;
            }
            case XpTankBlockEntity.FLUID_LAVA -> {
                r = 240; g = 100; b = 20; a = 230;
                topR = 255; topG = 165; topB = 50; topA = 245;
            }
            default -> { // XP
                r = 52; g = 225; b = 88; a = 205;
                topR = 115; topG = 250; topB = 135; topA = 225;
            }
        }

        // 1. Completely flat, calm liquid surface showing exact fill level
        if (fill > 0.005f && kind != XpTankBlockEntity.FLUID_EMPTY) {
            vc.addVertex(mat, MIN, top, MIN).setColor(topR, topG, topB, topA);
            vc.addVertex(mat, MIN, top, MAX).setColor(topR, topG, topB, topA);
            vc.addVertex(mat, MAX, top, MAX).setColor(topR, topG, topB, topA);
            vc.addVertex(mat, MAX, top, MIN).setColor(topR, topG, topB, topA);

            vc.addVertex(mat, MIN, MIN, MIN).setColor(r, g, b, a);
            vc.addVertex(mat, MIN, top, MIN).setColor(r, g, b, a);
            vc.addVertex(mat, MAX, top, MIN).setColor(r, g, b, a);
            vc.addVertex(mat, MAX, MIN, MIN).setColor(r, g, b, a);

            vc.addVertex(mat, MAX, MIN, MAX).setColor(r, g, b, a);
            vc.addVertex(mat, MAX, top, MAX).setColor(r, g, b, a);
            vc.addVertex(mat, MIN, top, MAX).setColor(r, g, b, a);
            vc.addVertex(mat, MIN, MIN, MAX).setColor(r, g, b, a);

            vc.addVertex(mat, MIN, MIN, MAX).setColor(r, g, b, a);
            vc.addVertex(mat, MIN, top, MAX).setColor(r, g, b, a);
            vc.addVertex(mat, MIN, top, MIN).setColor(r, g, b, a);
            vc.addVertex(mat, MIN, MIN, MIN).setColor(r, g, b, a);

            vc.addVertex(mat, MAX, MIN, MIN).setColor(r, g, b, a);
            vc.addVertex(mat, MAX, top, MIN).setColor(r, g, b, a);
            vc.addVertex(mat, MAX, top, MAX).setColor(r, g, b, a);
            vc.addVertex(mat, MAX, MIN, MAX).setColor(r, g, b, a);
        }

        // 2 & 3. Fill animations run at ANY distance/block count (no distance cutoff)
        if (fill < 0.995f && be.getLevel() != null) {
            long gameTime = be.getLevel().getGameTime();
            float t = gameTime + partialTick;

            // Continuous auto-XP rain while XP is actively increasing; stops immediately when intake stops
            if (be.isAutoFillAnimating(gameTime) && (kind == XpTankBlockEntity.FLUID_XP || kind == XpTankBlockEntity.FLUID_EMPTY)) {
                int drops = Math.min(28, Math.max(6, 4 + be.getLastAutoFillRate() / 3));
                renderAutoRain(mat, vc, t, top, drops);
            }

            // Pipez / fluid pipe intake pouring stream from the connected side (stops when submerged)
            Direction pipeSide = be.getActivePipeFillSide(gameTime);
            if (pipeSide != null) {
                float inletY = getPipeInletY(pipeSide);
                if (top < inletY - 0.01f) {
                    renderPipePour(mat, vc, t, pipeSide, inletY, top, topR, topG, topB, 225);
                }
            }
        }

        // 4. Compact floating readout when player is close
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.distanceToSqr(Vec3.atCenterOf(be.getBlockPos())) <= TEXT_DIST_SQ) {
            String txt = switch (kind) {
                case XpTankBlockEntity.FLUID_WATER -> String.format("§9%,d §7/ §b%,d mB Water", be.getNetworkMb(), be.getNetworkCapacityMb());
                case XpTankBlockEntity.FLUID_LAVA -> String.format("§6%,d §7/ §e%,d mB Lava", be.getNetworkMb(), be.getNetworkCapacityMb());
                default -> String.format("§a%,d §7/ §e%,d XP", be.getNetworkXp(), be.getNetworkCapacity());
            };
            Font font = mc.font;
            poseStack.pushPose();
            poseStack.translate(0.5, 1.25, 0.5);
            poseStack.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
            float scale = 0.018f;
            poseStack.scale(scale, -scale, scale);
            Matrix4f matrix = poseStack.last().pose();
            font.drawInBatch(txt, -font.width(txt) / 2.0f, 0, 0xFFFFFFFF, false, matrix, bufferSource,
                    Font.DisplayMode.NORMAL, 0x55000000, packedLight);
            poseStack.popPose();
        }
    }

    private static float getPipeInletY(Direction side) {
        return switch (side) {
            case DOWN -> MIN + 0.02f;
            case UP -> MAX;
            default -> 0.50f;
        };
    }

    private void renderAutoRain(Matrix4f mat, VertexConsumer vc, float t, float surfaceY, int drops) {
        float span = Math.max(0.04f, MAX - surfaceY);
        for (int i = 0; i < drops; i++) {
            float seedX = ((i * 73 + 11) % 100) / 100.0f;
            float seedZ = ((i * 41 + 29) % 100) / 100.0f;
            float speed = 0.055f + (i % 4) * 0.013f;
            float phase = (t * speed + i * (1.0f / drops)) % 1.0f;

            float x = 0.19f + seedX * 0.62f;
            float z = 0.19f + seedZ * 0.62f;
            float dropTop = MAX - phase * span;
            float dropBot = Math.max(surfaceY, dropTop - 0.07f);

            if (dropTop > dropBot) {
                drawBox(mat, vc, x - 0.013f, dropBot, z - 0.013f, x + 0.013f, dropTop, z + 0.013f,
                        145, 255, 130, 235);
            }

            if (phase > 0.86f) {
                float sProg = (phase - 0.86f) / 0.14f;
                float rad = 0.02f + sProg * 0.055f;
                int sa = (int) ((1.0f - sProg) * 190);
                if (sa > 10) {
                    drawFlatQuad(mat, vc, x, surfaceY + 0.005f, z, rad, 195, 255, 185, sa);
                }
            }
        }
    }

    private void renderPipePour(Matrix4f mat, VertexConsumer vc, float t, Direction side, float inletY, float surfaceY,
                                int r, int g, int b, int a) {
        if (side == Direction.UP) {
            drawBox(mat, vc, 0.445f, surfaceY, 0.445f, 0.555f, MAX, 0.555f, r, g, b, a);
            float rip = (t * 0.055f) % 1.0f;
            drawFlatQuad(mat, vc, 0.50f, surfaceY + 0.006f, 0.50f, 0.05f + rip * 0.11f, r, g, b, (int) ((1.0f - rip) * 190));
            return;
        }

        float streamHalf = 0.042f;
        float cx = 0.50f;
        float cz = 0.50f;
        float dropX = cx;
        float dropZ = cz;
        float horizTop = inletY + 0.028f;
        float horizBot = inletY - 0.028f;

        switch (side) {
            case NORTH -> {
                dropZ = MIN + 0.18f;
                drawBox(mat, vc, cx - streamHalf, horizBot, MIN, cx + streamHalf, horizTop, dropZ + streamHalf, r, g, b, a);
            }
            case SOUTH -> {
                dropZ = MAX - 0.18f;
                drawBox(mat, vc, cx - streamHalf, horizBot, dropZ - streamHalf, cx + streamHalf, horizTop, MAX, r, g, b, a);
            }
            case WEST -> {
                dropX = MIN + 0.18f;
                drawBox(mat, vc, MIN, horizBot, cz - streamHalf, dropX + streamHalf, horizTop, cz + streamHalf, r, g, b, a);
            }
            case EAST -> {
                dropX = MAX - 0.18f;
                drawBox(mat, vc, dropX - streamHalf, horizBot, cz - streamHalf, MAX, horizTop, cz + streamHalf, r, g, b, a);
            }
            default -> {
                return;
            }
        }

        drawBox(mat, vc, dropX - streamHalf, surfaceY, dropZ - streamHalf,
                dropX + streamHalf, horizBot + 0.01f, dropZ + streamHalf, r, g, b, a);

        for (int i = 0; i < 3; i++) {
            float p = (t * 0.09f + i * 0.33f) % 1.0f;
            float by = horizBot - p * Math.max(0.02f, horizBot - surfaceY);
            drawBox(mat, vc, dropX - 0.056f, Math.max(surfaceY, by - 0.024f), dropZ - 0.056f,
                    dropX + 0.056f, by, dropZ + 0.056f, Math.min(255, r + 40), Math.min(255, g + 40), Math.min(255, b + 40), 210);
        }

        float rip = (t * 0.06f) % 1.0f;
        int ra = (int) ((1.0f - rip) * 195);
        if (ra > 10) {
            drawFlatQuad(mat, vc, dropX, surfaceY + 0.006f, dropZ, 0.045f + rip * 0.115f, r, g, b, ra);
        }
    }

    private static void drawFlatQuad(Matrix4f mat, VertexConsumer vc, float cx, float y, float cz,
                                     float r, int cr, int cg, int cb, int ca) {
        vc.addVertex(mat, cx - r, y, cz - r).setColor(cr, cg, cb, ca);
        vc.addVertex(mat, cx - r, y, cz + r).setColor(cr, cg, cb, ca);
        vc.addVertex(mat, cx + r, y, cz + r).setColor(cr, cg, cb, ca);
        vc.addVertex(mat, cx + r, y, cz - r).setColor(cr, cg, cb, ca);
    }

    private static void drawBox(Matrix4f mat, VertexConsumer vc,
                                float x1, float y1, float z1, float x2, float y2, float z2,
                                int r, int g, int b, int a) {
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
