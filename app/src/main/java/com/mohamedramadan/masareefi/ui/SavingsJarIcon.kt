package com.mohamedramadan.masareefi.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathData
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Savings icon drawn for Masareefi: a coin dropping into a glass jar.
 * Replaces Material's Savings icon (a piggy bank) at Mohamed's request —
 * nothing pig-related anywhere in the app.
 */
val SavingsJarIcon: ImageVector
    get() = ImageVector.Builder(
        name = "SavingsJar",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        // Coin: ring (outer circle with inner circle cut out, even-odd).
        path(
            fill = SolidColor(Color.Black),
            pathFillType = PathFillType.EvenOdd,
            pathData = PathData {
                moveTo(12f, 1.8f)
                arcToRelative(3.4f, 3.4f, 0f, true, true, 0f, 6.8f)
                arcToRelative(3.4f, 3.4f, 0f, true, true, 0f, -6.8f)
                close()
                moveTo(12f, 3.6f)
                arcToRelative(1.6f, 1.6f, 0f, true, false, 0f, 3.2f)
                arcToRelative(1.6f, 1.6f, 0f, true, false, 0f, -3.2f)
                close()
            }
        )
        // Jar rim.
        path(
            fill = SolidColor(Color.Black),
            pathData = PathData {
                moveTo(5.6f, 9.6f)
                horizontalLineTo(18.4f)
                verticalLineTo(11.4f)
                horizontalLineTo(5.6f)
                close()
            }
        )
        // Jar body: slightly tapered, rounded bottom corners, with a
        // coin slot cut near the top (even-odd).
        path(
            fill = SolidColor(Color.Black),
            pathFillType = PathFillType.EvenOdd,
            pathData = PathData {
                moveTo(6.6f, 12.6f)
                horizontalLineTo(17.4f)
                lineTo(16.7f, 20.2f)
                curveTo(16.6f, 21.4f, 15.7f, 22.2f, 14.5f, 22.2f)
                horizontalLineTo(9.5f)
                curveTo(8.3f, 22.2f, 7.4f, 21.4f, 7.3f, 20.2f)
                close()
                moveTo(9.2f, 15.2f)
                horizontalLineTo(14.8f)
                verticalLineTo(16.8f)
                horizontalLineTo(9.2f)
                close()
            }
        )
    }.build()
