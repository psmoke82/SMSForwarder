# 로밍 중 자동 보류 + 출국·귀국 알림 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans. Steps use checkbox (`- [ ]`) syntax.

**Goal:** 로밍 중 전송을 자동 보류하고, 출국·귀국 시점에 시스템 알림으로 알린다.

**Architecture:** 판단은 순수 객체 `ForwardHoldPolicy`(단위 테스트). 로밍 조회·감시는 `RoamingMonitor`(문자 발송 SIM 기준, ServiceState 콜백을 `SmsNotificationListenerService`에 등록). 알림은 `HoldNotifications`. 파이프라인 보류 조건을 정책 함수로 교체.

**Tech Stack:** Kotlin, TelephonyManager/TelephonyCallback, NotificationCompat, DataStore, Compose.

**Spec:** `docs/superpowers/specs/2026-12-09-roaming-auto-hold-design.md`

## Global Constraints
- 커밋 금지(누적), 각 Task 후 `CHANGELOG.md` Unreleased 기록. 빌드 전 `./gradlew --stop`.
- 로밍 조회 실패 = 로밍 아님.
- 알림 문구는 아래 그대로:
  - 출국: 제목 "해외 로밍 감지", 본문 "문자 전송을 멈추고 보류함에 쌓습니다. 귀국하면 다시 보냅니다." (지울 수 있음)
  - 귀국·보류 없음: 제목 "귀국 감지", 본문 "문자 전송을 다시 시작합니다." (지울 수 있음)
  - 보류 있음: 제목 "보류된 문자 N건이 있습니다", 본문 "눌러서 확인하고 보내세요." (ongoing)

## Review Focus
1. 로밍 상태 콜백이 짧게 여러 번 오면 출국 알림이 중복으로 뜨면 안 됨 → `roaming_notice_shown` 플래그로 1회. (Task 1 테스트)
2. 프로세스가 로밍 중 재시작 → 등록 직후 현재 상태 평가 시 플래그 true면 알림 없음. (Task 1 테스트)
3. 수동 스위치 OFF 상태에서 귀국 → 귀국/보류 알림 없음. (Task 1 테스트)
4. 자동 보류 설정 OFF → 로밍이어도 전송, 알림 없음. (Task 1 테스트)
5. 보류 처리 완료 후 ongoing 알림이 남으면 안 됨 → 재전송 후 sync 호출. (Task 3)

---

### Task 1: `ForwardHoldPolicy` + 테스트
**Files:** Create `domain/held/ForwardHoldPolicy.kt`, Test `HeldPolicyTest.kt`
**Produces:**
```kotlin
enum class RoamingNotice { NONE, ROAMING_STARTED, RETURNED_EMPTY }
data class RoamingDecision(val notice: RoamingNotice, val noticeShown: Boolean)
object ForwardHoldPolicy {
    fun shouldHold(forwardingEnabled: Boolean, holdWhileRoaming: Boolean, isRoaming: Boolean): Boolean
    fun onRoamingState(isRoaming: Boolean, noticeShown: Boolean, holdWhileRoaming: Boolean, forwardingEnabled: Boolean, heldCount: Int): RoamingDecision
    fun showHeldNotice(heldCount: Int, isRoaming: Boolean, holdWhileRoaming: Boolean, forwardingEnabled: Boolean): Boolean
}
```
- `onRoamingState`: 설정 OFF → (NONE, false). 로밍+미표시 → (ROAMING_STARTED, true). 로밍+표시 → (NONE, true). 비로밍+표시 → 귀국: forwardingEnabled && heldCount == 0이면 RETURNED_EMPTY, 아니면 NONE; noticeShown=false. 비로밍+미표시 → (NONE, false).
- `showHeldNotice`: heldCount > 0 && forwardingEnabled && !(holdWhileRoaming && isRoaming).
- [ ] 테스트 작성(위 분기 + Review Focus 1–4) → RED 확인 → 구현 → GREEN.

### Task 2: 설정·로밍 조회·알림
**Files:** Modify `UserPreferencesRepository.kt`; Create `service/RoamingMonitor.kt`, `service/HoldNotifications.kt`
- Prefs: `holdWhileRoaming: Flow<Boolean>`(`roaming_auto_hold`, 기본 true) + setter, `roamingNoticeShown: Flow<Boolean>` + setter.
- `RoamingMonitor.isRoaming(context): Boolean` — 기본 SMS SIM(`SmsManager.getDefaultSmsSubscriptionId()`) TelephonyManager의 `isNetworkRoaming`, 실패 시 false.
- `RoamingMonitor.start(context)/stop()` — API 31+ `TelephonyCallback.ServiceStateListener`, 이하 `PhoneStateListener.LISTEN_SERVICE_STATE`. 등록 직후와 콜백마다 `evaluate(context)`.
- `suspend fun RoamingMonitor.evaluate(context)` — prefs·보류 건수 읽어 `onRoamingState` → 플래그 저장, 알림 표시, `HoldNotifications.syncHeld(...)`.
- `HoldNotifications`: 채널 `held_notice_channel` "보류 문자 안내"(IMPORTANCE_DEFAULT). `showRoamingStarted`, `showReturnedEmpty`, `syncHeld(context, heldCount, show)`(ongoing 표시/취소). ID 2001/2002/2003. 탭 → `MainActivity` + extra `open_held=true`, `FLAG_ACTIVITY_SINGLE_TOP or FLAG_ACTIVITY_CLEAR_TOP`. `POST_NOTIFICATIONS` 미허용이면 조용히 건너뜀.
- [ ] 빌드 성공.

### Task 3: 파이프라인·서비스 연결
- `ForwardingPipeline`: 보류 조건을 `ForwardHoldPolicy.shouldHold(enabled, holdWhileRoaming, RoamingMonitor.isRoaming(context))`로. 로그에 사유 구분("포워딩 꺼짐"/"로밍 중"). 보류 저장 후와 `resendHeld` 끝에 `RoamingMonitor.syncHeldNotice(context)`.
- `SmsNotificationListenerService`: `onListenerConnected`에서 `RoamingMonitor.start`, `onListenerDisconnected`/`onDestroy`에서 `stop`.
- [ ] 빌드 + 전체 단위 테스트 통과.

### Task 4: 화면
- `ExecutionModeScreen`: 카드 "로밍 중 자동 보류" + Switch + 설명 "해외 로밍 중에는 문자를 보내지 않고 보류함에 쌓습니다. 출국·귀국 때 알림으로 알려 드리고, 귀국하면 새 문자는 다시 자동으로 보내며 쌓인 문자는 직접 골라 보냅니다."
- `MainViewModel`: `holdWhileRoaming` StateFlow + setter(설정 변경 시 `evaluate`), `isRoaming: StateFlow<Boolean>` + `refreshRoaming()`(ON_RESUME에서 호출, `syncHeldNotice`도), `openHeldRequest: StateFlow<Boolean>` + `requestOpenHeld()`/`consumeOpenHeld()`.
- `MainActivity`: onCreate/onNewIntent에서 `open_held` → `requestOpenHeld()`.
- `FilterListScreen`: 배너 우선순위 — 수동 OFF 문구 > 로밍 보류 중 "해외 로밍 중 · 문자는 보내지 않고 보류함에 쌓입니다 (보류 N건)" > 보류 있음 문구. `openHeldRequest` true면 다이얼로그 열고 consume. ON_RESUME에 `refreshRoaming()`.
- [ ] 빌드, 실기기 설치·실행(크래시 없음, 설정 스위치 확인, logcat에 감시 등록 로그).
