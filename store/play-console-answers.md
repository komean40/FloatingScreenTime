# Play Console 입력 답안

| 항목 | 답 |
| --- | --- |
| 기본 언어 / 유형 / 가격 | English (US) / 앱 / 무료 |
| 카테고리 | 도구(Tools) |
| 개인정보처리방침 | https://github.com/komean40/FloatingScreenTime/blob/main/docs/privacy-policy.md |
| 앱 액세스 권한 | 로그인 등 제한 없이 모든 기능 사용 가능 |
| 광고 | 없음 |
| 콘텐츠 등급 | 유틸리티 유형. 폭력·성·도박·사용자 간 소통·위치 공유 모두 아니요 |
| 타겟층 | 13세 이상 (13세 미만은 선택하지 않음) |
| 데이터 보안 | 수집·공유하는 데이터 없음 (기기 안에서만 처리) |
| 정부 앱 / 금융 / 건강 | 모두 해당 없음 |
| 광고 ID | 사용 안 함 |

## 포그라운드 서비스: specialUse

**Description of the feature**

> Floatick measures how long the screen is on and unlocked and shows today's total in a small floating clock over other apps. The service samples the screen and lock state while the user is in other apps, updates the clock and stores the totals on the device. It starts when the user opens the app and continues when the clock is turned off, so the daily calendar stays complete.

**Impact if the task is deferred or interrupted**

> The floating clock would disappear or show a wrong time, and the interrupted period could not be recovered, because the app does not read system usage history. No other foreground service type covers a continuous screen-time clock.

**영상:** `foreground-service-demo.mp4`를 YouTube에 "일부 공개"로 올리고 링크 입력.
