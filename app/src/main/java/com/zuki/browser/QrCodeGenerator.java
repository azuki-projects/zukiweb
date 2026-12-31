package com.zuki.browser;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

import java.nio.charset.StandardCharsets;

/**
 * Pure-Java offline QR code bitmap generator (Byte mode, ECC Level L, Versions 1..10).
 * No external dependencies required.
 */
public class QrCodeGenerator {

    private static final int[] EXP = new int[512];
    private static final int[] LOG = new int[256];

    // Total data codewords and EC codewords per block for Version 1..10, Level L
    private static final int[] DATA_CODEWORDS = {0, 19, 34, 55, 80, 108, 136, 156, 194, 232, 274};
    private static final int[] EC_CODEWORDS_PER_BLOCK = {0, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18};
    private static final int[] NUM_BLOCKS_G1 = {0, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4};
    private static final int[] ALIGN_POS = {0, 0, 18, 22, 26, 30, 34, 22, 24, 26, 28};

    static {
        int x = 1;
        for (int i = 0; i < 255; i++) {
            EXP[i] = x;
            LOG[x] = i;
            x <<= 1;
            if ((x & 0x100) != 0) x ^= 0x11D;
        }
        for (int i = 255; i < 512; i++) EXP[i] = EXP[i - 255];
    }

    public static Bitmap generate(String text, int sizePx) {
        if (text == null) text = "";
        byte[] raw = text.getBytes(StandardCharsets.UTF_8);
        if (raw.length > 270) {
            byte[] truncated = new byte[270];
            System.arraycopy(raw, 0, truncated, 0, 270);
            raw = truncated;
        }

        int version = 1;
        while (version < 10) {
            int lenBits = version <= 9 ? 8 : 16;
            int neededBytes = (4 + lenBits + raw.length * 8 + 7) / 8;
            if (neededBytes <= DATA_CODEWORDS[version]) break;
            version++;
        }

        int size = 17 + version * 4;
        byte[] codewords = buildCodewords(raw, version);

        boolean[][] modules = new boolean[size][size];
        boolean[][] isFunction = new boolean[size][size];

        drawFinder(modules, isFunction, 0, 0);
        drawFinder(modules, isFunction, size - 7, 0);
        drawFinder(modules, isFunction, 0, size - 7);

        if (version >= 2) {
            int[] centers = getAlignmentCenters(version, size);
            for (int cy : centers) {
                for (int cx : centers) {
                    if ((cx == 6 && cy == 6) || (cx == 6 && cy == size - 7) || (cx == size - 7 && cy == 6)) {
                        continue;
                    }
                    drawAlignment(modules, isFunction, cx, cy);
                }
            }
        }

        for (int i = 8; i < size - 8; i++) {
            setFunc(modules, isFunction, i, 6, i % 2 == 0);
            setFunc(modules, isFunction, 6, i, i % 2 == 0);
        }
        setFunc(modules, isFunction, 8, size - 8, true);

        reserveFormatAreas(isFunction, size);
        placeData(modules, isFunction, size, codewords);

        // Apply mask 0: (r + c) % 2 == 0
        int bestMask = 0;
        for (int r = 0; r < size; r++) {
            for (int c = 0; c < size; c++) {
                if (!isFunction[r][c] && ((r + c) % 2 == 0)) {
                    modules[r][c] = !modules[r][c];
                }
            }
        }

        drawFormatInfo(modules, isFunction, size, bestMask);

        int quiet = 4;
        int totalModules = size + quiet * 2;
        Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        canvas.drawColor(Color.WHITE);
        Paint paint = new Paint();
        paint.setColor(Color.parseColor("#0D0D12"));
        paint.setAntiAlias(false);

        float cell = (float) sizePx / totalModules;
        for (int r = 0; r < size; r++) {
            for (int c = 0; c < size; c++) {
                if (modules[r][c]) {
                    float left = (c + quiet) * cell;
                    float top = (r + quiet) * cell;
                    canvas.drawRect(left, top, left + cell + 0.5f, top + cell + 0.5f, paint);
                }
            }
        }
        return bmp;
    }

    private static int[] getAlignmentCenters(int version, int size) {
        if (version == 1) return new int[0];
        if (version <= 6) return new int[]{6, ALIGN_POS[version]};
        int step = ALIGN_POS[version] - 6;
        return new int[]{6, 6 + step, size - 7};
    }

    private static void setFunc(boolean[][] m, boolean[][] f, int x, int y, boolean dark) {
        if (x >= 0 && y >= 0 && y < m.length && x < m.length) {
            m[y][x] = dark;
            f[y][x] = true;
        }
    }

    private static void drawFinder(boolean[][] m, boolean[][] f, int ox, int oy) {
        for (int dy = -1; dy <= 7; dy++) {
            for (int dx = -1; dx <= 7; dx++) {
                int x = ox + dx, y = oy + dy;
                if (x < 0 || y < 0 || x >= m.length || y >= m.length) continue;
                boolean dark = (dx >= 0 && dx <= 6 && dy >= 0 && dy <= 6) &&
                        (dx == 0 || dx == 6 || dy == 0 || dy == 6 || (dx >= 2 && dx <= 4 && dy >= 2 && dy <= 4));
                setFunc(m, f, x, y, dark);
            }
        }
    }

    private static void drawAlignment(boolean[][] m, boolean[][] f, int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                boolean dark = Math.max(Math.abs(dx), Math.abs(dy)) != 1;
                setFunc(m, f, cx + dx, cy + dy, dark);
            }
        }
    }

    private static void reserveFormatAreas(boolean[][] f, int size) {
        for (int i = 0; i <= 8; i++) {
            if (i < size) {
                f[8][i] = true;
                f[i][8] = true;
            }
        }
        for (int i = size - 8; i < size; i++) {
            f[8][i] = true;
            f[i][8] = true;
        }
    }

    private static void drawFormatInfo(boolean[][] m, boolean[][] f, int size, int mask) {
        // Level L = 01
        int data = (1 << 3) | mask;
        int rem = data;
        for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        int bits = ((data << 10) | rem) ^ 0x5412;

        for (int i = 0; i <= 5; i++) setFunc(m, f, 8, i, ((bits >>> i) & 1) == 1);
        setFunc(m, f, 8, 7, ((bits >>> 6) & 1) == 1);
        setFunc(m, f, 8, 8, ((bits >>> 7) & 1) == 1);
        setFunc(m, f, 7, 8, ((bits >>> 8) & 1) == 1);
        for (int i = 9; i < 15; i++) setFunc(m, f, 14 - i, 8, ((bits >>> i) & 1) == 1);

        for (int i = 0; i < 8; i++) setFunc(m, f, size - 1 - i, 8, ((bits >>> i) & 1) == 1);
        for (int i = 8; i < 15; i++) setFunc(m, f, 8, size - 15 + i, ((bits >>> i) & 1) == 1);
    }

    private static void placeData(boolean[][] m, boolean[][] f, int size, byte[] data) {
        int bitIdx = 0;
        int totalBits = data.length * 8;
        boolean up = true;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int vert = 0; vert < size; vert++) {
                int y = up ? (size - 1 - vert) : vert;
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    if (!f[y][x]) {
                        boolean dark = false;
                        if (bitIdx < totalBits) {
                            dark = (((data[bitIdx >>> 3] & 0xFF) >>> (7 - (bitIdx & 7))) & 1) == 1;
                            bitIdx++;
                        }
                        m[y][x] = dark;
                    }
                }
            }
            up = !up;
        }
    }

    private static byte[] buildCodewords(byte[] raw, int version) {
        int dataCap = DATA_CODEWORDS[version];
        int ecLen = EC_CODEWORDS_PER_BLOCK[version];
        int blocks = NUM_BLOCKS_G1[version];

        int[] bitBuf = new int[dataCap * 8 + 32];
        int pos = 0;
        pos = appendBits(bitBuf, pos, 0b0100, 4); // byte mode
        int lenBits = version <= 9 ? 8 : 16;
        pos = appendBits(bitBuf, pos, raw.length, lenBits);
        for (byte b : raw) pos = appendBits(bitBuf, pos, b & 0xFF, 8);
        int maxBits = dataCap * 8;
        int term = Math.min(4, maxBits - pos);
        pos = appendBits(bitBuf, pos, 0, term);
        while (pos % 8 != 0) bitBuf[pos++] = 0;

        byte[] dataBytes = new byte[dataCap];
        int numBytes = pos / 8;
        for (int i = 0; i < numBytes; i++) {
            int val = 0;
            for (int b = 0; b < 8; b++) val = (val << 1) | bitBuf[i * 8 + b];
            dataBytes[i] = (byte) val;
        }
        int[] pad = {0xEC, 0x11};
        int pIdx = 0;
        for (int i = numBytes; i < dataCap; i++) {
            dataBytes[i] = (byte) pad[pIdx++ % 2];
        }

        // Split into equal or +1 blocks (versions 7..10 with Level L: all equal except v7..9? Actually v1-10: v6=2x68, v7=2x78, v8=2x97, v9=2x116, v10=2x68+2x69)
        int shortBlocks = blocks;
        int shortLen = dataCap / blocks;
        if (version == 10) {
            shortBlocks = 2; // 2 blocks of 68, 2 blocks of 69
        }

        byte[][] dBlocks = new byte[blocks][];
        byte[][] eBlocks = new byte[blocks][];
        int offset = 0;
        byte[] gen = rsGenerator(ecLen);
        int maxDataLen = 0;
        for (int i = 0; i < blocks; i++) {
            int len = (i < shortBlocks) ? shortLen : shortLen + 1;
            dBlocks[i] = new byte[len];
            System.arraycopy(dataBytes, offset, dBlocks[i], 0, len);
            offset += len;
            eBlocks[i] = rsRemainder(dBlocks[i], gen);
            if (len > maxDataLen) maxDataLen = len;
        }

        byte[] out = new byte[dataCap + blocks * ecLen];
        int o = 0;
        for (int i = 0; i < maxDataLen; i++) {
            for (int b = 0; b < blocks; b++) {
                if (i < dBlocks[b].length) out[o++] = dBlocks[b][i];
            }
        }
        for (int i = 0; i < ecLen; i++) {
            for (int b = 0; b < blocks; b++) {
                out[o++] = eBlocks[b][i];
            }
        }
        return out;
    }

    private static int appendBits(int[] buf, int pos, int val, int len) {
        for (int i = len - 1; i >= 0; i--) buf[pos++] = (val >>> i) & 1;
        return pos;
    }

    private static int gfMul(int a, int b) {
        if (a == 0 || b == 0) return 0;
        return EXP[LOG[a] + LOG[b]];
    }

    private static byte[] rsGenerator(int degree) {
        byte[] result = new byte[degree];
        result[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < degree; j++) {
                result[j] = (byte) gfMul(result[j] & 0xFF, root);
                if (j + 1 < degree) result[j] ^= result[j + 1];
            }
            root = gfMul(root, 2);
        }
        return result;
    }

    private static byte[] rsRemainder(byte[] data, byte[] gen) {
        byte[] rem = new byte[gen.length];
        for (byte b : data) {
            int factor = (b ^ rem[0]) & 0xFF;
            System.arraycopy(rem, 1, rem, 0, rem.length - 1);
            rem[rem.length - 1] = 0;
            for (int i = 0; i < gen.length; i++) {
                rem[i] ^= (byte) gfMul(gen[i] & 0xFF, factor);
            }
        }
        return rem;
    }
}
