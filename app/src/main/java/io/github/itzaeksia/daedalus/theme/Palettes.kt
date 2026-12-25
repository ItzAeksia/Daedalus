package io.github.itzaeksia.daedalus.theme

/**
 * The sixteen Ogma themes in Kotlin, copied from the colours in Ogma's page.css. Plain numbers with no
 * Android in them, so other apps can take this file as it is.
 */
enum class Palette(
    val label: String,
    val feel: String,
    val dark: Boolean,
    val bg: Long,
    /** Cards, and cards on cards. */
    val surface: Long,
    val raised: Long,
    val line: Long,
    val text: Long,
    val muted: Long,
    /** The accent, then the second and third colours. */
    val main: Long,
    val link: Long,
    val pop: Long,
    val warn: Long,
    val bad: Long,
    /** Text on top of [main]. */
    val onAccent: Long,
    val gradient: List<Long>,
) {
    NIGHT(
        "Night", "Purple, blue and hot pink on deep indigo", dark = true,
        bg = 0xFF0D0A1F, surface = 0xFF161130, raised = 0xFF211A45, line = 0xFF312860,
        text = 0xFFEBE7FA, muted = 0xFFA9A1D1,
        main = 0xFFAB86FF, link = 0xFF6AABFF, pop = 0xFFFF62B8,
        warn = 0xFFFFC75A, bad = 0xFFFF62B8, onAccent = 0xFF12092B,
        gradient = listOf(0xFF3F7DF0, 0xFF7F4FF0, 0xFFD9308F),
    ),
    AMOLED(
        "AMOLED", "Northern lights: emerald, cyan and lime on true black", dark = true,
        bg = 0xFF000000, surface = 0xFF081210, raised = 0xFF12241F, line = 0xFF1F3A33,
        text = 0xFFEEFAF5, muted = 0xFF93B3A8,
        main = 0xFF2FE3A0, link = 0xFF4CC9FF, pop = 0xFFCDF25A,
        warn = 0xFFFFC857, bad = 0xFFFF7A7A, onAccent = 0xFF00150D,
        gradient = listOf(0xFF0A6A88, 0xFF07764F, 0xFF4D7310),
    ),
    PHOENIX(
        "Phoenix", "Fire: ember orange, gold and flame red on charcoal", dark = true,
        bg = 0xFF17100D, surface = 0xFF231814, raised = 0xFF35241D, line = 0xFF4C352B,
        text = 0xFFF8ECE4, muted = 0xFFC0A698,
        main = 0xFFFF9447, link = 0xFFFFC65C, pop = 0xFFFF6F5E,
        warn = 0xFFFFD66B, bad = 0xFFFF7D7D, onAccent = 0xFF1F0D03,
        gradient = listOf(0xFFA8620A, 0xFFC2410C, 0xFFA81C2C),
    ),
    POSEIDON(
        "Poseidon", "Deep sea: aqua, sand and coral on navy", dark = true,
        bg = 0xFF061824, surface = 0xFF0B2433, raised = 0xFF133549, line = 0xFF1F4A62,
        text = 0xFFE6F3F7, muted = 0xFF94B6C5,
        main = 0xFF3AD6CF, link = 0xFFECD08F, pop = 0xFFFF9078,
        warn = 0xFFFFCF70, bad = 0xFFFF8585, onAccent = 0xFF001A1C,
        gradient = listOf(0xFF0B5F9E, 0xFF077380, 0xFF0B735C),
    ),
    HADES(
        "Hades", "Underworld: crimson, silver and old gold on graphite", dark = true,
        bg = 0xFF111113, surface = 0xFF1B1B1F, raised = 0xFF2A2A30, line = 0xFF3F3F47,
        text = 0xFFF1EFF0, muted = 0xFFAEABB2,
        main = 0xFFFF6B7D, link = 0xFFC9D2E3, pop = 0xFFE6B566,
        warn = 0xFFF2C166, bad = 0xFFFF8F73, onAccent = 0xFF1F0408,
        gradient = listOf(0xFF8F1230, 0xFFB01A2E, 0xFF5F5B6B),
    ),
    ARTEMIS(
        "Artemis", "Moonlit forest: moss, silver birch and amber", dark = true,
        bg = 0xFF0F1610, surface = 0xFF182219, raised = 0xFF253327, line = 0xFF39493B,
        text = 0xFFEDF3E9, muted = 0xFFA5B5A2,
        main = 0xFF9CCB6B, link = 0xFFD7DFD0, pop = 0xFFF0B54E,
        warn = 0xFFF5C462, bad = 0xFFFF8C78, onAccent = 0xFF0C1604,
        gradient = listOf(0xFF3A5F24, 0xFF3F6B2C, 0xFF7A5A12),
    ),
    ODIN(
        "Odin", "Storm: steel blue, raven grey and gold", dark = true,
        bg = 0xFF12171D, surface = 0xFF1B222A, raised = 0xFF29333E, line = 0xFF3D4A58,
        text = 0xFFEAF0F5, muted = 0xFFA3B1BE,
        main = 0xFFEFC255, link = 0xFF8FC1EE, pop = 0xFFF59A62,
        warn = 0xFFFFCF70, bad = 0xFFFF8A8A, onAccent = 0xFF1B1300,
        gradient = listOf(0xFF3C5F82, 0xFF4D5F73, 0xFF82611A),
    ),
    DIONYSUS(
        "Dionysus", "Wine: rose gold, grape and vine green on burgundy", dark = true,
        bg = 0xFF1D0C15, surface = 0xFF2A131F, raised = 0xFF3D1E2E, line = 0xFF573044,
        text = 0xFFFAEAF0, muted = 0xFFC5A1B1,
        main = 0xFFF5A98C, link = 0xFFD9A8F5, pop = 0xFFA9D17A,
        warn = 0xFFF5C26B, bad = 0xFFFF8595, onAccent = 0xFF260C06,
        gradient = listOf(0xFF7D1F4A, 0xFFA02A4F, 0xFFA5492B),
    ),
    LIGHT(
        "Light", "Sunrise: coral and orange on clean white", dark = false,
        bg = 0xFFFFFEFC, surface = 0xFFFFF3EA, raised = 0xFFFFE3D1, line = 0xFFF3CFB8,
        text = 0xFF2A1A14, muted = 0xFF755A4D,
        main = 0xFFC2400A, link = 0xFF0B57B8, pop = 0xFFC81E4A,
        warn = 0xFF8A5600, bad = 0xFFC21530, onAccent = 0xFFFFFFFF,
        gradient = listOf(0xFFAE5B06, 0xFFCF430F, 0xFFC81E4A),
    ),
    SEPIA(
        "Sepia", "Old library: forest green, brick and leather on aged paper", dark = false,
        bg = 0xFFF6ECD9, surface = 0xFFECDFC6, raised = 0xFFDFCEAE, line = 0xFFCDB98F,
        text = 0xFF35291C, muted = 0xFF67543D,
        main = 0xFF35603C, link = 0xFF85430D, pop = 0xFF98301F,
        warn = 0xFF7D4E00, bad = 0xFF98301F, onAccent = 0xFFFFF8EA,
        gradient = listOf(0xFF2F5A41, 0xFF5B5A2C, 0xFF8F3B1F),
    ),
    PERSEPHONE(
        "Persephone", "Spring: pomegranate, leaf green and blossom", dark = false,
        bg = 0xFFFFF6F7, surface = 0xFFFDE9EC, raised = 0xFFF9D7DD, line = 0xFFECBCC6,
        text = 0xFF33161F, muted = 0xFF7A525E,
        main = 0xFFA8174A, link = 0xFF2F6B3A, pop = 0xFFB8430F,
        warn = 0xFF855000, bad = 0xFFB3141F, onAccent = 0xFFFFFFFF,
        gradient = listOf(0xFF8C1D5C, 0xFFB01A4B, 0xFFB9432A),
    ),
    IRIS(
        "Iris", "Rainbow: purple, blue and hot pink on lavender", dark = false,
        bg = 0xFFF8F5FF, surface = 0xFFEEE7FF, raised = 0xFFDFD3FD, line = 0xFFC8B6F3,
        text = 0xFF1D1338, muted = 0xFF5F5287,
        main = 0xFF6D28D9, link = 0xFF1D56CF, pop = 0xFFC50D7B,
        warn = 0xFF875300, bad = 0xFFB8145C, onAccent = 0xFFFFFFFF,
        gradient = listOf(0xFF2563D9, 0xFF7434E0, 0xFFC71E86),
    ),
    APOLLO(
        "Apollo", "Sunlight: gold and sky blue on warm cream", dark = false,
        bg = 0xFFFFFBE9, surface = 0xFFFDF2C8, raised = 0xFFF8E59C, line = 0xFFE3CA6D,
        text = 0xFF2B2408, muted = 0xFF6B5C25,
        main = 0xFF7D5700, link = 0xFF0A5F9E, pop = 0xFFB03C08,
        warn = 0xFF7D5000, bad = 0xFFB3201C, onAccent = 0xFFFFFFFF,
        gradient = listOf(0xFF8A5D00, 0xFFA5520A, 0xFFB83A10),
    ),
    ATHENA(
        "Athena", "Marble: olive and bronze on cool stone", dark = false,
        bg = 0xFFF5F6F4, surface = 0xFFE9EBE6, raised = 0xFFD8DCD2, line = 0xFFBCC3B3,
        text = 0xFF20241D, muted = 0xFF5A6153,
        main = 0xFF4F6118, link = 0xFF31577D, pop = 0xFF8C4A1C,
        warn = 0xFF7A5200, bad = 0xFFA62A2A, onAccent = 0xFFFFFFFF,
        gradient = listOf(0xFF46602C, 0xFF5C6420, 0xFF86511F),
    ),
    APHRODITE(
        "Aphrodite", "Seashell: sea green and coral on pale foam", dark = false,
        bg = 0xFFF1FBF8, surface = 0xFFDFF4EE, raised = 0xFFC6E8DF, line = 0xFF9DD0C3,
        text = 0xFF10302A, muted = 0xFF456B62,
        main = 0xFF00695C, link = 0xFF97375F, pop = 0xFFB63A22,
        warn = 0xFF7D5200, bad = 0xFFB3202C, onAccent = 0xFFFFFFFF,
        gradient = listOf(0xFF00706A, 0xFF17786A, 0xFFB04A35),
    ),
    BOREAS(
        "Boreas", "North wind: navy, ice and glacier cyan", dark = false,
        bg = 0xFFF3F8FE, surface = 0xFFE2EEFB, raised = 0xFFCBDFF5, line = 0xFFA3C4E6,
        text = 0xFF0F2238, muted = 0xFF48617C,
        main = 0xFF17498F, link = 0xFF00687C, pop = 0xFF5B3FB0,
        warn = 0xFF7D5200, bad = 0xFFB0203C, onAccent = 0xFFFFFFFF,
        gradient = listOf(0xFF17498F, 0xFF1A63A8, 0xFF0B7285),
    );

    companion object {
        /** How much black goes over a gradient before white text is put on it, so small text stays readable. */
        const val GRADIENT_SHADE = 0.12f

        val darkOnes = entries.filter { it.dark }
        val lightOnes = entries.filter { !it.dark }

        fun named(name: String?, fallback: Palette): Palette = entries.firstOrNull { it.name == name } ?: fallback
    }
}
