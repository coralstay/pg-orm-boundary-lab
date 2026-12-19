---
applyTo: "backend/**,analysis/**,scripts/**"
---

# pg-orm-boundary-lab 실험 소스 · SQL · 통계 엔진 리뷰 기준

- 6축 직교 실험(`EXP-01`..`EXP-06`) 경계 위반, 양방향 허수아비(Strawman) 구현 회귀, 부동소수점 화폐 연산(`float`/`double` 금지, `MoneyKrw` `long` + `Math.addExact`/`Math.subtractExact` 강제)을 우선 지적합니다.
- `EXP-05` 우회 쓰기 차단(7/7) 및 `EXP-06` `FORCE ROW LEVEL SECURITY` 누출·풀 오염 리셋 차단 회귀를 `High` 이상으로 지적합니다.
- 모든 확증 통계 판정이 단일 공식 엔진(`analysis/analyze_experiment.py`)만 사용하는지 확인합니다.
