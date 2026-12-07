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
import org.opencv.imgproc.Imgproc
import java.io.File

/**
 * OpenCV 템플릿 매칭 (TM_CCOEFF_NORMED).
 * - 템플릿은 시나리오 폴더에서 1회 로드 후 캐시.
 * - 한 화면에서 같은 템플릿이 여러 번 나오면 모두 반환 (주변 억제 방식).
 */
class TemplateMatcher(private val resolve: (String) -> File) {

    private val rgbCache = HashMap<String, Mat>()
    private val grayCache = HashMap<String, Mat>()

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

        fun release() {
            rgba.release(); rgbMat?.release(); grayMat?.release()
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
                hits += Match(index, left + p.x.toInt(), top + p.y.toInt(), tw, th, mm.maxVal)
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
        rgbCache.clear(); grayCache.clear()
    }
}
