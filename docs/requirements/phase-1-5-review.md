# Phase 1.5 移行レビュー

**Phase 2の入出庫実習を開始できる。** [目標](phase-1-5-goal.md)の必須条件を2026年12月24日にローカルと[必須CI](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/51507198280)で確認した。社内の承認までを扱う。取引先への正式発注、入荷予定、在庫、会計にはまだ反映しない。

[Phase 1の基準](phase-1-review.md)から[実装PR #35](https://github.com/watanabe-1/enterprise-flow-lab/pull/35)で変更し、[統合コミット](https://github.com/watanabe-1/enterprise-flow-lab/commit/12cd5ee9558886f854956f819573c806ffa846e9)に収録した。[レビュー課題 #34](https://github.com/watanabe-1/enterprise-flow-lab/issues/34)で証拠を整理した。

## 本人の判断と検証結果

本人は4点のおすすめ案を選択。AIが[シナリオ](../curriculum/request-scenarios.md)、設計、実装、テストと差分レビューを担当した。以下は実装の判定で、本人の理解度は未判定。

|課題|判定|本人の判断と実測|
|---|---|---|
|[採番・再送 #22](https://github.com/watanabe-1/enterprise-flow-lab/issues/22)|確認済み|[種別ごとの欠番許容と依頼の識別](../adr/0011-request-numbers.md)。別接続で同じSKU・数量の別依頼を並行送信し、異なる番号2件。同じ申請者・操作・キーの同時送信は201と200で同一番号。再送後も申請1件。数量変更は409で元の2個を維持。他人の同じキーは別伝票となり、元の内容は非開示|
|[承認 #23](https://github.com/watanabe-1/enterprise-flow-lab/issues/23)|確認済み|[申請時と同組織の別人による承認](../adr/0012-approval.md)。本人・承認権限なし・別組織・商品管理者は403。別人の同時承認は200と409で確定1回。再承認も409。承認者がEASTからWESTへ異動すると旧組織の他人の履歴は404。申請者は当時の担当とEAST、日時を参照できた|
|[履歴・廃止 #24](https://github.com/watanabe-1/enterprise-flow-lab/issues/24)|確認済み|[廃止後の新規利用を停止](../adr/0013-request-history.md)。申請後の廃止で新規申請と承認は409、同じ依頼は元の番号、状態は承認待ち、成功履歴は1件。承認後の廃止でも2件を照会できた。履歴の制約違反を起こすと申請時は保存ゼロ、承認時は承認待ちへ戻った|

## 共通条件

|項目|判定|確認した内容|
|---|---|---|
|設計|確認済み|[業務フロー・状態遷移・権限・ER図・項目・エラー例](../specifications/purchase-requests.md)と[API契約](../specifications/purchase-requests.yaml)を実装と照合。契約の内部参照、再送応答の型、数量下限、キー非公開を検査|
|実装|確認済み|[購買モジュール](../../backend/src/main/java/lab/flow/purchasing/RequestService.java)と[SQL](../../backend/src/main/java/lab/flow/purchasing/RequestMapper.java)をレビュー。一意制約で競合後、キャッシュを使わず再取得。所属・商品を共有ロック、承認時は伝票を更新ロック。状態と履歴を一括確定。商品の参照は商品側に委ね、他業務への書込みなし。依存とV1〜V3の変更なし|
|移行・再起動|確認済み|開発用から分離した空DBでV1〜V5を適用し、再起動の前後で商品5件と移行記録が一致。V3相当の別DBではV4・V5を適用し、再起動後も廃止品を含む6商品と監査1件の全列一致。[自動移行試験](../../backend/src/test/java/lab/flow/PhaseOneMigrationTest.java)で再適用0件も検査|
|品質|確認済み|[共通検査](../development/quality.md)の全工程とPRのverifyが成功。実HTTP・実DB・Chromiumの結果は下記|
|安全性|確認済み|架空データを使用。権限外の履歴と別利用者の再送を検査。画面表示後に利用者が変わった場合の403を追加。DB障害応答にSQL・SKU・依頼キーを含めない。認証用ファイルは追跡対象外。残存リスクは下記|
|引き継ぎ|確認済み|[README](../../README.md)、[ロードマップ](../../ROADMAP.md)、[操作手順](../development/requests.md)、[教材](../curriculum/guide.md)、[用語集](../business/glossary.md)、[技術管理表](../technologies/register.md)、[変更履歴](../../CHANGELOG.md)を更新|

## 測定記録

- ローカルで `node scripts/verify.mjs` を実行。Git規約3件、Bun 4件、型検査、整形、文書リンク、Actions検査、ビルド、SQL・API・HTMLの5件照合に成功。
- JUnit 18件成功、スキップ0件。商品9件、[購買8件](../../backend/src/test/java/lab/flow/purchasing/RequestApiTest.java)、移行1件。JaCoCoの行は購買75/75、商品51/52、共通34/47。行の実行は分岐の網羅を保証しない。
- Bunの対象モジュールは関数62.50%、行73.72%。購買画面はこの数値の対象外。[Playwright](../../frontend/tests/catalog.spec.ts)は2件成功。保存後の201応答をブラウザに届けず、再読込後に再送。別のセッションで承認し履歴を確認。廃止後にSQLで申請1件・申請と承認の履歴各1件・商品監査3件を照合。全ブラウザや長時間の負荷は未検証。

## セキュリティと残存リスク

Gitleaksのインデックス検査は検出ゼロ。Bunのhigh以上の監査に合格。TrivyのOS検査結果は下表のとおり。[前回](phase-1-review.md#セキュリティと残課題)からイメージ指定と検出件数に変化なし。件数の一致だけで個々の指摘の同一性や到達不能は断定しない。

|対象|HIGH|CRITICAL|次に確認する更新|
|---|---|---|---|
|PostgreSQL|3|0|17系でAlpineのBusyBox修正を含む候補|
|Maven|21|0|JDK 21を維持しUbuntuのpasswdなどの修正を含む候補|
|Node.js|11|1|zlib1gのCVE-2023-45853は前回のMiniZip評価を引き継ぎ、Debianの修正状況を確認|
|Keycloak|1|0|OpenJDKとCA証明書の版を再照合|

[方針](../../SECURITY.md)に従いループバックと架空データに限定し、外部配布と本番利用は保留。次の月次更新時およびイメージ更新時に再検査する。個々のHIGHの到達性とマウント後のJava依存全体は未確認。ログイン名の変更や再利用は想定していない。障害時は受付を止め、伝票と履歴を照合し、データを維持する追加移行で修正する。

## Phase 2への引き継ぎ

**後続へ移管**　[廃止判定表](../adr/0013-request-history.md)で在庫2個の整理、確定済み発注の残4個、出荷済み1個の返品の期待値を確定した。実伝票との照合は[物流連携 #33](https://github.com/watanabe-1/enterprise-flow-lab/issues/33)で行う。承認待ちの申請は確定済み発注に含めない。

[実習](../curriculum/guide.md#p2)は開始可。[前提マスタ一覧](phase-1-review.md#phase-2への引き継ぎ)に沿い、発注・受注実装前に取引先 #25、入荷・格納前に倉庫・棚番 #26、納期計算前に営業日 #27、会計連携前に通貨・税・勘定科目 #28 を整える。

**最初の本人課題（未回答）**　同じ品番・同じ数量の追加発注と、応答を受け取れなかった申請の再送をどう区別するか。
