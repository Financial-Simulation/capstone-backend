# capstone-backend 문서

사회초년생 경제 시뮬레이터 (캡스톤디자인 6조) 백엔드 문서 모음.

## 구조

| 폴더 | 내용 |
|---|---|
| `architecture/` | API 전체 구조, 공통 규칙 요약 |
| `reports/` | 운영 데이터 분석 보고서. 예: [CI/CD·AI 리뷰 분석 (2026-12)](reports/cicd-ai-review-2026-12.md) |
| `tasks/<작업명>/` | 작업 단위 기록. `decision.md`(무엇을 왜 결정했나) · `context.md`(배경·관련 자료) · `checklist.md`(남은 일) · `setup-*.md`(따라 하는 설정 순서) |

## 작업 목록

| 작업 | 상태 | 요약 |
|---|---|---|
| [api-spec-revamp](tasks/api-spec-revamp/decision.md) | 노션 반영 완료 (2026-10-08) | 엔드포인트 32개 → 12개, 서버 입력 비저장 |
| [infra-queue-k6-aws-cicd](tasks/infra-queue-k6-aws-cicd/plan.md) | CI·CD 작성 완료, AWS 설정 중 (2026-11-10). 큐는 팀 합의 전 | `/robust` 작업 큐, k6, AWS(EC2), CI/CD. 설정 순서는 [setup-aws](tasks/infra-queue-k6-aws-cicd/setup-aws.md) |
| [engine-port](tasks/engine-port/decision.md) | 구현·정답 대조 완료 (2026-11-02) | 계산 엔진 Java 이식, `/simulate`·`/compare`·`/reverse`·`/robust`·`/meta` |
| [tax-module-v1.7](tasks/tax-module-v1.7/decision.md) | 구현·정답 대조 완료 (2026-11-02), 리뷰 대기 | 세금 모듈(연말정산·청약·연금저축·4대보험), `/allocations/recommend`, `/reports` |
| [presentation-demo](tasks/presentation-demo/plan.md) | 확정 (2026-10-29) | 피드백에 답하는 발표 PPT 12장(약 8분)과 대본, 데모 수준 B(입력 라이브 + 미리 계산한 결과) |
| [market-rates](tasks/market-rates/decision.md) | 구현 (2026-11-27), 리뷰 대기 | 한국은행 ECOS로 통장·적금·마이너스·대출 기본 금리를 매일 갱신 (`ECOS_API_KEY`가 있을 때만) |

## 원본 문서

- API 명세 (원본): 노션 「선빈 api 명세서」
- 설계 보고서: 노션 「설계보고서 피드백 반영 전」 (2026-10-07)
- 수정 제안서: `API_명세서_수정본.pdf`

## 기록 원칙

- 결정할 때마다 `decision.md`에 **결정 · 이유 · 검토한 대안(기각 이유)** 을 남긴다.
- 성능은 **개선 전후를 같은 조건으로** 측정해 수치로 남긴다.
