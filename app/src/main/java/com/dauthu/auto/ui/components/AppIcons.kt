package com.dauthu.auto.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import com.dauthu.auto.model.Element
import com.dauthu.auto.model.Role

/**
 * Lightweight, zero-dependency Compose vector icons so the app renders crisp,
 * identical icons on all Android phones and PC emulators without bloating APK size.
 */
object AppIcons {

    private fun strokeIcon(
        name: String,
        block: ImageVector.Builder.() -> Unit
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply(block).build()

    val Play: ImageVector by lazy {
        strokeIcon("Play") {
            path(fill = SolidColor(Color.White)) {
                moveTo(6.5f, 4.5f)
                lineTo(19.5f, 12f)
                lineTo(6.5f, 19.5f)
                close()
            }
        }
    }

    val Pause: ImageVector by lazy {
        strokeIcon("Pause") {
            path(fill = SolidColor(Color.White)) {
                moveTo(6f, 4.5f)
                horizontalLineTo(10f)
                verticalLineTo(19.5f)
                horizontalLineTo(6f)
                close()
                moveTo(14f, 4.5f)
                horizontalLineTo(18f)
                verticalLineTo(19.5f)
                horizontalLineTo(14f)
                close()
            }
        }
    }

    val Grid: ImageVector by lazy {
        strokeIcon("Grid") {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(3f, 3f); horizontalLineTo(10f); verticalLineTo(10f); horizontalLineTo(3f); close()
                moveTo(14f, 3f); horizontalLineTo(21f); verticalLineTo(10f); horizontalLineTo(14f); close()
                moveTo(3f, 14f); horizontalLineTo(10f); verticalLineTo(21f); horizontalLineTo(3f); close()
                moveTo(14f, 14f); horizontalLineTo(21f); verticalLineTo(21f); horizontalLineTo(14f); close()
            }
        }
    }

    val Paw: ImageVector by lazy {
        strokeIcon("Paw") {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                // Four toe pads + main pad
                moveTo(6.5f, 8.5f); arcTo(1.5f, 2f, 0f, true, true, 6.51f, 8.5f)
                moveTo(11f, 6f); arcTo(1.5f, 2f, 0f, true, true, 11.01f, 6f)
                moveTo(16f, 7f); arcTo(1.5f, 2f, 0f, true, true, 16.01f, 7f)
                moveTo(19f, 11.5f); arcTo(1.4f, 1.8f, 0f, true, true, 19.01f, 11.5f)
                moveTo(7.5f, 17.5f)
                curveTo(6.5f, 14.5f, 9f, 11.5f, 12f, 11.5f)
                curveTo(15f, 11.5f, 17f, 14.5f, 16f, 17.5f)
                curveTo(15.3f, 19.3f, 13.5f, 19f, 12f, 19f)
                curveTo(10.5f, 19f, 8.2f, 19.3f, 7.5f, 17.5f)
                close()
            }
        }
    }

    val Sliders: ImageVector by lazy {
        strokeIcon("Sliders") {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4f, 21f); verticalLineTo(14f)
                moveTo(4f, 10f); verticalLineTo(3f)
                moveTo(12f, 21f); verticalLineTo(12f)
                moveTo(12f, 8f); verticalLineTo(3f)
                moveTo(20f, 21f); verticalLineTo(16f)
                moveTo(20f, 12f); verticalLineTo(3f)
                moveTo(1.5f, 14f); horizontalLineTo(6.5f)
                moveTo(9.5f, 8f); horizontalLineTo(14.5f)
                moveTo(17.5f, 16f); horizontalLineTo(22.5f)
            }
        }
    }

    val Check: ImageVector by lazy {
        strokeIcon("Check") {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2.4f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4.5f, 12.5f)
                lineTo(9.5f, 17.5f)
                lineTo(19.5f, 6.5f)
            }
        }
    }

    val Warning: ImageVector by lazy {
        strokeIcon("Warning") {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 3.5f)
                lineTo(21f, 19.5f)
                horizontalLineTo(3f)
                close()
                moveTo(12f, 9.5f); verticalLineTo(13.5f)
                moveTo(12f, 16.8f); verticalLineTo(17f)
            }
        }
    }

    val Bolt: ImageVector by lazy {
        strokeIcon("Bolt") {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(13f, 2f)
                lineTo(4f, 13.5f)
                horizontalLineTo(11.5f)
                lineTo(10.5f, 22f)
                lineTo(20f, 10.5f)
                horizontalLineTo(12.5f)
                close()
            }
        }
    }

    val Star: ImageVector by lazy {
        strokeIcon("Star") {
            path(fill = SolidColor(Color.White)) {
                moveTo(12f, 2.5f)
                lineTo(14.9f, 8.4f)
                lineTo(21.4f, 9.3f)
                lineTo(16.7f, 13.9f)
                lineTo(17.8f, 20.4f)
                lineTo(12f, 17.3f)
                lineTo(6.2f, 20.4f)
                lineTo(7.3f, 13.9f)
                lineTo(2.6f, 9.3f)
                lineTo(9.1f, 8.4f)
                close()
            }
        }
    }

    val Search: ImageVector by lazy {
        strokeIcon("Search") {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(11f, 4f)
                arcTo(7f, 7f, 0f, true, true, 10.99f, 4f)
                moveTo(20f, 20f)
                lineTo(16.2f, 16.2f)
            }
        }
    }

    val Close: ImageVector by lazy {
        strokeIcon("Close") {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(6f, 6f); lineTo(18f, 18f)
                moveTo(18f, 6f); lineTo(6f, 18f)
            }
        }
    }

    val Shield: ImageVector by lazy {
        strokeIcon("Shield") {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 2.5f)
                lineTo(20f, 6f)
                verticalLineTo(12f)
                curveTo(20f, 17f, 16.5f, 20.2f, 12f, 21.5f)
                curveTo(7.5f, 20.2f, 4f, 17f, 4f, 12f)
                verticalLineTo(6f)
                close()
            }
        }
    }

    val Refresh: ImageVector by lazy {
        strokeIcon("Refresh") {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(20f, 12f)
                arcTo(8f, 8f, 0f, true, true, 17.6f, 6.3f)
                moveTo(20f, 4f); verticalLineTo(9f); horizontalLineTo(15f)
            }
        }
    }

    val ElementWater: ImageVector by lazy {
        strokeIcon("ElementWater") {
            path(fill = SolidColor(Color.White)) {
                moveTo(12f, 2.5f)
                curveTo(12f, 2.5f, 5.5f, 10f, 5.5f, 14.5f)
                curveTo(5.5f, 18.2f, 8.4f, 21f, 12f, 21f)
                curveTo(15.6f, 21f, 18.5f, 18.2f, 18.5f, 14.5f)
                curveTo(18.5f, 10f, 12f, 2.5f, 12f, 2.5f)
                close()
            }
        }
    }

    val ElementFire: ImageVector by lazy {
        strokeIcon("ElementFire") {
            path(fill = SolidColor(Color.White)) {
                moveTo(12.8f, 2.5f)
                curveTo(13.5f, 6.2f, 10.5f, 8.2f, 10.5f, 10.8f)
                curveTo(10.5f, 12.2f, 11.4f, 13.2f, 12.4f, 13.2f)
                curveTo(13.6f, 13.2f, 14.5f, 12.1f, 14.8f, 10.3f)
                curveTo(17.1f, 12f, 18.5f, 14.3f, 18.5f, 16.5f)
                curveTo(18.5f, 19.3f, 15.8f, 21.5f, 12f, 21.5f)
                curveTo(8.2f, 21.5f, 5.5f, 19.1f, 5.5f, 15.8f)
                curveTo(5.5f, 11.5f, 9f, 7.2f, 12.8f, 2.5f)
                close()
            }
        }
    }

    val ElementGrass: ImageVector by lazy {
        strokeIcon("ElementGrass") {
            path(fill = SolidColor(Color.White)) {
                moveTo(19.5f, 4.5f)
                curveTo(12f, 4.5f, 5.5f, 8.5f, 5.5f, 15.5f)
                curveTo(5.5f, 17.6f, 6.3f, 19.2f, 7.5f, 20f)
                curveTo(15f, 19.8f, 19.5f, 14.5f, 19.5f, 4.5f)
                close()
            }
        }
    }

    val ElementRock: ImageVector by lazy {
        // Matches in-game Rock badge: twin mountain peaks (small left peak + tall right peak)
        strokeIcon("ElementRock") {
            path(fill = SolidColor(Color.White)) {
                moveTo(3f, 18.5f)
                lineTo(7.3f, 11.5f)
                lineTo(10.5f, 18.5f)
                close()
                moveTo(9.2f, 18.5f)
                lineTo(14.3f, 6f)
                lineTo(21f, 18.5f)
                close()
            }
        }
    }

    val ElementLightning: ImageVector by lazy {
        strokeIcon("ElementLightning") {
            path(fill = SolidColor(Color.White)) {
                moveTo(13.5f, 2f)
                lineTo(4.5f, 13.5f)
                horizontalLineTo(11.5f)
                lineTo(10.5f, 22f)
                lineTo(19.5f, 10.5f)
                horizontalLineTo(12.5f)
                close()
            }
        }
    }

    // --- 6 In-Game Role Icons (calibrated from Setup screen dual filter bar) ---

    /** Tank (Đỡ đòn): Classic heater shield */
    val RoleTank: ImageVector by lazy {
        strokeIcon("RoleTank") {
            path(fill = SolidColor(Color.White)) {
                moveTo(12f, 3.2f)
                curveTo(9.4f, 4.6f, 6.8f, 4.6f, 5.2f, 4.2f)
                verticalLineTo(11.6f)
                curveTo(5.2f, 16.2f, 8.3f, 19.2f, 12f, 21f)
                curveTo(15.7f, 19.2f, 18.8f, 16.2f, 18.8f, 11.6f)
                verticalLineTo(4.2f)
                curveTo(17.2f, 4.6f, 14.6f, 4.6f, 12f, 3.2f)
                close()
            }
        }
    }

    /** Guardian (Đấu sĩ): Broadsword angled up-left with crossguard */
    val RoleGuardian: ImageVector by lazy {
        strokeIcon("RoleGuardian") {
            path(fill = SolidColor(Color.White)) {
                moveTo(5.5f, 3.8f)
                lineTo(11.2f, 5.2f)
                lineTo(15.4f, 12.6f)
                lineTo(17.5f, 11.4f)
                lineTo(18.7f, 13.4f)
                lineTo(16.6f, 14.6f)
                lineTo(18.6f, 18.2f)
                lineTo(15.8f, 19.8f)
                lineTo(13.8f, 16.2f)
                lineTo(11.7f, 17.4f)
                lineTo(10.5f, 15.4f)
                lineTo(12.6f, 14.2f)
                lineTo(6.6f, 7.8f)
                close()
            }
        }
    }

    /** DPS (Sát thương): Stylized diagonal arrow pointing up-right with notched tail */
    val RoleDps: ImageVector by lazy {
        strokeIcon("RoleDps") {
            path(fill = SolidColor(Color.White)) {
                moveTo(16.2f, 3.2f)
                lineTo(19f, 10.2f)
                lineTo(15.8f, 9.2f)
                lineTo(13.2f, 15.8f)
                lineTo(15.2f, 18.2f)
                lineTo(12.4f, 20.6f)
                lineTo(10.4f, 18.4f)
                lineTo(7.4f, 19.6f)
                lineTo(6.2f, 16.4f)
                lineTo(9.2f, 15.2f)
                lineTo(12.2f, 8.2f)
                lineTo(9.4f, 7.2f)
                close()
            }
        }
    }

    /** Healer (Hồi máu): Bold medical plus cross */
    val RoleHealer: ImageVector by lazy {
        strokeIcon("RoleHealer") {
            path(fill = SolidColor(Color.White)) {
                moveTo(9f, 4f)
                horizontalLineTo(15f)
                verticalLineTo(9f)
                horizontalLineTo(20f)
                verticalLineTo(15f)
                horizontalLineTo(15f)
                verticalLineTo(20f)
                horizontalLineTo(9f)
                verticalLineTo(15f)
                horizontalLineTo(4f)
                verticalLineTo(9f)
                horizontalLineTo(9f)
                close()
            }
        }
    }

    /** Support (Hỗ trợ): Potion flask with narrow neck and flared base */
    val RoleSupport: ImageVector by lazy {
        strokeIcon("RoleSupport") {
            path(fill = SolidColor(Color.White)) {
                moveTo(8.5f, 4f)
                horizontalLineTo(15.5f)
                verticalLineTo(6.5f)
                horizontalLineTo(14.2f)
                verticalLineTo(9.2f)
                lineTo(17.8f, 16.2f)
                curveTo(18.6f, 18f, 17.4f, 20f, 15.4f, 20f)
                horizontalLineTo(8.6f)
                curveTo(6.6f, 20f, 5.4f, 18f, 6.2f, 16.2f)
                lineTo(9.8f, 9.2f)
                verticalLineTo(6.5f)
                horizontalLineTo(8.5f)
                close()
            }
        }
    }

    /** Specialist (Chuyên biệt): Mystic eye with 4-point star pupil cutout */
    val RoleSpecialist: ImageVector by lazy {
        strokeIcon("RoleSpecialist") {
            path(
                fill = SolidColor(Color.White),
                pathFillType = PathFillType.EvenOdd
            ) {
                // Outer almond eye shape
                moveTo(2.5f, 12f)
                curveTo(5.2f, 7.2f, 8.6f, 5.5f, 12f, 5.5f)
                curveTo(15.4f, 5.5f, 18.8f, 7.2f, 21.5f, 12f)
                curveTo(18.8f, 16.8f, 15.4f, 18.5f, 12f, 18.5f)
                curveTo(8.6f, 18.5f, 5.2f, 16.8f, 2.5f, 12f)
                close()
                // Inner 4-point star cutout
                moveTo(12f, 7.6f)
                lineTo(13.6f, 10.4f)
                lineTo(16.4f, 12f)
                lineTo(13.6f, 13.6f)
                lineTo(12f, 16.4f)
                lineTo(10.4f, 13.6f)
                lineTo(7.6f, 12f)
                lineTo(10.4f, 10.4f)
                close()
            }
        }
    }

    fun forElement(element: Element): ImageVector = when (element) {
        Element.WATER -> ElementWater
        Element.FIRE -> ElementFire
        Element.GRASS -> ElementGrass
        Element.ROCK -> ElementRock
        Element.LIGHTNING -> ElementLightning
    }

    fun forRole(role: Role): ImageVector = when (role) {
        Role.TANK -> RoleTank
        Role.GUARDIAN -> RoleGuardian
        Role.DPS -> RoleDps
        Role.HEALER -> RoleHealer
        Role.SUPPORT -> RoleSupport
        Role.SPECIALIST -> RoleSpecialist
    }
}
