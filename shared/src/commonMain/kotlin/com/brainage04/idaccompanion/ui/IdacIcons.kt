package com.brainage04.idaccompanion.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.brainage04.idaccompanion.domain.Weather

private const val VIEWPORT = 24f
private const val STROKE_WIDTH = 2f

/** One 24 unit outline icon from SVG path data, drawn with a round 2 unit stroke and tinted by the caller. */
private fun outline(name: String, pathData: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, VIEWPORT, VIEWPORT).addPath(
        pathData = PathParser().parsePathString(pathData).toNodes(),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = STROKE_WIDTH,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ).build()

/** The app's own icons: route classes, weather, directions and the catalog kinds. */
object IdacIcons {
    val Downhill: ImageVector by lazy { outline("Downhill", "M4 5L16 17M9 17H16V10") }
    val Hillclimb: ImageVector by lazy { outline("Hillclimb", "M4 19L16 7M9 7H16V14") }
    val Around: ImageVector by lazy { outline("Around", "M18.89 13.22A7 7 0 1 1 16.50 6.64M15.46 2.77L16.50 6.64L12.51 6.29") }
    val LoopLeft: ImageVector by lazy { outline("LoopLeft", "M5.11 13.22A7 7 0 1 0 7.50 6.64M11.49 6.29L7.50 6.64L8.54 2.77") }
    val Sun: ImageVector by lazy { outline("Sun", "M16 12A4 4 0 1 1 8 12A4 4 0 1 1 16 12ZM12 2.5V5M12 19V21.5M2.5 12H5M19 12H21.5M5.3 5.3L7.1 7.1M16.9 16.9L18.7 18.7M5.3 18.7L7.1 16.9M16.9 7.1L18.7 5.3") }
    val Snowflake: ImageVector by lazy { outline("Snowflake", "M12.00 3.00L12.00 21.00M4.21 7.50L19.79 16.50M4.21 16.50L19.79 7.50M12.00 6.00L10.16 4.46M12.00 6.00L13.84 4.46M6.80 9.00L4.55 9.82M6.80 9.00L6.39 6.64M6.80 15.00L6.39 17.36M6.80 15.00L4.55 14.18M12.00 18.00L13.84 19.54M12.00 18.00L10.16 19.54M17.20 15.00L19.45 14.18M17.20 15.00L17.61 17.36M17.20 9.00L17.61 6.64M17.20 9.00L19.45 9.82") }
    val Rain: ImageVector by lazy { outline("Rain", "M7 15A4 4 0 0 1 7.4 7.05A5.5 5.5 0 0 1 17.9 8.6A3.2 3.2 0 0 1 17.5 15ZM8.5 18L7.5 21M12.5 18L11.5 21M16.5 18L15.5 21") }
    val ArrowDown: ImageVector by lazy { outline("ArrowDown", "M12 4V20M6 14L12 20L18 14") }
    val ArrowUp: ImageVector by lazy { outline("ArrowUp", "M12 20V4M6 10L12 4L18 10") }
    val ArrowLeft: ImageVector by lazy { outline("ArrowLeft", "M20 12H4M10 6L4 12L10 18") }
    val ArrowRight: ImageVector by lazy { outline("ArrowRight", "M4 12H20M14 6L20 12L14 18") }
    val Car: ImageVector by lazy { outline("Car", "M3 13L5 8.2Q5.5 7 6.8 7H17.2Q18.5 7 19 8.2L21 13V17H3ZM3 13H21M7.5 15.5H7.6M16.4 15.5H16.5M6 17V19M18 17V19") }
    val Course: ImageVector by lazy { outline("Course", "M6 21C6 16 15 16 15 12C15 8 7 8 9 3M12.5 21C12.5 17 19 16 19 12C19 9 13 8 14.5 3") }
    val Music: ImageVector by lazy { outline("Music", "M9 18V5L19 3V16M9 18A2.5 2.5 0 1 1 4 18A2.5 2.5 0 1 1 9 18ZM19 16A2.5 2.5 0 1 1 14 16A2.5 2.5 0 1 1 19 16Z") }
    val Gauge: ImageVector by lazy { outline("Gauge", "M4.5 17A8.5 8.5 0 1 1 19.5 17M12 13L16 8.5") }
    val CatalogIcon: ImageVector by lazy { outline("Catalog", "M5 4H19V20H5ZM9 4V20M12 8.5H16M12 12.5H16") }
    val GarageIcon: ImageVector by lazy { outline("Garage", "M3 20V9L12 4L21 9V20ZM7 20V12H17V20M7 16H17") }
    val Crew: ImageVector by lazy { outline("Crew", "M11 8A3 3 0 1 1 5 8A3 3 0 1 1 11 8ZM19 8A3 3 0 1 1 13 8A3 3 0 1 1 19 8ZM2 19A6 6 0 0 1 14 19M13 14A6 6 0 0 1 22 19") }
    val ChevronLeft: ImageVector by lazy { outline("ChevronLeft", "M15 5L8 12L15 19") }
    val ChevronRight: ImageVector by lazy { outline("ChevronRight", "M9 5L16 12L9 19") }

    /** DH, AR or HC. */
    fun routeClass(code: String): ImageVector = when (code) {
        "DH" -> Downhill
        "AR" -> Around
        else -> Hillclimb
    }

    fun weather(weather: Weather): ImageVector = when (weather) {
        Weather.Clear -> Sun
        Weather.Snow -> Snowflake
        Weather.Rain -> Rain
    }

    /** SEGA's direction words: 下り down, 上り up, 左周り and 右周り the two loops, 逆走 and 復路 backward, 順走 and 往路 forward. */
    fun direction(jp: String): ImageVector = when (jp) {
        "下り" -> ArrowDown
        "上り" -> ArrowUp
        "左周り" -> LoopLeft
        "右周り" -> Around
        "逆走", "復路" -> ArrowLeft
        else -> ArrowRight
    }
}
