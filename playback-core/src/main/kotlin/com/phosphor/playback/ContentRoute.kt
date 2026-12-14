// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

/**
 * How a URI should be opened. MediaStore and the document picker hand out
 * `content://` rows with no file extension, and the resolver MIME may be
 * missing or not `audio/x-ms-wma`. The ASF header decides. The extension,
 * including `.WMA`, is only a label.
 */
object ContentRoute {
    fun copyContentAsf(scheme: String?, header: ByteArray?): Boolean {
        if (!scheme.equals("content", ignoreCase = true)) return false
        return header != null && AsfSniff.isAsf(header)
    }

    fun wmaExtension(nameOrUri: String): Boolean {
        val leaf = nameOrUri.substringAfterLast('/').substringBefore('?').substringBefore('#')
        val ext = leaf.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        return ext == "wma"
    }

    /**
     * Skip the byte sniff for a content URI that is already a known non-WMA
     * audio type and does not carry a WMA name. An empty MIME still sniffs,
     * because MediaStore often leaves WMA untyped.
     */
    fun shouldSniffContent(mime: String?, nameOrUri: String): Boolean {
        if (wmaExtension(nameOrUri)) return true
        val type = mime?.lowercase()?.substringBefore(';')?.trim().orEmpty()
        if (type.isEmpty() || type == "application/octet-stream" || type == "binary/octet-stream") return true
        return type.contains("wma") || type.contains("asf")
    }
}
