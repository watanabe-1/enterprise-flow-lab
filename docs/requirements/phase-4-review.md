# Phase 4 移行レビュー

**Phase 5「遅延と重複を扱う」の実習を開始できる。** [Phase 4の必須条件](phase-4-goal.md)を、[Phase 3の移行結果](phase-3-review.md)と同じ金額の取引で検証した。実習者の習得判定は未記録。

2026年12月26日、[実装PR #62](https://github.com/watanabe-1/enterprise-flow-lab/pull/62)・[統合コミット](https://github.com/watanabe-1/enterprise-flow-lab/commit/cb5fa99baadd4f5cfb76033dfb3eaa093cd3f77c)・[必須CI](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/51873204254)を確認した。[移行判定 #61](https://github.com/watanabe-1/enterprise-flow-lab/issues/61)で追跡する。

## 本人の判断と実装上の選択

本人は日本時間の終了月を順に集計し、経理と別人の管理者が確定する運用を選んだ。未消込と返金債務は明細を保持して繰越。差異・未計上は確定を止め、確定後の訂正は開放中の当日。決算整理は要対応事項の確認まで。出力はローカルCSVに限定する。

AIが[実習の期待値](phase-4-goal.md#比較する取引)、[設計と取引境界](../specifications/closing.md)、実装、検証、教材と差分レビューを担当。[ADR 0017](../adr/0017-daily-job.md)に基づき、Spring Batchの試行情報とDBに保持する業務実績を区別した。同期実行と月単位の排他は少量の取引を前提にする。

## 必須条件ごとの証拠

|課題|検証結果|
|---|---|
|[#57](https://github.com/watanabe-1/enterprise-flow-lab/issues/57) 期間と移行|日本時間で最古の仕訳月2024年2月を選択。先の3月と未来月は409。2月確定後の3月は31日間0件、買掛残3,000円。空DBにV1〜V16を適用。V11の7仕訳入りDBにも追加移行。両DBで商品API各3件成功。再起動後に商品、物流伝票、在庫、物流実績、会計区分、単価、仕訳、消込、締済日の9表を移行前と双方向のEXCEPT ALLで比較し全列一致|
|[#58](https://github.com/watanabe-1/enterprise-flow-lab/issues/58) 日次・障害|[実DB試験](../../backend/src/test/java/lab/flow/accounting/ClosingTest.java)で12日の科目明細を失敗させた。11日・2仕訳・10,000円まで残り、当日分は残らない。[別JVM試験](../../backend/src/test/java/lab/flow/accounting/ProcessRestartTest.java)でJava終了とPostgreSQL再起動を挟み、先頭11日分は時刻も一致。再開後29日・261科目行、7仕訳・借貸各41,000円。[一括計算](../../scripts/closing-check.sql)との差異0件|
|[#59](https://github.com/watanabe-1/enterprise-flow-lab/issues/59) 権限と排他|実HTTPで経理の確定、管理者の集計、倉庫の参照は403。自己承認とロック競合は409。並行2要求で実行履歴は1件。失敗後はFAILED、再開後はREVIEW。再送しても承認時刻・担当・試行数は不変|
|[#59](https://github.com/watanabe-1/enterprise-flow-lab/issues/59) 照合と訂正|売上仕訳の欠落、伝票単価の変更、日別科目の1円差で確定を拒否。返品時の売掛取消と返金債務の合算も照合し、別例で返金債務500円を翌月に保持。締済仕訳の更新と決済削除をDBが拒否。当日の1,000円の支払取消後に前月CSVは不変|
|[#60](https://github.com/watanabe-1/enterprise-flow-lab/issues/60) 画面とCSV|[Chromium](../../frontend/tests/closing.spec.ts)で経理から管理者へ引継ぎ。通常と12日失敗後の再開で[日別・科目別・試算表・繰越明細・在庫評価](../../scripts/closing.mjs)が一致。確定直後に翌月へ移る問題を修正し、元の月を表示。CSVは見出し、日次29行、科目9行で再取得しても同一|

2月末は試算表の借貸が各12,000円。商品4個4,000円、売掛0円、買掛3,000円、普通預金2,000円。売上9,000円から原価6,000円を引いた利益は3,000円。無取引日や引当日の取引額は0円。期間取引額と月末残高を別に照合した。

## 回帰検査と残存リスク

[共通検査](../development/quality.md)のfast、integration、imagesを実行。Git規約3件、Actionsの4検査、画面単体4件、型・契約・秘密情報検査、Bun監査が成功。Maven verifyは56件中55件成功、別JVM専用の1件は通常実行では除外し、上記の専用試験で実行した。JaCoCoの会計パッケージは352行中351行を実行。Chromiumで既存2件と月締め2通りが成功。通常の開発DBもV16に移行し、更新前後に13表の内容が一致。4サービスが正常で商品5件をAPIとHTMLで確認した。通常DBは仕訳0件で締め操作を行っていない。

TrivyのOS検出はHIGH 36件（PostgreSQL 3、Maven 21、Node.js 11、Keycloak 1）、CRITICAL 1件。Node.jsイメージのzlib1g 1:1.2.13.dfsg-1+deb12u1 のCVE-2023-45853に修正版表示なし。[前段の評価](phase-3-review.md#残存リスクと復旧)を引き継ぐ。各検出の利用経路は未確認のため外部配布と本番利用は保留。[セキュリティ方針](../../SECURITY.md)に従い次回月次更新時とイメージ変更時に再確認する。

[障害時の手順](../development/closing.md)に従い、競合と差異を区別する。同じ月の再送で既存入力を変更しない。差異のある月を強制確定しない。必要時は関連操作を停止し、履歴を保存して取消PRと追加移行を使う。大量データでの応答時間、長期間の保存量、全例外経路、分散運用は未検証。

## 次の実習

[Phase 5](../curriculum/guide.md#p5)では確定した出荷集計を比較先にし、速報の遅延・重複による差を観察する。外部ファイル取込、実際の返金、税・減価償却・年次繰越は後続。Phase 3の利益と営業CFの問いも未回答のまま引き継ぐ。

**次の本人課題（未回答）**　チェックポイントはどこに置くか。[予測欄](../curriculum/closing.md)に自分の考えと実測を別々に記録する。
