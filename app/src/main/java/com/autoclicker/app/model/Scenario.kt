package com.autoclicker.app.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 다음 단계 지정용 예약어. null = 목록상 다음 단계. */
object Next {
    const val LOOP = "LOOP"   // 이번 반복 종료 → 처음 단계부터 다시
    const val STOP = "STOP"   // 시나리오 종료
}

@Serializable
data class Scenario(
    val name: String,
    /** 반복 횟수. 0 = 무한. */
    val loop: Int = 1,
    /** 한 반복에서 이미지가 하나도 안 잡히는 일이 연속 N번이면 자동 정지. 0 = 사용 안 함. */
    val maxFailedIterations: Int = 3,
    /** 대상 앱 (화면 지정/테스트 때 이 앱을 앞으로 불러옴) */
    val targetPackage: String? = null,
    val targetLabel: String? = null,
    /** 모든 단계 실행 전 기본 대기 (단계 사이 간격) */
    val stepGapMs: Long = 300,
    /** 빠른 검색: 화면을 절반으로 줄여 후보를 찾은 뒤 후보 자리만 원본으로 확인 */
    val fastMatch: Boolean = true,
    val humanize: Humanize = Humanize(),
    val steps: List<Step> = emptyList(),
)

/** 딜레이·좌표·누름 시간에 무작위 편차를 준다. */
@Serializable
data class Humanize(
    val enabled: Boolean = true,
    /** 딜레이 ±% (예: 15 → 5000ms 가 4250~5750ms) */
    val delayJitterPct: Int = 15,
    /** 이미지 클릭 시 매칭 박스 중심에서 반폭 대비 최대 % 만큼 흩뜨림 */
    val clickSpreadPct: Int = 30,
    /** 고정 좌표 클릭/스와이프 시 ±px */
    val fixedJitterPx: Int = 6,
    val pressMinMs: Long = 40,
    val pressMaxMs: Long = 110,
)

@Serializable
data class Target(
    /** 시나리오 폴더 안의 이미지 파일명 */
    val image: String,
    /** 검색 영역 [left, top, right, bottom], 화면 대비 0.0~1.0 */
    val roi: List<Float> = FULL,
    /** TM_CCOEFF_NORMED 일치도 임계값 */
    val threshold: Double = 0.9,
    /** true = 컬러 매칭(색만 다른 버튼 구분), false = 흑백(빠름) */
    val color: Boolean = true,
    /** 이미지를 캡처한 원래 위치 (비율). '이미지 영역' 검색에 사용 */
    val captured: List<Float>? = null,
) {
    companion object { val FULL = listOf(0f, 0f, 1f, 1f) }
}

/** 후보가 여러 개 잡혔을 때 무엇을 고를지. */
@Serializable
enum class Pick {
    /** targets 목록 순서가 우선, 같은 대상 안에서는 일치도 최고 */
    PRIORITY,
    /** 일치도 최고 */
    BEST,
    /** 가장 왼쪽 (같은 x면 위쪽) */
    LEFTMOST,
    /** 가장 위쪽 (같은 y면 왼쪽) */
    TOPMOST,
}

/** 기준 이미지에 대해 찾을 이미지가 어디 있는지 */
@Serializable
enum class Relation {
    /** 같은 줄 오른쪽 */
    RIGHT,
    /** 같은 줄 왼쪽 */
    LEFT,
    /** 같은 줄 전체 */
    ROW,
    /** 바로 아래 */
    BELOW,
    /** 캡처할 때의 위치 관계 그대로 */
    CAPTURED,
}

@Serializable
enum class GlobalKind { BACK, HOME, RECENTS, NOTIFICATIONS }

@Serializable
enum class ClickType { TAP, DOUBLE, LONG }

@Serializable
sealed class Step {
    abstract val id: String
    /** 사용자가 붙이는 이름 (비우면 기본 설명) */
    abstract val name: String
    /** 다음 단계 id (find 는 '찾았을 때'). null = 목록상 다음. */
    abstract val next: String?
    /** 액션 수행 후 대기 ms (humanize 편차 적용) */
    abstract val delayAfterMs: Long
    /** 이 단계 실행 전 추가 대기 ms (기본 간격에 더해짐) */
    abstract val delayBeforeMs: Long
}

@Serializable
@SerialName("find")
data class FindStep(
    override val id: String,
    override val name: String = "",
    override val delayBeforeMs: Long = 0,
    val targets: List<Target> = emptyList(),
    /** 기준 이미지. 비어 있지 않으면 이걸 먼저 찾고, 그 주변(relation)에서만 targets 를 찾는다 */
    val anchors: List<Target> = emptyList(),
    /** 체크한 번들 id (실행 시 targets 에 펼쳐짐) */
    val targetBundles: List<String> = emptyList(),
    /** 체크한 번들 id (실행 시 anchors 에 펼쳐짐) */
    val anchorBundles: List<String> = emptyList(),
    val relation: Relation = Relation.RIGHT,
    /** true = 기준 이미지를 클릭, false = 찾은 이미지를 클릭 */
    val clickAnchor: Boolean = false,
    /** 기준 모드 검색 순서. true = 찾을 이미지(2원)를 먼저 찾고 그 줄에서만 기준 이미지 확인 (기준이 많을 때 빠름) */
    val targetFirst: Boolean = true,
    val pick: Pick = Pick.PRIORITY,
    /** 찾으면 클릭할지 */
    val click: Boolean = true,
    /** null = 찾은 이미지 위치 클릭, 값 있으면 이 고정 좌표 클릭 */
    val clickAt: List<Int>? = null,
    /** 클릭 위치 = 매칭 중심 + offset(px) */
    val offset: List<Int> = listOf(0, 0),
    /** 찾았을 때 클릭 횟수 */
    val clickCount: Int = 1,
    /** 못 찾았을 때 재검색 횟수 (0 = 한 번만 검색) */
    val retries: Int = 0,
    val retryDelayMs: Long = 500,
    /** 다시 찾기 전에 할 스와이프 [x1, y1, x2, y2]. null = 스와이프 안 함 */
    val retrySwipe: List<Int>? = null,
    override val next: String? = null,
    /** 못 찾았을 때 다음 단계. null = 목록상 다음. */
    val onNotFound: String? = null,
    override val delayAfterMs: Long = 300,
) : Step()

@Serializable
@SerialName("click")
data class ClickStep(
    override val id: String,
    override val name: String = "",
    override val delayBeforeMs: Long = 0,
    val x: Int = 540,
    val y: Int = 1200,
    val type: ClickType = ClickType.TAP,
    val repeat: Int = 1,
    /** >0 이면 이 반경(px) 안 무작위 위치 */
    val randomRadiusPx: Int = 0,
    override val next: String? = null,
    override val delayAfterMs: Long = 300,
) : Step()

@Serializable
@SerialName("swipe")
data class SwipeStep(
    override val id: String,
    override val name: String = "",
    override val delayBeforeMs: Long = 0,
    val from: List<Int> = listOf(540, 1600),
    val to: List<Int> = listOf(540, 800),
    val durationMs: Long = 300,
    override val next: String? = null,
    override val delayAfterMs: Long = 300,
) : Step()

@Serializable
@SerialName("delay")
data class DelayStep(
    override val id: String,
    override val name: String = "",
    override val delayBeforeMs: Long = 0,
    val ms: Long = 1000,
    /** 값 있으면 ms ~ maxMs 사이 무작위 (기간설정) */
    val maxMs: Long? = null,
    override val next: String? = null,
) : Step() {
    override val delayAfterMs: Long get() = 0
}

@Serializable
@SerialName("global")
data class GlobalStep(
    override val id: String,
    override val name: String = "",
    override val delayBeforeMs: Long = 0,
    val action: GlobalKind = GlobalKind.BACK,
    override val next: String? = null,
    override val delayAfterMs: Long = 500,
) : Step()

@Serializable
@SerialName("app")
data class AppStep(
    override val id: String,
    override val name: String = "",
    override val delayBeforeMs: Long = 0,
    val packageName: String = "",
    val label: String = "",
    override val next: String? = null,
    override val delayAfterMs: Long = 2000,
) : Step()

/** 시나리오가 쓰는 모든 이미지 파일명 (찾을 이미지 + 기준 이미지) */
fun Scenario.images(): Set<String> =
    steps.filterIsInstance<FindStep>().flatMap { it.targets + it.anchors }.map { it.image }.toSet()

/** 화면 표시용 기본 이름 */
fun Step.typeLabel(): String = when (this) {
    is FindStep -> "이미지 검색"
    is ClickStep -> when (type) { ClickType.TAP -> "클릭"; ClickType.DOUBLE -> "더블 클릭"; ClickType.LONG -> "길게 누르기" }
    is SwipeStep -> "스와이프"
    is DelayStep -> "지연"
    is GlobalStep -> when (action) {
        GlobalKind.BACK -> "뒤로"; GlobalKind.HOME -> "홈으로"
        GlobalKind.RECENTS -> "최근 앱"; GlobalKind.NOTIFICATIONS -> "알림창"
    }
    is AppStep -> "앱 실행"
}

fun Step.title(): String = name.ifBlank { typeLabel() }

/** 이름/다음/딜레이 공통 변경 */
fun Step.withCommon(
    name: String = this.name,
    next: String? = this.next,
    delayAfterMs: Long = this.delayAfterMs,
    delayBeforeMs: Long = this.delayBeforeMs,
): Step = when (this) {
    is FindStep -> copy(name = name, next = next, delayAfterMs = delayAfterMs, delayBeforeMs = delayBeforeMs)
    is ClickStep -> copy(name = name, next = next, delayAfterMs = delayAfterMs, delayBeforeMs = delayBeforeMs)
    is SwipeStep -> copy(name = name, next = next, delayAfterMs = delayAfterMs, delayBeforeMs = delayBeforeMs)
    is DelayStep -> copy(name = name, next = next, delayBeforeMs = delayBeforeMs)
    is GlobalStep -> copy(name = name, next = next, delayAfterMs = delayAfterMs, delayBeforeMs = delayBeforeMs)
    is AppStep -> copy(name = name, next = next, delayAfterMs = delayAfterMs, delayBeforeMs = delayBeforeMs)
}

fun Step.withId(newId: String): Step = when (this) {
    is FindStep -> copy(id = newId)
    is ClickStep -> copy(id = newId)
    is SwipeStep -> copy(id = newId)
    is DelayStep -> copy(id = newId)
    is GlobalStep -> copy(id = newId)
    is AppStep -> copy(id = newId)
}

/** 삭제된 단계를 가리키는 링크를 '다음 단계'(null)로 되돌림 */
fun Step.unlink(removedId: String): Step {
    val s = if (next == removedId) withCommon(next = null) else this
    return if (s is FindStep && s.onNotFound == removedId) s.copy(onNotFound = null) else s
}

object ScenarioJson {
    val json = Json {
        classDiscriminator = "type"
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    fun parse(text: String): Scenario = json.decodeFromString(Scenario.serializer(), text)
    fun encode(s: Scenario): String = json.encodeToString(Scenario.serializer(), s)

    /** 구조 오류 목록. 비어 있으면 실행 가능. */
    fun validate(s: Scenario): List<String> {
        val errs = mutableListOf<String>()
        if (s.steps.isEmpty()) errs += "단계가 하나도 없음"
        if (s.loop < 0) errs += "반복 횟수는 0 이상"
        if (s.stepGapMs < 0) errs += "단계 사이 간격은 0 이상"
        val ids = s.steps.map { it.id }
        ids.groupBy { it }.filter { it.value.size > 1 }.keys.forEach { errs += "중복 id: $it" }
        val num = ids.withIndex().associate { it.value to it.index + 1 }
        val valid = ids.toSet() + Next.LOOP + Next.STOP
        fun where(st: Step) = "${num[st.id]}번(${st.title()})"
        fun checkRef(st: Step, ref: String?) {
            if (ref != null && ref !in valid) errs += "${where(st)}: 없는 단계로 이동"
        }
        for (st in s.steps) {
            checkRef(st, st.next)
            when (st) {
                is FindStep -> {
                    checkRef(st, st.onNotFound)
                    if (st.targets.isEmpty() && st.targetBundles.isEmpty()) errs += "${where(st)}: 찾을 이미지가 없음"
                    if (st.offset.size != 2) errs += "${where(st)}: offset 은 [dx, dy]"
                    if (st.clickAt != null && st.clickAt.size != 2) errs += "${where(st)}: 클릭 위치는 [x, y]"
                    if (st.retrySwipe != null && st.retrySwipe.size != 4) errs += "${where(st)}: 재시도 스와이프 좌표 잘못됨"
                    (st.targets + st.anchors).forEach { t ->
                        val r = t.roi
                        if (r.size != 4 || r.any { it < 0f || it > 1f } || r[0] >= r[2] || r[1] >= r[3])
                            errs += "${where(st)}: 검색 영역 잘못됨"
                        if (t.threshold <= 0.0 || t.threshold > 1.0)
                            errs += "${where(st)}: 유사도는 0~100%"
                    }
                }
                is SwipeStep -> if (st.from.size != 2 || st.to.size != 2) errs += "${where(st)}: 시작/끝 좌표 필요"
                is DelayStep -> {
                    if (st.ms < 0) errs += "${where(st)}: 시간이 음수"
                    if (st.maxMs != null && st.maxMs < st.ms) errs += "${where(st)}: 최대 시간이 최소보다 작음"
                }
                is AppStep -> if (st.packageName.isBlank()) errs += "${where(st)}: 실행할 앱을 고르지 않음"
                else -> {}
            }
        }
        return errs
    }
}
