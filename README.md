# FloatingScreenTime

Android 휴대폰용 스크린 타임 측정·플로팅 위젯 앱의 개발 버전.

## 위치

- 코드·빌드 결과: `C:\programming\Projects\FloatingScreenTime`
- 기획·진행·검증 기록: 옵시디언 `Projects/FloatingScreenTime`
- 기준 문서: 기획.md, 구현 계획.md, 구현 진행 기록.md, 검증 결과.md

## 빌드와 실행

1. Android Studio에서 이 폴더를 열고 Gradle JDK를 Microsoft JDK 17로 설정.
2. `scripts/build.ps1`로 APK·단위 테스트·Lint 실행.
3. `scripts/run-emulator.ps1` 또는 연결된 Android 휴대폰에서 앱 실행.
4. 최초 실행에 위젯·알림 안내를 먼저 표시. 각 안내의 설정을 눌러야 시스템 설정·권한 요청이 열림. 나중에 선택 후 자동 반복 없음.
5. 앱 실행으로 기록 시작. 사용 정보 접근 권한 불필요. 표시·알림 권한이 없어도 측정하며 앱 내부에서 상태·수동 설정 제공.

```powershell
Set-Location 'C:\programming\Projects\FloatingScreenTime'
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\build.ps1
```

DB 마이그레이션·삭제 테스트(전용 에뮬레이터 권장):

```powershell
.\gradlew.bat connectedDebugAndroidTest --console=plain --no-daemon
```

- 계측 테스트는 실행 후 테스트 앱을 정리할 수 있으므로 완료 후 개발 APK 재설치 필요.
- APK: `app/build/outputs/apk/debug/app-debug.apk`
- 초기 개발 범위: Android 9(API 28) 이상, compileSdk/targetSdk 36.
- applicationId: `com.floatingscreentime.app` — Play 등록 전 최종 확인.

## 구현 기능

- 화면 켜짐·잠금 해제 구간의 실제 경과 시간 측정. 위젯 OFF와 독립.
- 사용량·정상 측정 범위·UTC·당시 시간대·시차·삭제 세대 보관.
- 자정·한 시간·시간대·시각 변경 경계 처리와 반복 날짜/시간 합산.
- 투명한 HH:mm 오버레이, 드래그, 이동 잠금 시 터치 통과, 방향별 위치 유지.
- 실제 데이터 달력과 24개 시간 구간 상세 팝업, HH:mm:ss 및 자동 갱신.
- 빈칸·정상 0초·부분 기록 구분, 확인 후 전체 삭제와 삭제 이전 기록 차단.
- 실행 알림·앱 내부 권한 상태·부팅 후 자동 재개 시도.
- 시스템 사용 이력 조회 없음. 서비스 중단 공백을 소급 복원하지 않음.
- 흰 숫자·검은 외곽선 위젯(화면 캡처 없음), 현재 월+양수 기록 월 탐색, 중앙 4열×6행 시간 팝업.

## 저장과 복구 제한

- 15초 및 주요 상태 변경 시 중간 저장. 표시 갱신과 DB 쓰기 분리.
- 동일 세션/시간 구간의 저장 행을 연장하며 재시도 시 이미 저장한 부분을 다시 합산하지 않음.
- 프로세스 강제 종료 시 마지막 미저장 구간이 손실될 수 있음.
- 중단 구간의 당시 시간대·시각 이력을 입증할 수 없으면 추정 복구하지 않음.
- 모든 구간의 완전 복구나 강제 종료 후 무조건 자동 재개를 보장하지 않음.
- 앱 자체 클라우드 백업 없음. Smart Switch 이전 가능성은 별도 미검증.

## 코드 구성

| 위치 | 역할 |
| --- | --- |
| core | 측정 상태, 경과 시간, 시간 구간 분할, 합계, 중간 저장 병합 |
| data | Room DB와 1→2 마이그레이션, 저장·삭제, DataStore 설정 |
| measurement | 권한·상태, foreground service, 화면·잠금 상태 감지, 부팅 수신 |
| overlay | 작은 창, 표시 조건, 이동·잠금·회전 |
| ui | ViewModel과 화면 상태 |

## 검증과 배포

- 자동 검사 및 에뮬레이터 실제 입력 결과는 옵시디언 수정 검증 결과.md에 기록.
- 실기기 절전·제조사 제한·배터리 영향·Smart Switch는 별도 확인 필요.
- specialUse 서비스 사용 사유를 Manifest에 기재했으나 Google Play 적합성·심사 통과는 확정 전.
- 현재 APK는 디버그 빌드이며 스토어 출시본이 아님.

## v0.2.1 화면 재표시 보완

- 화면 ON/잠금 해제 이벤트로 OFF 상태 갱신 대기를 즉시 중단. 잠금 해제 때 창을 재생성.
- Android 백그라운드 제한·측정 알림 채널 상태 및 배터리 설정 안내 추가.
- 사용자 S25+/Android 17에서는 기존 버전도 절전 OFF 시 재표시 정상 확인. 절전 ON의 완전한 복구를 보장하지 않음.
- 최신 검증 및 한계: 옵시디언 `화면 재표시 수정.md`.

## v0.3 화면 크기·설정 안내

- 화면 짧은 변에 따라 위젯 18~28sp 자동 조정, 회전 시 크기 유지.
- 확대 상세 팝업: 폭 94%(최대 560dp)·높이 최대 92%, 시간 격자만 스크롤, 숫자는 칸에 맞춤.
- 위젯·알림·배터리 설정은 먼저 설명하고 안내의 설정 버튼으로만 외부 이동.
- 최신 구현·검증: 옵시디언 `화면 크기와 설정 안내 수정.md`.
