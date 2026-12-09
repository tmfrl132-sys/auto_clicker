package com.autoclicker.app.vision

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.autoclicker.app.engine.Match
import com.autoclicker.app.model.Target
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File
import kotlin.math.abs

/**
 * OpenCV 템플릿 매칭 (TM_CCOEFF_NORMED).
 * - 템플릿은 시나리오 폴더에서 1회 로드 후 캐시.
 * - 한 화면에서 같은 템플릿이 여러 번 나오면 모두 반환 (주변 억제 방식).
 */
class TemplateMatcher(
    /** 빠른 검색: 1/2 축소 화면에서 후보를 찾고, 후보 자리만 원본 해상도로 확인 */
    private val fast: Boolean = false,
    private val resolve: (String) -> File,
) {

    private val rgbCache = HashMap<String, Mat>()
    private val grayCache = HashMap<String, Mat>()
    private val smallCache = HashMap<String, Mat>()

    /** 화면 1장을 감싸 컬러/흑백 변환을 필요할 때 한 번만 수행. */
    class Frame(bitmap: Bitmap) {
        val width = bitmap.width
        val height = bitmap.height
        private val rgba = Mat().also { Utils.bitmapToMat(bitmap, it) }
        private var rgbMat: Mat? = null
        private var grayMat: Mat? = null
        val rgb: Mat
            get() = rgbMat ?: Mat().also { Imgproc.cvtColor(rgba, it, Imgproc.COLOR_RGBA2RGB); rgbMat = it }
        val gray: Mat
            get() = grayMat ?: Mat().also { Imgproc.cvtColor(rgba, it, Imgproc.COLOR_RGBA2GRAY); grayMat = it }

        private var smallRgb: Mat? = null
        private var smallGray: Mat? = null
        fun small(color: Boolean): Mat =
            if (color) smallRgb ?: half(rgb).also { smallRgb = it }
            else smallGray ?: half(gray).also { smallGray = it }

        fun release() {
            rgba.release(); rgbMat?.release(); grayMat?.release(); smallRgb?.release(); smallGray?.release()
        }
    }

    fun findAll(frame: Frame, targets: List<Target>, maxPerTarget: Int = 30): List<Match> {
        val out = ArrayList<Match>()
        targets.forEachIndexed { i, t -> out += findOne(frame, t, i, maxPerTarget, t.threshold) }
        return out
    }

    /** 임계값과 무관하게 가장 비슷한 위치 1개 (테스트용). 이미지가 없으면 null */
    fun best(frame: Frame, t: Target, index: Int): Match? =
        findOne(frame, t, index, 1, -2.0).firstOrNull()

    private fun findOne(frame: Frame, t: Target, index: Int, maxHits: Int, threshold: Double): List<Match> {
        val tpl = template(t.image, t.color) ?: return emptyList()
        val screen = if (t.color) frame.rgb else frame.gray

        val left = (t.roi[0] * frame.width).toInt().coerceIn(0, frame.width - 1)
        val top = (t.roi[1] * frame.height).toInt().coerceIn(0, frame.height - 1)
        val right = (t.roi[2] * frame.width).toInt().coerceIn(left + 1, frame.width)
        val bottom = (t.roi[3] * frame.height).toInt().coerceIn(top + 1, frame.height)
        val roi = Rect(left, top, right - left, bottom - top)
        if (roi.width < tpl.cols() || roi.height < tpl.rows()) return emptyList()

        // 빠른 검색: 템플릿이 충분히 크고, 검색 영역이 템플릿보다 꽤 넓을 때만 (좁은 띠는 원본이 더 빠름)
        val worthIt = roi.width.toLong() * roi.height > tpl.cols().toLong() * tpl.rows() * 16
        if (fast && threshold > 0 && tpl.cols() >= MIN_FAST && tpl.rows() >= MIN_FAST && worthIt) {
            val stpl = smallTemplate(t.image, t.color, tpl)
            val sroi = Rect(left / 2, top / 2, (roi.width / 2).coerceAtLeast(1), (roi.height / 2).coerceAtLeast(1))
            val small = frame.small(t.color)
            val clipped = clip(sroi, small.cols(), small.rows())
            if (clipped != null && clipped.width >= stpl.cols() && clipped.height >= stpl.rows()) {
                val coarse = matchIn(small, clipped, stpl, index, maxHits * 2, threshold - COARSE_MARGIN)
                val out = ArrayList<Match>()
                for (c in coarse) {
                    val r = clip(Rect(c.x * 2 - PAD, c.y * 2 - PAD, tpl.cols() + PAD * 2, tpl.rows() + PAD * 2), roi) ?: continue
                    if (r.width < tpl.cols() || r.height < tpl.rows()) continue
                    val m = matchIn(screen, r, tpl, index, 1, threshold).firstOrNull() ?: continue
                    if (out.none { abs(it.x - m.x) < tpl.cols() / 2 && abs(it.y - m.y) < tpl.rows() / 2 }) out += m
                }
                return out.sortedByDescending { it.score }.take(maxHits)
            }
        }
        return matchIn(screen, roi, tpl, index, maxHits, threshold)
    }

    /** screen 의 roi 안에서 tpl 매칭. 좌표는 screen 기준 */
    private fun matchIn(screen: Mat, roi: Rect, tpl: Mat, index: Int, maxHits: Int, threshold: Double): List<Match> {
        val sub = screen.submat(roi)
        val result = Mat()
        try {
            Imgproc.matchTemplate(sub, tpl, result, Imgproc.TM_CCOEFF_NORMED)
            Core.patchNaNs(result, 0.0) // 단색 템플릿 등에서 NaN 방지
            val hits = ArrayList<Match>()
            val tw = tpl.cols()
            val th = tpl.rows()
            for (k in 0 until maxHits) {
                val mm = Core.minMaxLoc(result)
                if (mm.maxVal < threshold) break
                val p = mm.maxLoc
                hits += Match(index, roi.x + p.x.toInt(), roi.y + p.y.toInt(), tw, th, mm.maxVal)
                // 같은 자리 중복 검출 억제
                Imgproc.rectangle(
                    result,
                    Point(p.x - tw / 2.0, p.y - th / 2.0),
                    Point(p.x + tw / 2.0, p.y + th / 2.0),
                    Scalar(-1.0), -1,
                )
            }
            return hits
        } finally {
            result.release()
            sub.release()
        }
    }

    private fun clip(r: Rect, w: Int, h: Int): Rect? = clip(r, Rect(0, 0, w, h))

    private fun clip(r: Rect, bound: Rect): Rect? {
        val l = maxOf(r.x, bound.x); val t = maxOf(r.y, bound.y)
        val rr = minOf(r.x + r.width, bound.x + bound.width); val b = minOf(r.y + r.height, bound.y + bound.height)
        return if (rr <= l || b <= t) null else Rect(l, t, rr - l, b - t)
    }

    private fun smallTemplate(name: String, color: Boolean, full: Mat): Mat {
        val key = (if (color) "c:" else "g:") + name
        return smallCache.getOrPut(key) { half(full) }
    }

    private fun template(name: String, color: Boolean): Mat? {
        val cache = if (color) rgbCache else grayCache
        cache[name]?.let { return it }
        val f = resolve(name)
        if (!f.exists()) return null
        val bmp = BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inScaled = false
        }) ?: return null
        val rgba = Mat()
        Utils.bitmapToMat(bmp, rgba)
        bmp.recycle()
        val m = Mat()
        Imgproc.cvtColor(rgba, m, if (color) Imgproc.COLOR_RGBA2RGB else Imgproc.COLOR_RGBA2GRAY)
        rgba.release()
        cache[name] = m
        return m
    }

    fun missingImages(names: Collection<String>): List<String> = names.filter { !resolve(it).exists() }

    fun release() {
        rgbCache.values.forEach { it.release() }
        grayCache.values.forEach { it.release() }
        smallCache.values.forEach { it.release() }
        rgbCache.clear(); grayCache.clear(); smallCache.clear()
    }

    companion object {
        /** 빠른 검색을 쓸 최소 템플릿 크기(px). 이보다 작으면 축소 시 모양이 뭉개져 원본으로 검색 */
        const val MIN_FAST = 20
        /** 축소 화면에서는 유사도가 조금 낮게 나올 수 있어 후보 기준을 낮춤 (최종 판정은 원본) */
        const val COARSE_MARGIN = 0.15
        /** 후보 위치 오차 보정 (원본 px) */
        const val PAD = 6

        fun half(m: Mat): Mat = Mat().also {
            Imgproc.resize(m, it, Size(), 0.5, 0.5, Imgproc.INTER_AREA)
        }
    }
}
