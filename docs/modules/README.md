# 業務別の変更ガイド

依頼に近い行の仕様とADRを読み、[業務連携図](../architecture/overview.md)で前後の伝票を確認する。表は調査の起点。右端はレビューの観点で、各テストの網羅範囲はコードで確認する。

|仕様・ADR|実装・画面|関連テスト|変更後に確認すること|
|---|---|---|---|
|[商品](../specifications/catalog.md)・[0009](../adr/0009-catalog-security.md)|[ProductService](../../backend/src/main/java/lab/flow/catalog/ProductService.java)・[画面](../../frontend/app/catalog.tsx)|[ProductWriteTest](../../backend/src/test/java/lab/flow/catalog/ProductWriteTest.java)|同じ商品を同時登録しても確定は1件。権限と履歴も確認する。|
|[発注申請](../specifications/purchase-requests.md)・[0012](../adr/0012-approval.md)|[RequestService](../../backend/src/main/java/lab/flow/purchasing/RequestService.java)・[画面](../../frontend/app/requests/desk.tsx)|[RequestApiTest](../../backend/src/test/java/lab/flow/purchasing/RequestApiTest.java)|本人承認を拒否し、再送や承認競合で伝票を重複させない。|
|[入出庫](../specifications/logistics.md)・[0014](../adr/0014-inventory.md)|[LogisticsService](../../backend/src/main/java/lab/flow/inventory/LogisticsService.java)・[画面](../../frontend/app/logistics/board.tsx)|[LogisticsApiTest](../../backend/src/test/java/lab/flow/LogisticsApiTest.java)|入荷時に仕訳が失敗したら在庫も戻す。最後の1個の引当を競合させる。|
|[棚卸](../specifications/stock-counts.md)・[0015](../adr/0015-stock-counts.md)|[StockCounts](../../backend/src/main/java/lab/flow/inventory/StockCounts.java)・[画面](../../frontend/app/logistics/counts.tsx)|[LogisticsApiTest](../../backend/src/test/java/lab/flow/LogisticsApiTest.java)|欠品後の受注の保留と在庫凍結を照合する。|
|[会計](../specifications/accounting.md)・[0016](../adr/0016-accounting.md)|[Ledger](../../backend/src/main/java/lab/flow/accounting/Ledger.java)・[画面](../../frontend/app/accounting/books.tsx)|[LogisticsApiTest](../../backend/src/test/java/lab/flow/LogisticsApiTest.java)|入出庫・返品の伝票と仕訳、残高を照合する。|
|[月締め](../specifications/closing.md)・[0017](../adr/0017-daily-job.md)|[MonthClosing](../../backend/src/main/java/lab/flow/accounting/MonthClosing.java)・[画面](../../frontend/app/closing/control.tsx)|[ProcessRestartTest](../../backend/src/test/java/lab/flow/accounting/ProcessRestartTest.java)|処理中断後の再開を別プロセスで確認する。|
|[補充](../specifications/replenishment.md)・[0022](../adr/0022-shipment-totals.md)|[PlanningHistory](../../backend/src/main/java/lab/flow/planning/PlanningHistory.java)・[画面](../../frontend/app/planning/page.tsx)|[PlanningHistoryTest](../../backend/src/test/java/lab/flow/planning/PlanningHistoryTest.java)|業務日と日本時間の記録締切を分け、翌日の再送を確認する。|

## 国内取引・生産への拡張

- [調達から決算・連結の総合演習](../requirements/phase-25-cycle.md)の期待値は[EnterpriseCycleTest](../../backend/src/test/java/lab/flow/accounting/EnterpriseCycleTest.java)と対にして確認する。
- [決算後の復旧](../requirements/phase-26-recovery.md)では[障害検出と照合](../../experiments/recovery/cycle.mjs)、[判定テスト](../../experiments/recovery/check.test.mjs)、[復元後の照会](../../backend/src/test/java/lab/flow/accounting/CycleReadbackTest.java)を合わせて確認する。

- [2社の連結](../specifications/consolidation.md)は[子会社報告](../../backend/src/main/java/lab/flow/accounting/Consolidation.java)、[消去前後の画面](../../frontend/app/consolidation/page.tsx)、[差異検査](../../backend/src/test/java/lab/flow/accounting/ConsolidationTest.java)で確認する。

- [予算と実績](../specifications/budgets.md)は[月別の確定と照会](../../backend/src/main/java/lab/flow/accounting/Budgets.java)、[画面](../../frontend/app/budgets/page.tsx)、[実DB試験](../../backend/src/test/java/lab/flow/accounting/BudgetTest.java)、[売上明細への遷移](../../frontend/tests/settlement.ts)を確認する。

- [固定資産](../specifications/fixed-assets.md)は[台帳](../../backend/src/main/java/lab/flow/accounting/FixedAssets.java)、[画面](../../frontend/app/assets/page.tsx)、[締め入力](../../backend/src/main/java/lab/flow/accounting/CloseSnapshot.java)、[実DB試験](../../backend/src/test/java/lab/flow/accounting/FixedAssetsTest.java)で追う。

- [外注支給と分割検収](../adr/0027-subcontract.md)は[在庫移動](../../backend/src/main/java/lab/flow/inventory/Assembly.java)、[仕掛品の記帳](../../backend/src/main/java/lab/flow/accounting/Ledger.java)、[月締めの科目](../specifications/closing.md)、[生産試験](../../backend/src/test/java/lab/flow/inventory/ProductionTest.java)を一緒に確認する。

- [営業日](../../backend/src/main/java/lab/flow/calendar/BusinessCalendar.java)と[境界試験](../../backend/src/test/java/lab/flow/calendar/BusinessCalendarTest.java)は[国内取引の条件](../adr/0023-domestic-cycle.md)を参照する。
- [輸入・生産原価](../specifications/production.md)は[業務処理](../../backend/src/main/java/lab/flow/production/Production.java)、[画面](../../frontend/app/production/operations.tsx)、[在庫と原価の試験](../../backend/src/test/java/lab/flow/inventory/ProductionTest.java)を合わせて確認する。

## 業務をまたぐ変更

- 入荷を変えるときは[取引先](../../backend/src/main/java/lab/flow/partners/PartnerDirectory.java)、[承認済み申請](../../backend/src/main/java/lab/flow/purchasing/ApprovedRequests.java)、[計上方針](../accounting/posting.md)を確認する。[商品から始まるブラウザ試験](../../frontend/tests/catalog.spec.ts)は[申請と承認](../../frontend/tests/purchase-approval.ts)、[入出庫と棚卸](../../frontend/tests/fulfillment.ts)、[入金再送と残高照合](../../frontend/tests/settlement.ts)を同じSKUでつなぐ。
- 出荷実績の補充評価は[物流の集計](../../backend/src/main/java/lab/flow/inventory/ShipmentTotals.java)から追う。[速報の仕様](../specifications/shipment-stream.md)と[配信実験](../../experiments/shipments/README.md)では再配信後の値も確認する。
- 月締めは[残高検証](../../backend/src/test/java/lab/flow/accounting/ClosingTest.java)と[画面操作](../../frontend/tests/closing.spec.ts)、補充は[API](../../backend/src/test/java/lab/flow/planning/PlanningTest.java)と[画面操作](../../frontend/tests/planning.spec.ts)も確認する。

## 変更中の検証

リポジトリのルートで実行する。単体検査は既存のBunとComposeを使う。ホストへのJava導入は不要だが、営業日と補充計算にはDockerの起動と初回の依存取得が必要になる。

|コマンド|検証対象|含まないもの|
|---|---|---|
|`node scripts/verify.mjs unit catalog`|[商品画面](../../frontend/tests/catalog.test.jsx)の0件、取得失敗、タイムアウト、表示|Docker、登録API、実ブラウザ|
|`node scripts/verify.mjs unit planning`|[移動平均](../../backend/src/test/java/lab/flow/planning/MovingAverageTest.java)の丸め、ゼロ、異常入力と[物流へのJava依存](../../backend/src/test/java/lab/flow/architecture/PlanningBoundaryTest.java)|DB、日付境界、補充API|
|`node scripts/verify.mjs unit calendar`|[予定表示](../../frontend/tests/schedule.test.jsx)と[受付日の境界](../../backend/src/test/java/lab/flow/calendar/BusinessCalendarTest.java)|DB、API、実ブラウザ|
|`node scripts/verify.mjs unit`|上記3組を画面、Javaの順に実行。失敗時はそこで停止|その他の業務、結合試験|

営業日と補充計算は[共通手順](../development/quality.md)と同じ初期設定を行い、一時コンテナでMavenを実行する。DBと認証サービスは起動しない。商品画面は固定ロックファイルで依存を準備する。レビュー前には共通手順で全検査する。リンクの変更は `node scripts/docs.mjs` で検証できる。

## 引き継ぎの例

[営業日 #27 の対応表](../requirements/business-date-cases.md)では締切ちょうどの入力にどの営業日を期待するかを本人が決める。未決の期待日は空欄にし、[記録例](../development/writing.md)に沿って未検証の理由を残す。[並列作業と評価](../development/agent-review.md)で担当範囲と検証結果を確認する。

次のレビューで、別の担当者がIssueとこの表から対象テストを見つけ、同じ結果を再現できるか確かめる。見落とした依存先や再現できなかった手順を記録し、修正する。案内と個別検査を取り消す場合は追加差分だけを戻し、従来の共通検査を使う。
