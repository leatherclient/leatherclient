package com.leatherclient.mod.util;

import java.nio.ByteBuffer;
import java.util.BitSet;

// Which code points a TrueType font can actually draw, read straight from its 'cmap' table. NanoVG shows
// a box for anything missing, so NanoVgRenderer uses this to swap unsupported characters for plain
// look-alikes (or '?') before drawing. Pure JDK so it can be tested standalone.
public final class FontCoverage {
    private final BitSet covered = new BitSet(0x30000);

    public boolean has(int cp) {
        return cp >= 0 && cp < 0x30000 && covered.get(cp);
    }

    // Adds every code point the font maps to a real glyph. Returns false if the cmap couldn't be parsed.
    public boolean add(byte[] ttf) {
        try {
            ByteBuffer b = ByteBuffer.wrap(ttf); // big-endian by default, as TrueType is
            int numTables = b.getShort(4) & 0xFFFF;
            int cmap = -1;
            for (int i = 0; i < numTables; i++) {
                int rec = 12 + i * 16;
                if (b.getInt(rec) == 0x636D6170) { cmap = b.getInt(rec + 8); break; } // 'cmap'
            }
            if (cmap < 0) return false;
            int n = b.getShort(cmap + 2) & 0xFFFF;
            boolean any = false;
            for (int i = 0; i < n; i++) {
                int rec = cmap + 4 + i * 8;
                int platform = b.getShort(rec) & 0xFFFF, encoding = b.getShort(rec + 2) & 0xFFFF;
                boolean unicode = platform == 0 || (platform == 3 && (encoding == 1 || encoding == 10));
                if (!unicode) continue;
                int sub = cmap + b.getInt(rec + 4);
                int format = b.getShort(sub) & 0xFFFF;
                if (format == 4) { readFormat4(b, sub); any = true; }
                else if (format == 12) { readFormat12(b, sub); any = true; }
            }
            return any;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void readFormat4(ByteBuffer b, int sub) {
        int segX2 = b.getShort(sub + 6) & 0xFFFF, seg = segX2 / 2;
        int endCodes = sub + 14, startCodes = endCodes + segX2 + 2, deltas = startCodes + segX2, rangeOffsets = deltas + segX2;
        for (int s = 0; s < seg; s++) {
            int end = b.getShort(endCodes + s * 2) & 0xFFFF, start = b.getShort(startCodes + s * 2) & 0xFFFF;
            int delta = b.getShort(deltas + s * 2), roff = b.getShort(rangeOffsets + s * 2) & 0xFFFF;
            for (int c = start; c <= end && c < 0xFFFF; c++) {
                int glyph;
                if (roff == 0) glyph = (c + delta) & 0xFFFF;
                else {
                    int addr = rangeOffsets + s * 2 + roff + (c - start) * 2;
                    if (addr + 1 >= b.limit()) continue;
                    glyph = b.getShort(addr) & 0xFFFF;
                    if (glyph != 0) glyph = (glyph + delta) & 0xFFFF;
                }
                if (glyph != 0) covered.set(c);
            }
        }
    }

    private void readFormat12(ByteBuffer b, int sub) {
        int groups = b.getInt(sub + 12);
        for (int g = 0; g < groups; g++) {
            int rec = sub + 16 + g * 12;
            int start = b.getInt(rec), end = b.getInt(rec + 4), glyph = b.getInt(rec + 8);
            for (int c = start; c <= end && c < 0x30000; c++) if (glyph + (c - start) != 0) covered.set(c);
        }
    }
}
