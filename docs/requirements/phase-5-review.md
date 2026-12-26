# Phase 5 移行レビュー

**Phase 6「補充を判断する」の実習を開始できる。** [目標](phase-5-goal.md)に沿い、出荷速報の欠落を検出し、遅着後と再読込後に原本、ファイル、イベントの明細と日別集計を照合した。学習の達成状況は未記録。

2026年12月26日。[Phase 4の結果](phase-4-review.md)を基準に[実装PR #69](https://github.com/watanabe-1/enterprise-flow-lab/pull/69)・[統合コミット](https://github.com/watanabe-1/enterprise-flow-lab/commit/8cf4a02b40b1511227420e3d5b7ec0f2816d0cfa)・[必須CI](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/51881923432)を確認。[移行判定 #68](https://github.com/watanabe-1/enterprise-flow-lab/issues/68)で追跡する。

## 本人の選択とAIの判断

本人は日本時間の出荷業務日・倉庫・SKUごとに、単価なしを含む出荷伝票数と数量を集計し、返品を別に扱う方針を選んだ。遅着は元の業務日に反映。同じ出荷は一度だけ数え、未知と内容違いは隔離。締済月と原伝票は変更しない。

AIは[追加移行と配信方式](../adr/0018-shipment-stream.md)、[比較実験の設計](../specifications/shipment-stream.md)、実装・検証・教材更新と差分レビューを担当。通常環境は配信待ちの保存までとした。Kafkaへの配信と再読込は検証専用のDB・トピックで行う。配信の障害が業務の同期処理に波及するのを避けるため、通常起動時にブローカーを要求しない。

## 条件別の検証

|課題|確認内容|
|---|---|
|[#64 比較基準](https://github.com/watanabe-1/enterprise-flow-lab/issues/64)|会計対象1伝票6個と数量演習3伝票9個。計4伝票15個。2月28日23時59分と29日0時を別日に集計。返品1個は隔離在庫になり、出荷数を減らさない。仕訳7件と出荷4件を区別した|
|[#65 Outbox](https://github.com/watanabe-1/enterprise-flow-lab/issues/65)|[実HTTP](../../backend/src/test/java/lab/flow/LogisticsApiTest.java)で原価仕訳の書込失敗時に梱包済み・引当1個・売上0円・配信待ち0件。再送後は売上90円、原価70円、配信待ち1件。業務日、時刻、倉庫、SKU、数量を照合|
|[#66 Kafka](https://github.com/watanabe-1/enterprise-flow-lab/issues/66)|[配信処理](../../experiments/shipments/src/main/java/lab/Delivery.java)で29日分を先に送り、28日の3個はKafka受領後にDBの送信済み記録だけを取り消して終了。別JVMから同じ伝票を再送。正当な再送と300個への内容変更、未知の出荷を区別|
|[#67 BeamとFlink](https://github.com/watanabe-1/enterprise-flow-lab/issues/67)|[比較処理](../../experiments/shipments/src/main/java/lab/Comparison.java)でファイルとKafkaの受信履歴を別々に集計し、物流原本のSQLと比較。遅着前はGI-STREAM-2が不足。遅着後と全再読込後の明細差は0件。各段階でファイルは4伝票すべて一致|

[再現手順](../../experiments/shipments/README.md)の各段階でKafkaを先頭から読み直した結果。受信回数は当該段階の回数。隔離には同じ異常通知の再読込も含む。

|段階|受信|新規反映|重複|隔離|28日分|29日分|
|---|---:|---:|---:|---:|---|---|
|GAP|6|3|1|2|1伝票3個|1伝票4個|
|LATE|7|1|4|2|2伝票5個|1伝票4個|
|REPLAY|7|0|5|2|2伝票5個|1伝票4個|

12日の会計対象6個は全段階で一致。2月29日まで[実HTTPで月締め](../../backend/src/test/java/lab/flow/accounting/StreamFixtureTest.java)した後に配信し、[検査スクリプト](../../scripts/shipments.mjs)で物流伝票、実績、在庫、締済日、消込、仕訳、締め入力、承認、試行、日別・科目別集計の11表を比較して変化なし。在庫・会計・締めの照合SQLも差異0行。

## 移行と回帰

- 空DBとV16の出荷1件・仕訳7件・日次29件入りDBをV17まで移行。商品API各3件成功。PostgreSQL再起動後、旧DBの伝票・実績・在庫・仕訳・消込・締済日・締め日別と科目別の8表315行が全列一致。移行前の出荷は再配信せずOutboxは0件。通常の開発環境もV17で18表が移行前と一致、4サービス正常、商品5件がAPIとHTMLで一致。
- [共通検査](../development/quality.md)でGit規約3件、Actionsの4検査、画面単体4件、型・契約・漏えい検査とBun監査が成功。Maven verifyの57件中55件成功。専用DB用の2件は通常時に除外し、StreamFixtureTestは実験時に別途成功。Phase 4専用の別JVM試験は今回再実行していない。Chromiumで既存2件と月締め2通りが成功。

## リスクと復旧

ローカルで検証用Kafkaの公式イメージを比較した。4.2.1ではOSのHIGH 44件・CRITICAL 1件、4.4.0でもHIGH 23件・CRITICAL 1件。最終版は4.4.0を基に[ビルド時のOS更新](../../experiments/shipments/broker/Dockerfile)を行い、appuserでの稼働と再試験を確認。Trivyでブローカーの両区分は0件。既存4イメージにはHIGH 36件（PostgreSQL 3、Maven 21、Node.js 11、Keycloak 1）、CRITICAL 1件（Node.jsのzlib1g、修正版表示なし）が残った。[前回の確認](phase-4-review.md#回帰検査と残存リスク)を引き継ぐ。Maven側のOS更新候補と既存の検出の利用経路を次の月次更新時・イメージ変更時に再確認する。

[セキュリティ方針](../../SECURITY.md)に従い外部配布と本番利用を保留。OS検査ではJavaの推移依存やマウント後の全ツールを検証していない。更新時はキャッシュを使わず再ビルドして同じ検査を実行する。

単一ノード、有限の入力、少量の架空取引で確認。遅着前後の段階ごとにFlinkの処理を実行し、履歴から再集計した。継続稼働、ウォーターマークでの確定、Flink自体の障害復旧、並列化や大量データ性能は未検証。再実行ごとにDBとトピックを保持するため容量を確認する。

障害時は配信を停止し、Outbox、元の実績、受信判定と隔離記録を保存する。新規伝票として再登録しない。実験は専用環境で再現し、修正は取消PRと必要に応じた追加移行で行う。締済日や適用済み移行を戻さず、履歴を保持する。

## 次の本人課題

[Phase 6](../curriculum/guide.md#p6)ではSKU別の補充提案と実績を比較する。速報と確定値のどちらを使ったか、予測時点に把握できた情報を記録する。S3互換保存やNestJSの比較は発展課題。Phase 4のチェックポイントの問いも未回答として継続する。

**未回答**　遅着分をいつ確定するか。[予測欄](../curriculum/shipment-stream.md)に本人の考えと実測を分けて記録する。
