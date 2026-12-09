# 포워딩 마스터 스위치 + 보류함 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 포워딩 전체 on/off 스위치. OFF 동안 문자는 합산·생성까지 하고 보류 저장, ON 전환 시 사용자가 고른 보류 문자만 원래 내용 그대로 순차 재전송.

**Architecture:** `UserPreferencesRepository`에 `forwarding_enabled` 저장. `ForwardingPipeline`이 `sendSms` 직전에 스위치를 보고 OFF면 `forward_logs` 행을 `isHeld = 1`로 저장. 재전송은 같은 행을 갱신(새 행 없음). UI는 `FilterListScreen` 상단 바 스위치 + 배너 + `HeldMessagesDialog`.

**Tech Stack:** Kotlin, Jetpack Compose (Material3), Room 2.7.2 (KSP, schema export), DataStore Preferences, JUnit4 (JVM unit test만 존재).

**Spec:** `docs/superpowers/specs/2026-12-09-forwarding-master-switch-design.md`

## Global Constraints

- 사용자 문구는 한국어. 문구는 이 플랜에 적힌 그대로 쓴다.
- DB `version = 8 → 9`, 파괴적 fallback 금지 (기존 주석 정책 유지). `app/schemas/.../9.json` 생성 확인.
- 커밋은 하지 않는다. 변경은 누적하고, 각 Task 끝에 `CHANGELOG.md` 미확정 영역에 한 줄 기록 (전역 규칙). 커밋/푸시는 사용자 확인 후 일괄.
- 빌드 전 `./gradlew --stop`. 실기기 설치는 `adb install -r --user 0`만 (`installDebug` 금지).
- 로그에 문자 본문/번호 평문 금지: 기존 `SensitiveLog.text()` / `SensitiveLog.phone()` 사용 (#2 관련).
- 스위치 상태는 `BackupPayload`에 넣지 않는다.

## Review Focus

1. OFF 상태에서 같은 알림이 SMS·알림 두 경로로 들어옴 → 보류 행은 1개만 (기존 `MessageDeduplicator`/`hasSameMessage`가 보류 저장보다 앞에 있어야 함). Task 3에서 순서 유지 확인.
2. 재전송 버튼 연타 / 다이얼로그가 두 번 열림 → 같은 보류 문자가 두 번 나가면 안 됨. Task 4: `resendHeld`는 전송 직전 DB에서 `isHeld = 1`인지 재확인하고, 아니면 건너뜀.
3. 보류 중 필터 삭제·이름 변경·수신번호 변경 → 저장해 둔 `recipientNumber`/`parsedMessage`로 보냄 (필터를 다시 읽지 않음). Task 4 플래너 테스트에 반영.
4. 재전송 중 앱 종료/화면 회전 → 프로세스 스코프에서 실행되므로 계속 진행, 미처리 건은 `isHeld = 1`로 남음. Task 4.
5. 로그 2만 건 정리 → 보류 행 보존. Task 1 쿼리.

---

### Task 1: 데이터 계층 — `isHeld` 컬럼, 마이그레이션, DAO

**Files:**
- Modify: `data/local/entity/LogEntity.kt` (필드 + `toDomain`/`fromDomain`)
- Modify: `domain/model/ForwardLog.kt`
- Modify: `data/local/AppDatabase.kt` (`version = 9`, `MIGRATION_8_9`, `addMigrations`에 추가)
- Modify: `data/local/dao/LogDao.kt`
- Modify: `data/repository/ForwarderRepository.kt` (인터페이스 + Impl)

(경로는 `app/src/main/java/io/github/psmoke82/smsforwarder/` 기준)

**Interfaces:**
- Produces:
  - `LogEntity.isHeld: Boolean` = `@ColumnInfo(defaultValue = "0") val isHeld: Boolean = false`, `ForwardLog.isHeld: Boolean = false` (KDoc: "포워딩 OFF로 보내지 않고 보류 중. 재전송/폐기 시 false").
  - `LogDao.getHeldLogs(): List<LogEntity>` — `WHERE isHeld = 1 ORDER BY timestamp ASC, id ASC`
  - `LogDao.observeHeldLogs(): Flow<List<LogEntity>>` — 같은 조건
  - `LogDao.isStillHeld(id: Long): Boolean` — `SELECT EXISTS(SELECT 1 FROM forward_logs WHERE id = :id AND isHeld = 1)`
  - `LogDao.markHeldResult(id: Long, isSuccess: Boolean, errorMessage: String?)` — `UPDATE ... SET isHeld = 0, isSuccess = :isSuccess, errorMessage = :errorMessage WHERE id = :id AND isHeld = 1`
  - Repository: `fun observeHeldLogs(): Flow<List<ForwardLog>>`
- 변경: `pruneOldLogs` → `DELETE ... WHERE isHeld = 0 AND id NOT IN (...)`; `getLogCounts` → `AND isHeld = 0` 추가.

- [ ] **Step 1:** `MIGRATION_8_9`: `ALTER TABLE \`forward_logs\` ADD COLUMN \`isHeld\` INTEGER NOT NULL DEFAULT 0`. KDoc: "포워딩 OFF 동안 보류된 메시지 표시 (#7)".
- [ ] **Step 2:** 엔티티/도메인/DAO/Repository 변경 적용.
- [ ] **Step 3:** 빌드: `./gradlew --stop; ./gradlew assembleDebug` → `BUILD SUCCESSFUL`.
- [ ] **Step 4:** `app/schemas/io.github.psmoke82.smsforwarder.data.local.AppDatabase/9.json` 존재 + `"isHeld"` 포함 확인 (`grep -c isHeld`  ≥ 1).
- [ ] **Step 5:** `CHANGELOG.md` 미확정 영역 기록.

### Task 2: 재전송 계획 순수 로직 + 단위 테스트

**Files:**
- Create: `domain/held/HeldResendPlanner.kt`
- Test: `app/src/test/java/io/github/psmoke82/smsforwarder/HeldResendPlannerTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  data class HeldSendItem(val logId: Long, val recipientNumber: String, val message: String)
  data class HeldResendPlan(val toSend: List<HeldSendItem>, val toDiscard: List<Long>)
  object HeldResendPlanner {
      fun plan(held: List<ForwardLog>, selectedIds: Set<Long>): HeldResendPlan
  }
  const val HELD_DISCARDED_MESSAGE = "보류 후 전송하지 않음"
  ```
  - `toSend`: `held` 중 `selectedIds`에 있는 것, `timestamp` 오름차순(동률 `id` 오름차순). 메시지/번호는 로그에 저장된 `parsedMessage`/`recipientNumber` 그대로.
  - `toDiscard`: `held` 중 선택 안 된 id. `selectedIds`에만 있고 `held`에 없는 id는 무시.

- [ ] **Step 1: 실패 테스트 작성**

```kotlin
class HeldResendPlannerTest {
    private fun log(id: Long, ts: Long, msg: String, to: String = "01011112222") = ForwardLog(
        id = id, timestamp = ts, filterName = "카드", appName = "a", packageName = "p",
        rawTitle = "", rawBody = "b$id", parsedMessage = msg, recipientNumber = to,
        isSuccess = false, isHeld = true
    )

    @Test fun sends_selected_in_timestamp_order_with_stored_text() {
        val held = listOf(log(3, 300, "3만원, 합산 16만원"), log(1, 100, "1만원, 합산 11만원"), log(2, 200, "2만원, 합산 13만원"))
        val plan = HeldResendPlanner.plan(held, setOf(1, 2, 3))
        assertEquals(listOf("1만원, 합산 11만원", "2만원, 합산 13만원", "3만원, 합산 16만원"), plan.toSend.map { it.message })
        assertEquals(emptyList<Long>(), plan.toDiscard)
    }

    @Test fun unselected_go_to_discard_and_keep_others_text_unchanged() {
        val held = listOf(log(1, 100, "1만원, 합산 11만원"), log(2, 200, "2만원, 합산 13만원"), log(3, 300, "3만원, 합산 16만원"))
        val plan = HeldResendPlanner.plan(held, setOf(1, 3))
        assertEquals(listOf(1L, 3L), plan.toSend.map { it.logId })
        assertEquals("3만원, 합산 16만원", plan.toSend[1].message)
        assertEquals(listOf(2L), plan.toDiscard)
    }

    @Test fun uses_stored_recipient_not_current_filter() {
        val plan = HeldResendPlanner.plan(listOf(log(1, 100, "m", to = "01099998888")), setOf(1))
        assertEquals("01099998888", plan.toSend.single().recipientNumber)
    }

    @Test fun same_timestamp_ordered_by_id() {
        val plan = HeldResendPlanner.plan(listOf(log(5, 100, "b"), log(4, 100, "a")), setOf(4, 5))
        assertEquals(listOf(4L, 5L), plan.toSend.map { it.logId })
    }

    @Test fun unknown_selected_ids_ignored() {
        val plan = HeldResendPlanner.plan(listOf(log(1, 100, "m")), setOf(1, 99))
        assertEquals(listOf(1L), plan.toSend.map { it.logId })
    }
}
```

- [ ] **Step 2:** `./gradlew :app:testDebugUnitTest --tests "*HeldResendPlannerTest"` → 컴파일 실패(FAIL).
- [ ] **Step 3:** `HeldResendPlanner.plan` 구현.
- [ ] **Step 4:** 같은 명령 → 5개 PASS.

### Task 3: 스위치 설정 + 파이프라인 보류 + 서비스 알림 문구

**Files:**
- Modify: `data/repository/UserPreferencesRepository.kt`
- Modify: `service/ForwardingPipeline.kt` (`forwardWithFilter`의 `NonCancellable` 블록)
- Modify: `service/ForwarderForegroundService.kt` (`createNotification`)
- Modify: `ui/MainViewModel.kt` (`init`의 서비스 시작 collect)

**Interfaces:**
- Produces:
  - `UserPreferencesRepository.forwardingEnabled: Flow<Boolean>` (키 `booleanPreferencesKey("forwarding_enabled")`, 기본 `true`)
  - `suspend fun UserPreferencesRepository.setForwardingEnabled(enabled: Boolean)`

- [ ] **Step 1:** 설정 Flow/setter 추가.
- [ ] **Step 2:** 파이프라인: 템플릿 생성(`parsedMessage`) 후, `sendSms` 전에 `UserPreferencesRepository(context).forwardingEnabled.first()` 확인. OFF면 `sendSms` 호출 없이 `LogEntity(..., parsedMessage = parsedMessage, isSuccess = false, errorMessage = null, isHeld = true)` 저장, `WidgetUpdater.notifyLogInserted` 호출, `Log.i(TAG, "[포워딩 꺼짐] 필터 '${name}' 문자를 보류함에 저장")`. 중복 차단 두 단계와 합산은 기존 순서·위치 그대로 (스위치 확인보다 앞).
- [ ] **Step 3:** 서비스 알림: `onStartCommand`에서 `runBlocking { UserPreferencesRepository(this).forwardingEnabled.first() }`로 읽어 OFF면 제목 `"SMSForwarder 일시정지"`, 본문 `"포워딩 꺼짐 · 문자는 보내지 않고 보류함에 쌓입니다."`, ON이면 기존 문구.
- [ ] **Step 4:** `MainViewModel.init`: `executionMode`와 `forwardingEnabled`를 `combine`해 collect → FOREGROUND면 `ForwarderForegroundService.start(context)` (재호출 시 알림 갱신), 아니면 `stop`.
- [ ] **Step 5:** `./gradlew assembleDebug` → `BUILD SUCCESSFUL`. `CHANGELOG.md` 기록.

### Task 4: 재전송 실행 + ViewModel 상태

**Files:**
- Modify: `service/ForwardingPipeline.kt`
- Modify: `ui/MainViewModel.kt`

**Interfaces:**
- Consumes: Task 1 DAO, Task 2 `HeldResendPlanner`, Task 3 설정.
- Produces:
  - `data class HeldResendResult(val sent: Int, val failed: Int, val discarded: Int)`
  - `suspend fun ForwardingPipeline.resendHeld(context: Context, selectedIds: Set<Long>): HeldResendResult` — `getHeldLogs()` → `plan()` → `toSend` 순서대로: `isStillHeld(id)`가 false면 건너뜀(세지 않음), 아니면 `SmsSender.sendSms` → `markHeldResult(id, ok, error?.localizedMessage)`. 각 건은 `withContext(NonCancellable)`. `toDiscard`는 `markHeldResult(id, false, HELD_DISCARDED_MESSAGE)`. 끝나면 `WidgetUpdater.notifyLogInserted(context, null)` 호출 가능 여부 확인 후 위젯 갱신.
  - 재전송 동시 실행 방지: `ForwardingPipeline` 내부 `Mutex`로 `resendHeld` 전체를 `withLock`.
  - `MainViewModel.forwardingEnabled: StateFlow<Boolean>` (initial `true`)
  - `MainViewModel.heldLogs: StateFlow<List<ForwardLog>>` (initial `emptyList()`)
  - `MainViewModel.setForwardingEnabled(enabled: Boolean)`
  - `MainViewModel.resendHeld(selectedIds: Set<Long>, onDone: (HeldResendResult) -> Unit)` — `ForwardingPipeline.launch { ... }`로 실행(뷰모델 수명과 분리), 결과는 메인 스레드로 `onDone`.

- [ ] **Step 1:** 구현.
- [ ] **Step 2:** `./gradlew assembleDebug` + `./gradlew :app:testDebugUnitTest` → 모두 PASS.
- [ ] **Step 3:** `CHANGELOG.md` 기록.

### Task 5: UI — 상단 바 스위치, 배너, 보류 다이얼로그, 로그 칩

**Files:**
- Create: `ui/components/HeldMessagesDialog.kt`
- Modify: `ui/screen/FilterListScreen.kt` (`TopAppBar.actions`, `LazyColumn` 첫 item 위 배너)
- Modify: `ui/screen/LogListScreen.kt` (상태 칩 ~279-298행)

**Interfaces:**
- Consumes: Task 4 ViewModel API.
- Produces: `@Composable fun HeldMessagesDialog(held: List<ForwardLog>, onSend: (Set<Long>) -> Unit, onDismiss: () -> Unit)`

- [ ] **Step 1:** 상단 바 `actions`: 기존 `+` 버튼 앞에 `Text("포워딩", style = labelMedium)` + `Switch(checked = forwardingEnabled, onCheckedChange = ...)`. OFF→ON 전환 시 `heldLogs`가 비어 있지 않으면 다이얼로그 표시.
- [ ] **Step 2:** 배너 (`LazyColumn` 맨 앞 item, `errorContainer`/`tertiaryContainer` 계열 Card):
  - OFF: `"포워딩 꺼짐 · 문자는 보내지 않고 보류함에 쌓입니다 (보류 ${n}건)"`
  - ON + 보류 있음: `"보류된 문자 ${n}건 · 눌러서 확인"` — 탭 시 다이얼로그.
  - ON + 보류 없음: 배너 없음.
- [ ] **Step 3:** `HeldMessagesDialog`: 제목 `"보류된 문자 ${n}건"`, 오래된 순 목록. 항목 = `Checkbox` + `yyyy-MM-dd HH:mm` 수신시각 + 필터명 + `parsedMessage` 3줄 미리보기. 기본 전체 체크(`held`가 바뀌면 새 id도 체크로 추가). 버튼: 확인 `"선택 ${k}건 보내기"` (k=0이면 `"모두 보내지 않기"`), 취소 `"나중에"`. 확인 시 `onSend(selected)` 후 닫음.
- [ ] **Step 4:** 전송 결과 `Toast`: `"보류 문자 ${sent}건 전송"` + (failed>0이면 `", 실패 ${failed}건"`) + (discarded>0이면 `", 보내지 않음 ${discarded}건"`).
- [ ] **Step 5:** `LogListScreen` 상태 칩: `log.isHeld`면 `"보류"` 텍스트, `Icons.Default.Schedule`(없으면 `PauseCircle`), `secondaryContainer` 색. 실패 사유 표시 조건(`!isSuccess && errorMessage`)은 보류 행에서 `errorMessage == null`이라 자연히 숨겨짐.
- [ ] **Step 6:** `./gradlew assembleDebug` → `BUILD SUCCESSFUL`. `CHANGELOG.md` 기록.

### Task 6: 실기기 검증 + 테스트 APK

**Device:** `192.168.219.110:37709` (`adb connect`), 패키지 `io.github.psmoke82.smsforwarder`.

- [ ] **Step 1:** `adb connect 192.168.219.110:37709` → `adb devices`에 `device` 상태 확인.
- [ ] **Step 2:** 업데이트 설치(`adb install -r --user 0`) 후 앱 실행 → `crash.txt` 비어 있음, 기존 필터·로그 유지(마이그레이션 성공).
- [ ] **Step 3:** `ui.xml`에서 상단 바 `"포워딩"` 스위치 확인 → 탭해서 OFF → 배너 `"포워딩 꺼짐"` 텍스트 확인.
- [ ] **Step 4:** 보류 생성: 실제 결제 알림 대신 기존 필터 조건에 맞는 테스트 알림/문자가 필요. 방법을 사용자와 상의(예: 사용자 폰으로 자기 번호에 필터 키워드 문자 발송). 로그 화면에 `"보류"` 칩, 실제 발송 없음 확인.
- [ ] **Step 5:** 스위치 ON → 다이얼로그 `"보류된 문자 N건"` 확인 → 보내기 → 로그 칩이 `"성공"`으로 바뀌고 새 로그 행이 늘지 않음 확인.
- [ ] **Step 6:** 테스트 APK: `-PtestStamp=HHmm`으로 `assembleDebug`, `releases/test/SMSForwarder_debug_YYMMDD_HHmm.apk` 복사, `Test-Path` 확인 후 경로 안내.
