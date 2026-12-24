// Turns the pictures FFmpeg decodes (4:2:0, 4:2:2 or 4:4:4; 8 to 12 bits) into the 8-bit 4:2:0 the
// screen takes. Nitrate's own code. FFmpeg's libswscale does this too, but for 4:2:2 and 4:4:4 it
// goes through its general scaler, which on ARM takes more work than decoding the picture.
#ifndef NITRATE_PICTURE_CONVERT_H
#define NITRATE_PICTURE_CONVERT_H

#include <stddef.h>
#include <stdint.h>
#include <string.h>

#if defined(__ARM_NEON) || defined(__ARM_NEON__)
#include <arm_neon.h>
#define NITRATE_NEON 1
#endif

namespace nitrate {

#ifdef NITRATE_NEON
inline uint16x8_t load(const uint16_t *p) { return vld1q_u16(p); }
inline uint16x8_t load(const uint8_t *p) { return vmovl_u8(vld1_u8(p)); }
inline uint16x8x2_t loadPairs(const uint16_t *p) { return vld2q_u16(p); }
inline uint16x8x2_t loadPairs(const uint8_t *p) {
    uint8x8x2_t v = vld2_u8(p);
    uint16x8x2_t r = {{vmovl_u8(v.val[0]), vmovl_u8(v.val[1])}};
    return r;
}
#endif

// What one output sample is made from, before it's scaled down to 8 bits. [a] and [b] are the rows
// it lies between (the same row where there's only one).

// The sample itself (luma, and 4:2:0's chroma).
template <typename P> struct Same {
    static const int kBits = 0;
    static int at(const P *a, const P *, int x, int) { return a[x]; }
#ifdef NITRATE_NEON
    static const int kFirst = 0;
    static int safe(int width, int) { return width; }
    static uint16x8_t at8(const P *a, const P *, int x) { return load(a + x); }
#endif
};

// 4:2:2 chroma: halfway between two rows.
template <typename P> struct TwoRows {
    static const int kBits = 1;
    static int at(const P *a, const P *b, int x, int) { return a[x] + b[x]; }
#ifdef NITRATE_NEON
    static const int kFirst = 0;
    static int safe(int width, int) { return width; }
    static uint16x8_t at8(const P *a, const P *b, int x) { return vaddq_u16(load(a + x), load(b + x)); }
#endif
};

// 4:4:4 chroma: halfway between two rows, and level with the left one of each two pixels (where
// 4:2:0 has it), its neighbours counting half.
template <typename P> struct TwoRowsNarrowed {
    static const int kBits = 3;
    static int at(const P *a, const P *b, int x, int sourceWidth) {
        int m = 2 * x, l = m > 0 ? m - 1 : 0, r = m + 1 < sourceWidth ? m + 1 : sourceWidth - 1;
        return a[l] + 2 * a[m] + a[r] + b[l] + 2 * b[m] + b[r];
    }
#ifdef NITRATE_NEON
    static const int kFirst = 1;
    // The last of eight reads up to source pixel 2x + 16.
    static int safe(int width, int sourceWidth) { return (sourceWidth - 1) / 2 < width ? (sourceWidth - 1) / 2 : width; }
    static uint16x8_t row(const P *a, int x) {
        uint16x8x2_t left = loadPairs(a + 2 * x - 1);
        uint16x8_t right = loadPairs(a + 2 * x + 1).val[0];
        return vaddq_u16(vaddq_u16(left.val[0], right), vshlq_n_u16(left.val[1], 1));
    }
    static uint16x8_t at8(const P *a, const P *b, int x) { return vaddq_u16(row(a, x), row(b, x)); }
#endif
};

// One output row. The bits dropped are spread by a 2 x 2 pattern, so soft gradients don't band.
template <typename P, template <typename> class From>
void convertRow(uint8_t *dst, const P *a, const P *b, int width, int sourceWidth, int depth, int y) {
    typedef From<P> F;
    const int shift = depth - 8 + F::kBits;
    static const int kPattern[2][2] = {{1, 2}, {3, 0}};  // Quarters of an output step.
    int pattern[2];
    for (int i = 0; i < 2; i++) {
        int quarter = kPattern[y & 1][i];
        // Below two bits there aren't four steps: plain rounding.
        pattern[i] = shift >= 2 ? quarter << (shift - 2) : shift == 1 ? 1 : 0;
        // Centred, so the picture gets neither lighter nor darker on average.
        if (shift > 2) pattern[i] += 1 << (shift - 3);
    }
    int x = 0;
#ifdef NITRATE_NEON
    for (; x < F::kFirst && x < width; x++) {
        int v = (F::at(a, b, x, sourceWidth) + pattern[x & 1]) >> shift;
        dst[x] = v > 255 ? 255 : v;
    }
    const uint16x8_t add = vreinterpretq_u16_u32(vdupq_n_u32(pattern[x & 1] | pattern[(x + 1) & 1] << 16));
    const int16x8_t down = vdupq_n_s16(-shift);
    for (const int end = F::safe(width, sourceWidth); x + 8 <= end; x += 8) {
        vst1_u8(dst + x, vqmovn_u16(vshlq_u16(vaddq_u16(F::at8(a, b, x), add), down)));
    }
#endif
    for (; x < width; x++) {
        int v = (F::at(a, b, x, sourceWidth) + pattern[x & 1]) >> shift;
        dst[x] = v > 255 ? 255 : v;
    }
}

template <typename P>
void convertPlanes(uint8_t *const dst[3], const int dstStride[3], const uint8_t *const src[], const int srcStride[],
                   int width, int height, int chromaShiftX, int chromaShiftY, int depth) {
    for (int y = 0; y < height; y++) {
        const uint8_t *row = src[0] + static_cast<ptrdiff_t>(y) * srcStride[0];
        uint8_t *out = dst[0] + static_cast<ptrdiff_t>(y) * dstStride[0];
        const P *a = reinterpret_cast<const P *>(row);
        if (depth == 8) memcpy(out, row, width);
        else convertRow<P, Same>(out, a, a, width, width, depth, y);
    }
    const int outWidth = (width + 1) / 2, outHeight = (height + 1) / 2;
    for (int p = 1; p < 3; p++) {
        for (int y = 0; y < outHeight; y++) {
            int first = chromaShiftY ? y : 2 * y;
            int second = chromaShiftY || first + 1 >= height ? first : first + 1;
            const uint8_t *row = src[p] + static_cast<ptrdiff_t>(first) * srcStride[p];
            const P *a = reinterpret_cast<const P *>(row);
            const P *b = reinterpret_cast<const P *>(src[p] + static_cast<ptrdiff_t>(second) * srcStride[p]);
            uint8_t *out = dst[p] + static_cast<ptrdiff_t>(y) * dstStride[p];
            if (!chromaShiftX) convertRow<P, TwoRowsNarrowed>(out, a, b, outWidth, width, depth, y);
            else if (!chromaShiftY) convertRow<P, TwoRows>(out, a, b, outWidth, outWidth, depth, y);
            else if (depth == 8) memcpy(out, row, outWidth);
            else convertRow<P, Same>(out, a, a, outWidth, outWidth, depth, y);
        }
    }
}

// Converts one picture of three planes; false when it isn't a kind handled here. Chroma shifts are
// 1, 1 for 4:2:0, 1, 0 for 4:2:2 and 0, 0 for 4:4:4. Samples above 8 bits are 16-bit, low bits used.
inline bool toEightBit420(uint8_t *const dst[3], const int dstStride[3], const uint8_t *const src[], const int srcStride[],
                          int width, int height, int chromaShiftX, int chromaShiftY, int depth) {
    if (depth < 8 || depth > 12 || width <= 0 || height <= 0) return false;
    if (chromaShiftX < 0 || chromaShiftX > 1 || chromaShiftY < 0 || chromaShiftY > chromaShiftX) return false;
    if (depth == 8) convertPlanes<uint8_t>(dst, dstStride, src, srcStride, width, height, chromaShiftX, chromaShiftY, depth);
    else convertPlanes<uint16_t>(dst, dstStride, src, srcStride, width, height, chromaShiftX, chromaShiftY, depth);
    return true;
}

}  // namespace nitrate

#endif
