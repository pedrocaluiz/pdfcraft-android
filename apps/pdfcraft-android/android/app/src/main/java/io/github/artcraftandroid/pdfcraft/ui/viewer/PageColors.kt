package io.github.artcraftandroid.pdfcraft.ui.viewer

import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import io.github.artcraftandroid.pdfcraft.R
import io.github.artcraftandroid.pdfcraft.core.PageColor

/** Page appearance in the viewer, independent of the app theme and E-ink mode. */
enum class PageColors(val label: Int, val raster: PageColor) {
    Original(R.string.viewer_color_original, PageColor.ORIGINAL),
    Night(R.string.sheet_night_mode, PageColor.ORIGINAL),
    InvertAll(R.string.viewer_color_invert_all, PageColor.INVERT_ALL),
    KeepImages(R.string.viewer_color_keep_images, PageColor.KEEP_IMAGES);

    val darkPaper: Boolean get() = this != Original
    val filter: ColorFilter? get() = if (this == Night) nightFilter else null
}

/** Night Mode inverts the mean of the three color channels. */
private const val THIRD = -1f / 3f
private val nightFilter = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            THIRD, THIRD, THIRD, 0f, 255f,
            THIRD, THIRD, THIRD, 0f, 255f,
            THIRD, THIRD, THIRD, 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
        ),
    ),
)
