# open-banking-service 로컬 실행

**기능 명세서 작성 전 초안 · GitHub 저장소 초기 구성**

## 실행

실행 환경과 프로젝트 초기화가 끝나면 서비스 저장소 루트에서 실행합니다. 연동 서비스는 [서비스 경계](architecture/overview.md)에서 확인합니다.

런타임·기동 명령·포트·상태 확인 경로는 실행 골격을 확정할 때 추가합니다.

## DB (로컬)

표는 Flyway가 만든다. 서비스가 켜질 때 `src/main/resources/db/migration`의 파일을 차례로 올린다(공통 표가 없어 V1부터 이 서비스의 표).

1. infrastructure 저장소 `local` 폴더에서 `docker compose up -d mariadb-openbank`로 모의 오픈뱅킹 DB를 띄운다. 처음이거나 DB 계정이 바뀐 뒤라면 그 폴더 README의 "표가 바뀌었을 때" 절 순서로 볼륨을 다시 만든다.
   - 오픈뱅킹 DB만 다시 만들면 하루 한도와 접수 번호가 사라지므로 trade · 은행 DB도 함께 다시 만든다.
2. `local` 프로필과 DB 비밀번호를 주고 실행한다. 비밀번호는 infrastructure `local/.env`의 `LOCAL_DB_PASSWORD` 값이다. DB 포트를 바꿨다면 `LOCAL_OPENBANK_DB_PORT`도 준다(기본 3316).
   - IntelliJ: 실행 설정의 Active profiles에 `local`, Environment variables에 `LOCAL_DB_PASSWORD=<값>;MOCK_OPENBANKING_API_KEY=<키>`
   - 명령줄: `$env:LOCAL_DB_PASSWORD='<값>'; $env:MOCK_OPENBANKING_API_KEY='<키>'; .\gradlew.bat bootRun --args='--spring.profiles.active=local'`
   - `MOCK_OPENBANKING_API_KEY`는 영문 · 숫자로 된 키를 쓴다(예: `openssl rand -hex 32`). trade가 보내는 키(`OPENBANKING_API_KEY`)와 값이 같아야 하고, 없거나 공백뿐이면 상태 확인 주소(`/actuator/health` · `liveness` · `readiness`) 말고는 모두 401이다.
   - `MOCK_BANK_API_KEY`: 모의 은행을 부를 때 보내는 키. 모의 은행 A · B에 주는 값과 같아야 한다. 비어 있어도 서버는 뜨지만(경고 로그) 은행이 401로 거절해 잔액조회와 모의 계좌 연결(`/mock/accounts`)이 500이다.
   - 표가 비어 있으면 켜질 때 시드를 넣으므로 아래 값도 같은 방법으로 준다. 하나라도 비면 빠진 환경 변수 이름을 알리고 서버가 뜨지 않는다. 이미 시드가 있으면 없어도 뜬다.
     - `MOCK_OPENBANKING_ACCOUNT_ENC_KEY` · `MOCK_OPENBANKING_ACCOUNT_HASH_KEY`: 등록 계좌번호 암호화 · 지문 키. 각각 base64로 32바이트(예: `openssl rand -base64 32`)
       - 둘 중 하나라도 없거나 base64 32바이트가 아니면 사용자정보조회(`/v2.0/user/me`)와 잔액조회(`/v2.0/account/balance/fin_num`)가 500이다.
       - 암호화 키(`ENC_KEY`)가 시드를 넣을 때와 다르면 저장된 계좌번호를 풀지 못해 사용자정보조회와 잔액조회가 500이다.
       - 지문 키(`HASH_KEY`)는 조회할 때 계산에 쓰지 않아 값이 달라도 조회는 된다. 계좌를 등록할 때(시드 · 모의 계좌 연결) 같은 계좌의 중복 등록을 막는 지문을 만드는 데 쓰므로, 바꾸면 이미 등록된 계좌를 알아보지 못한다.
     - `MOCK_BANK_A_URL` · `MOCK_BANK_B_URL`: 모의 은행 A · B 주소
     - `SEED_NAME_01` ~ `SEED_NAME_08`: 사람 1~8번 이름. 모의 은행 A · B에 주는 값과 같아야 하고, 본인인증 이름과 글자까지 같아야 한다
       - 이름이 서로 겹치면(앞뒤 공백은 떼고 비교) 겹치는 환경 변수 이름을 알리고 서버가 뜨지 않는다
3. 처음 켜면 로그에 `Successfully applied 4 migrations`가 나온다. 표는 `openbank_mig` 계정이 만들고, 서비스는 `openbank_app` 계정으로 데이터만 읽고 쓴다.

- Compose 없이 띄우려면 테스트 쪽 `TestOpenBankingServiceApplication`을 실행한다(명령줄 `.\gradlew.bat bootTestRun`). Docker로 임시 MariaDB를 띄워 같은 파일을 올린다.
- migration 파일은 DB 담당이 원본 스키마에서 만든다. develop에 들어간 파일은 고치지 않는다(이미 올린 DB가 체크섬이 달라 뜨지 않는다). 표를 바꿔야 하면 DB 담당에게 요청하고, 바뀐 부분은 `V2__설명.sql`처럼 새 번호 파일로 더한다.

## 환경 변수와 배포

로컬 연동은 서비스 설정 또는 팀 Compose 설정에서 주입합니다. 컨테이너와 배포 설정은 운영 문서에서 합의한 방식으로 관리합니다. 비밀값은 실행 환경에서 주입하고 저장소에는 필요한 이름만 기록합니다.
