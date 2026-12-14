// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * LGPL FFmpeg ASF demux for Phosphor. Reads a whole file from memory and
 * returns the audio packets libavcodec expects. No GPL or nonfree code.
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

extern "C" {
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavformat/avio.h>
#include <libavutil/avutil.h>
#include <libavutil/mem.h>
}

#include "ffmpeg_asf.h"

struct WmaAsf {
    AVFormatContext *fmt;
    AVIOContext *avio;
    uint8_t *data;
    int64_t size;
    int64_t pos;
    int audio;
    int64_t last_pts;
    int last_key;
    char codec[32];
    int sample_rate;
    int channels;
    int block_align;
    int64_t bit_rate;
    uint8_t *extra;
    int extra_size;
    int64_t duration_us;
};

static int read_cb(void *opaque, uint8_t *buf, int buf_size) {
    WmaAsf *w = (WmaAsf *)opaque;
    if (w->pos >= w->size) return AVERROR_EOF;
    int64_t remain = w->size - w->pos;
    int n = buf_size;
    if ((int64_t)n > remain) n = (int)remain;
    memcpy(buf, w->data + w->pos, (size_t)n);
    w->pos += n;
    return n;
}

static int64_t seek_cb(void *opaque, int64_t offset, int whence) {
    WmaAsf *w = (WmaAsf *)opaque;
    if (whence & AVSEEK_SIZE) return w->size;
    whence &= ~AVSEEK_FORCE;
    int64_t pos;
    if (whence == SEEK_SET) pos = offset;
    else if (whence == SEEK_CUR) pos = w->pos + offset;
    else if (whence == SEEK_END) pos = w->size + offset;
    else return AVERROR(EINVAL);
    if (pos < 0 || pos > w->size) return AVERROR(EINVAL);
    w->pos = pos;
    return pos;
}

static void free_io(WmaAsf *w) {
    if (!w->avio) return;
    uint8_t *buf = w->avio->buffer;
    avio_context_free(&w->avio);
    av_freep(&buf);
}

static const char *codec_name(enum AVCodecID id) {
    switch (id) {
        case AV_CODEC_ID_WMAV1: return "wmav1";
        case AV_CODEC_ID_WMAV2: return "wmav2";
        case AV_CODEC_ID_WMAPRO: return "wmapro";
        case AV_CODEC_ID_WMALOSSLESS: return "wmalossless";
        default: return NULL;
    }
}

static char last_error[256] = "ok";

static void set_error(const char *msg) {
    snprintf(last_error, sizeof(last_error), "%s", msg ? msg : "");
}

static void set_av(const char *what, int err) {
    char buf[160];
    av_strerror(err, buf, sizeof(buf));
    snprintf(last_error, sizeof(last_error), "%s (%s)", what, buf);
}

static void fail_open(WmaAsf *w) {
    if (w->fmt) avformat_close_input(&w->fmt);
    free_io(w);
    free(w->data);
    free(w->extra);
    free(w);
}

WmaAsf *wma_asf_open(const uint8_t *data, int64_t size) {
    if (!data || size < 16) {
        set_error("file shorter than an ASF header");
        return NULL;
    }
    WmaAsf *w = (WmaAsf *)calloc(1, sizeof(*w));
    if (!w) {
        set_error("out of memory");
        return NULL;
    }
    w->audio = -1;
    w->data = (uint8_t *)malloc((size_t)size);
    if (!w->data) {
        free(w);
        set_error("out of memory");
        return NULL;
    }
    memcpy(w->data, data, (size_t)size);
    w->size = size;

    w->fmt = avformat_alloc_context();
    uint8_t *io_buf = (uint8_t *)av_malloc(8192);
    if (!w->fmt || !io_buf) {
        av_free(io_buf);
        if (w->fmt) avformat_free_context(w->fmt);
        w->fmt = NULL;
        set_error("avformat_alloc_context failed");
        fail_open(w);
        return NULL;
    }
    w->avio = avio_alloc_context(io_buf, 8192, 0, w, read_cb, NULL, seek_cb);
    if (!w->avio) {
        av_free(io_buf);
        set_error("avio_alloc_context failed");
        fail_open(w);
        return NULL;
    }
    w->fmt->pb = w->avio;
    w->fmt->flags |= AVFMT_FLAG_CUSTOM_IO;

    const AVInputFormat *ifmt = av_find_input_format("asf");
    if (!ifmt) {
        set_error("asf demuxer is not in this FFmpeg build");
        fail_open(w);
        return NULL;
    }
    // NULL filename keeps custom IO. An empty string can be treated as a path.
    int ret = avformat_open_input(&w->fmt, NULL, ifmt, NULL);
    if (ret < 0) {
        set_av("avformat_open_input", ret);
        fail_open(w);
        return NULL;
    }
    ret = avformat_find_stream_info(w->fmt, NULL);
    if (ret < 0) {
        set_av("avformat_find_stream_info", ret);
        fail_open(w);
        return NULL;
    }
    int audio = av_find_best_stream(w->fmt, AVMEDIA_TYPE_AUDIO, -1, -1, NULL, 0);
    if (audio < 0) {
        set_av("no audio stream", audio);
        fail_open(w);
        return NULL;
    }
    AVStream *st = w->fmt->streams[audio];
    const char *name = codec_name(st->codecpar->codec_id);
    if (!name) {
        snprintf(last_error, sizeof(last_error), "unsupported codec id %d",
                 (int)st->codecpar->codec_id);
        fail_open(w);
        return NULL;
    }
    w->audio = audio;
    snprintf(w->codec, sizeof(w->codec), "%s", name);
    w->sample_rate = st->codecpar->sample_rate > 0 ? st->codecpar->sample_rate : 44100;
    w->channels = st->codecpar->ch_layout.nb_channels > 0 ? st->codecpar->ch_layout.nb_channels : 2;
    w->block_align = st->codecpar->block_align;
    w->bit_rate = st->codecpar->bit_rate;
    if (st->codecpar->extradata && st->codecpar->extradata_size > 0) {
        w->extra_size = st->codecpar->extradata_size;
        w->extra = (uint8_t *)malloc((size_t)w->extra_size);
        if (!w->extra) {
            set_error("out of memory");
            fail_open(w);
            return NULL;
        }
        memcpy(w->extra, st->codecpar->extradata, (size_t)w->extra_size);
    }
    if (w->fmt->duration > 0 && w->fmt->duration != AV_NOPTS_VALUE) {
        w->duration_us = w->fmt->duration;
    }
    av_seek_frame(w->fmt, audio, 0, AVSEEK_FLAG_BACKWARD);
    set_error("ok");
    return w;
}

const char *wma_asf_last_error(void) { return last_error; }

void wma_asf_close(WmaAsf *w) {
    if (!w) return;
    if (w->fmt) avformat_close_input(&w->fmt);
    free_io(w);
    free(w->data);
    free(w->extra);
    free(w);
}

const char *wma_asf_codec(const WmaAsf *w) { return w ? w->codec : ""; }
int wma_asf_sample_rate(const WmaAsf *w) { return w ? w->sample_rate : 0; }
int wma_asf_channels(const WmaAsf *w) { return w ? w->channels : 0; }
int wma_asf_block_align(const WmaAsf *w) { return w ? w->block_align : 0; }
int64_t wma_asf_bit_rate(const WmaAsf *w) { return w ? w->bit_rate : 0; }
int64_t wma_asf_duration_us(const WmaAsf *w) { return w ? w->duration_us : 0; }
const uint8_t *wma_asf_extra(const WmaAsf *w, int *size) {
    if (size) *size = w ? w->extra_size : 0;
    return w ? w->extra : NULL;
}
int64_t wma_asf_pts_us(const WmaAsf *w) { return w ? w->last_pts : 0; }
int wma_asf_is_key(const WmaAsf *w) { return w ? w->last_key : 0; }

int wma_asf_seek(WmaAsf *w, int64_t time_us) {
    if (!w || !w->fmt || w->audio < 0) return -1;
    AVStream *st = w->fmt->streams[w->audio];
    int64_t ts = av_rescale_q(time_us < 0 ? 0 : time_us, AV_TIME_BASE_Q, st->time_base);
    int ret = av_seek_frame(w->fmt, w->audio, ts, AVSEEK_FLAG_BACKWARD);
    return ret < 0 ? -1 : 0;
}

int wma_asf_read(WmaAsf *w, uint8_t **out, int *out_size) {
    if (out) *out = NULL;
    if (out_size) *out_size = 0;
    if (!w || !w->fmt) return -1;
    AVPacket *pkt = av_packet_alloc();
    if (!pkt) return -1;
    while (1) {
        int ret = av_read_frame(w->fmt, pkt);
        if (ret < 0) {
            av_packet_free(&pkt);
            return 0;
        }
        if (pkt->stream_index != w->audio || pkt->size <= 0) {
            av_packet_unref(pkt);
            continue;
        }
        AVStream *st = w->fmt->streams[w->audio];
        int64_t pts = pkt->pts == AV_NOPTS_VALUE ? pkt->dts : pkt->pts;
        if (pts == AV_NOPTS_VALUE) w->last_pts = 0;
        else w->last_pts = av_rescale_q(pts, st->time_base, AV_TIME_BASE_Q);
        w->last_key = (pkt->flags & AV_PKT_FLAG_KEY) ? 1 : 0;
        uint8_t *copy = (uint8_t *)malloc((size_t)pkt->size);
        if (!copy) {
            av_packet_free(&pkt);
            return -1;
        }
        memcpy(copy, pkt->data, (size_t)pkt->size);
        if (out) *out = copy;
        if (out_size) *out_size = pkt->size;
        av_packet_free(&pkt);
        return 1;
    }
}
