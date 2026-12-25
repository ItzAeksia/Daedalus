package io.github.itzaeksia.daedalus.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Daedalus's own line icons, drawn on a 24 by 24 grid. */
enum class Glyph(private val lines: String) {
    SETTINGS("M4 7H13 M19 7H20 M4 17H5 M11 17H20 M16 4.5A2.5 2.5 0 1 0 16 9.5A2.5 2.5 0 1 0 16 4.5Z M8 14.5A2.5 2.5 0 1 0 8 19.5A2.5 2.5 0 1 0 8 14.5Z"),
    BACK("M19 12H5 M11 6L5 12L11 18"),
    CLOSE("M6 6L18 18 M18 6L6 18"),
    CHECK("M5 12.5L10 17.5L19 7"),
    CHEVRON("M9 5.5L15.5 12L9 18.5"),
    LOCK("M5.5 10.5H18.5V20H5.5Z M8.5 10.5V7.5A3.5 3.5 0 0 1 15.5 7.5V10.5 M12 14V16.5"),
    EDIT("M4.5 19.5L5.5 15.5L16 5A2.1 2.1 0 0 1 19 8L8.5 18.5Z M14 7L17 10"),
    LINK("M10 14L20 4 M14 4H20V10 M18 14V20H4V6H10"),
    OPEN("M3.5 19V5.5H9.5L11.5 8H20.5V19Z M12 16.5V11.5 M9.5 14L12 11.5L14.5 14"),
    HIDE("M3 12C5.5 7.5 8.5 5.5 12 5.5C15.5 5.5 18.5 7.5 21 12C18.5 16.5 15.5 18.5 12 18.5C8.5 18.5 5.5 16.5 3 12Z M4.5 4.5L19.5 19.5"),
    TEXT("M5 7.5V5H19V7.5 M12 5V19 M9 19H15"),
    PLUS("M12 5V19 M5 12H19"),
    MINUS("M5 12H19"),
    CAMERA("M3.5 7.5H7.5L9 5H15L16.5 7.5H20.5V19H3.5Z M12 9.5A3.5 3.5 0 1 0 12 16.5A3.5 3.5 0 1 0 12 9.5Z"),
    PHOTO("M3.5 5H20.5V19H3.5Z M3.5 16L9 11L13 15L15.5 12.5L20.5 17 M15.5 8.5V8.6"),
    TURN("M19 12A7 7 0 1 1 16.5 6.6 M17 3V7H13"),
    BIN("M4.5 7H19.5 M9 7V4.5H15V7 M6.5 7L7.5 20H16.5L17.5 7 M10 11V16 M14 11V16"),
    UNDO("M8.5 5L4.5 9L8.5 13 M4.5 9H14A5 5 0 0 1 14 19H8"),
    REDO("M15.5 5L19.5 9L15.5 13 M19.5 9H10A5 5 0 0 0 10 19H16"),
    SAVE("M12 4V15 M7.5 11L12 15.5L16.5 11 M4.5 15.5V20H19.5V15.5"),
    LOOK("M12 3.5A8.5 8.5 0 0 0 12 20.5C13.8 20.5 14 19 13.3 18C12.5 16.7 13.4 15 15 15H17.5A3 3 0 0 0 20.5 12A8.5 8.5 0 0 0 12 3.5Z M8 11V11.1 M11 7.5V7.6 M15.5 8.5V8.6"),
    ;

    val image: ImageVector by lazy {
        ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = PathParser().parsePathString(lines).toNodes(),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()
    }
}
