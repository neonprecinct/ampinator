// SPDX-License-Identifier: GPL-3.0-or-later

/* Host check: demux a .wma and decode a few packets with the same LGPL build. */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include <libavcodec/avcodec.h>
#include <libavutil/channel_layout.h>
#include <libavutil/samplefmt.h>

#include "ffmpeg_asf.h"

static int decode_file(const char *path) {
    FILE *f = fopen(path, "rb");
    if (!f) {
        fprintf(stderr, "open %s failed\n", path);
        return 1;
    }
    fseek(f, 0, SEEK_END);
    long size = ftell(f);
    fseek(f, 0, SEEK_SET);
    uint8_t *data = (uint8_t *)malloc((size_t)size);
    if (!data || fread(data, 1, (size_t)size, f) != (size_t)size) {
        fprintf(stderr, "read %s failed\n", path);
        fclose(f);
        free(data);
        return 1;
    }
    fclose(f);
    WmaAsf *w = wma_asf_open(data, size);
    free(data);
    if (!w) {
        fprintf(stderr, "demux %s failed\n", path);
        return 1;
    }
    int extra_size = 0;
    const uint8_t *extra = wma_asf_extra(w, &extra_size);
    printf("%s codec=%s rate=%d ch=%d extra=%d duration_us=%lld\n",
           path, wma_asf_codec(w), wma_asf_sample_rate(w), wma_asf_channels(w),
           extra_size, (long long)wma_asf_duration_us(w));
    const AVCodec *codec = avcodec_find_decoder_by_name(wma_asf_codec(w));
    if (!codec) {
        fprintf(stderr, "decoder missing %s\n", wma_asf_codec(w));
        wma_asf_close(w);
        return 1;
    }
    AVCodecContext *ctx = avcodec_alloc_context3(codec);
    ctx->sample_rate = wma_asf_sample_rate(w);
    ctx->block_align = wma_asf_block_align(w);
    av_channel_layout_default(&ctx->ch_layout, wma_asf_channels(w));
    if (extra && extra_size > 0) {
        ctx->extradata_size = extra_size;
        ctx->extradata = (uint8_t *)av_mallocz((size_t)extra_size + AV_INPUT_BUFFER_PADDING_SIZE);
        memcpy(ctx->extradata, extra, (size_t)extra_size);
    }
    if (avcodec_open2(ctx, codec, NULL) < 0) {
        fprintf(stderr, "avcodec_open2 failed for %s\n", path);
        avcodec_free_context(&ctx);
        wma_asf_close(w);
        return 1;
    }
    int packets = 0;
    int samples = 0;
    while (packets < 50) {
        uint8_t *pkt = NULL;
        int pkt_size = 0;
        int rc = wma_asf_read(w, &pkt, &pkt_size);
        if (rc == 0) break;
        if (rc < 0 || !pkt) {
            fprintf(stderr, "read error %s\n", path);
            free(pkt);
            avcodec_free_context(&ctx);
            wma_asf_close(w);
            return 1;
        }
        AVPacket *avpkt = av_packet_alloc();
        avpkt->data = pkt;
        avpkt->size = pkt_size;
        int sent = avcodec_send_packet(ctx, avpkt);
        av_packet_free(&avpkt);
        free(pkt);
        if (sent < 0) {
            fprintf(stderr, "send_packet %d on %s\n", sent, path);
            avcodec_free_context(&ctx);
            wma_asf_close(w);
            return 1;
        }
        packets++;
        AVFrame *frame = av_frame_alloc();
        while (avcodec_receive_frame(ctx, frame) == 0) {
            samples += frame->nb_samples;
            av_frame_unref(frame);
        }
        av_frame_free(&frame);
    }
    printf("%s packets=%d samples=%d\n", path, packets, samples);
    avcodec_free_context(&ctx);
    wma_asf_close(w);
    if (packets < 1 || samples < 100) {
        fprintf(stderr, "too little audio from %s\n", path);
        return 1;
    }
    return 0;
}

int main(int argc, char **argv) {
    if (argc < 2) {
        fprintf(stderr, "usage: wma_asf_test file.wma ...\n");
        return 2;
    }
    int failed = 0;
    for (int i = 1; i < argc; i++) failed |= decode_file(argv[i]);
    return failed;
}
