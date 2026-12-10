// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.update

/**
 * Turns a release's notes, written in Markdown, into plain text for the update screens: headings lose their marks and
 * sit directly above their list, points start with a bullet, wrapped lines are joined, and links keep only their text.
 * The download instructions are left out, because in the app the update installs itself.
 */
internal object UpdateNotes {
    private val heading = Regex("""^#{1,6}\s+""")
    private val bullet = Regex("""^[-*+]\s+""")
    private val numbered = Regex("""^\d+[.)]\s+""")
    private val rule = Regex("""^([-*_])(\s*\1){2,}$""")
    private val closingHashes = Regex("""\s+#+$""")
    private val image = Regex("""!\[([^\]]*)]\([^)]*\)""")
    private val link = Regex("""\[([^\]]+)]\([^)]*\)""")
    private val autolink = Regex("""<(https?://[^>\s]+)>""")
    private val marks = Regex("""\*\*|__|`""")
    private const val INSTALL = "**Install:**"

    private class Block(val lines: MutableList<String>, val headed: Boolean)

    /**
     * [plain], at most [UpdateSources.MAX_NOTES_CHARS] long. The text is cut before it is cleaned, with room to spare for
     * the markup taken out, so a very long answer isn't read through in full.
     */
    fun plainShort(markdown: String): String =
        plain(markdown.take(UpdateSources.MAX_NOTES_CHARS * 2)).take(UpdateSources.MAX_NOTES_CHARS)

    fun plain(markdown: String): String {
        val blocks = mutableListOf<Block>()
        var current: Block? = null
        fun end() { current = null }
        fun add(line: String) {
            val block = current ?: Block(mutableListOf(), headed = false).also { blocks += it; current = it }
            block.lines += line
        }

        for (raw in markdown.replace("\r", "").lines()) {
            val line = raw.trim()
            val block = current
            when {
                // A blank line just under a heading keeps the heading with what follows.
                line.isEmpty() -> if (block == null || !(block.headed && block.lines.size == 1)) end()
                rule.matches(line) -> end()
                heading.containsMatchIn(line) -> Block(mutableListOf(closingHashes.replace(heading.replace(line, ""), "")), headed = true)
                    .also { blocks += it; current = it }
                // The download instructions are a paragraph of their own, wherever they sit, so they can be left out.
                line.startsWith(INSTALL) -> { end(); add(line) }
                bullet.containsMatchIn(line) -> add("• " + bullet.replace(line, ""))
                numbered.containsMatchIn(line) -> add(line)
                // Text under a heading starts its own line; anywhere else it carries on the line above.
                block == null || (block.headed && block.lines.size == 1) -> add(line)
                else -> block.lines[block.lines.lastIndex] = block.lines.last() + " " + line
            }
        }

        return blocks
            .map { block -> block.lines.filterNot { it.startsWith(INSTALL) } }
            .filter { it.isNotEmpty() }
            .joinToString("\n\n") { lines -> lines.joinToString("\n") { inline(it) } }
            .trim()
    }

    private fun inline(line: String): String {
        val text = autolink.replace(link.replace(image.replace(line, "$1"), "$1"), "$1")
        return marks.replace(text, "")
    }
}
