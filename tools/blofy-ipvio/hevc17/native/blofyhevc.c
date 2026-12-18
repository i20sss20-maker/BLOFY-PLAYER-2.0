// SPDX-License-Identifier: GPL-3.0-or-later
// Scope: already demuxed, clear HEVC access units. This library never opens a URL,
// file, or socket. The Java decoder serializes calls on each codec context.
// Returned frames have their own references and may outlive a flush or close.
#include <jni.h>
#include <android/native_window_jni.h>
#include <libavcodec/avcodec.h>
#include <libavutil/mem.h>
#include <libavutil/pixfmt.h>
#include <stdint.h>
#include <stddef.h>
#include <errno.h>
#include <string.h>

#define JNI(name) Java_com_ipvio_stream_BlofyHevcDecoder_##name
#define AS_HANDLE(p) ((jlong)(uintptr_t)(p))
#define AS_PTR(type, h) ((type *)(uintptr_t)(h))
#define MAX_CSD (256u * 1024u)
#define MAX_PACKET (8u * 1024u * 1024u)
#define MAX_FRAME_PIXELS (4096 * 2304)
#define YV12_FORMAT 0x32315659

typedef struct {
    AVCodecContext *codec;
    AVPacket *packet;
    int length_bytes;
} Hevc;

static void destroy(Hevc *d) {
    if (d) {
        av_packet_free(&d->packet);
        avcodec_free_context(&d->codec);
        av_free(d);
    }
}

static unsigned read_n(const uint8_t *p, int count) {
    unsigned result = 0;
    for (int i = 0; i < count; ++i) result = (result << 8) | p[i];
    return result;
}

static int annex_b(const uint8_t *src, size_t len) {
    size_t pos = 0;
    while (pos < len && src[pos] == 0) ++pos;
    return pos >= 2 && len - pos >= 3 && src[pos] == 1;
}

static int append_nal(const uint8_t *src, size_t len, uint8_t *dst, size_t *used, size_t cap) {
    // Each HEVC NAL includes two header bytes.
    if (len < 2 || len > cap || cap - len < 4 || *used > cap - len - 4) return 0;
    if (dst) {
        memcpy(dst + *used, "\0\0\0\1", 4);
        memcpy(dst + *used + 4, src, len);
    }
    *used += len + 4;
    return 1;
}

// Convert hvcC to Annex B. Never mix FFmpeg's length-prefixed mode with the
// Annex B samples Media3 extractors normally supply.
static int set_config(Hevc *d, const uint8_t *p, size_t n) {
    AVCodecContext *ctx = d->codec;
    if (!n) return 1;
    if (n > MAX_CSD) return 0;
    size_t used = 0;
    if (annex_b(p, n)) {
        ctx->extradata = av_mallocz(n + AV_INPUT_BUFFER_PADDING_SIZE);
        if (!ctx->extradata) return 0;
        memcpy(ctx->extradata, p, n);
        used = n;
    } else {
        if (n < 23 || p[0] != 1) return 0;
        d->length_bytes = 1 + (p[21] & 3);
        const size_t cap = 2 * n;
        ctx->extradata = av_mallocz(cap + AV_INPUT_BUFFER_PADDING_SIZE);
        if (!ctx->extradata) return 0;
        size_t at = 23;
        for (unsigned i = 0; i < p[22]; ++i) {
            if (n - at < 3) return 0;
            unsigned count = read_n(p + at + 1, 2);
            at += 3;
            while (count--) {
                if (n - at < 2) return 0;
                size_t len = read_n(p + at, 2);
                at += 2;
                if (len > n - at || !append_nal(p + at, len, ctx->extradata, &used, cap)) return 0;
                at += len;
            }
        }
        if (at != n) return 0;
    }
    ctx->extradata_size = (int)used;
    return 1;
}

static int unpack(const uint8_t *p, size_t n, int bytes, uint8_t *dst, size_t cap) {
    size_t used = 0;
    while (n) {
        if (n < (size_t)bytes) return -1;
        size_t len = read_n(p, bytes);
        p += bytes;
        n -= bytes;
        if (len > n || !append_nal(p, len, dst, &used, cap)) return -1;
        n -= len;
        p += len;
    }
    return (int)used;
}

static int fill_packet(Hevc *d, const uint8_t *p, int n) {
    if (n < 2 || (unsigned)n > MAX_PACKET) return 0;
    const int is_annex = annex_b(p, n);
    const int size_bytes = d->length_bytes ? d->length_bytes : 4;
    // An hvcC stream may have a 4-byte length resembling a 3-byte start code.
    int expanded = (d->length_bytes || !is_annex)
        ? unpack(p, n, size_bytes, NULL, MAX_PACKET * 2u) : -1;
    if (expanded < 0 && !is_annex) return 0;
    int bytes = expanded > 0 ? expanded : n;
    if (av_new_packet(d->packet, bytes) < 0) return 0;
    if (expanded > 0) return unpack(p, n, size_bytes, d->packet->data, bytes) == expanded;
    memcpy(d->packet->data, p, n);
    return 1;
}

JNIEXPORT jlong JNICALL JNI(nativeCreate)(JNIEnv *env, jclass cls, jbyteArray csd, jint threads) {
    (void)cls;
    const AVCodec *decoder = avcodec_find_decoder(AV_CODEC_ID_HEVC);
    if (!decoder) return 0;
    Hevc *d = av_mallocz(sizeof(*d));
    if (!d) return 0;
    d->codec = avcodec_alloc_context3(decoder);
    d->packet = av_packet_alloc();
    if (!d->codec || !d->packet) goto failed;
    d->codec->max_pixels = MAX_FRAME_PIXELS;
    d->codec->thread_count = threads < 1 ? 1 : (threads > 4 ? 4 : threads);
    d->codec->thread_type = FF_THREAD_FRAME | FF_THREAD_SLICE;
    d->codec->pkt_timebase = (AVRational){1, 1000000};
    if (csd) {
        jsize len = (*env)->GetArrayLength(env, csd);
        if ((unsigned)len > MAX_CSD) goto failed;
        if (len) {
            jbyte *p = (*env)->GetByteArrayElements(env, csd, NULL);
            if (!p) goto failed;
            int ok = set_config(d, (const uint8_t *)p, (size_t)len);
            (*env)->ReleaseByteArrayElements(env, csd, p, JNI_ABORT);
            if (!ok) goto failed;
        }
    }
    if (avcodec_open2(d->codec, decoder, NULL) < 0) goto failed;
    return AS_HANDLE(d);
failed:
    destroy(d);
    return 0;
}

JNIEXPORT void JNICALL JNI(nativeRelease)(JNIEnv *env, jclass cls, jlong handle) {
    (void)env; (void)cls;
    destroy(AS_PTR(Hevc, handle));
}

JNIEXPORT void JNICALL JNI(nativeFlush)(JNIEnv *env, jclass cls, jlong handle) {
    (void)env; (void)cls;
    Hevc *d = AS_PTR(Hevc, handle);
    if (d) {
        av_packet_unref(d->packet);
        avcodec_flush_buffers(d->codec);
    }
}

JNIEXPORT jint JNICALL JNI(nativeSend)(JNIEnv *env, jclass cls, jlong handle,
                                      jobject data, jint offset, jint size, jlong pts) {
    (void)cls;
    Hevc *d = AS_PTR(Hevc, handle);
    if (!d) return -1;
    int ret;
    if (!data) {
        ret = avcodec_send_packet(d->codec, NULL);
        if (ret == AVERROR_EOF) return 0;
    } else {
        jlong capacity = (*env)->GetDirectBufferCapacity(env, data);
        if (offset < 0 || size <= 0 || (unsigned)size > MAX_PACKET ||
            capacity < (jlong)offset + size) return -1;
        const uint8_t *p = (*env)->GetDirectBufferAddress(env, data);
        if (!p || !fill_packet(d, p + offset, size)) {
            av_packet_unref(d->packet);
            return -1;
        }
        d->packet->pts = pts;
        d->packet->dts = AV_NOPTS_VALUE;
        ret = avcodec_send_packet(d->codec, d->packet);
        av_packet_unref(d->packet);
    }
    if (ret == AVERROR(EAGAIN)) return 1;
    return ret < 0 ? -1 : 0;
}

static int supported(const AVFrame *f) {
    if (f->width < 1 || f->height < 1 ||
        !((f->width <= 4096 && f->height <= 2304) ||
          (f->width <= 2304 && f->height <= 4096))) return 0;
    if (f->format != AV_PIX_FMT_YUV420P && f->format != AV_PIX_FMT_YUVJ420P &&
        f->format != AV_PIX_FMT_YUV420P10LE) return 0;
    int bytes = f->format == AV_PIX_FMT_YUV420P10LE ? 2 : 1;
    for (int i = 0; i < 3; ++i) {
        int w = i ? (f->width + 1) / 2 : f->width;
        if (!f->data[i] || f->linesize[i] < w * bytes ||
            f->linesize[i] > 1024 * 1024 || (bytes == 2 &&
            (((uintptr_t)f->data[i] | (unsigned)f->linesize[i]) & 1))) return 0;
    }
    return 1;
}

JNIEXPORT jlong JNICALL JNI(nativeReceive)(JNIEnv *env, jclass cls, jlong handle, jlongArray info) {
    (void)cls;
    Hevc *d = AS_PTR(Hevc, handle);
    if (!d || !info || (*env)->GetArrayLength(env, info) < 3) return -1;
    AVFrame *f = av_frame_alloc();
    if (!f) return -1;
    int ret = avcodec_receive_frame(d->codec, f);
    if (ret < 0 || !supported(f)) {
        av_frame_free(&f);
        return ret == AVERROR(EAGAIN) || ret == AVERROR_EOF ? 0 : -1;
    }
    // The frame PTS follows the actual reordered picture, never the newest input.
    jlong pts = f->pts == AV_NOPTS_VALUE ? f->best_effort_timestamp : f->pts;
    if (pts == AV_NOPTS_VALUE) {
        av_frame_free(&f);
        return -1;
    }
    const jlong result[] = {pts, f->width, f->height};
    (*env)->SetLongArrayRegion(env, info, 0, 3, result);
    if ((*env)->ExceptionCheck(env)) {
        av_frame_free(&f);
        return -1;
    }
    return AS_HANDLE(f);
}

JNIEXPORT void JNICALL JNI(nativeFree)(JNIEnv *env, jclass cls, jlong frame) {
    (void)env; (void)cls;
    AVFrame *f = AS_PTR(AVFrame, frame);
    if (f && frame != -1) av_frame_free(&f);
}

// Android YV12 is planar Y, V, U. The chroma stride is aligned independently
// of the luma stride. Convert Main 10 to 8-bit on output, not while decoding.
static void copy_plane(uint8_t *restrict dst, int stride, const uint8_t *restrict src,
                       int pitch, int width, int height, int ten) {
    for (int y = 0; y < height; ++y) {
        uint8_t *row = dst + (size_t)y * stride;
        const uint8_t *in = src + (size_t)y * pitch;
        if (ten) {
            const uint16_t *values = (const uint16_t *)in;
            for (int x = 0; x < width; ++x) row[x] = (uint8_t)(values[x] >> 2);
        } else {
            memcpy(row, in, width);
        }
    }
}

static void yv12(const AVFrame *f, uint8_t *bits, int stride) {
    int ten = f->format == AV_PIX_FMT_YUV420P10LE;
    int chroma = ((stride / 2) + 15) & ~15;
    uint8_t *v = bits + (size_t)stride * f->height;
    uint8_t *u = v + (size_t)chroma * (f->height / 2);
    copy_plane(bits, stride, f->data[0], f->linesize[0], f->width, f->height, ten);
    copy_plane(v, chroma, f->data[2], f->linesize[2], f->width / 2, f->height / 2, ten);
    copy_plane(u, chroma, f->data[1], f->linesize[1], f->width / 2, f->height / 2, ten);
}

// Some vendor grallocs only support CPU writes to an RGB buffer.
static inline uint8_t sample(const uint8_t *p, int x, int ten) {
    return ten ? (uint8_t)(((const uint16_t *)p)[x] >> 2) : p[x];
}

static inline uint8_t clip(int c) {
    c >>= 8;
    return c < 0 ? 0 : c > 255 ? 255 : (uint8_t)c;
}

static void rgba(const AVFrame *f, uint8_t *bits, int stride) {
    const int ten = f->format == AV_PIX_FMT_YUV420P10LE;
    const int full = f->color_range == AVCOL_RANGE_JPEG || f->format == AV_PIX_FMT_YUVJ420P;
    int rv = full ? 359 : 409, gu = full ? 88 : 100;
    int gv = full ? 183 : 208, bu = full ? 454 : 516;
    if (f->colorspace == AVCOL_SPC_BT709 ||
        (f->colorspace == AVCOL_SPC_UNSPECIFIED && f->height >= 720)) {
        rv = full ? 403 : 459; gu = full ? 48 : 55;
        gv = full ? 120 : 136; bu = full ? 475 : 541;
    } else if (f->colorspace == AVCOL_SPC_BT2020_NCL) {
        rv = full ? 377 : 430; gu = full ? 42 : 48;
        gv = full ? 146 : 167; bu = full ? 482 : 548;
    }
    for (int y = 0; y < f->height; ++y) {
        const uint8_t *luma = f->data[0] + (size_t)y * f->linesize[0];
        const uint8_t *u = f->data[1] + (size_t)(y / 2) * f->linesize[1];
        const uint8_t *v = f->data[2] + (size_t)(y / 2) * f->linesize[2];
        uint8_t *out = bits + (size_t)y * stride * 4;
        for (int x = 0; x < f->width; ++x) {
            int yy = sample(luma, x, ten);
            int uu = sample(u, x / 2, ten) - 128;
            int vv = sample(v, x / 2, ten) - 128;
            int l = (full ? 256 * yy : 298 * (yy - 16)) + 128;
            out[4 * x] = clip(l + rv * vv);
            out[4 * x + 1] = clip(l - gu * uu - gv * vv);
            out[4 * x + 2] = clip(l + bu * uu);
            out[4 * x + 3] = 255;
        }
    }
}

static int post(ANativeWindow *window, const AVFrame *f, int fmt) {
    if ((ANativeWindow_getWidth(window) != f->width ||
         ANativeWindow_getHeight(window) != f->height ||
         ANativeWindow_getFormat(window) != fmt) &&
        ANativeWindow_setBuffersGeometry(window, f->width, f->height, fmt) != 0) return 0;
    ANativeWindow_Buffer b = {0};
    if (ANativeWindow_lock(window, &b, NULL) != 0) return 0;
    int ok = b.bits && b.format == fmt && b.width == f->width && b.height == f->height &&
             b.stride >= f->width && b.stride <= 65536;
    if (ok && fmt == YV12_FORMAT) {
        ok = (b.stride & 15) == 0;
        if (ok) yv12(f, b.bits, b.stride);
    } else if (ok) {
        rgba(f, b.bits, b.stride);
    }
    return ANativeWindow_unlockAndPost(window) == 0 && ok;
}

JNIEXPORT jboolean JNICALL JNI(nativeRender)(JNIEnv *env, jclass cls,
                                              jlong frame, jobject surface) {
    (void)cls;
    if (!surface || !frame || frame == -1) return JNI_FALSE;
    const AVFrame *f = AS_PTR(AVFrame, frame);
    ANativeWindow *window = ANativeWindow_fromSurface(env, surface);
    if (!window) return JNI_FALSE;
    int ok = 0;
    int rgb_active = ANativeWindow_getFormat(window) == WINDOW_FORMAT_RGBA_8888 &&
        ANativeWindow_getWidth(window) == f->width && ANativeWindow_getHeight(window) == f->height;
    if (!rgb_active && ((f->width | f->height) & 1) == 0) ok = post(window, f, YV12_FORMAT);
    if (!ok) ok = post(window, f, WINDOW_FORMAT_RGBA_8888);
    ANativeWindow_release(window);
    return ok ? JNI_TRUE : JNI_FALSE;
}
