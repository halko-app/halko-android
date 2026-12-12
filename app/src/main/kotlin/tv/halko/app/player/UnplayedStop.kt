// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import tv.halko.app.provider.PlaybackSession

/**
 * Where a session that never played is closed: where the session itself starts, on the title's timeline. That is the
 * resume point the server chose when the request named none, so a stop at 0 can't make the server forget it.
 */
internal fun unplayedStopMs(s: PlaybackSession): Long = s.startPositionMs + s.timelineOffsetMs
