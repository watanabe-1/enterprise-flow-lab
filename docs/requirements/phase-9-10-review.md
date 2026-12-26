# Phase 9・10 検証記録

[判定条件](phase-9-10-goal.md)に対するAIの実装と検証を示す。本人の確認問題は未回答。

## Phase 9

[課題 #92](https://github.com/watanabe-1/enterprise-flow-lab/issues/92)の再実行では件数検査を追加し240要求すべての数量が一致した。結合検査と並行した再実行で1万行のHTTP p95は70.7→88.2 msとなり、小規模での改善は一貫しなかった。

[手順](../../experiments/performance/README.md)による初回測定。Windows上のLinuxコンテナ、Docker Engine 29.10.1（16 CPU・約7.4 GiB）、JDBC 42.7.15。矢印は部分索引なしからありへの変化。CPUは各40要求を囲むcgroup使用時間差（ミリ秒、計測用exec等を含む）、メモリは直後のmemory.current（MiB、キャッシュ込み）。ピーク値ではない。

|行数|各倉庫の個数|SQL実行 ms|HTTP p95 ms|DB CPU|DBメモリ|Java CPU|Javaメモリ|
|---|---|---|---|---|---|---|---|
|1万|100|0.626→0.214|64.1→55.8|488→406|99.9→98.6|354→261|84.6→85.0|
|10万|1,000|5.023→1.537|77.0→67.8|788→539|74.3→74.6|419→307|81.9→83.1|
|100万|10,000|32.113→21.595|188.2→88.6|4,969→1,233|267.7→284.1|406→310|75.0→75.8|

EXPLAIN ANALYZEでは1万・10万でSeq Scan、100万でParallel Seq Scanから、各規模ともship_dayのBitmap Index ScanとBitmap Heap Scanに変化。100万行では対象1万行で、索引後も集計前の推定は24行。操作と日付が独立していないため推定には注意する。順序固定でキャッシュとJVM暖機の影響があり、HTTPは毎回の接続を含む。実アプリ全体の応答保証には使わない。

|行数|空DB作成から復元完了まで（秒）|照合終了までの累計（秒）|元と復元先の一致したSHA-256先頭12桁|
|---|---|---|---|
|1万|0.532|0.826|7873d13b5d99|
|10万|1.853|3.193|71e5e3f59c96|
|100万|2.021|3.506|ccc59836d8a1|

全行と数量の差異0件。ダンプ取得後の更新なし。同じDBサーバーでの論理復元なので災害時の停止時間は未確定。

## Phase 10

[課題 #93](https://github.com/watanabe-1/enterprise-flow-lab/issues/93)の初回検査でテスト伝票の重複を検出し、受注と出荷を一対一に修正した。独立レビューで指摘された引当と出荷の同日混在を検査に加え、技術管理表の実装と測定結果を同期した。

[ADR 0022](../adr/0022-shipment-totals.md)に従い、物流が出荷実績を1回のSQLで返す。需給企画は評価期間の決定と予測比較を担当する。集計SQLの意味、呼出数、トランザクション、権限を維持した。独立配備は見送り。時点を跨ぐ出荷を[実DBテスト](../../backend/src/test/java/lab/flow/planning/PlanningHistoryTest.java)で確認する。

## 共通検査と判定

[PR #94](https://github.com/watanabe-1/enterprise-flow-lab/pull/94)でPhase 9の測定・復元とPhase 10の境界見直しを実装し、ローカルの完了条件を満たした。本人の学習完了は判定しない。

- `node scripts/verify.mjs fast` で契約、整形、型、単体、秘密情報の検査に成功。
- `node scripts/verify.mjs integration` でMaven 65件中失敗0、スキップ2。SQL・API・HTMLの5商品、Chromium、同時引当、棚卸、仕訳、月締め再開、補充判断、出荷速報の再読込を確認。追加の同日混在の検査を含めてPlanningHistoryTestを再実行し5件成功。
- `node scripts/verify.mjs images` で5イメージの検査が完了。HIGH 36件、CRITICAL 1件。重大検出の利用経路が未確定のため外部配布を保留し、[セキュリティ方針](../../SECURITY.md)に従い次回月次更新時とイメージ変更時に修正版と到達可能性を再確認する。独立実験のk6はこの5イメージの対象外。

取消時は今回の物流照会とSQL、企画の呼出変更を一緒に戻し、共通検査を再実行する。DB移行はない。通常DBの索引追加前に期間、倉庫数、SKU数を変え、書込み負荷も再測定する。本人の次の問いは[実習の予測欄](../../experiments/performance/README.md#本人の予測欄)に残した。
