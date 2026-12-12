// JNI bridge to libass for Nitrate's subtitle layer: loads one ASS/SSA track with its fonts and
// renders a moment of it into an Android bitmap (premultiplied RGBA), only when it changed.
#include <jni.h>
#include <android/bitmap.h>
#include <stdlib.h>
#include <string.h>
#include <ass/ass.h>

typedef struct {
    ASS_Library *library;
    ASS_Renderer *renderer;
    ASS_Track *track;
    int fonts_set;
    // Where Nitrate's own lines go (bitmap pixels from the bitmap's edge; 0: off), applied before the next render.
    int placing, bottom_one, bottom_more, top_one, top_more;
    double tight;
    int frame_h, bar_top, bar_bottom, placed;
} Ass;

static void quiet(int level, const char *fmt, va_list args, void *data) { (void)level; (void)fmt; (void)args; (void)data; }

JNIEXPORT jlong JNICALL Java_dev_nitrate_ass_AssRenderer_nativeCreate(JNIEnv *env, jclass cls) {
    Ass *a = calloc(1, sizeof(Ass));
    if (!a) return 0;
    a->library = ass_library_init();
    if (!a->library) { free(a); return 0; }
    ass_set_message_cb(a->library, quiet, NULL);
    ass_set_extract_fonts(a->library, 1);
    a->renderer = ass_renderer_init(a->library);
    if (!a->renderer) { ass_library_done(a->library); free(a); return 0; }
    return (jlong)(intptr_t)a;
}

JNIEXPORT void JNICALL Java_dev_nitrate_ass_AssRenderer_nativeAddFont(JNIEnv *env, jclass cls, jlong h, jstring name, jbyteArray data) {
    Ass *a = (Ass *)(intptr_t)h;
    const char *n = (*env)->GetStringUTFChars(env, name, NULL);
    jsize len = (*env)->GetArrayLength(env, data);
    jbyte *bytes = (*env)->GetByteArrayElements(env, data, NULL);
    ass_add_font(a->library, n, (const char *)bytes, len);
    (*env)->ReleaseByteArrayElements(env, data, bytes, JNI_ABORT);
    (*env)->ReleaseStringUTFChars(env, name, n);
}

JNIEXPORT void JNICALL Java_dev_nitrate_ass_AssRenderer_nativeSetFonts(JNIEnv *env, jclass cls, jlong h, jstring path, jstring family) {
    Ass *a = (Ass *)(intptr_t)h;
    const char *p = path ? (*env)->GetStringUTFChars(env, path, NULL) : NULL;
    const char *f = family ? (*env)->GetStringUTFChars(env, family, NULL) : NULL;
    // No system font lookup on Android: the file's own fonts, then this default.
    ass_set_fonts(a->renderer, p, f, ASS_FONTPROVIDER_NONE, NULL, 0);
    a->fonts_set = 1;
    if (p) (*env)->ReleaseStringUTFChars(env, path, p);
    if (f) (*env)->ReleaseStringUTFChars(env, family, f);
}

JNIEXPORT jboolean JNICALL Java_dev_nitrate_ass_AssRenderer_nativeLoadTrack(JNIEnv *env, jclass cls, jlong h, jbyteArray data) {
    Ass *a = (Ass *)(intptr_t)h;
    if (a->track) { ass_free_track(a->track); a->track = NULL; }
    jsize len = (*env)->GetArrayLength(env, data);
    char *copy = malloc(len + 1);
    if (!copy) return JNI_FALSE;
    (*env)->GetByteArrayRegion(env, data, 0, len, (jbyte *)copy);
    copy[len] = 0;
    a->track = ass_read_memory(a->library, copy, len, NULL);
    free(copy);
    a->placed = 0;
    return a->track != NULL;
}

JNIEXPORT void JNICALL Java_dev_nitrate_ass_AssRenderer_nativeSetSize(JNIEnv *env, jclass cls, jlong h, jint frameW, jint frameH, jint storageW, jint storageH, jint barTop, jint barBottom) {
    Ass *a = (Ass *)(intptr_t)h;
    ass_set_frame_size(a->renderer, frameW, frameH);
    if (storageW > 0 && storageH > 0) ass_set_storage_size(a->renderer, storageW, storageH);
    // The picture sits inside the frame, [barTop] below its top and [barBottom] above its bottom;
    // lines without a place of their own may go into those bars, placed ones stay on the picture.
    ass_set_margins(a->renderer, barTop, barBottom, 0, 0);
    ass_set_use_margins(a->renderer, barTop > 0 || barBottom > 0);
    a->frame_h = frameH;
    a->bar_top = barTop;
    a->bar_bottom = barBottom;
    a->placed = 0;
}

JNIEXPORT void JNICALL Java_dev_nitrate_ass_AssRenderer_nativePlace(JNIEnv *env, jclass cls, jlong h, jboolean on, jint bottomOne, jint bottomMore, jint topOne, jint topMore, jfloat tight) {
    Ass *a = (Ass *)(intptr_t)h;
    a->placing = on;
    a->bottom_one = bottomOne;
    a->bottom_more = bottomMore;
    a->top_one = topOne;
    a->top_more = topMore;
    a->tight = tight;
    a->placed = 0;
}

static int has(const char *text, const char *what) { return text && strstr(text, what) != NULL; }

// Nitrate's own lines (a smart script) placed around the picture: each line without a place of its
// own gets the margin for its edge and how many lines it has, measured from the bitmap's edge, and
// lines of two or more sit closer together. Placed lines and the file's styles are left alone.
static void place(Ass *a) {
    a->placed = 1;
    ASS_Track *t = a->track;
    if (!t || !a->placing || t->PlayResY <= 0) { ass_set_line_spacing(a->renderer, 0); return; }
    int content = a->frame_h - (a->bar_top > 0 ? a->bar_top : 0) - (a->bar_bottom > 0 ? a->bar_bottom : 0);
    if (content <= 0) return;
    // libass measures margins in script units of the picture's height, from the bitmap's edge (the bars included).
    double unit = (double)t->PlayResY / content;
    double size = 0;
    for (int i = 0; i < t->n_events; i++) {
        ASS_Event *e = &t->events[i];
        const char *text = e->Text;
        if (has(text, "\\pos") || has(text, "\\move")) continue;
        int lines = 1;
        for (const char *p = text; p && (p = strstr(p, "\\N")); p += 2) lines++;
        int top = has(text, "\\an7") || has(text, "\\an8") || has(text, "\\an9");
        int style = e->Style >= 0 && e->Style < t->n_styles ? e->Style : 0;
        // libass keeps a style's alignment with the bottom as 0 in its upright bits.
        int bottom = !top && !has(text, "\\an") && t->n_styles > 0 && (t->styles[style].Alignment & 12) == 0;
        if (!top && !bottom) continue;
        int px = top ? (lines > 1 ? a->top_more : a->top_one) : (lines > 1 ? a->bottom_more : a->bottom_one);
        e->MarginV = (int)(px * unit + 0.5);
        if (bottom && t->n_styles > 0 && size == 0) size = t->styles[style].FontSize;
    }
    // Lines closer together: [tight] of their usual height (libass sizes a line about its font size).
    ass_set_line_spacing(a->renderer, a->tight > 0 && a->tight < 1 ? -(1 - a->tight) * size / unit : 0);
}

// Over the bitmap (premultiplied RGBA bytes): each libass image is a coverage mask in one colour,
// colour as 0xRRGGBBTT with TT transparency.
static void blend(uint8_t *pixels, int stride, int width, int height, const ASS_Image *img) {
    for (; img; img = img->next) {
        if (img->w <= 0 || img->h <= 0) continue;
        uint32_t c = img->color;
        int r = (c >> 24) & 0xFF, g = (c >> 16) & 0xFF, b = (c >> 8) & 0xFF, opacity = 255 - (c & 0xFF);
        for (int y = 0; y < img->h; y++) {
            int dy = img->dst_y + y;
            if (dy < 0 || dy >= height) continue;
            const uint8_t *src = img->bitmap + y * img->stride;
            uint8_t *row = pixels + dy * stride;
            for (int x = 0; x < img->w; x++) {
                int dx = img->dst_x + x;
                if (dx < 0 || dx >= width) continue;
                int k = src[x] * opacity / 255;
                if (k == 0) continue;
                uint8_t *p = row + dx * 4;
                int inv = 255 - k;
                p[0] = (uint8_t)((r * k + p[0] * inv) / 255);
                p[1] = (uint8_t)((g * k + p[1] * inv) / 255);
                p[2] = (uint8_t)((b * k + p[2] * inv) / 255);
                p[3] = (uint8_t)(k + p[3] * inv / 255);
            }
        }
    }
}

// 0: unchanged since last time, 1: drawn, 2: nothing to show.
JNIEXPORT jint JNICALL Java_dev_nitrate_ass_AssRenderer_nativeRender(JNIEnv *env, jclass cls, jlong h, jlong timeMs, jobject bitmap, jboolean force) {
    Ass *a = (Ass *)(intptr_t)h;
    if (!a->track) return 2;
    if (!a->fonts_set) { ass_set_fonts(a->renderer, NULL, NULL, ASS_FONTPROVIDER_NONE, NULL, 0); a->fonts_set = 1; }
    int changed = 0;
    int moved = !a->placed;
    if (moved) place(a);
    if (moved) force = JNI_TRUE;
    ASS_Image *img = ass_render_frame(a->renderer, a->track, (long long)timeMs, &changed);
    if (!changed && !force) return 0;
    // Nothing to show: the caller hides the layer, so the bitmap needn't be touched.
    if (!img) return 2;
    AndroidBitmapInfo info;
    void *pixels;
    if (AndroidBitmap_getInfo(env, bitmap, &info) < 0 || info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) return 2;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) < 0) return 2;
    for (uint32_t y = 0; y < info.height; y++) memset((uint8_t *)pixels + y * info.stride, 0, info.width * 4);
    blend(pixels, info.stride, info.width, info.height, img);
    AndroidBitmap_unlockPixels(env, bitmap);
    return 1;
}

JNIEXPORT void JNICALL Java_dev_nitrate_ass_AssRenderer_nativeRelease(JNIEnv *env, jclass cls, jlong h) {
    Ass *a = (Ass *)(intptr_t)h;
    if (!a) return;
    if (a->track) ass_free_track(a->track);
    ass_renderer_done(a->renderer);
    ass_library_done(a->library);
    free(a);
}
