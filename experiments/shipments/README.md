# 出荷速報の比較実験

[予測欄](../../docs/curriculum/shipment-stream.md) → [目標](../../docs/requirements/phase-5-goal.md) → [入力と判定](../../docs/specifications/shipment-stream.md)

## 再現方法

中断前のKafka送信はLZ4、再開後はSnappyで圧縮する。両方で送る GI-STREAM-3 は、同じ明細として初回だけ反映されるかを確認する。圧縮方式を変えても数量・隔離件数・締め後の残高の期待値は変えない。

リポジトリのルートで[共通検査](../../docs/development/quality.md)の準備を済ませる。Dockerの空き容量とメモリを確認し、ほかの検証と同時に起動しない。

~~~sh
node scripts/verify.mjs integration
~~~

[検証スクリプト](../../scripts/shipments.mjs)は専用Composeプロジェクトefl-qualityでKafkaを起動し、毎回新しいDBと同名のトピックを使う。出力の Shipment exercise database and topic に続く名前を控える。既存DBを初期化しない。通常の開発環境で作った出荷を配信する常駐処理は起動しない。

[出荷と月締めの準備](../../backend/src/test/java/lab/flow/accounting/StreamFixtureTest.java)では[仕訳7件の取引](../../backend/src/test/resources/closing.sql)と[数量演習](../../backend/src/test/resources/shipments.sql)を投入。日時を固定するため、実績はSQLで作り、経理と管理者の実HTTPで2024年2月を締める。通常の出荷APIの試験は[物流テスト](../../backend/src/test/java/lab/flow/LogisticsApiTest.java)で別に行う。

[実行スクリプト](run.sh)は最初のJVMで29日分を先に送り、28日分の3個をKafkaが受領した直後、送信済み記録をロールバックして終了。次のJVMで3個を再送し、ほかの出荷や異常データを追加する。実機の電源断は行わない。

## 確認する記録

PowerShellで実験名を入力し、検証用サービスの稼働中に読む。記録時刻は再実行ごとに変わる。

~~~powershell
$lab = Read-Host "実験用DB名"
if ($lab -notmatch '^phase5_run_[a-f0-9]{16}$') { throw "実験名を確認してください" }
docker compose -p efl-quality exec -T db psql -X -U flow -d $lab -c "SELECT stage,expected,observed,missing FROM comparison_result ORDER BY checked_at"
docker compose -p efl-quality exec -T db psql -X -U flow -d $lab -c "SELECT stage,source,position,shipment,decision,received_at FROM arrivals ORDER BY id"
docker compose -p efl-quality exec -T db psql -X -U flow -d $lab -c "SELECT shipment,decision,message FROM quarantine ORDER BY id"
~~~

|段階|E01・STREAM-LABの2月28日|同じく29日|原本との差|
|---|---|---|---|
|GAP|1伝票・3個|1伝票・4個|GI-STREAM-2 が未着|
|LATE|2伝票・5個|1伝票・4個|なし|
|REPLAY|2伝票・5個|1伝票・4個|なし|

別SKUのCLOSE-LABは12日に1伝票・6個。取引がない日は比較行を作らない。3個を300個とした通知と未知のGI-UNKNOWNを隔離する。各段階の先頭からの読み直しで同じ誤通知も再度記録される。ファイルはコンテナ内の一時ファイルで、原文と判定はDBに残る。

## 障害調査と停止

- 配信待ちが残る場合はブローカーの稼働、Outboxの送信済み時刻、原本とKafkaの位置を確認する。送信成功とDB更新の間の中断を想定し、同じ伝票番号で扱う。新しい出荷として登録しない。
- 差が残る場合はmissingとquarantineを調べ、業務日、元伝票番号、数量を照合する。未知の内容を自動採用しない。実験の途中失敗時はDB名を控えて保全し、原因を直して新しい実験で比較する。任意の障害箇所からの自動継続は対象外。
- 終了は `node scripts/verify.mjs down`。検証用サービスを停止してDBとKafkaのボリュームを保持する。履歴用DB、トピックとビルドキャッシュは容量を使う。再試験前に空き容量を確認する。実験の撤去時は依存・検査・プロファイルの変更を取消PRで戻す。適用済みV17と既存行を維持し、配信を止めたまま必要な変更を追加移行で行う。

## 実行条件と依存

2026年12月27日に公式資料とローカル実行で確認。通常のアプリとは別の[POM](pom.xml)を使用し、Maven 3.10.3、JDK 21、コンパイル対象Java 17。ライブラリの組合せは今回の少量データの検証範囲に限る。

|依存|判断と再確認先|
|---|---|
|[Apache Kafka](https://kafka.apache.org/downloads/) 4.4.0|[公式イメージ](https://kafka.apache.org/42/getting-started/docker/)とクライアントの版を揃えた。[検証用イメージ](broker/Dockerfile)のビルドでAlpineのパッケージを更新し、実行時はappuserに戻す。ビルド時点でパッケージの版は変わる。単一ブローカー、1パーティション、複製数1。平文の内部通信だけに制限し、ホストにポートを公開しない|
|[Apache Beam](https://beam.apache.org/get-started/downloads/) 2.79.0|[Flink Runnerの構成例](https://beam.apache.org/documentation/runners/flink/)に合わせた。Java SDKとRunnerを同時更新し、ローカルモードの起動を再検証する|
|[Apache Flink](https://flink.apache.org/downloads/) 1.20.3|Runnerが解決した版を使用。1.20系の修正版とJava互換性を次回更新時に確認。分散クラスタのサポートを保証しない|
|[PostgreSQL JDBC](https://jdbc.postgresql.org/download/) 42.7.15|既存のPostgreSQL 17で試験。[BSD-2-Clause](https://jdbc.postgresql.org/about/license/)の表示条件を配布前に確認|

Apacheの3製品は[Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)で[利用料なし](https://www.apache.org/free/)。有料サービスや商用保守の契約なし。Dockerイメージの同梱物・推移依存のライセンスと脆弱性は別に確認する。毎週のDependabotと月次レビューで更新候補を追跡する。月次確認時はリポジトリのルートで `docker compose -p efl-quality build --pull --no-cache broker` を実行してから共通検査で再評価する。
