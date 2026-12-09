package com.autoclicker.app.service

import com.autoclicker.app.model.Humanize
import com.autoclicker.app.model.Step
import kotlinx.coroutines.flow.MutableStateFlow

/** 화면에서 무엇을 지정할지 */
enum class PickMode { RECT, POINT, LINE }

/** 지정 결과를 시나리오 어디에 넣을지 */
sealed class PickPurpose {
    data class NewTarget(val stepId: String) : PickPurpose()
    data class ReplaceTarget(val stepId: String, val index: Int) : PickPurpose()
    data class Roi(val stepId: String, val index: Int) : PickPurpose()
    data class NewAnchor(val stepId: String) : PickPurpose()
    data class ReplaceAnchor(val stepId: String, val index: Int) : PickPurpose()
    /** 보관함에 연속 캡처 (시나리오와 무관) */
    data object LibraryAdd : PickPurpose()
    /** 못 찾았을 때 다시 찾기 전 스와이프 */
    data class RetrySwipe(val stepId: String) : PickPurpose()
    data class ClickPoint(val stepId: String) : PickPurpose()
    /** 이미지 검색 성공 시 누를 고정 위치 */
    data class FindClickPoint(val stepId: String) : PickPurpose()
    data class SwipeLine(val stepId: String) : PickPurpose()
}

data class PickRequest(val scenarioDir: String, val mode: PickMode, val purpose: PickPurpose)

sealed class PickData {
    /** 화면 픽셀 좌표 + 비율 좌표. imageFile = 잘라 저장한 템플릿 파일명(이미지 지정일 때) */
    data class Area(
        val l: Int, val t: Int, val r: Int, val b: Int,
        val screenW: Int, val screenH: Int,
        val imageFile: String?,
    ) : PickData() {
        fun ratio(): List<Float> = listOf(
            l.toFloat() / screenW, t.toFloat() / screenH,
            r.toFloat() / screenW, b.toFloat() / screenH,
        )
    }
    data class Point(val x: Int, val y: Int) : PickData()
    data class Line(val x1: Int, val y1: Int, val x2: Int, val y2: Int) : PickData()
}

data class PickResult(val request: PickRequest, val data: PickData)

/** 단계 하나 테스트 요청 (이미지 검색은 일치도 표시, 나머지는 실제 실행) */
data class TestRequest(val scenarioDir: String, val number: Int, val step: Step, val humanize: Humanize, val fast: Boolean = true)

/** 서비스 ↔ 편집 화면 전달용 (프로세스 내 공유) */
object PickBus {
    val result = MutableStateFlow<PickResult?>(null)
}
