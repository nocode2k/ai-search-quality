# Agent Context Compaction PoC

## 문제와 가설

에이전트 대화가 길어질 때 단순 슬라이딩 윈도는 초기에 정한 정책과 담당자를 잃을 수 있습니다. 이 PoC는 **전체 이벤트 로그를 보존하고 모델에 전달할 view만 압축하면**, 최근 6개 이벤트만 남기는 기준선보다 초기 핵심 사실을 더 잘 보존하면서 전체 히스토리보다 입력 문자를 줄일 수 있다는 가설을 검증합니다.

공개 근거는 Spring AI의 Session API가 append-only 이벤트 히스토리와 모델 view를 분리한다는 설명, Quarkus의 context compaction이 전체 히스토리를 보존한 채 요약·가지치기로 view를 만든다는 설명입니다.

- [Spring AI Chat Memory to Session API](https://spring.io/blog/2026/11/30/spring-ai-chat-memory-to-session-api)
- [Quarkus Context Compaction](https://quarkus.io/blog/context-compaction/)

## 기준선과 실험군

- 기준선: 최근 6개 이벤트만 유지하는 슬라이딩 윈도. 잘린 이벤트는 복구할 수 없습니다.
- 실험군: 전체 이벤트 로그를 유지하고, `[POLICY]`·`[OWNER]` 이벤트를 고정하며 오래된 도구 출력을 요약한 view를 파생합니다.
- 데이터: 저장소에 포함된 8개 합성 사고 대응 시나리오만 사용합니다.

## 의존성과 실행

- OpenJDK 21(외부 라이브러리·모델·자격 증명 없음)

```bash
cd pocs/agent-context-compaction
chmod +x run.sh verify.sh
./run.sh
./verify.sh
```

## 평가 지표

- `criticalFactRetentionRate`: 정책과 담당자가 모델 view에 함께 남은 시나리오 비율
- `historyRecoverabilityRate`: view 밖의 원본 이벤트를 전체 로그에서 복구할 수 있는 비율
- `promptCharRatioToFullHistory`: 전체 히스토리 문자 수 대비 view 문자 수
- `viewBuildP95/P99Micros`: 로컬 JVM에서 view를 구성·문자열화한 지연시간(2,000회)

## 확인한 결과

OpenJDK 21에서 `./verify.sh`를 실행해 의미 검증이 통과했습니다. 실제 측정값은 [`results/latest.json`](results/latest.json)에 기록합니다. 합성 데이터에서 실험군의 핵심 사실 보존율과 히스토리 복구율은 1.0이었고, 기준선보다 높았으며, view 문자 수는 전체 히스토리보다 작았습니다. 지연시간은 실행 환경에 종속된 참고값입니다.

## 한계와 후속 실험

규칙 기반 압축기이므로 LLM 요약의 누락·왜곡, 토큰 수, 모델 답변의 grounding/환각을 측정하지 않습니다. 오프라인 메모리 의미 검증이며 CTR/CVR 향상을 주장하지 않습니다. 후속 실험은 Spring AI Session Repository 또는 Quarkus/LLM 통합, 고장 주입, timeout/fallback, 실제 tokenizer 기반 비용, 답변 충실도 평가를 포함해야 합니다.
