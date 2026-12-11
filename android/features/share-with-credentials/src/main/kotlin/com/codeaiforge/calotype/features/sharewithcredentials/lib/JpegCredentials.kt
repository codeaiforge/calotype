// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.sharewithcredentials.lib

import java.io.ByteArrayOutputStream

private const val MARKER = 0xFF
private const val SOI = 0xD8
private const val SOS = 0xDA
private const val APP11 = 0xEB
private const val TEM = 0x01
private val RST = 0xD0..0xD7
private const val BYTE = 0xFF
private const val SHIFT = 8

/** Marker (2 bytes) and length (2 bytes) come before a segment's payload. */
private const val HEADER = 4

/** C2PA's JUMBF boxes sit in APP11 segments whose payload starts with the "JP" identifier. */
private const val J = 'J'.code
private const val P = 'P'.code

/** True when [jpeg] carries a C2PA manifest (Content Credentials). */
internal fun hasCredentials(jpeg: ByteArray): Boolean = segments(jpeg).any { it.isC2pa(jpeg) }

/**
 * [jpeg] without its Content Credentials: the APP11 segments holding the C2PA manifest are left
 * out, every other byte stays (no re-encoding). A JPEG that cannot be parsed comes back as is.
 */
internal fun withoutCredentials(jpeg: ByteArray): ByteArray {
    val segments = segments(jpeg)
    if (segments.none { it.isC2pa(jpeg) }) return jpeg
    val out = ByteArrayOutputStream(jpeg.size)
    out.write(jpeg, 0, 2)
    var from = 2
    for (s in segments) {
        if (s.isC2pa(jpeg)) {
            out.write(jpeg, from, s.start - from)
            from = s.end
        }
    }
    out.write(jpeg, from, jpeg.size - from)
    return out.toByteArray()
}

/** One marker segment: [start] at its 0xFF, [end] just past its payload. */
private class Segment(val marker: Int, val start: Int, val end: Int) {
    fun isC2pa(jpeg: ByteArray): Boolean {
        val id = start + HEADER
        return marker == APP11 && end > id + 1 && jpeg.u8(id) == J && jpeg.u8(id + 1) == P
    }
}

private fun ByteArray.u8(i: Int) = this[i].toInt() and BYTE

/** The header segments up to the image data (start of scan); empty if [jpeg] is not a JPEG. */
private fun segments(jpeg: ByteArray): List<Segment> {
    if (jpeg.size < 4 || jpeg.u8(0) != MARKER || jpeg.u8(1) != SOI) return emptyList()
    val found = mutableListOf<Segment>()
    var i = 2
    while (i + 4 <= jpeg.size && jpeg.u8(i) == MARKER) {
        val marker = jpeg.u8(i + 1)
        when {
            marker == MARKER -> i++ // fill byte
            marker == TEM || marker in RST -> i += 2
            marker == SOS -> break
            else -> {
                val end = i + 2 + ((jpeg.u8(i + 2) shl SHIFT) or jpeg.u8(i + 3))
                if (end > jpeg.size) return emptyList()
                found += Segment(marker, i, end)
                i = end
            }
        }
    }
    return found
}
