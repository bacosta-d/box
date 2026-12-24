// 基于 mochi-compose / Kyant0 Capsule G2 连续曲率圆角矩形路径算法（Apache-2.0）适配到 prism。
package io.github.prism.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * G2 连续曲率圆角矩形裁剪形状（四角独立半径，单位 px，使用被裁剪 layer 的本地坐标）。
 * 按值比较：几何不变时 graphicsLayer 不会重建 Outline。
 */
@Immutable
internal class PrismG2CornerShape(
    private val topLeft: Float,
    private val topRight: Float,
    private val bottomRight: Float,
    private val bottomLeft: Float,
) : Shape {
    private var cachedSize: Size = Size.Unspecified
    private var cachedOutline: Outline.Generic? = null

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        if (size.width <= 0f || size.height <= 0f) return Outline.Rectangle(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
        cachedOutline?.let { if (cachedSize == size) return it }
        val path = Path()
        addPrismG2RoundRect(
            path = path,
            width = size.width.toDouble(),
            height = size.height.toDouble(),
            topLeft = topLeft.toDouble(),
            topRight = topRight.toDouble(),
            bottomRight = bottomRight.toDouble(),
            bottomLeft = bottomLeft.toDouble(),
        )
        val outline = Outline.Generic(path)
        cachedSize = size
        cachedOutline = outline
        return outline
    }

    override fun equals(other: Any?): Boolean =
        other is PrismG2CornerShape &&
            other.topLeft == topLeft &&
            other.topRight == topRight &&
            other.bottomRight == bottomRight &&
            other.bottomLeft == bottomLeft

    override fun hashCode(): Int {
        var h = topLeft.hashCode()
        h = h * 31 + topRight.hashCode()
        h = h * 31 + bottomRight.hashCode()
        return h * 31 + bottomLeft.hashCode()
    }
}

// —— G2 profile（Kyant Capsule 默认 RoundedRectangle / Capsule）——

private const val ExtendedRounded = 0.5286651
private const val ArcFractionRounded = 5.0 / 9.0
private const val BezierCurvatureRounded = 1.0732051
private const val ArcCurvatureRounded = 1.0732051

private const val ExtendedCapsule = ExtendedRounded * 0.75
private const val ArcFractionCapsule = 0.0
private const val BezierCurvatureCapsule = 1.0
private const val ArcCurvatureCapsule = 1.0

private const val HALF_PI = PI * 0.5
private val INV_SQRT2 = 1.0 / sqrt(2.0)

private data class PointD(val x: Double, val y: Double)

private data class CubicBezierD(
    val p0: PointD,
    val p1: PointD,
    val p2: PointD,
    val p3: PointD,
)

private class CornerParams(
    val offsetH: Double,
    val offsetV: Double,
    val arcFraction: Double,
    val arcCurvatureScale: Double,
    val bezierH: CubicBezierD,
    val bezierV: CubicBezierD,
)

private fun computeBaseBezier(
    extendedFraction: Double,
    arcFraction: Double,
    bezierCurvatureScale: Double,
    arcCurvatureScale: Double,
): CubicBezierD {
    val arcAngle = HALF_PI * arcFraction
    val phi = (HALF_PI - arcAngle) * 0.5
    val sinPhi = sin(phi)
    val cosPhi = cos(phi)
    if (bezierCurvatureScale == 1.0 && arcCurvatureScale == 1.0) {
        val k = sinPhi / (1.0 + cosPhi)
        return CubicBezierD(
            PointD(-extendedFraction, 0.0),
            PointD((1.0 - 1.5 / (1.0 + cosPhi)) * k, 0.0),
            PointD(k, 0.0),
            PointD(sinPhi, 1.0 - cosPhi),
        )
    }
    val radiusScale = 1.0 / arcCurvatureScale
    val shift = 1.0 - radiusScale
    val p0x = -extendedFraction
    val p3x = INV_SQRT2 * shift + sinPhi * radiusScale
    val p3y = 1.0 - INV_SQRT2 * shift - cosPhi * radiusScale
    if (abs(sinPhi) < 1e-12) {
        return CubicBezierD(PointD(p0x, 0.0), PointD(p0x, 0.0), PointD(p3x, p3y), PointD(p3x, p3y))
    }
    val c = 1.5 * bezierCurvatureScale
    val det = sinPhi
    val dx = p3x - p0x
    val dy = p3y
    val u = -dy
    val v = dy * cosPhi - dx * sinPhi
    val len0 = -v / det - c * u * u / det / det / det
    val len1 = -u / det
    return CubicBezierD(
        PointD(p0x, 0.0),
        PointD(p0x + len0.coerceAtLeast(0.0), 0.0),
        PointD(p3x - (len1 * cosPhi).coerceAtLeast(0.0), p3y - (len1 * sinPhi).coerceAtLeast(0.0)),
        PointD(p3x, p3y),
    )
}

private fun resolveCorner(r: Double, halfW: Double, halfH: Double): CornerParams {
    val extP = ExtendedRounded
    val fracV = ((halfH / r - 1.0) / extP).coerceIn(0.0, 1.0)
    val fracH = ((halfW / r - 1.0) / extP).coerceIn(0.0, 1.0)
    val minF = min(fracH, fracV)
    val baseExt = lerpDouble(ExtendedCapsule, extP, minF)
    val extV = baseExt * fracV
    val extH = baseExt * fracH
    val offsetV = -r * extV
    val offsetH = -r * extH
    val curvV = lerpDouble(BezierCurvatureCapsule, BezierCurvatureRounded, fracV)
    val curvH = lerpDouble(BezierCurvatureCapsule, BezierCurvatureRounded, fracH)
    val arcFrac = lerpDouble(ArcFractionCapsule, ArcFractionRounded, minF)
    val arcCurv = lerpDouble(ArcCurvatureCapsule, ArcCurvatureRounded, minF)
    return CornerParams(
        offsetH = offsetH,
        offsetV = offsetV,
        arcFraction = arcFrac,
        arcCurvatureScale = arcCurv,
        bezierH = computeBaseBezier(extH, arcFrac, curvH, arcCurv),
        bezierV = computeBaseBezier(extV, arcFrac, curvV, arcCurv),
    )
}

/**
 * 把 G2 轮廓分段写入 Compose Path：与 mochi/MochiContinuity 一致，在段接口切线几乎共线时
 * 把控制点沿内法线挪极小量（远小于一个像素），让 Skia 稳定判定路径为凸，避免小数位移转场每帧重建 CPU 遮罩。
 */
private class G2PathWriter {
    private val segments = ArrayList<DoubleArray>(16)
    private val isLine = ArrayList<Boolean>(16)
    private var startX = 0.0
    private var startY = 0.0
    private var curX = 0.0
    private var curY = 0.0

    fun moveTo(x: Double, y: Double) {
        startX = x
        startY = y
        curX = x
        curY = y
    }

    fun lineTo(x: Double, y: Double) {
        if (abs(x - curX) < 1e-4 && abs(y - curY) < 1e-4) return
        segments += doubleArrayOf(curX, curY, curX, curY, x, y, x, y)
        isLine += true
        curX = x
        curY = y
    }

    fun cubicTo(x1: Double, y1: Double, x2: Double, y2: Double, x3: Double, y3: Double) {
        if (abs(x3 - curX) < 1e-3 && abs(y3 - curY) < 1e-3 &&
            abs(x1 - curX) < 1e-3 && abs(y1 - curY) < 1e-3
        ) return
        segments += doubleArrayOf(curX, curY, x1, y1, x2, y2, x3, y3)
        isLine += false
        curX = x3
        curY = y3
    }

    fun arcTo(centerX: Double, centerY: Double, radius: Double, startAngle: Double, sweepAngle: Double) {
        if (abs(sweepAngle) < 1e-9 || radius < 1e-3) return
        val startArcX = centerX + radius * cos(startAngle)
        val startArcY = centerY + radius * sin(startAngle)
        if (abs(startArcX - curX) >= 1e-3 || abs(startArcY - curY) >= 1e-3) lineTo(startArcX, startArcY)
        val n = ceil(abs(sweepAngle) / HALF_PI - 1e-9).toInt().coerceAtLeast(1)
        val step = sweepAngle / n
        val k = 4.0 / 3.0 * tan(step / 4.0) * radius
        var a = startAngle
        for (i in 0 until n) {
            val b = a + step
            val ex = centerX + radius * cos(b)
            val ey = centerY + radius * sin(b)
            cubicTo(
                curX - k * sin(a),
                curY + k * cos(a),
                ex + k * sin(b),
                ey - k * cos(b),
                ex,
                ey,
            )
            a = b
        }
    }

    fun close() {
        lineTo(startX, startY)
    }

    fun writeTo(path: Path) {
        if (segments.isEmpty()) return
        val count = segments.size
        val pts = Array(count) { segments[it] }
        nudgeJoints(pts, isLine, count)
        path.moveTo(pts[0][0].toFloat(), pts[0][1].toFloat())
        for (i in 0 until count) {
            val seg = pts[i]
            if (isLine[i]) {
                path.lineTo(seg[6].toFloat(), seg[7].toFloat())
            } else {
                path.cubicTo(
                    seg[2].toFloat(),
                    seg[3].toFloat(),
                    seg[4].toFloat(),
                    seg[5].toFloat(),
                    seg[6].toFloat(),
                    seg[7].toFloat(),
                )
            }
        }
        path.close()
    }
}

/** 接口两边切线几乎共线时控制点沿内法线挪一点（mochi/MochiContinuity 的凸路径修正）。 */
private fun nudgeJoints(pts: Array<DoubleArray>, lines: List<Boolean>, count: Int) {
    var area = 0.0
    for (i in 0 until count) {
        val p = pts[i]
        for (j in 0 until 3) {
            val k = j * 2
            area += p[k] * p[k + 3] - p[k + 2] * p[k + 1]
        }
    }
    val turn = if (area >= 0) 1.0 else -1.0
    for (i in 0 until count) {
        val next = (i + 1) % count
        val a = pts[i]
        val b = pts[next]
        var ux = 0.0
        var uy = 0.0
        for (j in 2 downTo 0) {
            val dx = a[6] - a[j * 2]
            val dy = a[7] - a[j * 2 + 1]
            if (abs(dx) >= 1e-3 || abs(dy) >= 1e-3) {
                ux = dx
                uy = dy
                break
            }
        }
        var vx = 0.0
        var vy = 0.0
        for (j in 1..3) {
            val dx = b[j * 2] - b[0]
            val dy = b[j * 2 + 1] - b[1]
            if (abs(dx) >= 1e-3 || abs(dy) >= 1e-3) {
                vx = dx
                vy = dy
                break
            }
        }
        val lu = kotlin.math.hypot(ux, uy)
        val lv = kotlin.math.hypot(vx, vy)
        if (lu < 1e-3 || lv < 1e-3) continue
        val cross = (ux * vy - uy * vx) / (lu * lv)
        val dot = (ux * vx + uy * vy) / (lu * lv)
        if ((ux == 0.0 && vx == 0.0) || (uy == 0.0 && vy == 0.0) || abs(cross) > 1e-3 || dot < 0) continue
        val nx = -uy / lu * turn
        val ny = ux / lu * turn
        val floor = 8.0 * Math.ulp(
            maxOf(abs(a[6]), abs(a[7])).toFloat(),
        ).toDouble()
        if (!lines[i]) {
            val d = maxOf(1e-4 * lu, floor)
            a[4] += nx * d
            a[5] += ny * d
        }
        if (!lines[next]) {
            val d = maxOf(1e-4 * lv, floor)
            b[2] += nx * d
            b[3] += ny * d
        }
    }
}

private fun G2PathWriter.arcToScaled(
    centerX: Double,
    centerY: Double,
    radius: Double,
    radiusScale: Double,
    startAngle: Double,
    sweepAngle: Double,
) {
    val midAngle = startAngle + sweepAngle * 0.5
    val shift = radius * (1.0 - radiusScale)
    val scaledCenterX = centerX + cos(midAngle) * shift
    val scaledCenterY = centerY + sin(midAngle) * shift
    arcTo(scaledCenterX, scaledCenterY, radius * radiusScale, startAngle, sweepAngle)
}

/**
 * 把四角独立半径的 G2 连续曲率圆角矩形写入 [path]（本地坐标 0,0 - width,height）。
 * 半径按短边一半钳制；每个角按自身钳制后的半径独立生成对应象限的 G2 曲线。
 */
internal fun addPrismG2RoundRect(
    path: Path,
    width: Double,
    height: Double,
    topLeft: Double,
    topRight: Double,
    bottomRight: Double,
    bottomLeft: Double,
) {
    if (width <= 0.0 || height <= 0.0 || !width.isFinite() || !height.isFinite()) return
    val halfW = width * 0.5
    val halfH = height * 0.5
    val halfMin = min(halfW, halfH)
    fun clean(r: Double): Double = when {
        r.isNaN() || r <= 0.0 -> 0.0
        r == Double.POSITIVE_INFINITY -> halfMin
        else -> r.coerceIn(0.0, halfMin)
    }
    val tl = clean(topLeft)
    val tr = clean(topRight)
    val br = clean(bottomRight)
    val bl = clean(bottomLeft)
    if (tl <= 0.0 && tr <= 0.0 && br <= 0.0 && bl <= 0.0) {
        path.addRect(androidx.compose.ui.geometry.Rect(0f, 0f, width.toFloat(), height.toFloat()))
        return
    }

    val w = G2PathWriter()

    // top-left
    if (tl <= 0.0) {
        w.moveTo(0.0, 0.0)
    } else {
        val p = resolveCorner(tl, halfW, halfH)
        val r = tl
        w.moveTo(0.0, r - p.offsetV)
        w.cubicTo(
            p.bezierV.p1.y * r,
            r - p.bezierV.p1.x * r,
            p.bezierV.p2.y * r,
            r - p.bezierV.p2.x * r,
            p.bezierV.p3.y * r,
            r - p.bezierV.p3.x * r,
        )
        w.arcToScaled(
            r, r, r, 1.0 / p.arcCurvatureScale,
            PI + HALF_PI * (1.0 - p.arcFraction) * 0.5,
            HALF_PI * p.arcFraction,
        )
        w.cubicTo(
            r - p.bezierH.p2.x * r,
            p.bezierH.p2.y * r,
            r - p.bezierH.p1.x * r,
            p.bezierH.p1.y * r,
            r - maxOf(p.bezierH.p0.x * r, p.offsetH),
            p.bezierH.p0.y * r,
        )
    }

    // top-right
    if (tr <= 0.0) {
        w.lineTo(width, 0.0)
    } else {
        val p = resolveCorner(tr, halfW, halfH)
        val r = tr
        val ox = width - r
        w.lineTo(ox + p.offsetH, 0.0)
        w.cubicTo(
            ox + p.bezierH.p1.x * r,
            p.bezierH.p1.y * r,
            ox + p.bezierH.p2.x * r,
            p.bezierH.p2.y * r,
            ox + p.bezierH.p3.x * r,
            p.bezierH.p3.y * r,
        )
        w.arcToScaled(
            ox, r, r, 1.0 / p.arcCurvatureScale,
            -HALF_PI + HALF_PI * (1.0 - p.arcFraction) * 0.5,
            HALF_PI * p.arcFraction,
        )
        w.cubicTo(
            width - p.bezierV.p2.y * r,
            r - p.bezierV.p2.x * r,
            width - p.bezierV.p1.y * r,
            r - p.bezierV.p1.x * r,
            width - p.bezierV.p0.y * r,
            r - maxOf(p.bezierV.p0.x * r, p.offsetV),
        )
    }

    // bottom-right
    if (br <= 0.0) {
        w.lineTo(width, height)
    } else {
        val p = resolveCorner(br, halfW, halfH)
        val r = br
        val ox = width - r
        val oy = height - r
        w.lineTo(width, oy + p.offsetV)
        w.cubicTo(
            width - p.bezierV.p1.y * r,
            oy + p.bezierV.p1.x * r,
            width - p.bezierV.p2.y * r,
            oy + p.bezierV.p2.x * r,
            width - p.bezierV.p3.y * r,
            oy + p.bezierV.p3.x * r,
        )
        w.arcToScaled(
            ox, oy, r, 1.0 / p.arcCurvatureScale,
            HALF_PI * (1.0 - p.arcFraction) * 0.5,
            HALF_PI * p.arcFraction,
        )
        w.cubicTo(
            ox + p.bezierH.p2.x * r,
            height - p.bezierH.p2.y * r,
            ox + p.bezierH.p1.x * r,
            height - p.bezierH.p1.y * r,
            ox + maxOf(p.bezierH.p0.x * r, p.offsetH),
            height - p.bezierH.p0.y * r,
        )
    }

    // bottom-left
    if (bl <= 0.0) {
        w.lineTo(0.0, height)
    } else {
        val p = resolveCorner(bl, halfW, halfH)
        val r = bl
        val oy = height - r
        w.lineTo(r - p.offsetH, height)
        w.cubicTo(
            r - p.bezierH.p1.x * r,
            height - p.bezierH.p1.y * r,
            r - p.bezierH.p2.x * r,
            height - p.bezierH.p2.y * r,
            r - p.bezierH.p3.x * r,
            height - p.bezierH.p3.y * r,
        )
        w.arcToScaled(
            r, oy, r, 1.0 / p.arcCurvatureScale,
            HALF_PI + HALF_PI * (1.0 - p.arcFraction) * 0.5,
            HALF_PI * p.arcFraction,
        )
        w.cubicTo(
            p.bezierV.p2.y * r,
            oy + p.bezierV.p2.x * r,
            p.bezierV.p1.y * r,
            oy + p.bezierV.p1.x * r,
            p.bezierV.p0.y * r,
            oy + maxOf(p.bezierV.p0.x * r, p.offsetV),
        )
    }
    w.close()
    w.writeTo(path)
}

private fun lerpDouble(start: Double, stop: Double, fraction: Double): Double =
    start + (stop - start) * fraction
