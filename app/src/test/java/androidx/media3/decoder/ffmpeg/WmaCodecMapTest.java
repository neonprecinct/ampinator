// SPDX-License-Identifier: GPL-3.0-or-later

package androidx.media3.decoder.ffmpeg;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** getCodecName does not load the native library. */
public class WmaCodecMapTest {
  @Test
  public void wmaMimesMapToTheBundledDecoders() {
    assertEquals("wmav2", FfmpegLibrary.getCodecName("audio/x-ms-wma"));
    assertEquals("wmav2", FfmpegLibrary.getCodecName("audio/wma"));
    assertEquals("wmav2", FfmpegLibrary.getCodecName("audio/x-ms-asf"));
    assertEquals("wmav2", FfmpegLibrary.getCodecName("application/x-ms-wma"));
    assertEquals("wmav1", FfmpegLibrary.getCodecName("audio/x-ms-wma-v1"));
    assertEquals("wmapro", FfmpegLibrary.getCodecName("audio/x-ms-wmapro"));
    assertEquals("wmalossless", FfmpegLibrary.getCodecName("audio/x-ms-wma-lossless"));
    assertNull(FfmpegLibrary.getCodecName("application/octet-stream"));
  }
}
