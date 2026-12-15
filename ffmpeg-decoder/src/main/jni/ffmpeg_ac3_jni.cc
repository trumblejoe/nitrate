// Nitrate's Dolby Digital (AC-3) encoder over FFmpeg's own (LGPL build, see tools/build-ffmpeg.sh):
// sound Nitrate has processed (dialogue, night mode) encoded again, so a soundbar or receiver gets
// Dolby Digital rather than PCM and applies its own surround and sound modes. Interleaved float
// PCM in, one AC-3 frame (1536 samples per channel) out per call. Nitrate's own code (not part of
// Media3's extension).
#include <android/log.h>
#include <jni.h>
#include <stdint.h>
#include <string.h>

extern "C" {
#include <libavcodec/avcodec.h>
#include <libavutil/channel_layout.h>
#include <libavutil/frame.h>
}

#define LOG_TAG "NitrateAc3Encoder"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

#define ENC_FUNC(RETURN, NAME, ...) \
    extern "C" JNIEXPORT RETURN JNICALL Java_dev_nitrate_ffmpeg_Ac3Encoder_##NAME(JNIEnv *env, jclass, ##__VA_ARGS__)

namespace {

struct Encoder {
    AVCodecContext *context = nullptr;
    AVFrame *frame = nullptr;
    AVPacket *packet = nullptr;
    int channels = 0;
    int64_t pts = 0;
};

void freeEncoder(Encoder *e) {
    if (!e) return;
    av_packet_free(&e->packet);
    av_frame_free(&e->frame);
    avcodec_free_context(&e->context);
    delete e;
}

}  // namespace

ENC_FUNC(jboolean, nativeHasEncoder) {
    return avcodec_find_encoder(AV_CODEC_ID_AC3) != nullptr;
}

// An encoder for [channels] (1, 2 or 6: mono, stereo, 5.1 in Android's order FL FR FC LFE BL BR)
// at [sampleRate] (32, 44.1 or 48 kHz) and [bitrate] bits per second; 0 when it can't be opened.
ENC_FUNC(jlong, nativeOpen, jint sampleRate, jint channels, jint bitrate) {
    const AVCodec *codec = avcodec_find_encoder(AV_CODEC_ID_AC3);
    if (!codec) return 0;
    uint64_t mask;
    switch (channels) {
        case 1: mask = AV_CH_LAYOUT_MONO; break;
        case 2: mask = AV_CH_LAYOUT_STEREO; break;
        case 6: mask = AV_CH_LAYOUT_5POINT1_BACK; break;
        default: return 0;
    }
    Encoder *e = new Encoder();
    e->channels = channels;
    e->context = avcodec_alloc_context3(codec);
    if (!e->context) { freeEncoder(e); return 0; }
    e->context->sample_rate = sampleRate;
    e->context->bit_rate = bitrate;
    e->context->sample_fmt = AV_SAMPLE_FMT_FLTP;
    av_channel_layout_from_mask(&e->context->ch_layout, mask);
    int result = avcodec_open2(e->context, codec, nullptr);
    if (result < 0) {
        LOGE("Opening the AC-3 encoder failed: %d", result);
        freeEncoder(e);
        return 0;
    }
    e->frame = av_frame_alloc();
    e->packet = av_packet_alloc();
    if (!e->frame || !e->packet) { freeEncoder(e); return 0; }
    e->frame->nb_samples = e->context->frame_size;
    e->frame->format = AV_SAMPLE_FMT_FLTP;
    e->frame->sample_rate = sampleRate;
    av_channel_layout_copy(&e->frame->ch_layout, &e->context->ch_layout);
    if (av_frame_get_buffer(e->frame, 0) < 0) { freeEncoder(e); return 0; }
    return reinterpret_cast<jlong>(e);
}

// Samples per channel in one call (1536 for AC-3).
ENC_FUNC(jint, nativeFrameSize, jlong handle) {
    Encoder *e = reinterpret_cast<Encoder *>(handle);
    return e ? e->context->frame_size : 0;
}

// Encodes one frame's worth of interleaved float samples from [pcm] (a direct buffer) into [out]
// (a direct buffer of [capacity] bytes): the AC-3 frame's size in bytes, 0 when the encoder gave
// nothing yet, or a negative number on failure.
ENC_FUNC(jint, nativeEncode, jlong handle, jobject pcm, jobject out, jint capacity) {
    Encoder *e = reinterpret_cast<Encoder *>(handle);
    if (!e) return -1;
    const float *in = static_cast<const float *>(env->GetDirectBufferAddress(pcm));
    uint8_t *dest = static_cast<uint8_t *>(env->GetDirectBufferAddress(out));
    if (!in || !dest) return -1;
    if (av_frame_make_writable(e->frame) < 0) return -1;
    const int samples = e->frame->nb_samples, channels = e->channels;
    for (int c = 0; c < channels; c++) {
        float *plane = reinterpret_cast<float *>(e->frame->data[c]);
        for (int i = 0; i < samples; i++) plane[i] = in[i * channels + c];
    }
    e->frame->pts = e->pts;
    e->pts += samples;
    int result = avcodec_send_frame(e->context, e->frame);
    if (result < 0) {
        LOGE("Encoding failed: %d", result);
        return result;
    }
    result = avcodec_receive_packet(e->context, e->packet);
    if (result == AVERROR(EAGAIN)) return 0;
    if (result < 0) return result;
    int size = e->packet->size;
    if (size > capacity) {
        av_packet_unref(e->packet);
        return -1;
    }
    memcpy(dest, e->packet->data, size);
    av_packet_unref(e->packet);
    return size;
}

ENC_FUNC(void, nativeRelease, jlong handle) {
    freeEncoder(reinterpret_cast<Encoder *>(handle));
}
