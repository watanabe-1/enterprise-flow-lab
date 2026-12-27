# 技術管理表

[Phase 20.6の採用版・保留理由・再確認日](../requirements/phase-20-maintenance.md)を現行の保守台帳とする。[PR #115の検査](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52115686733)では3依存の同時更新と圧縮方式をまたぐ出荷再送に成功した。監査は既知の高判定2件が継続。

## Phase 21 月締めの科目と仕掛品

[V26](../../backend/src/main/resources/db/migration/V26__closing_accounts.sql)で月ごとの科目を保存し、[V27](../../backend/src/main/resources/db/migration/V27__subcontract.sql)で外注支給・検収明細と残高照合を追加する。新規の外部依存はない。[外注条件と切戻し](../adr/0027-subcontract.md)、[過年度の回帰](../../backend/src/test/java/lab/flow/accounting/ClosingTest.java)、[分割検収の回帰](../../backend/src/test/java/lab/flow/inventory/ProductionTest.java)を合わせて確認する。

## Phase 22 固定資産

[V28](../../backend/src/main/resources/db/migration/V28__fixed_assets.sql)で固定資産台帳、償却予定、月別の一意制約と照合を追加した。新しい依存やサービスは使わない。[操作例と切戻し](../specifications/fixed-assets.md)を参照。

## Phase 23 予実照合

[V29](../../backend/src/main/resources/db/migration/V29__monthly_budget.sql)で確定予算と実績明細を分ける。追加の外部依存なし。[対象、符号、切戻し](../specifications/budgets.md)を参照。

## Phase 24 連結照合

[V30](../../backend/src/main/resources/db/migration/V30__consolidation.sql)に子会社報告の版と消去用の照会を追加した。追加の外部依存なし。[照合の範囲と保留条件](../specifications/consolidation.md)を参照。

## Phase 25 総合検証

[検証専用DB](../../scripts/enterprise-cycle.mjs)で[役割別のAPI試験](../../backend/src/test/java/lab/flow/accounting/EnterpriseCycleTest.java)を追加した。既存のCompose・Spring・PostgreSQLを使い、月締めの判定日時だけを試験内で差し替える。元に戻す場合は呼出しと試験の変更を一緒に戻し、通常DBには触れない。

## Phase 26 復旧と監視

[各段階の統合履歴と実測値](../requirements/phase-26-review.md)に検査結果を記録した。保守台帳の監査例外2件は継続する。

[既存の復旧用PostgreSQL](../../experiments/recovery/compose.yaml)と標準のpsql、pg_dump、pg_restoreを再利用する。依存追加なし。[判定条件と切戻し](../requirements/phase-26-recovery.md)は専用DBに限定する。

## 2026-12-27 予定日の遅延表示

統合先は `feat/agent-integration` の `f89cf3538700b2df4083a3da990745b5630b2a73`。旧ブランチ `ci/reduce-verification-cost` の末尾2件（`60907de`、`3de724c`）と差分を照合した。SQL照合の集約、出荷検証中の不要なサービスの停止、ブラウザ試験の分割は統合先に反映済み。商品・補充の個別検査には営業日も加わっているため、旧コミットの再適用は不要。

- 個別結果　[2回目の実行ログ](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52104545124)の fast で商品4件・[予定5件](../../frontend/tests/schedule.test.jsx)が成功。分納後の残り4個について、予定日4月6日は遅延表示なし、7日は表示ありを確認した。`unit calendar` の単独実行は今回確認していない。
- 全検査　[1回目](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52102108786)と[2回目](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52104545124)が同じSHAで成功。2回目は fast、integration、images、down の成功を確認。手動実行のためPRタイトル検査は対象外。
- 監査　KeycloakのCVE-2026-91403とBeam同梱GuavaのCVE-2026-102554は高判定が継続。[例外条件](../requirements/phase-20-maintenance.md)に従い2027年1月4日までに再確認する。

再開時は統合先からの差分と送信先を確認し、本人の許可後に作業ブランチへPushする。変更後のSHAで[共通検査](../development/quality.md#クラウドでの検証)を確認する。記録を取り消す場合は文書の変更だけを戻す。Codex Cloudへの委任は保留。

## 2026-12-27 営業日の表示とクラウド検証

[相互レビュー](../development/agent-review.md#営業日の表示を分担した例)後、営業日の画面4件とJava4件が成功。移行前の全体検査ではJava 85件中83件が成功し、条件付き2件はスキップ。出荷用1件は後段で成功した。OSとJavaの既知の高判定は各1件。下記の再確認期限を維持する。

[GitHub Actions](../development/quality.md#クラウドでの検証)で既存の共通検査を実行し、対象コミットの結果はGitHubに残す。新規の実行基盤や課金設定は追加しない。Codex Cloudへの委任には別途アカウント接続と利用枠の確認が必要。

## 2026-12-27 Phase 20.5 とAI開発基盤の統合

基点はローカルmainの `0237826`。国内取引、復旧、生産、セキュリティ修正の4ブランチはそれぞれ取り込み時点のファイルと一致した。統合コミット `a0c652d` の[検証手順](../development/agent-review.md)をWindowsの追加作業ツリーで確認した。業務実装、適用済みSQL、本人の学習状況は変更していない。

|対象|結果|
|---|---|
|高速・個別検査|fastはNode 23件、CI設定4検査、型、整形、契約、ステージ済み秘密情報検査に成功。unitは商品画面4件、補充計算1件、設計2件に成功|
|並列検証|同一コミットの2ツリーで実DBを同時起動し、クラスタ識別子が別であることを確認。レビュー側でコマンド・分離試験4件と画面単体4件を実行し、レビュー側の停止後も統合側は同じDBで継続。全検査2本の同時完走、別の担当者による追試、GitHub Actionsは未検証|
|結合・ブラウザ|CIと同じ停止設定でintegrationに成功。Java 82件中80件成功、条件付き2件はスキップ。出荷速報用1件は後段で成功。別JVMでの中断再開は今回未実施。画面試験は分割前後でexpect 98か所、クリック54か所。分納、決済、月締め再試行、出荷再送と締済期間の照合に成功|
|監査|imagesに成功。OSは5イメージで重大0・高1（KeycloakのCVE-2026-91403）。APIの113パッケージは重大・高0。出荷の215パッケージは重大0・高1（Beam同梱GuavaのCVE-2026-102554）。[現行の例外条件](../requirements/phase-20-maintenance.md)を維持し、2027年1月4日までに再確認。外部配布は保留|

両ツリーで検証用コンテナを停止し、ボリュームは維持。取り消すときは検証を停止してから統合コミットの取消差分を別ブランチでレビューする。従来の作業ツリーやDBを初期化しない。

## 旧基点 15b2b2e での個別検査の追加

### AI開発基盤の追加検証

[評価手順](../development/agent-review.md)に沿い、同じ作業ツリーで商品画面4件と補充計算1件・Java依存検査2件を別プロセスで同時起動した。両方とも終了コード0。設計試験の違反例を強化した後、全検査でも成功した。別ツリー同士の統合と複数の全検査の同時実行は未検証。

横断試験を分割した前後で `expect` 85か所、クリック47か所を維持。実DB、ブラウザの分納・棚卸・決済、月締め再試行、出荷速報の再送と締済期間の照合が成功した。OS検査の件数は下記と同じ。業務コード、適用済みSQL、学習状況の変更なし。

### 個別検査導入時

[業務別の変更ガイド](../modules/README.md)に沿って商品画面4件、補充計算1件を個別・一括で実行し成功。コマンドの回帰試験2件と全検査も成功。検証用コンテナは終了し、ボリュームを維持した。

旧基点15b2b2eでのOS検査はHIGH 36件（DB 3、backend 21、frontend 11、Keycloak 1）、CRITICAL 1件（frontend の zlib1g、CVE-2023-45853）。broker は両区分とも0件。DBとbackendには修正版候補あり。重大検出はスキャナーに修正版の表示がなく、利用経路は未確認。ローカル利用に限定し外部配布を保留する。2027年1月の月次確認時とイメージ変更時に[方針](../../SECURITY.md)に沿って再確認する。

## 技術別の記録


優先度は初期の学習順。採用は中核、予定は段階導入、比較・検証は独立演習。学習状況は本人が記録し、実装から習得を推定しない。結果欄は対象シナリオに限る。運用のヘルスチェックとタイムアウトはP0で簡易設定済み、障害試験はP9。検証時は結果に測定記録へのリンクを追加する。

|技術|分類|目的|優先|方針|Phase|業務|学習|実装|結果|教材|
|---|---|---|---|---|---:|---|---|---|---|---|
|java.time・PostgreSQL|物流|営業日版と予定変更の再現|高|採用|11〜12|入荷・出荷|未記録|使用中|[境界と分納](../requirements/phase-11-15-review.md)|[操作](../development/domestic-cycle.md)|
|ウィンドウ関数・行ロック|会計|取引先別集計と返金の重複防止|高|採用|13〜14|請求・返金|未記録|使用中|[請求と返金](../requirements/phase-11-15-review.md)|[操作](../development/domestic-cycle.md)|
|TransactionTemplate・一意制約|決算|科目単位で繰越を再開|高|採用|15|期末・翌期首|未記録|使用中|[中断と再開](../requirements/phase-11-15-review.md)|[操作](../development/domestic-cycle.md)|
|PostgreSQL・MyBatis|DB|一意制約と行ロックで再送と承認競合を処理|高|採用|1.5|発注申請|未記録|使用中|[検証記録](../requirements/phase-1-5-review.md)|[申請実習](../development/requests.md)|
|Spring JDBC・PostgreSQL|DB|条件付き更新、再送、残高と履歴の突合|高|採用|2|入出庫|未記録|使用中|[実測結果](../requirements/phase-2-review.md)|[操作実習](../development/logistics.md)|
|部分一意索引と行ロック|DB|凍結中の在庫保護と棚間訂正|高|採用|2.5|棚卸|未記録|使用中|[実測結果](../requirements/phase-2-5-review.md)|[棚卸実習](../development/stock-counts.md)|
|TypeScript|画面|一覧描画と型・通信の検証|高|採用|0|商品照会|未記録|使用中|ローカル通過|[P0](../curriculum/guide.md#p0)|
|JavaScript|画面|一覧描画と型・通信の検証|高|採用|0|商品照会|未記録|使用中|ローカル通過|[P0](../curriculum/guide.md#p0)|
|Next.js|画面|一覧描画と型・通信の検証|高|採用|0|商品照会|未記録|使用中|ローカル通過|[P0](../curriculum/guide.md#p0)|
|React|画面|一覧描画と型・通信の検証|高|採用|0|商品照会|未記録|使用中|ローカル通過|[P0](../curriculum/guide.md#p0)|
|Node.js|画面|一覧描画と型・通信の検証|高|採用|0|商品照会|未記録|使用中|ローカル通過|[P0](../curriculum/guide.md#p0)|
|Java|API|HTTPからSQLまでの責務分担|高|採用|0|商品照会|未記録|使用中|ローカル通過|[P0](../curriculum/guide.md#p0)|
|Spring Boot|API|HTTPからSQLまでの責務分担|高|採用|0|商品照会|未記録|使用中|ローカル通過|[P0](../curriculum/guide.md#p0)|
|Spring MVC|API|HTTPからSQLまでの責務分担|高|採用|0|商品照会|未記録|使用中|ローカル通過|[P0](../curriculum/guide.md#p0)|
|REST API|API|HTTPからSQLまでの責務分担|高|採用|0|商品照会|未記録|使用中|ローカル通過|[P0](../curriculum/guide.md#p0)|
|JSON|API|HTTPからSQLまでの責務分担|高|採用|0|商品照会|未記録|使用中|ローカル通過|[P0](../curriculum/guide.md#p0)|
|SQL|永続化|制約と明示SQL、版管理|高|採用|0|商品照会|未記録|使用中|ローカル通過|[P0](../curriculum/guide.md#p0)|
|MyBatis|永続化|制約と明示SQL、版管理|高|採用|0|商品照会|未記録|使用中|ローカル通過|[P0](../curriculum/guide.md#p0)|
|PostgreSQL|永続化|制約と明示SQL、版管理|高|採用|0|商品照会|未記録|使用中|ローカル通過|[P0](../curriculum/guide.md#p0)|
|Flyway|永続化|制約と明示SQL、版管理|高|採用|0|商品照会|未記録|使用中|ローカル通過|[P0](../curriculum/guide.md#p0)|
|JDBC|永続化|制約と明示SQL、版管理|高|採用|0|商品照会|未記録|使用中|ローカル通過|[P0](../curriculum/guide.md#p0)|
|Maven|環境|同一手順でビルドと起動|高|採用|0|全機能|未記録|使用中|ローカル通過|[P0](../curriculum/guide.md#p0)|
|Bun|環境|依存固定・スクリプト実行・監査|高|採用|0|商品照会|未記録|使用中|ビルド・監査通過|[ADR 0004](../adr/0004-bun.md)|
|npm|環境|互換性調査|低|例外のみ|0|独立検証|未記録|通常利用終了|Bunに移行|[ADR 0004](../adr/0004-bun.md)|
|Docker|環境|同一手順でビルドと起動|高|採用|0|全機能|未記録|使用中|ローカル通過|[P0](../curriculum/guide.md#p0)|
|aqua|環境|ホストとCIのCLIバージョンを統一|高|採用|0|開発スクリプト|未記録|使用中|Windowsで2ツール確認|[ADR 0002](../adr/0002-tool-version-management.md)|
|Dependabot|環境|Docker・Bun・Maven・Actions定期更新PR|高|採用|0|開発環境|未記録|使用中|初回5ジョブ、PR #4でJDK差分を検出|[判断例](../development/releases.md)|
|Renovate|環境|CLIの横断更新|中|比較|0|開発環境|未記録|保留|重複回避|[判断例](../development/releases.md)|
|Docker Compose|環境|同一手順でビルドと起動|高|採用|0|全機能|未記録|使用中|[CIの結合試験の時間とメモリ](../development/quality.md#ciの結合試験の時間とメモリ)をローカルで測定|[P0](../curriculum/guide.md#p0)|
|Dev Containers|環境|開発環境共有|高|設定|0|全機能|未記録|設定済|CLI構成確認|[P0](../curriculum/guide.md#p0)|
|Git|開発|差分管理と継続検証|高|採用|0|全機能|未記録|使用中|規約テスト|[ADR 0005](../adr/0005-github-flow.md)|
|GitHub|開発|PRとブランチ保護|高|採用|0|全機能|未記録|使用中|リポジトリ作成|[ADR 0005](../adr/0005-github-flow.md)|
|GitHub Actions|開発|差分管理と継続検証|高|採用|0|全機能|未記録|設定済|[実行履歴](https://github.com/watanabe-1/enterprise-flow-lab/actions)|[P0](../curriculum/guide.md#p0)|
|gh|開発|GitHub操作|高|採用|0|全機能|未記録|設定済|起動確認|[ツール](../development/tool-versions.md)|
|Codex CLI|開発|AI開発支援|高|採用|0|全機能|未記録|設定済|起動確認|[ツール](../development/tool-versions.md)|
|reviewdog|開発|レビュー支援|高|採用|0|全機能|未記録|設定済|起動確認|[ツール](../development/tool-versions.md)|
|actionlint|開発|構文検査|高|採用|0|全機能|未記録|設定済|起動確認|[ツール](../development/tool-versions.md)|
|ghalint|開発|CI規約|高|採用|0|全機能|未記録|設定済|起動確認|[ツール](../development/tool-versions.md)|
|zizmor|開発|CI安全性|高|採用|0|全機能|未記録|設定済|起動確認|[ツール](../development/tool-versions.md)|
|pinact|開発|SHA固定|高|採用|0|全機能|未記録|設定済|起動確認|[ツール](../development/tool-versions.md)|
|JUnit|品質|実DBと応答を照合|高|採用|0|商品照会|未記録|使用中|ローカル通過|[P0](../curriculum/guide.md#p0)|
|APIテスト|品質|実DBと応答を照合|高|採用|0|商品照会|未記録|使用中|ローカル通過|[P0](../curriculum/guide.md#p0)|
|結合テスト|品質|実DBと応答を照合|高|採用|0|商品照会|未記録|使用中|ローカル通過|[P0](../curriculum/guide.md#p0)|
|スモークテスト|品質|実DBと応答を照合|高|採用|0|商品照会|未記録|使用中|ローカル通過|[P0](../curriculum/guide.md#p0)|
|Markdown|記録|業務図と判断の履歴|高|採用|0|全機能|未記録|使用中|初稿|[P0](../curriculum/guide.md#p0)|
|Mermaid|記録|業務図と判断の履歴|高|採用|0|全機能|未記録|使用中|初稿|[P0](../curriculum/guide.md#p0)|
|ADR|記録|業務図と判断の履歴|高|採用|0|全機能|未記録|使用中|初稿|[P0](../curriculum/guide.md#p0)|
|AI駆動開発|記録|業務図と判断の履歴|高|採用|0|全機能|未記録|使用中|初稿|[P0](../curriculum/guide.md#p0)|
|Codex|記録|業務図と判断の履歴|高|採用|0|全機能|未記録|使用中|初稿|[P0](../curriculum/guide.md#p0)|
|モジュラーモノリス|設計|変更範囲を局所化|高|採用|0|商品照会|未記録|使用中|初稿|[P0](../curriculum/guide.md#p0)|
|レイヤードアーキテクチャ|設計|変更範囲を局所化|高|採用|0|商品照会|未記録|使用中|初稿|[P0](../curriculum/guide.md#p0)|
|Bean Validation|契約|入力境界とエラーを共有|高|採用|1|商品登録|Boot BOM|使用中|実HTTP・DB|[ADR 0008](../adr/0008-product-create.md)|
|OpenAPI|契約|入力境界とエラーを共有|高|採用|1|商品登録|3.1.1|契約作成|参照・境界値・応答例|[設計](../specifications/product-design.md)|
|Spring Security|認可|担当者と権限の照合|高|採用|1|商品操作|Boot BOM|使用中|401・403・201|[ADR 0009](../adr/0009-catalog-security.md)|
|Keycloak|認証|担当者と権限の照合|高|採用|1|商品操作|26.8.4|使用中|5ロール|[ADR 0009](../adr/0009-catalog-security.md)|
|OAuth 2.0|認証|担当者と権限の照合|高|採用|1|商品保守|P1|使用中|認可コードとPKCE|[検証](../requirements/phase-1-review.md)|
|OpenID Connect（OIDC）|認証|担当者と権限の照合|高|採用|1|商品保守|P1|使用中|Keycloakログイン|[検証](../requirements/phase-1-review.md)|
|JWT|認証|担当者と権限の照合|高|採用|1|商品保守|P1|使用中|Bearerの実HTTP検査|[検証](../requirements/phase-1-review.md)|
|RBAC|認証|担当者と権限の照合|高|採用|1|商品保守|P1|使用中|5ロール実HTTP|[検証](../requirements/phase-1-review.md)|
|SSO|認証|担当者と権限の照合|高|予定|1|承認・更新|未記録|未着手|未検証|[P1](../curriculum/guide.md#p1)|
|SQLインジェクション対策|安全性|不正入力・漏洩・改ざんの防止|高|採用|1|商品保守|P1|使用中|MyBatisバインド確認|[検証](../requirements/phase-1-review.md)|
|XSS対策|安全性|不正入力・漏洩・改ざんの防止|高|採用|1|商品保守|P1|使用中|文字エスケープ|[検証](../requirements/phase-1-review.md)|
|CSRF対策|安全性|不正入力・漏洩・改ざんの防止|高|採用|1|商品保守|P1|使用中|別オリジン403|[検証](../requirements/phase-1-review.md)|
|シークレット管理|安全性|不正入力・漏洩・改ざんの防止|高|採用|1|商品保守|P1|使用中|生成・Git除外・Gitleaks|[検証](../requirements/phase-1-review.md)|
|監査証跡|安全性|不正入力・漏洩・改ざんの防止|高|採用|1|商品保守|P1|使用中|履歴3件・失敗時ゼロ|[検証](../requirements/phase-1-review.md)|
|Mockito|品質|更新と権限の回帰防止|高|予定|1|マスタ保守|未記録|未着手|未検証|[P1](../curriculum/guide.md#p1)|
|Testcontainers|品質|更新と権限の回帰防止|高|予定|1|マスタ保守|未記録|未着手|未検証|[P1](../curriculum/guide.md#p1)|
|Playwright|品質|実画面照合|高|採用|0|商品照会|未記録|使用中|Chromium通過|[検証手順](../development/quality.md)|
|単体テスト|品質|異常系切り分け|高|採用|0|商品照会|未記録|使用中|4例通過|[検証手順](../development/quality.md)|
|E2Eテスト|品質|表示の回帰防止|高|採用|0|商品照会|未記録|使用中|再読込を確認|[検証手順](../development/quality.md)|
|静的解析|品質|型とCI検査|高|採用|0|商品照会|未記録|使用中|型検査・Actions検査|[検証手順](../development/quality.md)|
|自動フォーマット|品質|コード整形|高|採用|0|商品照会|未記録|使用中|再整形差分なし|[検証手順](../development/quality.md)|
|コードレビュー|品質|仕様・差分照合|高|採用|0|商品照会|未記録|使用中|差分点検|[検証手順](../development/quality.md)|
|Prettier|品質|画面・JS整形|高|採用|0|商品照会|未記録|使用中|ローカル通過|[検証手順](../development/quality.md)|
|prettier-plugin-java|品質|Java整形|高|採用|0|商品照会|未記録|使用中|ローカル通過|[検証手順](../development/quality.md)|
|JaCoCo|品質|実行行の確認|高|採用|0|商品照会|未記録|使用中|CSV生成|[検証手順](../development/quality.md)|
|Bun Test|品質|サーバー描画の単体検証|高|採用|0|商品照会|未記録|使用中|4例通過|[検証手順](../development/quality.md)|
|Gitleaks|品質|秘密情報の混入防止|高|採用|0|商品照会|未記録|使用中|架空文字列で検出|[検証手順](../development/quality.md)|
|Trivy|品質|OS脆弱性の把握|高|採用|0|商品照会|未記録|使用中|[5サービスの重大度別検査](../requirements/phase-17-20-review.md)|[検証手順](../development/quality.md)|
|EditorConfig|品質|編集設定の共有|高|採用|0|商品照会|未記録|使用中|設定済|[検証手順](../development/quality.md)|
|Docusaurus|教材|章間検索と公開手順|高|検証|1|学習教材|未記録|未着手|未検証|[P1](../curriculum/guide.md#p1)|
|GitHub Pages|教材|章間検索と公開手順|高|検証|1|学習教材|未記録|未着手|未検証|[P1](../curriculum/guide.md#p1)|
|DDD|設計|複雑な状態遷移の分離|高|検証|2|受注・引当|未記録|未着手|未検証|[P2](../curriculum/guide.md#p2)|
|クリーンアーキテクチャ|設計|複雑な状態遷移の分離|高|検証|2|受注・引当|未記録|未着手|未検証|[P2](../curriculum/guide.md#p2)|
|ヘキサゴナルアーキテクチャ|設計|複雑な状態遷移の分離|高|検証|2|受注・引当|未記録|未着手|未検証|[P2](../curriculum/guide.md#p2)|
|トランザクション管理|DB|二重引当と更新競合の防止|高|予定|2|在庫更新|未記録|未着手|未検証|[P2](../curriculum/guide.md#p2)|
|排他制御|DB|二重引当と更新競合の防止|高|予定|2|在庫更新|未記録|未着手|未検証|[P2](../curriculum/guide.md#p2)|
|分離レベル|DB|二重引当と更新競合の防止|高|予定|2|在庫更新|未記録|未着手|未検証|[P2](../curriculum/guide.md#p2)|
|デッドロック|DB|二重引当と更新競合の防止|高|予定|2|在庫更新|未記録|未着手|未検証|[P2](../curriculum/guide.md#p2)|
|冪等性|DB|二重引当と更新競合の防止|高|予定|2|在庫更新|未記録|未着手|未検証|[P2](../curriculum/guide.md#p2)|
|データ整合性|DB|二重引当と更新競合の防止|高|予定|2|在庫更新|未記録|未着手|未検証|[P2](../curriculum/guide.md#p2)|
|正規化|DB|二重引当と更新競合の防止|高|予定|2|在庫更新|未記録|未着手|未検証|[P2](../curriculum/guide.md#p2)|
|複式簿記|会計|伝票と元帳の突合|高|採用|3|仕訳生成|未記録|使用中|[実測結果](../requirements/phase-3-review.md)|[実習](../development/accounting.md)|
|移動平均法|会計|伝票と元帳の突合|高|採用|3|仕訳生成|未記録|使用中|[実測結果](../requirements/phase-3-review.md)|[実習](../development/accounting.md)|
|個別法|会計|伝票と元帳の突合|高|採用|3|仕訳生成|未記録|使用中|[実測結果](../requirements/phase-3-review.md)|[実習](../development/accounting.md)|
|Spring Batch|バッチ|日次集計の再開と出力|中|採用|4|月次・日次集計|未記録|使用中|[実測結果](../requirements/phase-4-review.md)|[実習](../curriculum/closing.md)|
|CSV|バッチ|日次集計の再開と出力|中|採用|4|月次・日次集計|未記録|使用中|[実測結果](../requirements/phase-4-review.md)|[実習](../curriculum/closing.md)|
|並列処理|バッチ|締めの再開とファイル取込|中|予定|4|月次・日次集計|未記録|未着手|未検証|[P4](../curriculum/guide.md#p4)|
|オブジェクトストレージ|バッチ|締めの再開とファイル取込|中|予定|4|月次・日次集計|未記録|未着手|未検証|[P4](../curriculum/guide.md#p4)|
|NestJS|連携|集約APIの費用対効果|中|検証|5|受注照会|未記録|未着手|未検証|[P5](../curriculum/guide.md#p5)|
|BFF|連携|集約APIの費用対効果|中|検証|5|受注照会|未記録|未着手|未検証|[P5](../curriculum/guide.md#p5)|
|Apache Kafka|連携|イベント再送と重複排除|中|採用|5|出荷速報|未記録|実験済み|[実測結果](../requirements/phase-5-review.md)|[実習](../curriculum/shipment-stream.md)|
|イベント駆動アーキテクチャ|連携|イベント再送と重複排除|中|採用|5|出荷速報|未記録|実験済み|[実測結果](../requirements/phase-5-review.md)|[実習](../curriculum/shipment-stream.md)|
|Outboxパターン|連携|イベント再送と重複排除|中|採用|5|出荷速報|未記録|実験済み|[実測結果](../requirements/phase-5-review.md)|[実習](../curriculum/shipment-stream.md)|
|リトライ|連携|イベント再送と重複排除|中|採用|5|出荷速報|未記録|実験済み|[実測結果](../requirements/phase-5-review.md)|[実習](../curriculum/shipment-stream.md)|
|デッドレターキュー|連携|イベント再送と重複排除|中|予定|5|出荷・仕訳|未記録|未着手|未検証|[P5](../curriculum/guide.md#p5)|
|Apache Beam|データ|遅延イベントの集計と保管|中|検証|5|出荷速報|未記録|実験済み|[実測結果](../requirements/phase-5-review.md)|[実習](../curriculum/shipment-stream.md)|
|Apache Flink|データ|遅延イベントの集計と保管|中|検証|5|出荷速報|未記録|実験済み|[実測結果](../requirements/phase-5-review.md)|[実習](../curriculum/shipment-stream.md)|
|Amazon S3|データ|遅延イベントの集計と保管|中|検証|5|在庫変動|未記録|未着手|未検証|[P5](../curriculum/guide.md#p5)|
|S3互換ストレージ|データ|遅延イベントの集計と保管|中|検証|5|在庫変動|未記録|未着手|未検証|[P5](../curriculum/guide.md#p5)|
|CQRS|分析|同一DBで参照処理を分離|中|検証|6|需給計画|未記録|使用中|[実測結果](../requirements/phase-6-review.md)|[実習](../development/replenishment.md)|
|需要予測|分析|補充判断と実績比較|中|検証|6|需給計画|未記録|使用中|[実測結果](../requirements/phase-6-review.md)|[実習](../development/replenishment.md)|
|ABC分析|分析|書込と集計負荷の分離|中|検証|6|需給計画|未記録|未着手|未検証|[P6](../curriculum/guide.md#p6)|
|KPI|分析|補充判断と実績比較|中|検証|6|需給計画|未記録|使用中|[実測結果](../requirements/phase-6-review.md)|[実習](../development/replenishment.md)|
|S&OP|分析|書込と集計負荷の分離|中|検証|6|需給計画|未記録|未着手|未検証|[P6](../curriculum/guide.md#p6)|
|Linux|基盤|プロセス運用と自動化|中|検証|7|全機能|未記録|使用中|[Compose・kind実測](../requirements/phase-7-review.md)|[再配備](../../experiments/redeploy/README.md)|
|Bash|基盤|プロセス運用と自動化|中|検証|7|全機能|未記録|使用中|[Compose・kind実測](../requirements/phase-7-review.md)|[再配備](../../experiments/redeploy/README.md)|
|Shell Script|基盤|プロセス運用と自動化|中|検証|7|全機能|未記録|使用中|[Compose・kind実測](../requirements/phase-7-review.md)|[再配備](../../experiments/redeploy/README.md)|
|仮想マシン（VM）|基盤|プロセス運用と自動化|中|検証|7|全機能|未記録|使用中|[Compose・kind実測](../requirements/phase-7-review.md)|[再配備](../../experiments/redeploy/README.md)|
|Kubernetes|基盤|プロセス運用と自動化|中|検証|7|全機能|未記録|使用中|[Compose・kind実測](../requirements/phase-7-review.md)|[再配備](../../experiments/redeploy/README.md)|
|オブザーバビリティ|基盤|プロセス運用と自動化|中|検証|7|全機能|未記録|使用中|[Compose・kind実測](../requirements/phase-7-review.md)|[再配備](../../experiments/redeploy/README.md)|
|RHEL系Linux|基盤|実行権限と配備手順の差|中|比較|7|全機能|未記録|未着手|未検証|[P7](../curriculum/guide.md#p7)|
|MIRACLE LINUX|基盤|実行権限と配備手順の差|中|比較|7|全機能|未記録|未着手|未検証|[P7](../curriculum/guide.md#p7)|
|Podman|基盤|実行権限と配備手順の差|中|比較|7|全機能|未記録|未着手|未検証|[P7](../curriculum/guide.md#p7)|
|OpenShift|基盤|実行権限と配備手順の差|中|比較|7|全機能|未記録|未着手|未検証|[P7](../curriculum/guide.md#p7)|
|GitLab|自動化|同じ検証の実行環境差|低|比較|8|全機能|未記録|未着手|未検証|[P8](../curriculum/guide.md#p8)|
|GitLab CI/CD|自動化|同じ検証の実行環境差|低|比較|8|全機能|未記録|未着手|未検証|[P8](../curriculum/guide.md#p8)|
|Jenkins|自動化|同じ検証の実行環境差|低|比較|8|全機能|未記録|未着手|未検証|[P8](../curriculum/guide.md#p8)|
|Concourse|自動化|同じ検証の実行環境差|低|比較|8|全機能|未記録|未着手|未検証|[P8](../curriculum/guide.md#p8)|
|GitOps|自動化|イメージ追跡と復旧|低|検証|8|全機能|未記録|未着手|未検証|[比較](../operations/delivery-tools.md)|
|Argo CD|自動化|イメージ追跡と復旧|低|検証|8|全機能|未記録|未着手|未検証|[比較](../operations/delivery-tools.md)|
|Harbor|自動化|イメージ追跡と復旧|低|検証|8|全機能|未記録|未着手|未検証|[比較](../operations/delivery-tools.md)|
|セキュリティスキャン|自動化|イメージ追跡と復旧|低|検証|8|全機能|未記録|使用中|[実測](../requirements/phase-8-review.md)|[配備と復元](../../experiments/delivery/README.md)|
|デプロイ自動化|自動化|イメージ追跡と復旧|低|検証|8|全機能|未記録|使用中|[実測](../requirements/phase-8-review.md)|[配備と復元](../../experiments/delivery/README.md)|
|ロールバック|自動化|イメージ追跡と復旧|低|検証|8|全機能|未記録|使用中|[実測](../requirements/phase-8-review.md)|[配備と復元](../../experiments/delivery/README.md)|
|Oracle Database|移植|SQL方言・ORM・ビルド差|低|比較|9|在庫集計|未記録|未着手|未検証|[P9](../curriculum/guide.md#p9)|
|PL/SQL|移植|SQL方言・ORM・ビルド差|低|比較|9|在庫集計|未記録|未着手|未検証|[P9](../curriculum/guide.md#p9)|
|Microsoft SQL Server|移植|SQL方言・ORM・ビルド差|低|比較|9|在庫集計|未記録|未着手|未検証|[P9](../curriculum/guide.md#p9)|
|Spring Data JPA|移植|SQL方言・ORM・ビルド差|低|比較|9|在庫集計|未記録|未着手|未検証|[P9](../curriculum/guide.md#p9)|
|Gradle|移植|SQL方言・ORM・ビルド差|低|比較|9|在庫集計|未記録|未着手|未検証|[P9](../curriculum/guide.md#p9)|
|負荷テスト（k6 1.6.1）|性能|件数増加時の律速特定|低|検証|9|在庫履歴|未記録|実験限定|[出荷集計で実測](../requirements/phase-9-10-review.md)|[P9](../../experiments/performance/README.md)|
|JVM|性能|件数増加時の律速特定|低|検証|9|在庫履歴|未記録|実験限定|[出荷集計で実測](../requirements/phase-9-10-review.md)|[P9](../../experiments/performance/README.md)|
|GC|性能|件数増加時の律速特定|低|検証|9|在庫履歴|未記録|未着手|未検証|[P9](../curriculum/guide.md#p9)|
|メモリ管理|性能|件数増加時の律速特定|低|検証|9|在庫履歴|未記録|実験限定|[出荷集計で実測](../requirements/phase-9-10-review.md)|[P9](../../experiments/performance/README.md)|
|マルチスレッド|性能|件数増加時の律速特定|低|検証|9|在庫履歴|未記録|未着手|未検証|[P9](../curriculum/guide.md#p9)|
|コネクションプール|性能|件数増加時の律速特定|低|検証|9|在庫履歴|未記録|未着手|未検証|[P9](../curriculum/guide.md#p9)|
|SQL実行計画|性能|件数増加時の律速特定|低|検証|9|在庫履歴|未記録|実験限定|[出荷集計で実測](../requirements/phase-9-10-review.md)|[P9](../../experiments/performance/README.md)|
|インデックス設計|性能|件数増加時の律速特定|低|検証|9|在庫履歴|未記録|実験限定|[出荷集計で実測](../requirements/phase-9-10-review.md)|[P9](../../experiments/performance/README.md)|
|SQL最適化|性能|件数増加時の律速特定|低|検証|9|在庫履歴|未記録|実験限定|[出荷集計で実測](../requirements/phase-9-10-review.md)|[P9](../../experiments/performance/README.md)|
|パーティショニング|性能|件数増加時の律速特定|低|検証|9|在庫履歴|未記録|未着手|未検証|[P9](../curriculum/guide.md#p9)|
|N+1問題|性能|件数増加時の律速特定|低|検証|9|在庫履歴|未記録|未着手|未検証|[P9](../curriculum/guide.md#p9)|
|バルク処理|性能|件数増加時の律速特定|低|検証|9|在庫履歴|未記録|未着手|未検証|[P9](../curriculum/guide.md#p9)|
|ページネーション|性能|件数増加時の律速特定|低|検証|9|在庫履歴|未記録|未着手|未検証|[P9](../curriculum/guide.md#p9)|
|キャッシュ|性能|件数増加時の律速特定|低|検証|9|在庫履歴|未記録|未着手|未検証|[P9](../curriculum/guide.md#p9)|
|バックアップ・リストア|運用|復旧時間と欠損の測定|低|検証|9|合成した出荷履歴|未記録|実験限定|[出荷集計で実測](../requirements/phase-9-10-review.md)|[P9](../../experiments/performance/README.md)|
|フェイルオーバー|運用|復旧時間と欠損の測定|低|検証|9|全機能|未記録|未着手|未検証|[P9](../curriculum/guide.md#p9)|
|災害復旧（DR）|運用|復旧時間と欠損の測定|低|検証|16|国内法人の退避・復元|未記録|実験限定|[検証記録](../requirements/phase-16-review.md)|[P16](../../experiments/recovery/README.md)|
|タイムアウト|運用|復旧時間と欠損の測定|低|検証|9|全機能|未記録|未着手|未検証|[P9](../curriculum/guide.md#p9)|
|ヘルスチェック|運用|サービスの停止と欠落の検出|中|採用|17|検証環境|未記録|使用中|[試験](../requirements/phase-17-20-review.md)|[監視](../../scripts/operations.mjs)|
|BigDecimal|会計|数量・為替と丸め|中|採用|18|輸入決済|未記録|使用中|[試験](../requirements/phase-17-20-review.md)|[換算](../specifications/production.md)|
|部品表と実際原価|生産|払出と完成を一括記帳|中|採用|19〜20|外注加工|未記録|使用中|[試験](../requirements/phase-17-20-review.md)|[製造](../curriculum/production.md)|
|マイクロサービス|分散|独立配備と失敗時の補償|低|検証|10|倉庫連携|未記録|未着手|採用見送り・未実装|[P10](../adr/0022-shipment-totals.md)|
|Sagaパターン|分散|独立配備と失敗時の補償|低|検証|10|倉庫連携|未記録|未着手|採用見送り・未実装|[P10](../adr/0022-shipment-totals.md)|
