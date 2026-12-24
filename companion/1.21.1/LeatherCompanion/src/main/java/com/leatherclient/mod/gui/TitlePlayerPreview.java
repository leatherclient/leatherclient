package com.leatherclient.mod.gui;

import com.leatherclient.mod.api.LeatherApi;
import com.leatherclient.mod.config.LeatherConfig;
import com.leatherclient.mod.network.LeatherNetworkClient;
import com.leatherclient.mod.util.NanoVgRenderer;
import com.leatherclient.mod.util.UiRender;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

// Draggable 3D-style player preview for the left side of the custom title screen. The model is
// rendered in pure Java as projected, textured voxel quads through NanoVG (no world/entity
// instance needed, so it works on the title screen and identically across MC versions).
// It shows the player's skin, equipped back-paper (cape) and nametag with the equipped badge.
final public class TitlePlayerPreview {

    private TitlePlayerPreview() {}

    private static final float MODEL_SCALE = 4.3f; // replaced by scale(vh) below
    private static final float Y_CENTER = 16f; // model units, halfway up the 32-unit player

    private static float yaw = -0.42f;
    private static float pitch = 0.08f;
    private static boolean dragging = false;
    private static boolean mouseWasDown = false;
    private static float lastMouseX, lastMouseY;

    // ---------- Layout ----------

    static float centerX(float vw) {
        float leftArea = vw / 2f - 107f; // left edge of the centered button column
        return Math.max(132f, Math.min(280f, leftArea * 0.5f));
    }

    static float feetY(float vh) {
        // Center the model + button block vertically for the current skin scale.
        float s = scale(vh);
        return (vh + 32f * s - 40f) / 2f;
    }

    static float scale(float vh) {
        float base = Math.max(5.5f, (vh - 104f) / 32f);
        return base * (LeatherConfig.getTitleSkinScale() / 100f);
    }

    private static boolean contains(float mx, float my, float vw, float vh) {
        float cx = centerX(vw) + LeatherConfig.getTitleOffsetDx("skinModel");
        float feet = feetY(vh) + LeatherConfig.getTitleOffsetDy("skinModel");
        float s = scale(vh);
        float top = feet - 32f * s - 10f;
        float halfW = 8.4f * s;
        return mx >= cx - halfW && mx <= cx + halfW && my >= top && my <= feet + 14f;
    }

    static int[] modelBaseRect(float vw, float vh) {
        float cx = centerX(vw), feet = feetY(vh), s = scale(vh);
        int w = Math.max(24, Math.round(16.8f * s)), h = Math.max(40, Math.round(32f * s + 24f));
        return new int[]{Math.round(cx - w / 2f), Math.round(feet - 32f * s - 10f), w, h};
    }

    static int[] modelRect(float vw, float vh) {
        int[] b = modelBaseRect(vw, vh);
        return new int[]{b[0] + LeatherConfig.getTitleOffsetDx("skinModel"),
                b[1] + LeatherConfig.getTitleOffsetDy("skinModel"), b[2], b[3]};
    }

    static void resetInput() {
        dragging = false;
        mouseWasDown = com.leatherclient.bridge.InputCompat.isMouseDown(0);
    }

    // Returns true when the model/drag consumed the pointer (so the caller skips click actions).
    static boolean onInput(float mx, float my, float vw, float vh, boolean down) {
        boolean consumed = false;
        if (down && !mouseWasDown && contains(mx, my, vw, vh)) {
            dragging = true;
            lastMouseX = mx;
            lastMouseY = my;
            consumed = true;
        }
        if (!down) {
            dragging = false;
        } else if (dragging) {
            float dx = mx - lastMouseX, dy = my - lastMouseY;
            if (dx != 0f || dy != 0f) {
                yaw += dx * 0.011f;
                pitch = Math.max(-0.45f, Math.min(0.5f, pitch + dy * 0.008f));
                lastMouseX = mx;
                lastMouseY = my;
            }
            consumed = true;
        }
        mouseWasDown = down;
        return consumed;
    }

    // ---------- Rendering ----------

    static void render(float vw, float vh, String user) {
        if (!dragging && LeatherConfig.isTitleSpin()) yaw += Anim.dt() * 0.12f;

        LeatherNetworkClient net = LeatherNetworkClient.getInstance();
        Object profile = net != null ? net.getProfile() : null;
        String backPaper = strField(profile, "equippedBackPaper");

        float cx = centerX(vw) + LeatherConfig.getTitleOffsetDx("skinModel");
        float feet = feetY(vh) + LeatherConfig.getTitleOffsetDy("skinModel");
        float s = scale(vh);
        Pixels skin = loadSkin(user);
        Pixels cape = (backPaper != null && !backPaper.isEmpty() && !"none".equalsIgnoreCase(backPaper))
                ? loadCape(backPaper) : null;
        int capeImg = cape != null ? capeImageId(backPaper, cape) : -1;

        // Soft ground shadow.
        UiRender.roundedRect(Math.round(cx - 6.2f * s), Math.round(feet - 4f), Math.round(12.4f * s), Math.round(Math.max(10f, 1.2f * s)), Math.max(5f, 0.6f * s), 0x42000000);

        if (skin == null) {
            // Placeholder silhouette while the skin downloads.
            UiRender.roundedRect(Math.round(cx - 8f * s), Math.round(feet - 32f * s), Math.round(16f * s), Math.round(8f * s), 6f, 0x26FFFFFF);
            UiRender.roundedRect(Math.round(cx - 5f * s), Math.round(feet - 24f * s), Math.round(10f * s), Math.round(24f * s), 6f, 0x1CFFFFFF);
        } else {
            drawModel(cx, feet, s, skin, capeImg);
        }
    }

    private static void drawModel(float cx, float feet, float s, Pixels skin, int capeImg) {
        float cosY = (float) Math.cos(yaw), sinY = (float) Math.sin(yaw);
        float cosP = (float) Math.cos(pitch), sinP = (float) Math.sin(pitch);

        List<RenderFace> all = new ArrayList<>();
        boolean slim = isSlim(skin);
        float rax = slim ? -7f : -8f; // slim arm model is 3px wide instead of 4px
        float lax = slim ? 7f : 8f;
        int armW = slim ? 3 : 4;

        // Base limbs / body / head (64x64 skin UV layout).
        addBox(all, skin, -4, 0, 0, 12, -2, 2, 0, 16, 4, 12, 4, 0f);     // right leg
        addBox(all, skin, 0, 4, 0, 12, -2, 2, 16, 48, 4, 12, 4, 0f);      // left leg
        addBox(all, skin, -4, 4, 12, 24, -2, 2, 16, 16, 8, 12, 4, 0f);    // body
        addBox(all, skin, rax, -4, 12, 24, -2, 2, 40, 16, armW, 12, 4, 0f); // right arm
        addBox(all, skin, 4, lax, 12, 24, -2, 2, 32, 48, armW, 12, 4, 0f);  // left arm
        addBox(all, skin, -4, 4, 24, 32, -4, 4, 0, 0, 8, 8, 8, 0f);       // head

        // Overlay layer (hat, jacket, sleeves, pants).
        addBox(all, skin, -4, 4, 24, 32, -4, 4, 32, 0, 8, 8, 8, 0.5f);    // hat
        addBox(all, skin, -4, 4, 12, 24, -2, 2, 16, 32, 8, 12, 4, 0.25f);  // jacket
        addBox(all, skin, rax, -4, 12, 24, -2, 2, 40, 32, armW, 12, 4, 0.25f); // right sleeve
        addBox(all, skin, 4, lax, 12, 24, -2, 2, 48, 48, armW, 12, 4, 0.25f);  // left sleeve
        addBox(all, skin, -4, 0, 0, 12, -2, 2, 0, 32, 4, 12, 4, 0.25f);    // right pants
        addBox(all, skin, 0, 4, 0, 12, -2, 2, 0, 48, 4, 12, 4, 0.25f);     // left pants

        if (capeImg > 0) addCapeFaces(all, capeImg);

        List<RenderFace> visible = new ArrayList<>();
        for (RenderFace f : all) {
            float nz = normalDepth(f.normal, cosY, sinY, cosP, sinP);
            if (nz <= 0.02f) continue;
            float cx3 = (f.p00[0] + f.p10[0] + f.p01[0] + (f.p10[0] + f.p01[0] - f.p00[0])) * 0.25f;
            float cy3 = (f.p00[1] + f.p10[1] + f.p01[1] + (f.p10[1] + f.p01[1] - f.p00[1])) * 0.25f;
            float cz3 = (f.p00[2] + f.p10[2] + f.p01[2] + (f.p10[2] + f.p01[2] - f.p00[2])) * 0.25f;
            f.depth = pointDepth(cx3, cy3, cz3, cosY, sinY, cosP, sinP);
            visible.add(f);
        }
        visible.sort((a, b) -> a.order != b.order ? Integer.compare(a.order, b.order) : Float.compare(a.depth, b.depth));

        NanoVgRenderer.shapeAntiAlias(false);
        try {
            for (RenderFace f : visible) {
                if (f.imageId > 0) drawImageFace(f, cx, feet, s, cosY, sinY, cosP, sinP);
                else drawFace(f, cx, feet, s, cosY, sinY, cosP, sinP);
            }
        } finally {
            NanoVgRenderer.shapeAntiAlias(true);
        }
    }

    private static final class RenderFace {
        final Pixels tex;
        final int u, v, pw, ph;
        final float[] p00, p10, p01, normal;
        final float tint;
        final int imageId;
        final float imgX0, imgY0, imgX1, imgY1, imgW, imgH, alpha;
        float depth;
        int order = 1; // 0 = inner cape (behind body), 1 = normal depth sort, 2 = outer cape (in front from behind)

        RenderFace(Pixels tex, int u, int v, int pw, int ph,
                   float[] p00, float[] p10, float[] p01, float[] normal, float tint) {
            this.tex = tex; this.u = u; this.v = v; this.pw = pw; this.ph = ph;
            this.p00 = p00; this.p10 = p10; this.p01 = p01; this.normal = normal; this.tint = tint;
            this.imageId = -1; this.imgX0 = 0; this.imgY0 = 0; this.imgX1 = 0; this.imgY1 = 0;
            this.imgW = 0; this.imgH = 0; this.alpha = 1f;
        }

        RenderFace(int imageId, float imgW, float imgH, float imgX0, float imgY0, float imgX1, float imgY1,
                   float[] p00, float[] p10, float[] p01, float[] normal, float alpha) {
            this.tex = null; this.u = 0; this.v = 0; this.pw = 0; this.ph = 0;
            this.p00 = p00; this.p10 = p10; this.p01 = p01; this.normal = normal; this.tint = 1f;
            this.imageId = imageId; this.imgW = imgW; this.imgH = imgH;
            this.imgX0 = imgX0; this.imgY0 = imgY0; this.imgX1 = imgX1; this.imgY1 = imgY1;
            this.alpha = alpha;
        }
    }

    private static final float[] N_FRONT = {0, 0, 1}, N_BACK = {0, 0, -1}, N_RIGHT = {-1, 0, 0},
            N_LEFT = {1, 0, 0}, N_TOP = {0, 1, 0}, N_BOTTOM = {0, -1, 0};

    private static float[] p(float x, float y, float z) {
        return new float[]{x, y, z};
    }

    private static void addBox(List<RenderFace> out, Pixels tex,
                               float x0, float x1, float y0, float y1, float z0, float z1,
                               int tx, int ty, int w, int h, int d, float dil) {
        x0 -= dil; x1 += dil; y0 -= dil; y1 += dil; z0 -= dil; z1 += dil;
        // front (+Z)
        out.add(new RenderFace(tex, tx + d, ty + d, w, h,
                p(x0, y1, z1), p(x1, y1, z1), p(x0, y0, z1), N_FRONT, 1f));
        // back (-Z)
        out.add(new RenderFace(tex, tx + d + w + d, ty + d, w, h,
                p(x1, y1, z0), p(x0, y1, z0), p(x1, y0, z0), N_BACK, 1f));
        // right (-X)
        out.add(new RenderFace(tex, tx, ty + d, d, h,
                p(x0, y1, z1), p(x0, y1, z0), p(x0, y0, z1), N_RIGHT, 1f));
        // left (+X)
        out.add(new RenderFace(tex, tx + d + w, ty + d, d, h,
                p(x1, y1, z0), p(x1, y1, z1), p(x1, y0, z0), N_LEFT, 1f));
        // top (+Y)
        out.add(new RenderFace(tex, tx + d, ty, w, d,
                p(x0, y1, z0), p(x1, y1, z0), p(x0, y1, z1), N_TOP, 1f));
        // bottom (-Y)
        out.add(new RenderFace(tex, tx + d + w, ty, w, d,
                p(x0, y0, z1), p(x1, y0, z1), p(x0, y0, z0), N_BOTTOM, 1f));
    }

    private static float[] faceNormal(float[] p00, float[] p10, float[] p01) {
        float ax = p01[0] - p00[0], ay = p01[1] - p00[1], az = p01[2] - p00[2];
        float bx = p10[0] - p00[0], by = p10[1] - p00[1], bz = p10[2] - p00[2];
        float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len < 1e-5f) return new float[]{0, 0, 1};
        return new float[]{nx / len, ny / len, nz / len};
    }

    // Rigid 1-unit-thick cape slab hinged at the shoulders and tilted back at a fixed angle
    // (no bending, segments, physics or collision) - like the vanilla cloak cuboid.
    private static void addCapeFaces(List<RenderFace> out, int imageId) {
        final float imgW = 160f, imgH = 256f;
        final float halfW = 5f, len = 16f, angle = 0.10f, thick = 0.55f;
        float ca = (float) Math.cos(angle), sa = (float) Math.sin(angle);
        // Local axes: X = width, D = down the cape, T = thickness from outer (back) face to inner face.
        float[] D = {0f, -ca, -sa};
        float[] T = {0f, -sa * thick, ca * thick};
        // Outer top centre; inner face sits just behind the body's back plane (z=-2) and stays clear of it.
        float[] O = {0f, 24f, -2.55f - ca * thick};

        // Outer face (viewed from behind: texture left-to-right is +X -> -X)
        float[] oTL = {halfW, O[1], O[2]}, oTR = {-halfW, O[1], O[2]};
        float[] oBL = add(oTL, mul(D, len)), oBR = add(oTR, mul(D, len));
        RenderFace outerFace = new RenderFace(imageId, imgW, imgH, 0f, 0f, imgW, imgH,
                oTL, oTR, oBL, faceNormal(oTL, oTR, oBL), 1f);
        outerFace.order = 2;
        out.add(outerFace);

        // Inner face (viewed from the front: texture left-to-right is -X -> +X)
        float[] iTL = add(oTR, T), iTR = add(oTL, T);
        float[] iBL = add(iTL, mul(D, len)), iBR = add(iTR, mul(D, len));
        RenderFace innerFace = new RenderFace(imageId, imgW, imgH, 0f, 0f, imgW, imgH,
                iTL, iTR, iBL, faceNormal(iTL, iTR, iBL), 1f);
        innerFace.order = 0;
        out.add(innerFace);

        // Thickness edges, textured with a thin strip from the nearest edge of the art.
        float strip = 2f;
        // +X side edge (outer art left column)
        float[] p00 = iTR, p10 = oTL, p01 = iBR;
        out.add(new RenderFace(imageId, imgW, imgH, 0f, 0f, strip, imgH,
                p00, p10, p01, faceNormal(p00, p10, p01), 1f));
        // -X side edge (outer art right column)
        float[] q00 = oTR, q10 = add(oTR, T), q01 = add(oBR, new float[]{0, 0, 0});
        out.add(new RenderFace(imageId, imgW, imgH, imgW - strip, 0f, imgW, imgH,
                q00, q10, q01, faceNormal(q00, q10, q01), 1f));
        // top edge (outer art top row)
        float[] t00 = new float[]{-halfW, O[1], O[2]}, t10 = new float[]{halfW, O[1], O[2]};
        float[] t01 = add(t00, T);
        out.add(new RenderFace(imageId, imgW, imgH, 0f, 0f, imgW, strip,
                t00, t10, t01, faceNormal(t00, t10, t01), 1f));
        // bottom edge (outer art bottom row)
        float[] b00 = new float[]{halfW, oBL[1], oBL[2]}, b10 = new float[]{-halfW, oBR[1], oBR[2]};
        float[] b01 = add(b00, T);
        out.add(new RenderFace(imageId, imgW, imgH, 0f, imgH - strip, imgW, imgH,
                b00, b10, b01, faceNormal(b00, b10, b01), 1f));
    }

    private static float[] add(float[] a, float[] b) {
        return new float[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]};
    }

    private static float[] mul(float[] a, float k) {
        return new float[]{a[0] * k, a[1] * k, a[2] * k};
    }

    private static float screenX(float x, float z, float cx, float s, float cosY, float sinY) {
        return cx + rotateWorldX(x, z, cosY, sinY) * s;
    }

    private static float screenY(float x, float y, float z, float feet, float s, float cosY, float sinY, float cosP, float sinP) {
        float z1 = rotateWorldZ(x, z, cosY, sinY);
        return feet - Y_CENTER * s - projectedY(y, z1, cosP, sinP) * s;
    }

    private static void drawImageFace(RenderFace f, float cx, float feet, float s,
                                      float cosY, float sinY, float cosP, float sinP) {
        float[] a = f.p00, b = f.p10, c = f.p01;
        float x00 = screenX(a[0], a[2], cx, s, cosY, sinY);
        float y00 = screenY(a[0], a[1], a[2], feet, s, cosY, sinY, cosP, sinP);
        float x10 = screenX(b[0], b[2], cx, s, cosY, sinY);
        float y10 = screenY(b[0], b[1], b[2], feet, s, cosY, sinY, cosP, sinP);
        float x01 = screenX(c[0], c[2], cx, s, cosY, sinY);
        float y01 = screenY(c[0], c[1], c[2], feet, s, cosY, sinY, cosP, sinP);
        float x11 = x10 + x01 - x00, y11 = y10 + y01 - y00;
        NanoVgRenderer.imageQuad(f.imageId, x00, y00, x10, y10, x11, y11, x01, y01,
                f.imgX0, f.imgY0, f.imgX1, f.imgY1, f.imgW, f.imgH, f.alpha);
    }

    // Slim (Alex) skins leave the last columns of the 16x16 arm blocks transparent.
    private static boolean isSlim(Pixels skin) {
        for (int y = 16; y < 20; y++) {
            for (int x = 50; x < 52; x++) {
                if ((skin.argb(x, y) >>> 24) != 0) return false;
            }
        }
        return true;
    }

    // ---------- Projection ----------

    private static float rotateWorldX(float x, float z, float cosY, float sinY) {
        return x * cosY + z * sinY;
    }

    private static float rotateWorldZ(float x, float z, float cosY, float sinY) {
        return -x * sinY + z * cosY;
    }

    private static float projectedY(float y, float z1, float cosP, float sinP) {
        return (y - Y_CENTER) * cosP - z1 * sinP;
    }

    private static float pointDepth(float x, float y, float z, float cosY, float sinY, float cosP, float sinP) {
        float z1 = rotateWorldZ(x, z, cosY, sinY);
        return (y - Y_CENTER) * sinP + z1 * cosP;
    }

    private static float normalDepth(float[] n, float cosY, float sinY, float cosP, float sinP) {
        float x1 = n[0] * cosY + n[2] * sinY;
        float z1 = -n[0] * sinY + n[2] * cosY;
        return n[1] * sinP + z1 * cosP;
    }

    private static void drawFace(RenderFace f, float cx, float feetY, float s,
                                 float cosY, float sinY, float cosP, float sinP) {
        int pw = f.pw, ph = f.ph;
        float[][] gx = new float[pw + 1][ph + 1];
        float[][] gy = new float[pw + 1][ph + 1];
        for (int j = 0; j <= ph; j++) {
            float v = j / (float) ph;
            for (int i = 0; i <= pw; i++) {
                float u = i / (float) pw;
                float x = f.p00[0] + (f.p10[0] - f.p00[0]) * u + (f.p01[0] - f.p00[0]) * v;
                float y = f.p00[1] + (f.p10[1] - f.p00[1]) * u + (f.p01[1] - f.p00[1]) * v;
                float z = f.p00[2] + (f.p10[2] - f.p00[2]) * u + (f.p01[2] - f.p00[2]) * v;
                float x1 = rotateWorldX(x, z, cosY, sinY);
                float z1 = rotateWorldZ(x, z, cosY, sinY);
                float y1 = projectedY(y, z1, cosP, sinP);
                gx[i][j] = cx + x1 * s;
                gy[i][j] = feetY - Y_CENTER * s - y1 * s;
            }
        }
        int count = pw * ph;
        int[] colors = new int[count];
        boolean allOpaque = true;
        long sumR = 0, sumG = 0, sumB = 0;
        for (int j = 0; j < ph; j++) {
            for (int i = 0; i < pw; i++) {
                int color = f.tex.argb(f.u + i, f.v + j);
                int a = color >>> 24;
                if (a != 255) allOpaque = false;
                int r = ((color >> 16) & 0xFF), g = ((color >> 8) & 0xFF), b = (color & 0xFF);
                if (f.tint < 0.999f) {
                    r = Math.round(r * f.tint); g = Math.round(g * f.tint); b = Math.round(b * f.tint);
                    color = (a << 24) | (r << 16) | (g << 8) | b;
                }
                colors[j * pw + i] = color;
                if (a == 255) { sumR += r; sumG += g; sumB += b; }
            }
        }
        // Solid base quad beneath fully opaque faces: any anti-aliased seam between texel
        // quads shows this colour instead of the dark background (which caused grid lines).
        if (allOpaque && count > 0) {
            int baseColor = 0xFF000000 | ((int) (sumR / count) << 16) | ((int) (sumG / count) << 8) | (int) (sumB / count);
            drawQuad(gx[0][0], gy[0][0], gx[pw][0], gy[pw][0], gx[pw][ph], gy[pw][ph], gx[0][ph], gy[0][ph], baseColor);
        }
        for (int j = 0; j < ph; j++) {
            for (int i = 0; i < pw; i++) {
                int color = colors[j * pw + i];
                if ((color >>> 24) == 0) continue;
                drawQuad(gx[i][j], gy[i][j], gx[i + 1][j], gy[i + 1][j],
                        gx[i + 1][j + 1], gy[i + 1][j + 1], gx[i][j + 1], gy[i][j + 1], color);
            }
        }
    }

    private static void drawQuad(float x0, float y0, float x1, float y1,
                                 float x2, float y2, float x3, float y3, int argb) {
        // Shape AA is disabled while the model draws, so adjacent texel quads tile exactly
        // with no anti-aliased fringe (which was showing as dark grid seams).
        if (!NanoVgRenderer.pathBegin()) return;
        NanoVgRenderer.moveTo(x0, y0);
        NanoVgRenderer.lineTo(x1, y1);
        NanoVgRenderer.lineTo(x2, y2);
        NanoVgRenderer.lineTo(x3, y3);
        NanoVgRenderer.closePath();
        NanoVgRenderer.fillPath(argb);
    }

    // ---------- Nametag ----------

    private static void drawNametag(float cx, float headTopY, String user,
                                    LeatherNetworkClient net, Object profile, String badgeId) {
        String name = user == null || user.isEmpty() ? "Player" : user;
        int badgeImg = -1;
        if (badgeId != null && !badgeId.isEmpty() && !"none".equalsIgnoreCase(badgeId)) {
            String[] art = resolveBadge(net, profile, badgeId);
            if (art != null) {
                final String base = LeatherApi.assetBase();
                final String fill = base + art[0], outline = base + art[1], color = art[2];
                badgeImg = UiRender.asyncImage("leatherbadge:" + badgeId + ":" + color,
                        () -> composeBadge(fill, outline, color));
            }
        }
        float fs = 11f;
        float nameW = UiRender.width(name, fs);
        float badgeSize = 14f, gap = badgeImg >= 0 ? 5f : 0f;
        float padX = 8f, h = 22f;
        float bgW = padX * 2f + (badgeImg >= 0 ? badgeSize + gap : 0f) + nameW;
        float x = cx - bgW / 2f;
        float y = headTopY - 30f;
        UiRender.roundedRect(Math.round(x), Math.round(y), Math.round(bgW), Math.round(h), 5f, 0xA6000000);
        float curX = x + padX;
        if (badgeImg >= 0) {
            UiRender.image(badgeImg, Math.round(curX), Math.round(y + (h - badgeSize) / 2f),
                    Math.round(badgeSize), Math.round(badgeSize), 0f, 1f);
            curX += badgeSize + gap;
        }
        UiRender.text(name, Math.round(curX), Math.round(y + (h - fs) / 2f - 0.5f), 0xFFFFFFFF, fs);
    }

    private static String[] resolveBadge(LeatherNetworkClient net, Object profile, String badgeId) {
        String color = strField(profile, "badgeColor");
        String fill = null, outline = null;
        if (net != null) {
            try {
                for (Object b : net.getBadgeCatalog()) {
                    if (badgeId.equals(strField(b, "id"))) {
                        fill = strField(b, "fillUrl");
                        outline = strField(b, "outlineUrl");
                        String c = strField(b, "color");
                        if (c != null) color = c;
                        break;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (color == null || color.isEmpty()) color = "#9A9AA0";
        if (fill == null || fill.isEmpty()) fill = "/assets/badges/fill.png";
        if (outline == null || outline.isEmpty()) outline = "/assets/badges/outline.png";
        return new String[]{fill, outline, color};
    }

    private static String strField(Object obj, String name) {
        if (obj == null) return null;
        try {
            java.lang.reflect.Field f = obj.getClass().getField(name);
            Object v = f.get(obj);
            return v == null ? null : v.toString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ---------- Asset loading ----------

    private static final class Pixels {
        final int w, h;
        final int[] px;

        Pixels(int w, int h, int[] px) {
            this.w = w; this.h = h; this.px = px;
        }

        int argb(int x, int y) {
            if (x < 0 || y < 0 || x >= w || y >= h) return 0;
            return px[y * w + x];
        }
    }

    private static final Map<String, Pixels> SKINS = new ConcurrentHashMap<>();
    private static final Set<String> SKINS_LOADING = ConcurrentHashMap.newKeySet();
    private static final Map<String, Long> SKINS_RETRY = new ConcurrentHashMap<>();
    private static final Map<String, Pixels> CAPES = new ConcurrentHashMap<>();
    private static final Map<String, Integer> CAPE_IMAGES = new ConcurrentHashMap<>();
    private static final Set<String> CAPES_LOADING = ConcurrentHashMap.newKeySet();
    private static final Map<String, Long> CAPES_RETRY = new ConcurrentHashMap<>();

    private static Pixels loadSkin(String user) {
        if (user == null || user.isEmpty()) return null;
        String key = user.toLowerCase(Locale.ROOT);
        Pixels p = SKINS.get(key);
        if (p != null) return p;
        Long retry = SKINS_RETRY.get(key);
        if (retry != null && System.currentTimeMillis() < retry) return null;
        if (SKINS_LOADING.add(key)) {
            Thread t = new Thread(() -> {
                try {
                    byte[] bytes = com.leatherclient.mod.network.SkinManager.fetchCustomSkinPng(user);
                    if (bytes == null) bytes = com.leatherclient.mod.network.SkinManager.fetchMojangSkinPng(user);
                    if (bytes == null) {
                        bytes = download("https://minotar.net/skin/" + URLEncoder.encode(user, "UTF-8"));
                    }
                    BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
                    if (img == null) throw new java.io.IOException("bad skin image");
                    SKINS.put(key, normalizeSkin(img));
                    SKINS_RETRY.remove(key);
                } catch (Throwable ignored) {
                    SKINS_RETRY.put(key, System.currentTimeMillis() + 30_000L);
                } finally {
                    SKINS_LOADING.remove(key);
                }
            }, "Leather-TitleSkin-" + key);
            t.setDaemon(true);
            t.start();
        }
        return null;
    }

    public static void invalidateSkin(String user) {
        if (user == null || user.isEmpty()) return;
        String key = user.toLowerCase(Locale.ROOT);
        SKINS.remove(key);
        SKINS_RETRY.remove(key);
    }

    private static Pixels loadCape(String id) {
        String key = id.toLowerCase(Locale.ROOT);
        Pixels p = CAPES.get(key);
        if (p != null) return p;
        Long retry = CAPES_RETRY.get(key);
        if (retry != null && System.currentTimeMillis() < retry) return null;
        if (CAPES_LOADING.add(key)) {
            Thread t = new Thread(() -> {
                try {
                    String url = LeatherApi.assetBase() + "/assets/back-papers/" + URLEncoder.encode(id, "UTF-8") + ".png";
                    byte[] bytes = download(url);
                    BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
                    if (img == null) throw new java.io.IOException("bad cape image");
                    CAPES.put(key, cropCape(img));
                    CAPES_RETRY.remove(key);
                } catch (Throwable ignored) {
                    CAPES_RETRY.put(key, System.currentTimeMillis() + 30_000L);
                } finally {
                    CAPES_LOADING.remove(key);
                }
            }, "Leather-TitleCape-" + key);
            t.setDaemon(true);
            t.start();
        }
        return null;
    }

    private static int capeImageId(String id, Pixels cape) {
        String key = id.toLowerCase(Locale.ROOT);
        Integer existing = CAPE_IMAGES.get(key);
        if (existing != null) return existing;
        java.nio.ByteBuffer rgba = java.nio.ByteBuffer.allocateDirect(cape.w * cape.h * 4);
        for (int argb : cape.px) {
            rgba.put((byte) ((argb >>> 16) & 0xFF));
            rgba.put((byte) ((argb >>> 8) & 0xFF));
            rgba.put((byte) (argb & 0xFF));
            rgba.put((byte) ((argb >>> 24) & 0xFF));
        }
        rgba.flip();
        int img = NanoVgRenderer.uploadImageRGBA(cape.w, cape.h, rgba);
        if (img > 0) CAPE_IMAGES.put(key, img);
        return img;
    }

    private static Pixels normalizeSkin(BufferedImage img) {
        int[] out = new int[64 * 64];
        int iw = img.getWidth(), ih = img.getHeight();
        if (iw <= 0 || ih <= 0) return new Pixels(64, 64, out);
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                int sx = Math.min(iw - 1, x * iw / 64);
                int sy = Math.min(ih - 1, y * ih / 64);
                out[y * 64 + x] = img.getRGB(sx, sy);
            }
        }
        return new Pixels(64, 64, out);
    }

    // Center-crop to the 10:16 back-paper aspect and scale to 10x16 texels.
    private static Pixels cropCape(BufferedImage img) {
        int sw = img.getWidth(), sh = img.getHeight();
        int dw = 160, dh = 256;
        int cw = sw, ch = sh;
        if ((long) sw * dh > (long) dw * sh) cw = Math.max(1, (int) Math.round((double) sh * dw / dh));
        else ch = Math.max(1, (int) Math.round((double) sw * dh / dw));
        int sx = (sw - cw) / 2, sy = (sh - ch) / 2;
        BufferedImage out = new BufferedImage(dw, dh, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(img, 0, 0, dw, dh, sx, sy, sx + cw, sy + ch, null);
        g.dispose();
        int[] px = out.getRGB(0, 0, dw, dh, null, 0, dw);
        return new Pixels(dw, dh, px);
    }


    private static byte[] composeBadge(String fillUrl, String outlineUrl, String colorHex) {
        try {
            BufferedImage fillImg = ImageIO.read(new ByteArrayInputStream(download(fillUrl)));
            BufferedImage outlineImg = ImageIO.read(new ByteArrayInputStream(download(outlineUrl)));
            if (fillImg == null || outlineImg == null) return null;
            int w = fillImg.getWidth(), h = fillImg.getHeight();
            int rgb = parseRgb(colorHex);
            int tintR = (rgb >> 16) & 0xFF, tintG = (rgb >> 8) & 0xFF, tintB = rgb & 0xFF;
            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int f = fillImg.getRGB(x, y);
                    int o = x < outlineImg.getWidth() && y < outlineImg.getHeight() ? outlineImg.getRGB(x, y) : 0;
                    float fa = ((f >>> 24) & 0xFF) / 255f;
                    float oa = ((o >>> 24) & 0xFF) / 255f;
                    float a = oa + fa * (1f - oa);
                    if (a <= 0f) continue;
                    int r = badgeChannel(fa, oa, a, tintR, (o >> 16) & 0xFF);
                    int g = badgeChannel(fa, oa, a, tintG, (o >> 8) & 0xFF);
                    int b = badgeChannel(fa, oa, a, tintB, o & 0xFF);
                    out.setRGB(x, y, (Math.round(a * 255f) << 24) | (r << 16) | (g << 8) | b);
                }
            }
            java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
            ImageIO.write(out, "png", png);
            return png.toByteArray();
        } catch (Throwable t) {
            return null;
        }
    }

    private static int badgeChannel(float fa, float oa, float a, int tint, int outline) {
        return Math.max(0, Math.min(255, Math.round((outline * oa + tint * fa * (1f - oa)) / a)));
    }

    private static int parseRgb(String hex) {
        if (hex == null) return 0xFFFFFF;
        String h = hex.startsWith("#") ? hex.substring(1) : hex;
        try {
            return h.length() == 6 ? Integer.parseInt(h, 16) : 0xFFFFFF;
        } catch (NumberFormatException e) {
            return 0xFFFFFF;
        }
    }

    private static byte[] download(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("User-Agent", "LeatherCompanion");
        c.setConnectTimeout(5000);
        c.setReadTimeout(8000);
        if (c.getResponseCode() / 100 != 2) throw new java.io.IOException("HTTP " + c.getResponseCode());
        try (java.io.InputStream in = c.getInputStream()) {
            return in.readNBytes(4_000_000);
        } finally {
            c.disconnect();
        }
    }
}
