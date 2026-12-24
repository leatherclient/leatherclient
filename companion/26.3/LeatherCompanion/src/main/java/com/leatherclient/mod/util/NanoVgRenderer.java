package com.leatherclient.mod.util;

import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.Window;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;
import org.lwjgl.stb.STBImage;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL32;
import org.lwjgl.opengl.GL33;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

import static org.lwjgl.nanovg.NanoVG.*;
import static org.lwjgl.nanovg.NanoVGGL3.*;

// GPU vector UI rendering via NanoVG - the way OneConfig/OneClient draws its UI. One draw per shape,
// flawless hardware anti-aliasing. Driven from FramebufferMixin AFTER MC blits its framebuffer to
// the window: inline draws during the screen render get overwritten by that blit, but draws here
// land on the presented buffer. begin()/end() wrap one frame; shape/text calls go between them.
public class NanoVgRenderer {

    public static final String FONT = "inter";
    public static final float DEFAULT_TEXT_SIZE = 9.0f; // GUI units; tune to taste

    private static long vg = 0L;
    private static boolean failed = false;
    private static NVGColor color;
    private static ByteBuffer fontData; // kept referenced for the font's lifetime (freeData=false)
    private static boolean open;

    private static boolean ensure() {
        if (vg != 0L) return true;
        if (failed) return false;
        try {
            vg = nvgCreate(NVG_ANTIALIAS);
            if (vg == 0L) {
                // Some Intel drivers reject the stencil-based AA path; retry without it before giving up.
                vg = nvgCreate(0);
                System.out.println(vg == 0L
                        ? "[Leather] NanoVG: nvgCreate returned 0 (antialias and plain)"
                        : "[Leather] NanoVG: created without antialias");
            }
            if (vg == 0L) { failed = true; System.out.println("[Leather] NanoVG: no NanoVG context, UI disabled"); return false; }
            color = NVGColor.create();
            loadFont();
            // Driver identity is the first thing worth knowing when one GPU vendor works and another doesn't.
            System.out.println("[Leather] NanoVG initialized (GL " + GL11.glGetString(GL11.GL_VERSION)
                    + ", " + GL11.glGetString(GL11.GL_RENDERER) + ")");
            return true;
        } catch (Throwable t) {
            failed = true;
            System.out.println("[Leather] NanoVG init failed: " + t);
            return false;
        }
    }

    private static ByteBuffer symbolData; // kept referenced for the fallback font's lifetime
    private static volatile FontCoverage coverage; // glyphs the UI fonts can draw; null = unknown (no mapping)
    private static FontCoverage building;

    private static void loadFont() {
        int interId = -1, symId = -1;
        try (java.io.InputStream is = NanoVgRenderer.class.getResourceAsStream("/assets/leathercompanion/font/intro.ttf")) {
            byte[] bytes = is.readAllBytes();
            building = new FontCoverage();
            if (!building.add(bytes)) building = null;
            fontData = MemoryUtil.memAlloc(bytes.length);
            fontData.put(bytes).flip();
            interId = nvgCreateFontMem(vg, FONT, fontData, false);
            System.out.println(interId == -1 ? "[Leather] NanoVG: font load FAILED" : "[Leather] NanoVG: Inter font loaded");
        } catch (Throwable t) {
            System.out.println("[Leather] NanoVG: font load error: " + t);
        }
        // Symbol fallback (DejaVu): Inter lacks glyphs like the gear/×/dots, so missing codepoints
        // fall back to this. Registered via nvgAddFallbackFontId so text() stays single-font.
        try (java.io.InputStream is = NanoVgRenderer.class.getResourceAsStream("/assets/leathercompanion/font/symbols.ttf")) {
            byte[] bytes = is.readAllBytes();
            if (building != null) building.add(bytes);
            symbolData = MemoryUtil.memAlloc(bytes.length);
            symbolData.put(bytes).flip();
            symId = nvgCreateFontMem(vg, "symbols", symbolData, false);
            if (interId != -1 && symId != -1) nvgAddFallbackFontId(vg, interId, symId);
            System.out.println(symId == -1 ? "[Leather] NanoVG: symbols font FAILED" : "[Leather] NanoVG: symbols fallback registered");
            coverage = building;
        } catch (Throwable t) {
            System.out.println("[Leather] NanoVG: symbols font error: " + t);
        }
    }

    // Must not create NanoVG: this is called in the middle of the game's drawing, and creating it there changes GL
    // state under the game's feet, so whatever text is uploading at that moment is lost for the whole session.
    public static boolean available() {
        return !failed;
    }

    public static boolean isOpen() {
        return open;
    }

    // Frame (one per menu render, driven by the framebuffer hook)
    private static int sProg, sVao, sArr, sElem, sActiveTex, sUnit0Tex, sUnit0Sampler;
    private static int sBlendSrcRgb, sBlendDstRgb, sBlendSrcA, sBlendDstA, sBlendEqRgb, sBlendEqA;
    private static final boolean[] sBlendEnable = new boolean[8];
    private static boolean sScissor, sDepth, sCull, sStencil, sDepthMask;
    private static final boolean[] sColorMask = new boolean[4];
    private static int sCullMode, sFrontFace, sDepthFunc;
    private static int sStencilFunc, sStencilRef, sStencilValueMask, sStencilWriteMask, sStencilFail, sStencilZFail, sStencilZPass;
    private static int sUboGeneric, sUbo0;
    private static long sUbo0Start, sUbo0Size;
    private static int sUnpackAlign, sUnpackRow, sUnpackSkipPx, sUnpackSkipRows;
    private static final int[] sViewport = new int[4], sScissorBox = new int[4];

    public static void begin() {
        if (failed || open) return;
        Window win = Minecraft.getInstance().getWindow();
        float scale = GuiScale.guiScale(); // must match the GUI scale MC uses for mouse coords, or clicks land off the drawn UI
        int[] vp = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, vp);
        System.arraycopy(vp, 0, sViewport, 0, 4);
        GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, sScissorBox);
        int fbW = vp[2], fbH = vp[3];
        if (fbW <= 0 || fbH <= 0) return;

        // Save EVERY piece of GL state NanoVG changes, so MC's rendering afterward isn't corrupted. MC keeps a Java-side
        // cache of GL state (bound textures, blend, masks...) and skips redundant calls, so anything we change and don't
        // put back leaves the cache disagreeing with the real state - which shows up as random wrong textures/text.
        sProg = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        sVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        sArr = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        sElem = GL11.glGetInteger(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING);
        sActiveTex = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        // NanoVG always works on texture unit 0 and unbinds it afterwards, so save unit 0's binding + sampler
        // explicitly (the *active* unit's binding is not enough if the game left another unit active).
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        sUnit0Tex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        sUnit0Sampler = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
        for (int i = 0; i < sBlendEnable.length; i++) {
            sBlendEnable[i] = GL30.glIsEnabledi(GL11.GL_BLEND, i);
        }
        sBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        sBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        sBlendSrcA = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        sBlendDstA = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        sBlendEqRgb = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB);
        sBlendEqA = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA);
        sScissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        sDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        sCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        sStencil = GL11.glIsEnabled(GL11.GL_STENCIL_TEST);
        sDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        sDepthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        sCullMode = GL11.glGetInteger(GL11.GL_CULL_FACE_MODE);
        sFrontFace = GL11.glGetInteger(GL11.GL_FRONT_FACE);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            java.nio.ByteBuffer mask = stack.malloc(4);
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, mask);
            for (int i = 0; i < 4; i++) sColorMask[i] = mask.get(i) != 0;
        }
        sStencilFunc = GL11.glGetInteger(GL11.GL_STENCIL_FUNC);
        sStencilRef = GL11.glGetInteger(GL11.GL_STENCIL_REF);
        sStencilValueMask = GL11.glGetInteger(GL11.GL_STENCIL_VALUE_MASK);
        sStencilWriteMask = GL11.glGetInteger(GL11.GL_STENCIL_WRITEMASK);
        sStencilFail = GL11.glGetInteger(GL11.GL_STENCIL_FAIL);
        sStencilZFail = GL11.glGetInteger(GL11.GL_STENCIL_PASS_DEPTH_FAIL);
        sStencilZPass = GL11.glGetInteger(GL11.GL_STENCIL_PASS_DEPTH_PASS);
        // NanoVG's GL3 backend feeds its shader through a uniform buffer bound at index 0.
        sUboGeneric = GL11.glGetInteger(GL31.GL_UNIFORM_BUFFER_BINDING);
        sUbo0 = GL30.glGetIntegeri(GL31.GL_UNIFORM_BUFFER_BINDING, 0);
        sUbo0Start = GL32.glGetInteger64i(GL31.GL_UNIFORM_BUFFER_START, 0);
        sUbo0Size = GL32.glGetInteger64i(GL31.GL_UNIFORM_BUFFER_SIZE, 0);
        sUnpackAlign = GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT);
        sUnpackRow = GL11.glGetInteger(GL11.GL_UNPACK_ROW_LENGTH);
        sUnpackSkipPx = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_PIXELS);
        sUnpackSkipRows = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_ROWS);

        // Created here, after the state above is saved, so end() puts back whatever creating it disturbed.
        if (!ensure()) { restoreState(); return; }

        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glDisable(GL11.GL_STENCIL_TEST); // MC may leave this on with a func that masks nvg's textured (text) draws
        // (unit 0 is already active from the save above - nvg's glyph atlas samples unit 0)
        // A sampler object bound by MC/Sodium on unit 0 overrides nvg's texture sampling (comparison
        // mode / wrong filter), making ALL textured draws (text + images) sample nothing. Clear it.
        GL33.glBindSampler(0, 0);
        // NanoVG's shader outputs premultiplied RGBA; its default source-over blend is
        // (ONE, ONE_MINUS_SRC_ALPHA) for both colour and alpha. Keep that exact mode (an
        // earlier override used SRC_ALPHA for colour/alpha, which double-multiplied alpha and
        // made semi-transparent hover/highlight overlays wash the UI see-through).
        nvgBeginFrame(vg, fbW, fbH, 1.0f);
        nvgScale(vg, scale, scale); // draw in GUI coordinate units
        nvgGlobalCompositeBlendFuncSeparate(vg,
                NVG_ONE, NVG_ONE_MINUS_SRC_ALPHA,
                NVG_ONE, NVG_ONE_MINUS_SRC_ALPHA);
        GL30.glEnablei(GL11.GL_BLEND, 0);
        GL30.glColorMaski(0, true, true, true, true);
        // Reset pixel-store so NanoVG's glyph-atlas texture upload isn't corrupted by MC's state.
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
        GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
        open = true;
    }

    public static void end() {
        if (vg == 0L || !open) return;
        nvgResetScissor(vg);
        nvgEndFrame(vg);
        open = false;
        restoreState();
    }

    // Puts back everything begin() saved. Also called when NanoVG init fails mid-frame, so a
    // failed init can't leave the game's GL state clobbered (that used to leave depth/cull/
    // scissor/stencil disabled and a foreign VAO/program bound for the rest of the frame, which
    // is enough to crash a strict driver).
    private static void restoreState() {
        GL20.glUseProgram(sProg);
        GL30.glBindVertexArray(sVao);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, sArr);
        GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, sElem);
        // uniform buffer: index 0 first (that is what NanoVG rebinds), then the generic binding
        if (sUbo0 != 0) GL30.glBindBufferRange(GL31.GL_UNIFORM_BUFFER, 0, sUbo0, sUbo0Start, sUbo0Size);
        else GL30.glBindBufferBase(GL31.GL_UNIFORM_BUFFER, 0, 0);
        GL15.glBindBuffer(GL31.GL_UNIFORM_BUFFER, sUboGeneric);
        // unit 0 (which NanoVG unbound), then whichever unit was active
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, sUnit0Tex);
        GL33.glBindSampler(0, sUnit0Sampler);
        GL13.glActiveTexture(sActiveTex);
        for (int i = 0; i < sBlendEnable.length; i++) {
            if (sBlendEnable[i]) GL30.glEnablei(GL11.GL_BLEND, i);
            else GL30.glDisablei(GL11.GL_BLEND, i);
        }
        setCap(GL11.GL_SCISSOR_TEST, sScissor);
        setCap(GL11.GL_DEPTH_TEST, sDepth);
        setCap(GL11.GL_CULL_FACE, sCull);
        setCap(GL11.GL_STENCIL_TEST, sStencil);
        GL14.glBlendFuncSeparate(sBlendSrcRgb, sBlendDstRgb, sBlendSrcA, sBlendDstA);
        GL20.glBlendEquationSeparate(sBlendEqRgb, sBlendEqA);
        GL30.glColorMaski(0, sColorMask[0], sColorMask[1], sColorMask[2], sColorMask[3]);
        GL11.glDepthMask(sDepthMask);
        GL11.glDepthFunc(sDepthFunc);
        GL11.glCullFace(sCullMode);
        GL11.glFrontFace(sFrontFace);
        GL11.glStencilMask(sStencilWriteMask);
        GL11.glStencilFunc(sStencilFunc, sStencilRef, sStencilValueMask);
        GL11.glStencilOp(sStencilFail, sStencilZFail, sStencilZPass);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, sUnpackAlign);
        GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, sUnpackRow);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, sUnpackSkipPx);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, sUnpackSkipRows);
        GL11.glViewport(sViewport[0], sViewport[1], sViewport[2], sViewport[3]);
        GL11.glScissor(sScissorBox[0], sScissorBox[1], sScissorBox[2], sScissorBox[3]);
        GlCache.resync(sBlendEnable, sDepth, sCull, sScissor, sDepthFunc, sDepthMask, sColorMask, sActiveTex,
                sBlendSrcRgb, sBlendDstRgb, sBlendSrcA, sBlendDstA, sBlendEqRgb, sBlendEqA);
    }

    private static void setCap(int cap, boolean on) {
        if (on) GL11.glEnable(cap); else GL11.glDisable(cap);
    }

    // Shapes

    private static NVGPaint quadPaint;

    // Uploads RGBA8 pixels as a NanoVG image (call inside an open begin()/end() frame).
    public static int uploadImageRGBA(int w, int h, java.nio.ByteBuffer rgba) {
        if (vg == 0L || rgba == null || w <= 0 || h <= 0) return 0;
        return nvgCreateImageRGBA(vg, w, h, 0, rgba);
    }

    // Draws an image region onto an arbitrary parallelogram quad using an affine paint transform.
    // (x00,y00)/(x10,y10)/(x11,y11)/(x01,y01) are screen corners TL, TR, BR, BL; the image region is
    // (imgX0,imgY0)-(imgX1,imgY1) in pixels of an imgW x imgH image.
    public static void imageQuad(int imageId,
                                 float x00, float y00, float x10, float y10,
                                 float x11, float y11, float x01, float y01,
                                 float imgX0, float imgY0, float imgX1, float imgY1,
                                 float imgW, float imgH, float alpha) {
        if (vg == 0L || !open || imageId <= 0) return;
        float rx = imgX1 - imgX0, ry = imgY1 - imgY0;
        if (Math.abs(rx) < 1e-5f || Math.abs(ry) < 1e-5f) return;
        if (quadPaint == null) quadPaint = NVGPaint.create();
        nvgImagePattern(vg, 0f, 0f, imgW, imgH, 0f, imageId, alpha, quadPaint);
        float a = (x10 - x00) / rx, b = (y10 - y00) / rx;
        float c = (x01 - x00) / ry, d = (y01 - y00) / ry;
        float tx = x00 - a * imgX0 - c * imgY0;
        float ty = y00 - b * imgX0 - d * imgY0;
        java.nio.FloatBuffer xf = quadPaint.xform();
        xf.put(0, a); xf.put(1, b); xf.put(2, c); xf.put(3, d); xf.put(4, tx); xf.put(5, ty);
        quadPaint.extent(0, imgW);
        quadPaint.extent(1, imgH);
        if (!pathBegin()) return;
        moveTo(x00, y00);
        lineTo(x10, y10);
        lineTo(x11, y11);
        lineTo(x01, y01);
        closePath();
        nvgFillPaint(vg, quadPaint);
        nvgFill(vg);
    }

    // Toggle path anti-aliasing for the next draws (the voxel player model needs hard texel edges).
    public static void shapeAntiAlias(boolean on) {
        if (vg != 0L && open) nvgShapeAntiAlias(vg, on);
    }

    public static void roundedRect(float x, float y, float w, float h, float r, int argb) {
        if (vg == 0L || !open || w <= 0 || h <= 0) return;
        float rr = Math.max(0f, Math.min(r, Math.min(w, h) / 2f));
        nvgBeginPath(vg);
        if (rr < 0.5f) nvgRect(vg, x, y, w, h);
        else nvgRoundedRect(vg, x, y, w, h, rr);
        fillColor(argb);
        nvgFill(vg);
    }

    public static void fill(float x, float y, float w, float h, int argb) {
        roundedRect(x, y, w, h, 0f, argb);
    }

    // Paths (vector icons, see UiIcons)
    // Raw path building so icons are real geometry instead of font glyphs: crisp at any GUI scale.
    // Every call is a no-op outside a begin()/end() frame, like the shapes above.
    public static boolean pathBegin() {
        if (vg == 0L || !open) return false;
        nvgBeginPath(vg);
        return true;
    }

    public static void moveTo(float x, float y) { if (vg != 0L && open) nvgMoveTo(vg, x, y); }

    public static void lineTo(float x, float y) { if (vg != 0L && open) nvgLineTo(vg, x, y); }

    public static void circle(float cx, float cy, float r) { if (vg != 0L && open) nvgCircle(vg, cx, cy, r); }

    public static void closePath() { if (vg != 0L && open) nvgClosePath(vg); }

    // Clockwise arc from a0 to a1 (radians, 0 = +x, y down), continuing the current sub-path.
    public static void arc(float cx, float cy, float r, float a0, float a1) { if (vg != 0L && open) nvgArc(vg, cx, cy, r, a0, a1, NVG_CW); }

    public static void rectPath(float x, float y, float w, float h, float r) { if (vg != 0L && open) nvgRoundedRect(vg, x, y, w, h, r); }

    // Marks the sub-path just added as a hole (e.g. the middle of the gear).
    public static void hole() { if (vg != 0L && open) nvgPathWinding(vg, NVG_HOLE); }

    public static void fillPath(int argb) {
        if (vg == 0L || !open) return;
        fillColor(argb);
        nvgFill(vg);
    }

    public static void strokePath(int argb, float width) {
        if (vg == 0L || !open) return;
        nvgRGBA((byte) ((argb >>> 16) & 0xFF), (byte) ((argb >>> 8) & 0xFF),
                (byte) (argb & 0xFF), (byte) ((argb >>> 24) & 0xFF), color);
        nvgStrokeColor(vg, color);
        nvgStrokeWidth(vg, width);
        nvgLineCap(vg, NVG_ROUND);
        nvgLineJoin(vg, NVG_ROUND);
        nvgStroke(vg);
    }

    // Text
    // Cleans text before it reaches NanoVG so it never shows boxes:
    //  - NFKC folds "fancy" Unicode (mathematical alphanumerics 𝓗𝓮𝓵𝓵𝓸, fullwidth Ｈｅｌｌｏ, circled ⓗ, ligatures) to plain letters,
    //  - squared / negative-circled letters (🅷🅴🅻🅻🅾) become letters, other emoji become text (see appendEmoji),
    //  - drops invisible format/control characters and caps stacked combining marks (zalgo),
    //  - any character the UI fonts really lack (checked against their cmap) falls back to its base letter
    //    (via NFKD) or a single '?', and unpaired surrogates (half an emoji from substring()) become '?'.
    // Plain ASCII takes the fast path untouched.
    static String safe(String s) {
        if (s == null) return null;
        // Plain ASCII is returned as-is by clean(); everything else (names with emoji, accents...) is cached,
        // because the NFKC + per-codepoint pass would otherwise run for every label on every frame.
        boolean plain = true;
        for (int i = 0, n = s.length(); i < n; i++) {
            char c = s.charAt(i);
            if (c > 126 || c < 32 && c != '\n') { plain = false; break; }
        }
        if (plain) return s;
        FontCoverage cov = coverage;
        if (cov != safeCov) { SAFE.clear(); safeCov = cov; }
        String r = SAFE.get(s);
        if (r != null) return r;
        r = clean(s, cov);
        if (SAFE.size() > 2048) SAFE.clear();
        SAFE.put(s, r);
        return r;
    }

    private static final java.util.Map<String, String> SAFE = new java.util.HashMap<>();
    private static FontCoverage safeCov;

    // Same cleanup for the game's own font (HUD popups): folds fancy Unicode and turns emoji into text, but keeps
    // scripts the vanilla font can draw, so no glyph-coverage filtering.
    public static String forGameFont(String s) { return clean(s, null); }

    private static String clean(String s, FontCoverage cov) {
        if (s == null) return null;
        boolean plain = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c > 126 || c < 32 && c != '\n') { plain = false; break; }
        }
        if (plain) return s;
        String n = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC);
        StringBuilder b = new StringBuilder(n.length());
        int marks = 0;
        boolean lastUnknown = false;
        for (int i = 0; i < n.length(); ) {
            int cp = n.codePointAt(i);
            i += Character.charCount(cp);
            if (cp >= 0xD800 && cp <= 0xDFFF) { b.append('?'); marks = 0; lastUnknown = false; continue; } // lone surrogate
            if (cp >= 0xFE00 && cp <= 0xFE0F) continue;                                                 // variation selectors
            int type = Character.getType(cp);
            if (type == Character.FORMAT || (type == Character.CONTROL && cp != '\n')) continue;
            if (cp >= 0x1F000 && cp <= 0x1FAFF) {
                marks = 0; lastUnknown = false;
                appendEmoji(b, cp, n, i);
                if (isRegional(cp) && i < n.length() && isRegional(n.codePointAt(i))) i += Character.charCount(n.codePointAt(i));
                continue;
            }
            int look = lookalike(cp);
            if (look != 0) { marks = 0; lastUnknown = false; b.append((char) look); continue; }
            boolean mark = type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK || type == Character.COMBINING_SPACING_MARK;
            if (mark) {
                if (++marks > 2 || (cov != null && !cov.has(cp))) continue; // zalgo / marks the font can't place
            } else marks = 0;
            if (cov != null && cp > 126 && cp != '\n' && !cov.has(cp)) {
                int rep = baseLetter(cov, cp);
                if (rep == 0) { if (!lastUnknown) b.append('?'); lastUnknown = true; continue; } // one '?' per run (e.g. CJK)
                cp = rep;
            }
            lastUnknown = false;
            b.appendCodePoint(cp);
        }
        return b.toString();
    }

    // Common "fancy font" look-alikes that Unicode doesn't fold (Canadian-syllabics lettering: ᗩᗷᑕᗪᕮᖴᘜ...).
    private static final String CANADIAN_A_TO_S = "ᗩᗷᑕᗪᕮᖴᘜᕼᓰᒍᛕᒪᗰᑎᗝᑭᑫᖇᔕ";

    private static int lookalike(int cp) {
        if (cp < 0x1400 || cp > 0x1A00) return 0;
        int i = CANADIAN_A_TO_S.indexOf(cp);
        if (i >= 0) return 'A' + i;
        switch (cp) {
            case 0x144C: return 'U'; // ᑌ
            case 0x142F: return 'V'; // ᐯ
            case 0x15EF: return 'W'; // ᗯ
            case 0x166D: return 'X'; // ᙭
            case 0x15BB: return 'Y'; // ᖻ
            case 0x1614: return 'Z'; // ᘔ
            default: return 0;
        }
    }

    // The first character of cp's compatibility decomposition that the fonts can draw (é -> e when 'é' is missing).
    private static int baseLetter(FontCoverage cov, int cp) {
        String d = java.text.Normalizer.normalize(new String(Character.toChars(cp)), java.text.Normalizer.Form.NFKD);
        for (int i = 0; i < d.length(); ) {
            int c = d.codePointAt(i);
            i += Character.charCount(c);
            int t = Character.getType(c);
            if (t == Character.NON_SPACING_MARK) continue;
            if (c != cp && (c <= 126 || cov.has(c))) return c;
        }
        return 0;
    }

    private static boolean isRegional(int cp) { return cp >= 0x1F1E6 && cp <= 0x1F1FF; }

    // The UI font has no emoji and NanoVG can't draw colour emoji, so show them as readable text instead of boxes:
    // common faces/gestures become emoticons, everything else its Unicode name (:fire:), flags their country code.
    private static void appendEmoji(StringBuilder b, int cp, String n, int next) {
        // squared / negative-circled / negative-squared / parenthesized Latin letters used as "fancy fonts"
        if (cp >= 0x1F110 && cp <= 0x1F129) { b.append((char) ('A' + cp - 0x1F110)); return; }
        if (cp >= 0x1F130 && cp <= 0x1F149) { b.append((char) ('A' + cp - 0x1F130)); return; }
        if (cp >= 0x1F150 && cp <= 0x1F169) { b.append((char) ('A' + cp - 0x1F150)); return; }
        if (cp >= 0x1F170 && cp <= 0x1F189) { b.append((char) ('A' + cp - 0x1F170)); return; }
        if (cp >= 0x1F3FB && cp <= 0x1F3FF) return; // skin tone modifier
        if (isRegional(cp)) {
            b.append((char) ('A' + cp - 0x1F1E6));
            if (next < n.length() && isRegional(n.codePointAt(next))) b.append((char) ('A' + n.codePointAt(next) - 0x1F1E6));
            return;
        }
        switch (cp) {
            case 0x1F600: case 0x1F603: case 0x1F604: case 0x1F601: b.append(":D"); return;
            case 0x1F606: case 0x1F602: case 0x1F923: b.append("XD"); return;
            case 0x1F642: case 0x1F60A: case 0x1F607: b.append(":)"); return;
            case 0x1F609: b.append(";)"); return;
            case 0x1F622: case 0x1F62D: b.append(":'("); return;
            case 0x1F62E: case 0x1F632: b.append(":O"); return;
            case 0x1F61B: case 0x1F61C: case 0x1F61D: b.append(":P"); return;
            case 0x1F60E: b.append("B)"); return;
            case 0x1F621: case 0x1F620: b.append(">:("); return;
            case 0x1F44D: b.append("+1"); return;
            case 0x1F44E: b.append("-1"); return;
            default:
        }
        String name = Character.getName(cp);
        if (name == null) { b.append('?'); return; }
        b.append(':').append(name.toLowerCase(java.util.Locale.ROOT).replace(' ', '_')).append(':');
    }

    public static void text(float x, float y, float size, int argb, String s) {
        s = safe(s);
        if (vg == 0L || !open || s == null || s.isEmpty()) return;
        nvgFontFace(vg, FONT);
        nvgFontSize(vg, size);
        nvgTextAlign(vg, NVG_ALIGN_LEFT | NVG_ALIGN_TOP);
        fillColor(argb);
        nvgText(vg, x, y, s);
    }

    // Text widths are measured constantly (fitting, centering, hitboxes) and the same strings come back every
    // frame, so each (size, string) is measured through NanoVG once and then read from a cache. The font never
    // changes after ensure(), so cached widths stay valid; a cache is dropped wholesale if it grows too big.
    private static final float[] BOUNDS = new float[4];
    private static int[] widthSizes = new int[0];
    @SuppressWarnings("unchecked")
    private static java.util.HashMap<String, Float>[] widthMaps = new java.util.HashMap[0];

    private static java.util.HashMap<String, Float> widthMap(float size) {
        int bits = Float.floatToIntBits(size);
        for (int i = 0; i < widthSizes.length; i++) if (widthSizes[i] == bits) return widthMaps[i];
        int n = widthSizes.length;
        widthSizes = java.util.Arrays.copyOf(widthSizes, n + 1);
        widthMaps = java.util.Arrays.copyOf(widthMaps, n + 1);
        widthSizes[n] = bits;
        widthMaps[n] = new java.util.HashMap<>();
        return widthMaps[n];
    }

    public static float textWidth(String s, float size) {
        if (vg == 0L || s == null || s.isEmpty()) return 0f;
        java.util.HashMap<String, Float> m = widthMap(size);
        Float cached = m.get(s);
        if (cached != null) return cached;
        String cs = safe(s);
        float w = 0f;
        if (cs != null && !cs.isEmpty()) {
            nvgFontFace(vg, FONT);
            nvgFontSize(vg, size);
            w = nvgTextBounds(vg, 0, 0, cs, BOUNDS);
        }
        if (m.size() > 4096) m.clear();
        m.put(s, w);
        return w;
    }

    // Scoped transform: everything drawn between save() and restore() is scaled (used to fit the menu on small screens).
    public static void save(float scale) {
        if (vg == 0L || !open) return;
        nvgSave(vg);
        nvgScale(vg, scale, scale);
    }

    // Scoped offset (sub-unit smooth scrolling): content drawn between this and restore() is shifted by (dx, dy).
    public static void saveTranslate(float dx, float dy) {
        if (vg == 0L || !open) return;
        nvgSave(vg);
        nvgTranslate(vg, dx, dy);
    }

    public static void restore() {
        if (vg == 0L || !open) return;
        nvgRestore(vg);
    }

    // Scissor (nvg's own, since there's no DrawContext at the hook)
    public static void scissor(float x, float y, float w, float h) {
        if (vg == 0L || !open) return;
        nvgScissor(vg, x, y, w, h);
    }

    public static void clearScissor() {
        if (vg == 0L || !open) return;
        nvgResetScissor(vg);
    }

    private static void fillColor(int argb) {
        nvgRGBA((byte) ((argb >>> 16) & 0xFF), (byte) ((argb >>> 8) & 0xFF),
                (byte) (argb & 0xFF), (byte) ((argb >>> 24) & 0xFF), color);
        nvgFillColor(vg, color);
    }

    // Player head images
    // Heads download on a worker thread, decode with STB, and are uploaded as nvg images lazily on the
    // render thread (GL calls must happen there). Cached per lowercase username; failures cache -1.
    private static final java.util.Map<String, Integer> skinIds = new java.util.HashMap<>();
    private static final java.util.Map<String, Object[]> skinPending = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Set<String> skinRequested = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static NVGPaint paint;

    // Returns the nvg image id for the player's head, or -1 if not ready (draw a fallback meanwhile).
    public static int skin(String name) {
        if (vg == 0L || !open || name == null || name.isEmpty()) return -1;
        String key = name.toLowerCase();
        Integer id = skinIds.get(key);
        if (id != null) return id;
        Object[] ready = skinPending.remove(key);
        if (ready != null) {
            ByteBuffer px = (ByteBuffer) ready[0];
            int created = px == null ? -1 : nvgCreateImageRGBA(vg, (int) ready[1], (int) ready[2], 0, px);
            if (px != null) STBImage.stbi_image_free(px);
            skinIds.put(key, created);
            return created;
        }
        if (skinRequested.add(key)) {
            Thread t = new Thread(() -> downloadSkin(name, key), "Leather-Skin-" + key);
            t.setDaemon(true);
            t.start();
        }
        return -1;
    }

    // Any public image (avatars, bundle icons): same async download + STB decode + lazy GPU upload as
    // skins, cached by key. Returns the nvg image id, or -1 while loading / if it can't be decoded
    // (STB has no WebP support, so those fall back to the caller's placeholder).
    public static int remoteImage(String key, String url) {
        if (vg == 0L || !open || key == null || url == null) return -1;
        Integer id = skinIds.get(key);
        if (id != null) return id;
        Object[] ready = skinPending.remove(key);
        if (ready != null) {
            ByteBuffer px = (ByteBuffer) ready[0];
            int created = px == null ? -1 : nvgCreateImageRGBA(vg, (int) ready[1], (int) ready[2], 0, px);
            if (px != null) STBImage.stbi_image_free(px);
            skinIds.put(key, created);
            return created;
        }
        if (skinRequested.add(key)) {
            Thread t = new Thread(() -> loadBytes(key, () -> downloadBytes(url)), "Leather-Img");
            t.setDaemon(true);
            t.start();
        }
        return -1;
    }

    // Like remoteImage, but the bytes come from the caller (e.g. an authenticated, decrypted attachment).
    // The loader runs on a worker thread; return null to give up (the caller then keeps its placeholder).
    public static int asyncImage(String key, java.util.concurrent.Callable<byte[]> loader) {
        if (vg == 0L || !open || key == null) return -1;
        Integer id = skinIds.get(key);
        if (id != null) return id;
        Object[] ready = skinPending.remove(key);
        if (ready != null) {
            ByteBuffer px = (ByteBuffer) ready[0];
            int created = px == null ? -1 : nvgCreateImageRGBA(vg, (int) ready[1], (int) ready[2], 0, px);
            if (px != null) STBImage.stbi_image_free(px);
            skinIds.put(key, created);
            return created;
        }
        if (skinRequested.add(key)) {
            Thread t = new Thread(() -> loadBytes(key, loader), "Leather-Img");
            t.setDaemon(true);
            t.start();
        }
        return -1;
    }

    public static boolean imageFailed(String key) {
        Integer v = skinIds.get(key);
        return v != null && v == -1;
    }

    // Natural size of a loaded image, or null.
    public static int[] imageSize(int imageId) {
        if (vg == 0L || imageId < 0) return null;
        int[] w = new int[1], h = new int[1];
        nvgImageSize(vg, imageId, w, h);
        return w[0] > 0 && h[0] > 0 ? new int[]{w[0], h[0]} : null;
    }

    private static byte[] downloadBytes(String url) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        c.setRequestProperty("User-Agent", "LeatherClient");
        c.setConnectTimeout(5000);
        c.setReadTimeout(8000);
        if (c.getResponseCode() / 100 != 2) throw new java.io.IOException("HTTP " + c.getResponseCode());
        try (java.io.InputStream is = c.getInputStream()) { return is.readNBytes(3_000_000); }
    }

    // Runs the loader, decodes with STB (png/jpg/gif/bmp... no WebP), and queues the pixels for GPU upload on the render thread.
    private static void loadBytes(String key, java.util.concurrent.Callable<byte[]> loader) {
        try {
            byte[] bytes = loader.call();
            if (bytes == null || bytes.length == 0) throw new java.io.IOException("empty");
            ByteBuffer raw = MemoryUtil.memAlloc(bytes.length);
            try {
                raw.put(bytes).flip();
                int[] w = new int[1], h = new int[1], ch = new int[1];
                ByteBuffer px = STBImage.stbi_load_from_memory(raw, w, h, ch, 4);
                skinPending.put(key, new Object[]{px, w[0], h[0]});
            } finally {
                MemoryUtil.memFree(raw);
            }
        } catch (Throwable t) {
            skinPending.put(key, new Object[]{null, 0, 0});
        }
    }

    public static void invalidateSkin(String name) {
        if (name == null || name.isEmpty()) return;
        String key = name.toLowerCase();
        skinIds.remove(key);
        skinPending.remove(key);
        skinRequested.remove(key);
    }

    private static void downloadSkin(String name, String key) {
        try {
            byte[] bytes = com.leatherclient.mod.network.SkinManager.fetchCustomHeadPng(name);
            if (bytes == null) bytes = com.leatherclient.mod.network.SkinManager.fetchMojangHeadPng(name);
            if (bytes == null) {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(
                        "https://minotar.net/helm/" + java.net.URLEncoder.encode(name, "UTF-8") + "/64.png").openConnection();
                c.setRequestProperty("User-Agent", "LeatherClient");
                c.setConnectTimeout(5000);
                c.setReadTimeout(5000);
                try (java.io.InputStream is = c.getInputStream()) { bytes = is.readAllBytes(); }
            }
            ByteBuffer raw = MemoryUtil.memAlloc(bytes.length);
            try {
                raw.put(bytes).flip();
                int[] w = new int[1], h = new int[1], ch = new int[1];
                ByteBuffer px = STBImage.stbi_load_from_memory(raw, w, h, ch, 4);
                skinPending.put(key, new Object[]{px, w[0], h[0]});
            } finally {
                MemoryUtil.memFree(raw);
            }
        } catch (Throwable t) {
            skinPending.put(key, new Object[]{null, 0, 0});
        }
    }

    // Rounded image fill (image stretched over the rect).
    public static void image(int imageId, float x, float y, float w, float h, float r) {
        image(imageId, x, y, w, h, r, 1f);
    }

    public static void image(int imageId, float x, float y, float w, float h, float r, float alpha) {
        if (vg == 0L || !open || imageId < 0) return;
        if (paint == null) paint = NVGPaint.create();
        nvgImagePattern(vg, x, y, w, h, 0f, imageId, alpha, paint);
        nvgBeginPath(vg);
        nvgRoundedRect(vg, x, y, w, h, r);
        nvgFillPaint(vg, paint);
        nvgFill(vg);
    }

    // Text centered on a point (for icons/labels that must sit dead-center).
    public static void textCentered(float cx, float cy, float size, int argb, String s) {
        s = safe(s);
        if (vg == 0L || !open || s == null || s.isEmpty()) return;
        nvgFontFace(vg, FONT);
        nvgFontSize(vg, size);
        nvgTextAlign(vg, NVG_ALIGN_CENTER | NVG_ALIGN_MIDDLE);
        fillColor(argb);
        nvgText(vg, cx, cy, s);
    }
}
