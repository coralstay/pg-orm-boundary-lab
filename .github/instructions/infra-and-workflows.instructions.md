---
applyTo: "infra/**,.github/workflows/**"
---

# pg-orm-boundary-lab 인프라 · 워크플로 리뷰 기준

- 상시 과금 자원(`Cloud SQL`, `Cloud Run`, `GKE`, 자가 삭제 GCE VM) 추가 금지(`$0.00/월` 비용 가드) 및 `shutdown -P` 호출 금지를 최우선(`High`)으로 점검합니다.
- 외부 GitHub Actions의 40자리 커밋 해시(`SHA`) 고정과 최소 권한(`contents: read`) 유지를 확인합니다.
