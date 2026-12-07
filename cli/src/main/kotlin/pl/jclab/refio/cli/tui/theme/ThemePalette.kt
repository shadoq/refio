package pl.jclab.refio.cli.tui.theme

/**
 * One colour theme: an RGB value for every [ThemeColor] token. The TUI draws text and frames in these
 * colours on the terminal's own background, so a [light] theme is meant for a terminal with a light
 * background. Chosen with `/theme <name>` or in Settings > Theme, stored as `ui.tui_theme`.
 */
class ThemePalette(val name: String, val description: String, val light: Boolean, private val colours: Map<ThemeColor, Int>) {

    init {
        require(colours.keys == ThemeColor.entries.toSet()) { "Theme $name must set every colour" }
    }

    fun rgb(color: ThemeColor): Int = colours.getValue(color)

    /** The xterm-256 index for a terminal without truecolor; the default theme keeps its hand-picked ones. */
    fun xterm256(color: ThemeColor): Int = if (this === DEFAULT) color.xterm256 else nearestXterm256(rgb(color))

    companion object {
        private fun palette(name: String, description: String, light: Boolean = false, vararg rgb: Int): ThemePalette {
            val tokens = listOf(
                ThemeColor.BG, ThemeColor.SURFACE2, ThemeColor.SELECTION, ThemeColor.FRAME, ThemeColor.TEXT, ThemeColor.DIM,
                ThemeColor.ACCENT, ThemeColor.OK, ThemeColor.WARN, ThemeColor.ERR, ThemeColor.INFO, ThemeColor.TEAL, ThemeColor.VIOLET,
            )
            require(rgb.size == tokens.size) { "Theme $name: ${rgb.size} colours for ${tokens.size} tokens" }
            return ThemePalette(name, description, light, tokens.zip(rgb.toList()).toMap())
        }

        //                                       bg        surface2  selection frame     text      dim       accent    ok        warn      err       info      teal      violet
        val DEFAULT = ThemePalette("default", "Refio: warm cream on dark", false, ThemeColor.entries.associateWith { it.rgb })
        private val NORD = palette("nord", "Arctic blues and frost", false,
            0x2E3440, 0x3B4252, 0x434C5E, 0x4C566A, 0xD8DEE9, 0x7B88A1, 0xECEFF4, 0xA3BE8C, 0xEBCB8B, 0xBF616A, 0x81A1C1, 0x8FBCBB, 0xB48EAD)
        private val DRACULA = palette("dracula", "Purple night, vivid accents", false,
            0x282A36, 0x21222C, 0x44475A, 0x565970, 0xF8F8F2, 0x7D8AC0, 0xFF79C6, 0x50FA7B, 0xFFB86C, 0xFF5555, 0x8BE9FD, 0x80FFEA, 0xBD93F9)
        private val GRUVBOX = palette("gruvbox", "Retro warm browns", false,
            0x282828, 0x32302F, 0x3C3836, 0x504945, 0xEBDBB2, 0x928374, 0xFBF1C7, 0xB8BB26, 0xFABD2F, 0xFB4934, 0x83A598, 0x8EC07C, 0xD3869B)
        private val TOKYO_NIGHT = palette("tokyo-night", "Deep blue city lights", false,
            0x1A1B26, 0x16161E, 0x283457, 0x3B4261, 0xC0CAF5, 0x737AA2, 0x7AA2F7, 0x9ECE6A, 0xE0AF68, 0xF7768E, 0x7DCFFF, 0x73DACA, 0xBB9AF7)
        private val CATPPUCCIN = palette("catppuccin", "Soft pastels (mocha)", false,
            0x1E1E2E, 0x181825, 0x313244, 0x45475A, 0xCDD6F4, 0x9399B2, 0xF5E0DC, 0xA6E3A1, 0xF9E2AF, 0xF38BA8, 0x89B4FA, 0x94E2D5, 0xCBA6F7)
        private val ONE_DARK = palette("one-dark", "Balanced editor classic", false,
            0x282C34, 0x21252B, 0x3E4451, 0x4B5263, 0xABB2BF, 0x7F848E, 0xDCDFE4, 0x98C379, 0xD19A66, 0xE06C75, 0x61AFEF, 0x56B6C2, 0xC678DD)
        private val MONOKAI = palette("monokai", "High-energy neon", false,
            0x272822, 0x1E1F1C, 0x49483E, 0x57584F, 0xF8F8F2, 0x90908A, 0xE6DB74, 0xA6E22E, 0xFD971F, 0xF92672, 0x66D9EF, 0xA1EFE4, 0xAE81FF)
        private val EVERFOREST = palette("everforest", "Calm forest greens", false,
            0x2D353B, 0x272E33, 0x3D484D, 0x475258, 0xD3C6AA, 0x859289, 0xE69875, 0xA7C080, 0xDBBC7F, 0xE67E80, 0x7FBBB3, 0x83C092, 0xD699B6)
        private val SOLARIZED_LIGHT = palette("solarized-light", "For a light terminal: cream and ink", true,
            0xFDF6E3, 0xEEE8D5, 0xE4DDC8, 0x93A1A1, 0x475B62, 0x839496, 0x073642, 0x859900, 0xB58900, 0xDC322F, 0x268BD2, 0x2AA198, 0x6C71C4)
        private val GITHUB_LIGHT = palette("github-light", "For a light terminal: crisp white", true,
            0xFFFFFF, 0xF6F8FA, 0xDDF4FF, 0xD0D7DE, 0x1F2328, 0x656D76, 0x0550AE, 0x1A7F37, 0x9A6700, 0xCF222E, 0x0969DA, 0x1B7C83, 0x8250DF)

        /** Every theme, the default first. */
        val ALL: List<ThemePalette> = listOf(
            DEFAULT, NORD, DRACULA, GRUVBOX, TOKYO_NIGHT, CATPPUCCIN, ONE_DARK, MONOKAI, EVERFOREST, SOLARIZED_LIGHT, GITHUB_LIGHT,
        )

        val NAMES: List<String> = ALL.map { it.name }

        /** The theme called [name] (case and `_`/space for `-` ignored), or null when there is none. */
        fun find(name: String?): ThemePalette? {
            val key = name?.trim()?.lowercase()?.replace('_', '-')?.replace(' ', '-') ?: return null
            return ALL.firstOrNull { it.name == key }
        }

        /** The theme called [name], or the default for a missing or unknown name. */
        fun byName(name: String?): ThemePalette = find(name) ?: DEFAULT

        private val CUBE = intArrayOf(0, 95, 135, 175, 215, 255)

        /** Nearest colour of the xterm-256 palette: the 6x6x6 cube or the grey ramp, whichever is closer. */
        internal fun nearestXterm256(rgb: Int): Int {
            val r = (rgb shr 16) and 0xFF
            val g = (rgb shr 8) and 0xFF
            val b = rgb and 0xFF
            fun cubeIndex(v: Int) = CUBE.indices.minBy { kotlin.math.abs(CUBE[it] - v) }
            val (ri, gi, bi) = Triple(cubeIndex(r), cubeIndex(g), cubeIndex(b))
            val cube = 16 + 36 * ri + 6 * gi + bi
            val cubeDistance = distance(r, g, b, CUBE[ri], CUBE[gi], CUBE[bi])
            val grey = ((r + g + b) / 3 - 8).coerceIn(0, 238) / 10
            val greyValue = 8 + grey * 10
            val greyDistance = distance(r, g, b, greyValue, greyValue, greyValue)
            return if (greyDistance < cubeDistance) 232 + grey else cube
        }

        private fun distance(r1: Int, g1: Int, b1: Int, r2: Int, g2: Int, b2: Int): Int =
            (r1 - r2) * (r1 - r2) + (g1 - g2) * (g1 - g2) + (b1 - b2) * (b1 - b2)
    }
}
