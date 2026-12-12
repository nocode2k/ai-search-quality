# GenAI Capture Fail-Open PoC

## 문제와 가설

GenAI 요청은 짧은 텍스트부터 대형 멀티모달 본문까지 크기 편차가 크고, 관측 파이프라인이 요청 경로에서 본문을 동기 처리하면 서비스 지연과 장애가 로깅 상태에 결합될 수 있습니다.

가설은 **본문 캡처를 짧은 fail-open handoff 뒤 별도 처리하고, 프로세스 전체 메모리 예산을 넘거나 logger가 불가할 때 metadata-only record로 폴백하면**, 동기식 캡처 기준선보다 serving 성공률과 P95/P99를 보호하면서 모든 요청의 분석 레코드를 남길 수 있다는 것입니다.

출처:

- [Netflix: How Netflix Sees Inside GenAI Requests](https://netflixtechblog.medium.com/how-netflix-sees-inside-genai-requests-09a835d6335a)
- [OpenTelemetry semantic conventions for GenAI](https://opentelemetry.io/docs/specs/semconv/gen-ai/)

## 기준선과 실험군

- 기준선: 요청 경로에서 캡처가 끝날 때까지 기다립니다. logger 장애는 serving 실패로 전파되는 의도적인 단순 기준선입니다.
- 실험군: 0.8ms로 모델링한 handoff 후 serving을 계속합니다. logger 장애 또는 16MiB 프로세스 예산 초과 시 본문 대신 metadata-only analytical record를 남깁니다.
- 입력: 4KiB~200MiB의 합성 요청 20건과 합성 지연·동시 메모리 상태입니다. 실제 프롬프트나 개인정보는 없습니다.

## 의존성과 실행

- OpenJDK 21
- 외부 라이브러리·모델·자격 증명 없음

```bash
cd pocs/genai-capture-fail-open
chmod +x run.sh verify.sh
./run.sh
./verify.sh
```

## 평가 지표

- serving 성공률
- serving P95/P99 지연
- analytical record 생성률
- 전체 본문 캡처율과 metadata fallback 비율

## 확인한 결과

OpenJDK 21에서 검증 스크립트를 실행했습니다. 실험군은 합성 logger 장애에서도 serving 성공률과 analytical record 생성률 1.0을 만족했고, P95/P99가 동기식 기준선보다 낮았습니다. 정확한 결과는 [results/latest.json](results/latest.json)에 기록합니다.

## 한계와 후속 실험

지연은 재현성을 위한 **결정론적 합성 시나리오 값**이며 운영 실측이 아닙니다. 실제 Envoy, 네트워크, durable queue, object storage를 구현하지 않았고 캡처된 내용의 유용성·grounding·환각도 평가하지 않습니다. 다음 단계는 Testcontainers/실제 gateway로 고장 주입, backpressure와 timeout, 민감 헤더 제거, 암호화·보존기간, 드롭률, 실제 P95/P99와 저장·전송 비용을 측정하는 것입니다. CTR/CVR 개선을 주장하지 않습니다.
