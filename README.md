# AutoClicker (Galaxy S21용 이미지 인식 오토클리커)

이미지 인식(OpenCV 템플릿 매칭) 기반 안드로이드 자동화 앱. 시나리오(JSON)로 클릭·스와이프·딜레이·글로벌 뒤로가기·조건 분기를 정의한다.

## 구조

| 경로 | 역할 |
|---|---|
| `model/Scenario.kt` | 시나리오 JSON 스키마 + 검증 |
| `engine/ScenarioRunner.kt` | 상태 머신 실행기 (찾음/못찾음 분기, 반복, 자동 정지) |
| `engine/Humanizer.kt` | 딜레이·클릭 위치·누름 시간 편차 |
| `vision/TemplateMatcher.kt` | OpenCV `TM_CCOEFF_NORMED`, ROI, 컬러/흑백, 다중 검출 |
| `service/ClickerService.kt` | 접근성 서비스: 캡처(`takeScreenshot`), 제스처, 글로벌 액션 |
| `service/OverlayController.kt` | 플로팅 ▶/■ 버튼 |
| `storage/ScenarioRepository.kt` | 시나리오 폴더 가져오기·저장 |
| `samples/` | 예시 시나리오 (Image Clicker 링크맵 이식본, 개선판) |

## 사용법 (앱 안에서 시나리오 만들기)

1. 앱 실행 → **접근성 설정 열기** → '오토클리커 실행 서비스' 켜기
2. **+ 새 시나리오** → 편집 화면 아래 **액션 추가**에서 단계 추가
   - 이미지 검색: **📷 이미지 캡처** → 대상 화면으로 이동 → [캡처] → 버튼을 드래그로 감싸기(돋보기 표시) → [확인]
   - 클릭/스와이프: **👆 화면에서 지정** → 캡처 화면에서 탭/드래그
   - 지연: 고정 시간 또는 범위(무작위)
   - 각 단계의 **이동**(찾음/실패)으로 흐름 연결
3. 단계 옆 **▶** = 그 단계만 테스트 (이미지 검색은 유사도 % 표시)
4. 홈에서 시나리오 선택(●) → 대상 앱으로 이동 → 플로팅 **▶** 탭 (옆에 진행 상황 표시, 다시 탭하면 정지)

폴더 가져오기(`scenario.json` + PNG)도 지원.

## 이미지 보관함 · 번들
- 홈 > **🗂 이미지 보관함**: [연속 캡처]로 대상 앱 위에서 이미지를 계속 잘라 모은다 (`filesDir/library/`).
- **번들** = 이미지 묶음 + 공통 유사도/색상. 이미지 검색 단계의 '찾을 이미지'·'기준 이미지'에서 번들 칩을 체크하면 안의 이미지가 전부 적용된다.
- 번들은 실행 직전에 펼쳐지므로(`resolveBundles`), 번들에 이미지를 추가하면 그 번들을 쓰는 모든 시나리오에 바로 반영된다.
- 시나리오 JSON에서 보관함 이미지는 `"lib:<파일명>"`, 번들은 `targetBundles` / `anchorBundles` (번들 id 목록).
- [기존 시나리오 이미지 가져오기]: 이미 캡처한 이미지를 내용 중복 없이 보관함에 복사.

## 검색 속도
- **찾을 이미지 먼저(`targetFirst`, 기본 켬)**: 기준 모드에서 2원을 먼저 찾고, 그 줄 근처 띠에서만 기준 이미지를 확인. 기준 이미지가 많아도 비용이 거의 늘지 않고, 2원이 없으면 기준 이미지는 검색하지 않음. 최종 판정은 기존 위치 관계(`Relative.roi`)로 다시 확인. CAPTURED 관계는 기존 순서 사용.
- **빠른 검색(`fastMatch`, 기본 켬)**: 1/2 축소 화면에서 기준 -0.15로 후보를 찾고 후보 자리만 원본으로 확인. 템플릿이 20px 미만이거나 검색 영역이 좁으면 원본으로 바로 검색.
- 단계 ▶ 테스트에 실제 검색 결과와 소요 시간(ms) 표시.

## 시나리오 문법

```jsonc
{
  "name": "이름",
  "loop": 50,                 // 0 = 무한
  "maxFailedIterations": 3,   // 이미지가 하나도 안 잡힌 반복이 연속 N번이면 정지
  "stepGapMs": 300,           // 모든 단계 실행 전 기본 대기
  "humanize": { "enabled": true, "delayJitterPct": 15, "clickSpreadPct": 30,
                "fixedJitterPx": 6, "pressMinMs": 40, "pressMaxMs": 110 },
  "steps": [ ... ]
}
```

| type | 필드 | 설명 |
|---|---|---|
| `find` | `targets[]`, `anchors[]`, `relation`, `clickAnchor`, `retrySwipe`, `pick`, `click`, `clickAt`, `clickCount`, `offset`, `retries`, `retryDelayMs`, `next`, `onNotFound` | 캡처 1장에서 후보 전부 검색 → `pick` 규칙으로 1개 선택 → 클릭 → `next`. 못 찾으면 `retries`회 재검색 후 `onNotFound` |
| `click` | `x`, `y`, `type`(TAP/DOUBLE/LONG), `repeat`, `randomRadiusPx` | 좌표 탭 |
| `swipe` | `from[x,y]`, `to[x,y]`, `durationMs` | 스와이프 |
| `delay` | `ms`, `maxMs` | 대기 (`maxMs` 있으면 범위 무작위) |
| `global` | `action`: BACK/HOME/RECENTS/NOTIFICATIONS | 시스템 동작 |
| `app` | `packageName` | 앱 실행 |

- 공통: `id`, `name`, `delayBeforeMs`(실행 전 추가 대기), `next`(생략 = 목록상 다음, `LOOP` = 이번 반복 종료, `STOP` = 종료), `delayAfterMs`
- target: `image`, `roi`[l,t,r,b] (0~1 비율), `threshold`(기본 0.9), `color`(기본 true)
- anchors: 기준 이미지를 먼저 찾고 그 주변(`relation`: RIGHT/LEFT/ROW/BELOW/CAPTURED)에서만 targets 확인
- retrySwipe: [x1,y1,x2,y2] 다시 찾기 전 스와이프 (목록 내리며 찾기)
- pick: `PRIORITY`(targets 순서 우선), `BEST`, `LEFTMOST`, `TOPMOST`

## 빌드

```
./gradlew testDebugUnitTest assembleDebug   # → app/build/outputs/apk/debug/app-debug.apk
```

## 한계 (현 버전)

- OCR·텍스트 입력·경로 이동 미지원
- 편집은 앱 화면에서 (Image Clicker처럼 대상 앱 위 오버레이 편집은 아님)
- 배율이 다른 화면에서의 매칭(multi-scale) 미지원 — 같은 기기에서 만든 템플릿 기준
- `FLAG_SECURE` 앱(금융 등)은 캡처가 검게 나와 인식 불가
