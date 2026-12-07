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
    val humanize: Humanize = Humanize(),
    val steps: List<Step>,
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
    val roi: List<Float> = listOf(0f, 0f, 1f, 1f),
    /** TM_CCOEFF_NORMED 일치도 임계값 */
    val threshold: Double = 0.9,
    /** true = 컬러 매칭(색만 다른 버튼 구분), false = 흑백(빠름) */
    val color: Boolean = true,
)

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

@Serializable
enum class GlobalKind { BACK, HOME, RECENTS, NOTIFICATIONS }

@Serializable
sealed class Step {
    abstract val id: String
    /** 다음 단계 id (find 는 '찾았을 때'). null = 목록상 다음. */
    abstract val next: String?
    /** 액션 수행 후 대기 ms (humanize 편차 적용) */
    abstract val delayAfterMs: Long
}

@Serializable
@SerialName("find")
data class FindStep(
    override val id: String,
    val targets: List<Target>,
    val pick: Pick = Pick.PRIORITY,
    /** 찾으면 클릭할지 */
    val click: Boolean = true,
    /** 클릭 위치 = 매칭 중심 + offset(px) */
    val offset: List<Int> = listOf(0, 0),
    /** 0 = 한 번만 검색. >0 = 나타날 때까지 pollMs 간격으로 재검색 */
    val timeoutMs: Long = 0,
    val pollMs: Long = 400,
    override val next: String? = null,
    /** 못 찾았을 때 다음 단계. null = 목록상 다음. */
    val onNotFound: String? = null,
    override val delayAfterMs: Long = 300,
) : Step()

@Serializable
@SerialName("click")
data class ClickStep(
    override val id: String,
    val x: Int,
    val y: Int,
    override val next: String? = null,
    override val delayAfterMs: Long = 300,
) : Step()

@Serializable
@SerialName("swipe")
data class SwipeStep(
    override val id: String,
    val from: List<Int>,
    val to: List<Int>,
    val durationMs: Long = 300,
    override val next: String? = null,
    override val delayAfterMs: Long = 300,
) : Step()

@Serializable
@SerialName("delay")
data class DelayStep(
    override val id: String,
    val ms: Long,
    override val next: String? = null,
) : Step() {
    override val delayAfterMs: Long get() = 0
}

@Serializable
@SerialName("global")
data class GlobalStep(
    override val id: String,
    val action: GlobalKind,
    override val next: String? = null,
    override val delayAfterMs: Long = 500,
) : Step()

object ScenarioJson {
    val json = Json {
        classDiscriminator = "type"
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    fun parse(text: String): Scenario = json.decodeFromString(Scenario.serializer(), text)
    fun encode(s: Scenario): String = json.encodeToString(Scenario.serializer(), s)

    /** 구조 오류 목록. 비어 있으면 정상. */
    fun validate(s: Scenario): List<String> {
        val errs = mutableListOf<String>()
        if (s.steps.isEmpty()) errs += "steps 가 비어 있음"
        if (s.loop < 0) errs += "loop 는 0 이상"
        val ids = s.steps.map { it.id }
        ids.groupBy { it }.filter { it.value.size > 1 }.keys.forEach { errs += "중복 id: $it" }
        val valid = ids.toSet() + Next.LOOP + Next.STOP
        fun checkRef(from: String, ref: String?) {
            if (ref != null && ref !in valid) errs += "[$from] 존재하지 않는 단계 참조: $ref"
        }
        for (st in s.steps) {
            checkRef(st.id, st.next)
            when (st) {
                is FindStep -> {
                    checkRef(st.id, st.onNotFound)
                    if (st.targets.isEmpty()) errs += "[${st.id}] targets 비어 있음"
                    if (st.offset.size != 2) errs += "[${st.id}] offset 은 [dx, dy]"
                    st.targets.forEach { t ->
                        val r = t.roi
                        if (r.size != 4 || r.any { it < 0f || it > 1f } || r[0] >= r[2] || r[1] >= r[3])
                            errs += "[${st.id}] ${t.image} roi 잘못됨: $r"
                        if (t.threshold <= 0.0 || t.threshold > 1.0)
                            errs += "[${st.id}] ${t.image} threshold 는 0~1"
                    }
                }
                is SwipeStep -> if (st.from.size != 2 || st.to.size != 2) errs += "[${st.id}] from/to 는 [x, y]"
                is DelayStep -> if (st.ms < 0) errs += "[${st.id}] ms 음수"
                else -> {}
            }
        }
        return errs
    }
}
