package com.example.dimmobspawners.client.render;

import com.example.dimmobspawners.blockentity.XpTapBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import org.joml.Matrix4f;

/**
 * XP Tap renderer (NO distance culling — animates at any distance):
 * - 3D rotating brass valve wheel with center hub cap.
 * - Floating ON / OFF indicator directly above the tap.
 * - Pouring green XP stream + droplets ONLY when open AND connected to an XP tank (never pours Water/Lava).
 */
public class XpTapBlockEntityRenderer implements BlockEntityRenderer<XpTapBlockEntity> {
    public XpTapBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(XpTapBlockEntity be, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        VertexConsumer vc = bufferSource.getBuffer(RenderType.debugQuads());

        // 1. 3D rotating brass valve wheel + center hub on top of the pipe
        poseStack.pushPose();
        poseStack.translate(0.5, 0.78, 0.5);
        poseStack.mulPose(Axis.YP.rotationDegrees(be.getValveAngle()));
        Matrix4f wheelMat = poseStack.last().pose();

        drawBox(vc, wheelMat, -0.22f, 0.00f, -0.035f, 0.22f, 0.045f, 0.035f, 225, 180, 60, 255);
        drawBox(vc, wheelMat, -0.035f, 0.00f, -0.22f, 0.035f, 0.045f, 0.22f, 225, 180, 60, 255);
        drawBox(vc, wheelMat, -0.06f, 0.00f, -0.06f, 0.06f, 0.07f, 0.06f, 185, 140, 40, 255);
        poseStack.popPose();

        // 2. Pouring liquid XP stream + animated droplets ONLY for XP (never Water/Lava)
        if (be.isOpen() && be.isConnectedToXpTank()) {
            Matrix4f mat = poseStack.last().pose();
            float sMin = 0.445f, sMax = 0.555f;
            float yTop = 0.40f, yBot = -0.35f;
            drawBox(vc, mat, sMin, yBot, sMin, sMax, yTop, sMax, 70, 245, 95, 215);

            long gameTime = be.getLevel() != null ? be.getLevel().getGameTime() : 0L;
            float t = gameTime + partialTick;
            float span = yTop - yBot;
            for (int i = 0; i < 3; i++) {
                float p = (t * 0.11f + i * 0.33f) % 1.0f;
                float by = yTop - p * span;
                drawBox(vc, mat, 0.43f, Math.max(yBot, by - 0.055f), 0.43f,
                        0.57f, by, 0.57f, 170, 255, 165, 230);
            }
        }

        // 3. Floating ON / OFF label directly above the tap
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        String label = be.isOpen() ? "§aON" : "§cOFF";
        poseStack.pushPose();
        poseStack.translate(0.5, 1.08, 0.5);
        poseStack.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
        float scale = 0.02f;
        poseStack.scale(scale, -scale, scale);
        Matrix4f matrix = poseStack.last().pose();
        font.drawInBatch(label, -font.width(label) / 2.0f, 0, 0xFFFFFFFF, false, matrix, bufferSource,
                Font.DisplayMode.NORMAL, 0x66000000, packedLight);
        poseStack.popPose();
    }

    private static void drawBox(VertexConsumer vc, Matrix4f mat,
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
