# 📱 SMSForwarder (SMS & 알림 자동 포워딩 앱)

![GitHub Tag](https://img.shields.io/github/v/tag/psmoke82/SMSForwarder?color=blue&label=version)
![Android](https://img.shields.io/badge/Android-7.0%2B-green)
![License](https://img.shields.io/badge/License-MIT-orange)

**SMSForwarder**는 수신된 SMS 문자 메시지 및 단말기의 다양한 앱(카카오톡, 은행/카드사 결제 알림 등) 알림을 실시간 감지하여 지정된 수신 번호로 자동 포워딩해주는 Android 애플리케이션입니다.

> ⚠️ **v1.2.9부터 패키지명이 바뀌었습니다** (`com.example.smsforwarder` → `io.github.psmoke82.smsforwarder`). 이전 버전 위에 업데이트로 설치되지 않으므로, 기존 앱에서 로컬 백업을 내보낸 뒤 새 앱에서 불러와 주세요. 자세한 절차는 [CHANGELOG](CHANGELOG.md)를 참고하세요.

---

## 🌟 주요 기능 (Key Features)

- 📩 **SMS & 앱 알림 실시간 감지**: OS 수준의 SMS 수신기(`SMS_RECEIVED`) 및 알림 접근 서비스(`NotificationListenerService`)를 통한 철저한 메시지 캐칭.
- ↕️ **필터 목록 드래그 앤 드롭 순서 변경**: 필터 카드 좌측의 핸들(≡)을 터치하여 자유롭게 순서를 재배치하고, 화면 끝 도달 시 자동 스크롤(Auto-scroll) 지원.
- 💰 **결제 금액 자동 추출 및 실적 합산 엔진**: 수신 메시지(문자/알림)에서 결제 금액을 자동 추출하고 필터별 월간/연간 누적 합계 관리 및 취소/환불 금액 자동 차감. 합산 기간은 항상 한국 시간 기준이라 해외 어느 시간대에서 결제해도 합계가 초기화되지 않음.
- 💱 **글로벌 외화 결제 실시간 원화 환산**: 40여 개 외화 통화 자동 인식 및 실시간 환율 API 연동 원화 환산 지원. 통화코드(USD·CNY·JPY 등), 기호(¥·￥·円·元·HK$·S$·NT$ 등), 한글 단위(달러·위안·엔·파운드·바트)를 알아보며, 승인 시각·날짜·카드번호처럼 통화 옆에 있는 다른 숫자를 금액으로 착각하지 않음.
- 📊 **월간 실적 조회 화면 (드릴다운)**: 필터 ➔ 연도 ➔ 월 3단계 계층 구조로 과거 및 현재 월별 합산 내역을 한눈에 조회.
- 🧾 **월별 결제내역 팝업**: 월간 실적 화면에서 월을 누르면 그 달에 합산된 결제를 날짜·가맹점·금액 한 줄씩 보여 주고, 날짜나 금액 기준으로 정렬. 행을 누르면 원본 문자 전체 표시.
- 🚫 **중복 알림 자동 제외 · 합산제외**: 같은 알림이 몇 시간 뒤 다시 들어와도 알림 시각과 내용으로 중복을 가려 전송·합산하지 않음. 실행 기록과 결제내역 팝업에서 건별로 합산제외하거나 다시 합산할 수 있고, 월·연 합계가 자동 조정됨.
- ✏️ **월 합계 직접 수정**: 지나간 달을 포함한 모든 월의 합계를 월간 실적 화면에서 바로 수정하고, 올해 합계도 차이만큼 함께 조정.
- ⏸ **포워딩 일시정지와 보류함**: 메인 화면 상단 바 스위치로 필터 설정은 그대로 둔 채 전송만 멈춤 (해외 로밍 중 문자 요금 방지 등). 멈춘 동안 들어온 결제는 합산과 문자 생성까지 평소처럼 하고 보류함에 저장. 다시 켜면 보류 문자 목록(2줄 요약, 누르면 전체 문자)에서 보낼 것만 골라 받은 순서대로, 받은 시점의 내용·합계 그대로 전송. 해외 로밍 중에는 자동으로 보류하고(설정에서 끌 수 있음), 출국·귀국 순간 알림으로 알려 주며, 귀국 후 보류 문자가 있으면 처리할 때까지 알림을 유지.
- 🛡️ **스마트 중복 전송 방지 (Deduplication Cache)**: 동일한 알림이나 문자가 수 초 내 연속 수신될 때 발생할 수 있는 중복 발송을 메모리 캐시 기반으로 자동 차단. 같은 문자가 SMS 수신과 문자 앱 알림 두 경로로 들어와도, 어느 쪽이 먼저 오든 같은 필터로는 한 번만 전송·합산.
- 👤 **연락처 이름 자동 연동**: 수신 전화번호를 단말기 연락처 DB와 대조하여 `010-1234-5678 (홍길동)` 형태로 자동 병기.
- 🎯 **정밀한 포워딩 필터 지원**:
  - **대상 앱 지정**: 특정 앱(삼성 메시지, 카카오톡, 금융 앱 등) 또는 전체 앱 대상 포워딩.
  - **키워드 조건 설정**: 포착 키워드(AND / OR 조합) 및 포함 시 전송을 거부하는 **제외 키워드** 설정.
- 📝 **커스텀 메시지 템플릿 치환**: `{appName}`, `{title}`, `{body}`, `{filterName}`, `{timestamp}`, `%mtot%`(월누적), `%ytot%`(연누적) 치환 태그를 활용한 가공 메시지 발송.
- 📋 **컴팩트 실행 기록 관리 & 검색**: 전송 성공/실패 여부, 원본 알림 내용, 전송 시각, 인식 금액 및 환율 정보를 실시간 검색 및 최대 20,000건 저장 지원.
- 🔋 **포그라운드 서비스 동작 지원**: 상단바 고정 알림을 통해 OS의 수면/절전 모드에 의한 서비스 종료 없이 24시간 안정적인 포워딩 유지.
- 💾 **설정 백업 및 복구**: 등록된 포워딩 필터와 앱 설정은 물론, 월간 금액합산 이력 및 진행 중인 당월·당해 연도 실적까지 로컬 파일로 백업/복구하고, 구글 계정 자동 백업(선택)도 지원. 진행 중인 실적은 백업 시점의 집계 구간과 복원 시점의 구간이 일치할 때에만 반영되어, 오래된 백업으로 낡은 누적액이 되살아나지 않습니다.
- ☁️ **구글 계정 자동 백업 (선택)**: 백업 화면의 체크박스로 켜면 폰에 로그인된 구글 계정으로 필터·금액합산·실행 기록을 하루 1회 자동 백업하고, 앱 재설치나 새 폰 설정 시 자동 복원. 구글 클라우드/OAuth 설정이 필요 없으며, 켤 때 폰의 Google 백업 설정 화면으로 바로 이동하는 안내 제공. 앱에 필터가 하나도 없으면 백업을 중단해 빈 앱이 기존 백업을 덮어쓰지 못하도록 보호.
- 🔒 **민감 정보 보호**: 수신 문자 원문과 전달 대상 번호가 저장된 내부 DB는 기본적으로 안드로이드 자동 백업에서 제외되며, 구글 계정 자동 백업을 켠 경우에도 종단간 암호화되는 백업(화면 잠금 설정)이나 기기 간 직접 전송일 때만 포함. 릴리즈 빌드는 시스템 로그(logcat)에도 문자 본문과 전화번호 전체를 남기지 않음.
- 🧩 **홈 화면 위젯 (재전송 건수 / 금액 합산)**: Jetpack Glance 기반 위젯 2종으로 앱을 열지 않고도 필터+기간별 재전송 건수, 필터별 이번 합산기간 누적 금액을 홈 화면에서 바로 확인. 위젯 크기(1x1~4x3 이상)에 따라 표시 정보가 반응형으로 달라지며, 배경 투명도 조절 슬라이더 제공. SMS/알림 수신은 물론 앱에서 필터 수정·금액 초기화·백업 복원을 해도 즉시 자동 갱신되고, 탭하면 해당 필터로 전송 로그/월별 집계 화면으로 바로 이동.

---

## 🛠️ 기술 스택 (Tech Stack)

| 구분 | 기술 스택 |
| :--- | :--- |
| **언어 (Language)** | Kotlin |
| **UI 프레임워크** | Jetpack Compose, Material 3 Design |
| **홈 화면 위젯** | Jetpack Glance (glance-appwidget) |
| **아키텍처** | Clean Architecture, MVVM (ViewModel, StateFlow) |
| **데이터베이스** | Room DB (KSP 코드 생성, 스키마 JSON 내보내기) |
| **비동기 처리** | Kotlin Coroutines & Flow |
| **최소 / 타겟 SDK** | Min SDK 24 (Android 7.0) / Target SDK 35 (Android 15) |

---

## 🔒 필수 권한 (Permissions)

앱의 정상적인 작동을 위해 다음 권한이 필요합니다:

1. **SMS 관련 권한 (`RECEIVE_SMS`, `SEND_SMS`, `READ_SMS`)**: SMS 문자를 감지하고 타 수신자에게 전송하기 위한 필수 권한.
2. **알림 접근 허용 (`BIND_NOTIFICATION_LISTENER_SERVICE`)**: 카카오톡, 카드사 등 앱 알림을 캐치하기 위한 설정.
3. **연락처 읽기 권한 (`READ_CONTACTS`)**: 수신 번호에 대응하는 연락처 이름을 자동 조회하여 표기하기 위한 권한.
4. **알림 게시 권한 (`POST_NOTIFICATIONS`)**: Android 13(API 33) 이상에서 포그라운드 감시 서비스 알림을 띄우기 위한 권한.
5. **전화 상태 읽기 권한 (`READ_PHONE_STATE`)**: Android 17(One UI 9.0) 이상에서 긴 문자를 분할 전송할 때 시스템이 SIM 정보를 조회하며 요구하는 권한. 권한 팝업에는 '전화 걸기 및 관리'로 표시되지만 앱은 전화를 걸지 않음.

---

## 📂 프로젝트 구조 (Project Structure)

```text
io.github.psmoke82.smsforwarder
├── data
│   ├── backup (LocalBackupManager, BackupMigrator, AutoBackupAgent, AutoBackupSettings)
│   ├── local (Room Database, Entity, DAO)
│   ├── model (BackupPayload, YearlyTotalBackupEntry 등)
│   └── repository (ForwarderRepository, UserPreferencesRepository, ExchangeRateRepository)
├── domain
│   ├── model (Filter, ForwardLog 등 도메인 객체)
│   ├── held (HeldResendPlanner, ForwardHoldPolicy: 보류·재전송·로밍 알림 판단)
│   └── parser (FilterEvaluator, TemplateParser, MessageDeduplicator, AmountExtractor)
├── service
│   ├── SmsReceiver (SMS 수신 브로드캐스트)
│   ├── SmsNotificationListenerService (알림 리스너)
│   ├── ForwardingPipeline (두 수신 경로 공용: 필터 매칭 → 금액 합산 → 템플릿 → 전송 → 로그)
│   ├── ForwarderForegroundService (포그라운드 서비스)
│   ├── RoamingMonitor / HoldNotifications (로밍 감지, 출국·귀국·보류 알림)
│   └── SmsSender (SMS 발송 헬퍼)
├── ui
│   ├── components (공통 다이얼로그 & 컴포넌트)
│   ├── navigation (Compose NavGraph)
│   ├── screen (필터 목록, 필터 편집, 실행 기록 등 화면)
│   └── MainViewModel (상태 관리 ViewModel)
├── widget (Jetpack Glance 홈 화면 위젯: ForwardCountWidget, AmountSummaryWidget,
│           각 Config Activity, WidgetUpdater, 반응형 사이즈/설정 모델)
└── utils
    ├── ContactUtils (연락처 이름 조회 유틸)
    └── SensitiveLog (릴리즈 빌드 로그의 문자 본문·전화번호 가림)
```

---

## 🚀 시작하기 (Getting Started)

1. 저장소를 클론(Clone)합니다:
   ```bash
   git clone https://github.com/psmoke82/SMSForwarder.git
   ```
2. Android Studio에서 프로젝트를 오픈한 후 Gradle Sync를 수행합니다.
3. 단말기(또는 에뮬레이터)를 연결하고 빌드 및 실행합니다:
   ```bash
   ./gradlew assembleDebug
   ```

---

## 📄 라이선스 (License)

This project is licensed under the MIT License - see the [LICENSE](LICENSE) file for details.
