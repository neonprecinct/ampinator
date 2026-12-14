// SPDX-License-Identifier: GPL-3.0-or-later

#ifndef PHOSPHOR_FFMPEG_ASF_H
#define PHOSPHOR_FFMPEG_ASF_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct WmaAsf WmaAsf;

WmaAsf *wma_asf_open(const uint8_t *data, int64_t size);
const char *wma_asf_last_error(void);
void wma_asf_close(WmaAsf *w);
const char *wma_asf_codec(const WmaAsf *w);
int wma_asf_sample_rate(const WmaAsf *w);
int wma_asf_channels(const WmaAsf *w);
int wma_asf_block_align(const WmaAsf *w);
int64_t wma_asf_bit_rate(const WmaAsf *w);
int64_t wma_asf_duration_us(const WmaAsf *w);
const uint8_t *wma_asf_extra(const WmaAsf *w, int *size);
int wma_asf_seek(WmaAsf *w, int64_t time_us);
/* 1 = packet, 0 = end, -1 = error. *out is malloc'd. */
int wma_asf_read(WmaAsf *w, uint8_t **out, int *out_size);
int64_t wma_asf_pts_us(const WmaAsf *w);
int wma_asf_is_key(const WmaAsf *w);

#ifdef __cplusplus
}
#endif

#endif
