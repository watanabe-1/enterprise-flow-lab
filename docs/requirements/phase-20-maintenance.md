# Phase 20.1〜20.6 セキュリティ保守

## 20.6 出荷実験の依存更新

2026年12月27日、main の `d28165c` と更新PRを比較した。下記20.2の版は保守開始時の記録。通常DBの変更や新しいサービス契約は行わない。

|PR|判断と根拠|
|---|---|
|#2、#70|Boot 4.2.1とBeam 2.79.0は既に採用済み。重ねて取り込まない。|
|#4|Bun 1.5.0は採用済み。Maven 3.10.2とJava 27の組合せは競合し、[旧CI](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/51910298830)ではPOMとMavenのJDKを照合する検査で停止した。[ADR 0026](../adr/0026-security-maintenance.md)に従いMaven 3.10.3とJava 21を維持する。|
|#109、#110、#111|[LZ4 1.16.0](https://repo.maven.apache.org/maven2/at/yawk/lz4/lz4-java/1.16.0/)、[Jackson BOM 2.23.1](https://repo.maven.apache.org/maven2/com/fasterxml/jackson/jackson-bom/2.23.1/)、[Snappy 1.1.10.13](https://repo.maven.apache.org/maven2/org/xerial/snappy/snappy-java/1.1.10.13/)を[出荷実験](../../experiments/shipments/pom.xml)で一緒に検証する。配布POMはApache-2.0で追加購入なし。LZ4は個別CIに通った候補を選び、[1.17.0](https://github.com/yawkat/lz4-java/releases/tag/v1.17.0)への追随は次回に分ける。|

旧基点での個別CIは[LZ4](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52087364012)、[Jackson](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52087371400)、[Snappy](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52087376417)とも成功。同時更新時の互換性は[比較実験](../../experiments/shipments/README.md)で中断前のLZ4と再開後のSnappyを混在させ、同一出荷の初回・再送・改変を区別して検査する。失敗時は依存と試験をまとめて戻し、候補ごとに切り分ける。

mainの[監査結果](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52112870664)は高判定2件が継続。[Keycloak 26.8.4](https://github.com/keycloak/keycloak/releases/tag/26.8.4)と[Beam同梱JAR 0.1](https://repo.maven.apache.org/maven2/org/apache/beam/beam-vendor-grpc-1_69_0/)の更新は確認できなかった。上記3件の更新で解消したとは扱わない。20.3の期限、対象の完全一致、外部配布保留を維持する。

2026年12月27日、[Issue #107](https://github.com/watanabe-1/enterprise-flow-lab/issues/107)と[採用判断](../adr/0026-security-maintenance.md)。取引、在庫、金額、権限の業務仕様に変更なし。既存DBでの演習や外部配布は行わない。

## 20.1 棚卸しと20.2 更新

|対象・原本|採用と確認方法|
|---|---|
|[Compose](../../compose.yaml)、[開発環境](../../.devcontainer/Dockerfile)|本人の停止許可を得て[Docker Desktop](https://docs.docker.com/desktop/release-notes/)を4.102.0から4.103.0、[Engine](https://github.com/moby/moby/releases/tag/docker-v29.10.2)とCLIを29.10.1から29.10.2に更新。Linuxコンテナ、Compose 5.8.1を維持。Windows本体・WSL・Docker DesktopはリポジトリのCI対象外。|
|DB・API|[PostgreSQL 17.12](https://www.postgresql.org/support/versioning/)は2029年11月までの系列。Alpine 3.25のパッケージを更新。Ubuntu 24.04のTemurin 21、[Maven 3.10.3](https://maven.apache.org/docs/history.html)、[Boot 4.2.1](https://docs.spring.io/spring-boot/system-requirements.html)、Security 7.2.1、MVC 7.1.1、MyBatis Starter 4.1.0、Flyway 12.11.0。[POM](../../backend/pom.xml)の管理版で実DB試験。|
|[画面](../../frontend/package.json)|[Node 24.24.0](https://nodejs.org/en/about/previous-releases)、[Next 16.5.3](https://nextjs.org/support-policy)、React/DOM 19.3.1を維持。[Bun 1.5.0](https://github.com/oven-sh/bun/releases/tag/bun-v1.5.0)と型定義を更新。TypeScript 5.9.3からのメジャー移行は互換試験を別途行う。固定ロック、監査、型、SSR、Playwright 1.66.1で確認。実行はAlpine、開発環境のツール取得はglibc版。|
|[認証](../adr/0009-catalog-security.md)・[出荷](../../experiments/shipments/README.md)|Keycloak 26.8.4、Kafka 4.4.0、Beam 2.79.0、Flink 1.20.3、JDBC 42.7.15。Jackson BOM 2.18.11、Snappy 1.1.10.9、LZ4 1.11.4（旧座標を除外してKafka側の実装に統一）はMaven CentralのApache-2.0版。再送と締め後の不変性を確認。|
|検査・補助ツール|[aquaの全指定版](../../aqua/aqua.yaml)とチェックサム、[ActionsのSHA](../../.github/workflows/ci.yml)、Gitleaks 8.30.1、Trivy 0.77.0。[k6](../../experiments/performance/run.mjs)と[kind・kubectl](../../experiments/redeploy/README.md)は独立演習。導入時に各端末の版を照合。追加課金なし。[利用条件](../technologies/selection.md)を参照。|

## 20.3 判定と通知

[共通検査](../development/quality.md)でBunのロック全体と5サービスのOS、両POMのテストを含む推移依存JARを検査する。ベースのタグが同じでも内容は変わる。週次CIは月曜7時17分（日本時間）に新しいランナーで再構築。Dependabotは月曜9時に通常更新を確認。セキュリティ通知と修正PRは別に有効化し、[通知設定](https://docs.github.com/en/code-security/dependabot/dependabot-alerts/about-dependabot-alerts)は利用者ごとに管理。CI失敗と通知を保守担当が確認し、手動で採否を決める。

[判定コード](../../scripts/operations.mjs)の例外は以下に限定。いずれも影響なしとは断定せず、外部配布を保留。更新通知時または2027年1月4日の早い方で保守担当が再検査し、翌日0時（日本時間）以降は残存時に失敗する。端末更新状況も同日に確認する。

- 認証のJDKは[Red Hatの判定](https://access.redhat.com/security/cve/CVE-2026-91403)で対象系列に修正予定なし。公式イメージの更新を追跡し、架空の利用者とループバックに限定。
- 出荷用Beamの[同梱JAR](https://repo.maven.apache.org/maven2/org/apache/beam/beam-vendor-grpc-1_69_0/)内のGuavaは通常依存の33.7.2-jreとは別に残る。上流の同梱版更新を確認する。内部の架空データだけで起動し、任意の外部入力を受け付けない。

## 20.4 権限と20.5 回帰

端末更新時に旧APIは90秒で停止できず終了コード137。DBは正常停止。更新後は元のコンテナ・イメージ・ボリュームとDBクラスタ識別子の一致、4サービスの正常復帰を確認した。今回の新構成はAPIのJavaプロセスに停止シグナルが届くように変更。通常環境のアプリイメージは置き換えていない。

隔離環境のローカル検査では5イメージのOSは重大0・高1。APIの依存113パッケージは重大・高とも0、出荷の215パッケージは重大0・高1、Bun監査は78パッケージで検出なし。APIのverifyは80件中失敗・エラー0、スキップ2。DBの識別子は全行の内容一致を保証しない。

API・画面は非root、ソースは読取専用。DBは初期化時の権限を維持。DBのビルドタグをComposeプロジェクト単位で分け、kindではefl-p7専用のタグを使う。開発用workspaceは手動操作専用。通常のDBを停止せず、検証プロジェクトで[Phase 0〜20の共通検査](../../scripts/verify.mjs)を実施。独立演習のクラスタ構築、負荷測定、災害切替は共通CIに含まない。事前にバックアップを確認してから通常環境に反映する。切戻しは変更コミットをrevertし、元の構成で再ビルド。DB・旧キャッシュ・Flyway履歴を削除せず、切戻し中も外部配布を止める。
