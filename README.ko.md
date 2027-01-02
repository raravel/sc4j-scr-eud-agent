# SC:R for eud-agent

[English](README.md)

[eud-agent](https://github.com/raravel/eud-agent)의 맵 테스트에 쓰는 [SC4J SC:R 모드](https://github.com/fogofwarlabs/sc4j-scr)의 변종입니다. 테스트에서는 AI가 클라이언트를 조작합니다. 게임은 SC:R 모드와 똑같이 동작하고, 다음을 더합니다.

- `game`: 유닛, 플레이어, 스위치를 읽고 바꾸며, 화면의 메시지를 읽고, 명령을 내리고, 이벤트를 알리는 스크립트 함수.
- `profile`: 트리거와 액션의 수. epScript 문장별로도 셉니다.
- `expect`: 값을 검사하고, 클라이언트를 제어하는 프로그램이 읽도록 결과를 기록합니다.
- 짧은 대기: LAN 게임은 로비의 카운트다운 없이 시작합니다. LAN 게임에서 응답하지 않는 플레이어를 약 4.5초 뒤에 제외할 수 있습니다.

이 모드의 LAN 게임에는 이 모드의 클라이언트만 참가할 수 있습니다.

## 사용

`--control <port>`로 모드를 시작하고 control 연결로 클라이언트에서 스크립트를 실행합니다. 시작 옵션과 LAN 게임은 [SC:R 모드의 README](https://github.com/fogofwarlabs/sc4j-scr/blob/main/README.ko.md#외부-프로그램으로-클라이언트-제어하기)에, 연결은 [클라이언트 제어](https://github.com/fogofwarlabs/sc4j/blob/main/docs/client-control.ko.md)에 있습니다.

[scr-eud-agent.d.ts](src/mod/resources/io/github/raravel/screudagent/scr-eud-agent.d.ts)가 `game`, `profile`, `expect`의 매뉴얼이고, 규칙과 예제가 있습니다. AI에게 프롬프트로 주는 용도로 썼으며, 다른 스크립트 객체의 선언인 엔진 jar의 `control.d.ts`와 모드 jar의 `scr-control.d.ts`를 함께 줍니다.

## 빌드

JDK 25가 필요합니다.

```
git clone --recurse-submodules https://github.com/raravel/sc4j-scr-eud-agent
cd sc4j-scr-eud-agent
./gradlew test :jar
```

모드 jar는 `build/libs/scr-eud-agent.jar`입니다.

통합 테스트는 맵을 실행하므로 스타크래프트: 리마스터 설치가 필요합니다.

```
./gradlew integrationTest "-Psc4j.data=C:/Program Files (x86)/StarCraft"
```

엔진 checkout(`-Psc4j.engine.dir=<folder>`)으로 빌드하면 테스트에 `-Psc4j.wasmtime.dir=<wasmtime C API 릴리즈 폴더>`도 필요합니다.

| 폴더 | 내용 |
|---|---|
| `scr` | SC:R 모드, git submodule |
| `overlay` | 이 모드의 manifest 및 UMS에서 종족 선택을 기다리는 컴퓨터 슬롯에 무작위를 지정하는 LAN 방장 로직 |
| `src/mod` | 함수와 선언 |
| `src/test` | 테스트 |

## 새 SC:R 모드 버전으로 옮기기

1. `scr`에서 릴리즈 태그를 checkout합니다.
2. `./gradlew test :jar`를 실행합니다. 바뀐 overlay 파일이 있다고 나오면 `./gradlew overlayDiff`를 실행해 변경을 `overlay`에 옮기고 `./gradlew acceptOverlay`를 실행합니다. `src/mod`가 쓰는 SC:R class가 바뀌었으면 컴파일러가 위치를 알려 줍니다.
3. `./gradlew integrationTest`를 실행합니다.

## 릴리즈

`main`에서 `gradle.properties`의 `version`을 새 버전으로 바꿉니다. 릴리즈 workflow가 모드를 테스트하고 태그 `v<version>`을 만든 뒤 jar와 체크섬을 올립니다. 이미 태그가 있는 버전의 커밋은 릴리즈하지 않습니다. 릴리즈 노트에는 jar를 빌드하고 테스트한 SC4J 버전이 적힙니다.

## 라이선스

Apache License 2.0 ([LICENSE](LICENSE), [NOTICE](NOTICE)). StarCraft는 Blizzard Entertainment, Inc.의 상표입니다. 이 프로젝트는 Blizzard Entertainment와 제휴하거나 승인받지 않았습니다.
