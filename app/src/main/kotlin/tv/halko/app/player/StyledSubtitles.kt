// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegSubtitleExtractorsFactory
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.withFfmpegSubtitles

/**
 * ASS / SSA subtitles drawn as authored, by libass (positions, fonts, colours, outlines, signs, karaoke, animation),
 * with fonts attached to a Matroska file. Libass draws pictures, so Halko's own subtitle style can't change them;
 * every other subtitle format keeps the usual text path and the viewer's style.
 *
 * When the native library doesn't load, or the viewer turns this off, ASS / SSA is shown as text the way it was
 * before: the player is built exactly as without this.
 */
@UnstableApi
object StyledSubtitles {

    /** Libass ships inside the FFmpeg extension: it loads with the audio decoders or not at all. */
    fun enabled(asAuthored: Boolean): Boolean = use(asAuthored, AudioOutput.ffmpegAvailable)

    internal fun use(asAuthored: Boolean, libraryLoaded: Boolean): Boolean = asAuthored && libraryLoaded

    /**
     * Media sources that leave ASS / SSA tracks (embedded, and sidecar files) unparsed for libass and read a Matroska
     * file's attached fonts. Pass the same [data] factory the player uses, so sidecars get the server's headers.
     */
    fun mediaSourceFactory(data: DataSource.Factory): MediaSource.Factory {
        val defaults = DefaultMediaSourceFactory(data, FfmpegSubtitleExtractorsFactory())
        val factory = defaults.withFfmpegSubtitles(data)
        // The extension would also take PGS, VobSub and DVB pictures; those stay with the player's own parsers.
        defaults.setSubtitleParserFactory(parsersExceptAss())
        return factory
    }

    /** Media3's subtitle parsers for everything but ASS / SSA. */
    internal fun parsersExceptAss(): SubtitleParser.Factory {
        val parsers = DefaultSubtitleParserFactory()
        return object : SubtitleParser.Factory by parsers {
            override fun supportsFormat(format: Format): Boolean =
                format.sampleMimeType != MimeTypes.TEXT_SSA && parsers.supportsFormat(format)
        }
    }
}
