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

## 사용법

1. APK 설치 → 앱 실행 → **접근성 서비스 켜기** (설정 > 설치된 앱 > 오토클리커 실행 서비스)
2. 폰에 폴더를 만들고 `scenario.json` + 템플릿 PNG를 넣는다
   - 템플릿: 대상 화면을 **S21에서 직접 스크린샷** → 버튼 부분만 자르기(갤러리 편집) → PNG 저장. 해상도가 바뀌면 다시 잘라야 함
3. 앱에서 **시나리오 폴더 가져오기** → 검증 OK 확인
4. 대상 앱으로 이동 → 플로팅 **▶** 탭 (다시 탭하면 정지)

## 시나리오 문법

```jsonc
{
  "name": "이름",
  "loop": 50,                 // 0 = 무한
  "maxFailedIterations": 3,   // 이미지가 하나도 안 잡힌 반복이 연속 N번이면 정지
  "humanize": { "enabled": true, "delayJitterPct": 15, "clickSpreadPct": 30,
                "fixedJitterPx": 6, "pressMinMs": 40, "pressMaxMs": 110 },
  "steps": [ ... ]
}
```

| type | 필드 | 설명 |
|---|---|---|
| `find` | `targets[]`, `pick`, `click`, `offset`, `timeoutMs`, `pollMs`, `next`, `onNotFound` | 캡처 1장에서 후보 전부 검색 → `pick` 규칙으로 1개 선택 → 클릭 → `next`. 못 찾으면 `onNotFound` |
| `click` | `x`, `y` | 고정 좌표 탭 |
| `swipe` | `from[x,y]`, `to[x,y]`, `durationMs` | 스와이프 |
| `delay` | `ms` | 대기 |
| `global` | `action`: BACK/HOME/RECENTS/NOTIFICATIONS | 시스템 동작 |

- 공통: `id`, `next`(생략 = 목록상 다음, `LOOP` = 이번 반복 종료, `STOP` = 종료), `delayAfterMs`
- target: `image`, `roi`[l,t,r,b] (0~1 비율), `threshold`(기본 0.9), `color`(기본 true)
- pick: `PRIORITY`(targets 순서 우선), `BEST`, `LEFTMOST`, `TOPMOST`

## 빌드

```
./gradlew testDebugUnitTest assembleDebug   # → app/build/outputs/apk/debug/app-debug.apk
```

## 한계 (현 버전)

- 템플릿 캡처 UI 없음 (폰 갤러리로 잘라서 넣어야 함)
- 배율이 다른 화면에서의 매칭(multi-scale) 미지원 — 같은 기기에서 만든 템플릿 기준
- `FLAG_SECURE` 앱(금융 등)은 캡처가 검게 나와 인식 불가
