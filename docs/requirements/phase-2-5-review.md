# Phase 2.5 移行レビュー

**Phase 3の会計実習を開始できる。** 2棚に1個ずつあった商品を別棚から1個出荷すると、紛失時は0個、誤格納時は1個が残った。受注を継続したまま、元棚の差異だけを別に確定できた。

2026年12月24日、[Phase 2の移行レビュー](phase-2-review.md)を基準に[必須条件](phase-2-5-goal.md)を照合した。[実装PR #48](https://github.com/watanabe-1/enterprise-flow-lab/pull/48)・[統合コミット](https://github.com/watanabe-1/enterprise-flow-lab/commit/986c090cc049ffb89109fb96f947aa7ce60c6041)・[必須CI](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/51586640899)・[移行判定 #47](https://github.com/watanabe-1/enterprise-flow-lab/issues/47)を参照。

## 本人の判断と実装上の選択

本人は「引当は予約でまだピックしていない」と説明し、受注を残して解除・再引当し、現物と記録を合わせる案を提示した。会社方針として[確認表](phase-2-5-goal.md#本人に確認する会社方針)の案を選択した。追加の回答では破損を隔離し、記録漏れは証拠と元伝票を残して一度だけ補正する方針を選択した。

AIは設計、期待値、実装、試験、差分レビューと教材を担当した。実習用に記録漏れの元伝票を未反映のADに限定した。循環棚卸は1回に同一倉庫・同一SKUの2〜50棚を指定する。本人の予測と理解度は未記録。

## 受入結果

[実HTTPとPostgreSQLの試験](../../backend/src/test/java/lab/flow/LogisticsApiTest.java)で確認した。短いコミットIDは実装PR内でレビューした単位を示す。

|対象|判定|操作と実測|
|---|---|---|
|[欠品 #43](https://github.com/watanabe-1/enterprise-flow-lab/issues/43)・2e6525b|確認済み|shortageHoldsOrderAndBlocksStock で営業の報告は403。倉庫の再送は同一SC、キー流用は409。SOはHOLD、引当1→0。凍結対象への引当・ピック・出荷・入荷は409|
|[再引当 #44](https://github.com/watanabe-1/enterprise-flow-lab/issues/44)・79f7085|確認済み|competingReassignments で別接続2件が残1個を同時要求し200と409が各1件。未確保のSOは保留。取消との競合後は引当0、合計2。個体変更は明示確認が必須|
|[棚卸 #45](https://github.com/watanabe-1/enterprise-flow-lab/issues/45)・064bf31|確認済み|臨時棚卸と2棚の循環棚卸。未計数→0→1→1で再確認から数量一致へ。別棚は凍結を維持。同じ回の二重計数と同一循環棚卸内の別棚への同じシリアルの読取は409|
|[調査 #46](https://github.com/watanabe-1/enterprise-flow-lab/issues/46)・667fb0d と b6b567e|確認済み|調査中は凍結を維持。誤報は倉庫確認で数量不変。破損は未引当1→0、隔離0→1。記録漏れは別伝票を拒否し、対象ADを1回だけ反映。通常経路での再承認は409|
|担当別の実習・b6b567e|確認済み|[Chromium](../../frontend/tests/catalog.spec.ts)で倉庫・営業・管理者を切替。欠品報告の成功応答を遮断し再送。調査の重複なし。[SQLによる履歴再集計](../../scripts/browser.mjs)と[残高・引当照合](../../scripts/inventory-check.sql)で不一致0行|

## 数量の実測

試験専用の数量品、E01のA-01と別棚を使用。凍結列は凍結対象の未引当分で、帳簿に含まれる。表は紛失時の画面と履歴の照合結果。

|時点|帳簿|引当済|凍結|新規引当可能|
|---|---:|---:|---:|---:|
|欠品発見前|2|1|0|1|
|保留と解除|2|0|1|1|
|別棚で全数確保|2|1|1|0|
|紛失の申請|2|1|1|0|
|別人の承認|1|1|0|0|
|出荷後|0|0|0|0|

誤格納では両棚を再計数し、元棚0、別棚2を確認。承認で元棚−1、別棚＋1。別棚の引当1を保持し、出荷後は未引当1。逆順の lossAfterShipmentAndRecovery では先に出荷しても元棚は凍結中で合計1。紛失承認後は合計0、受注は出荷済みのまま。

## 共通条件

|項目|判定|証拠|
|---|---|---|
|設計と教材|確認済み|[業務](../business/company.md)、[状態・権限・ER図・シーケンス図](../specifications/stock-counts.md)、[OpenAPI](../specifications/logistics.yaml)、[ADR](../adr/0015-stock-counts.md)、[操作](../development/stock-counts.md)、[本人用記録欄](../curriculum/stock-count-scenarios.md)。README、ロードマップ、用語集、技術管理表、変更履歴も更新|
|一括取消と復旧|確認済み|SHORTAGE、REASSIGN、APPROVE、TRANSFER_IN の履歴書込みに制約違反を注入。500後に元の引当、保留、承認待ち、両棚の残高を確認し同じキーで復旧。自己承認は認証済みIDを申請者に設定して403、別人の再送は初回結果。別キーの二重承認は409|
|移行|確認済み|V1〜V8は変更なし。分離した空DBとV8のDBでV10へ移行しPostgreSQLを再起動。空DBは商品5件、伝票・残高・履歴0件。移行元の商品5件・伝票2件・残高1件（未引当2・引当1）・履歴4件は双方向の EXCEPT ALL で差分0。[自動試験](../../backend/src/test/java/lab/flow/PhaseOneMigrationTest.java)でも再適用を確認|
|品質|確認済み|[共通検査](../development/quality.md)とPRのverify成功。JUnit 42件（物流24）、Git規約3件、Bun 4件、Playwright 2件。整形、リンク、契約、型、Actions検査、ビルド、DB・API・HTML比較、Bunのhigh以上の監査、Gitleaksを通過|

JaCoCoの行カバレッジは物流711/715、取引先17/17、購買86/86、商品53/54、共通36/55。Bunの計測対象は関数62.50%、行73.72%。物流画面はこの集計外で、Chromiumで主要経路を検証した。

通常の開発環境でも更新前後の商品・監査・申請・伝票・残高・履歴を比較し差分なし。4サービスが正常で商品5件がAPIとHTMLで一致。検証環境は試験後に伝票・履歴・調査・残高・試験棚・障害注入用制約が残っていないことを確認し、ボリュームを保持して停止した。

## リスクと復旧

TrivyによるOS検査はHIGH 36件（PostgreSQL 3、Maven 21、Node.js 11、Keycloak 1）とCRITICAL 1件。件数は前回同様。Node.jsイメージのzlib1g 1:1.2.13.dfsg-1+deb12u1 は CVE-2023-45853 の修正版表示なし。[前回の評価](phase-2-review.md#残存リスクと復旧)を引き継ぎ、MiniZipの利用経路、Debianの修正状況、Mavenイメージのpasswd修正版、AlpineとKeycloakの更新を確認する。

[セキュリティ方針](../../SECURITY.md)に従い次の月次更新時とイメージ変更時に再検査する。手元のループバック環境と架空データに限定し、外部配布・本番利用は保留。全端末、大規模な同時実行、個別のHIGHの到達性とマウント後のJava依存全体は未確認。

障害時は対象操作を止めてSO・SC・履歴と残高を照合し、結果不明なら元のキーで再送する。凍結を迂回する手作業の残高修正は行わない。コードの取消はPR、DBの修正は追加移行とし、適用済み移行・既存履歴・ボリュームを保持する。

## Phase 3へ移管

[会計実習](../curriculum/guide.md#p3)へ、確定履歴の日本時間の業務日、原因、承認者、調査番号、元SO・AD、誤格納の相手番号と数量を引き継ぐ。金額・仕訳は未実装。[会計マスタ #28](https://github.com/watanabe-1/enterprise-flow-lab/issues/28)と認識時点の決定は会計連携の前に行う。[休日計算 #27](https://github.com/watanabe-1/enterprise-flow-lab/issues/27)、循環棚卸の自動化、棚をまたぐ分割引当は今回の対象外。

**次の本人課題（未回答）**　別棚から出荷できた後も元の棚で商品が見つからない場合、どの記録を根拠に調査を終了するか。
