# Phase 1 移行レビュー

2026-12-24　**商品マスタは学習環境で完成。Phase 2の入出庫実装は採番・承認・伝票履歴の準備が終わるまで保留する。** [目標と完了条件](phase-1-goal.md)に沿って、本人が選んだ業務規則の実装と動作を照合した。

## 実習ごとの証拠

|課題|判定|主な成果物と検証結果|実行履歴|
|---|---|---|---|
|[M01 #10](https://github.com/watanabe-1/enterprise-flow-lab/issues/10)|確認済み|[項目・境界値](product.md)。本人が形式、変更不可、廃止・再利用禁止、名称のみの編集と権限を選択。旧形式との差4例と既存5件をSQLで検査|[PR #18](https://github.com/watanabe-1/enterprise-flow-lab/pull/18)・[CI](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/51402667121)・[4e28bc7](https://github.com/watanabe-1/enterprise-flow-lab/commit/4e28bc7)|
|[M02 #11](https://github.com/watanabe-1/enterprise-flow-lab/issues/11)|確認済み|[設計](../specifications/product-design.md)と[OpenAPI](../specifications/products.yaml)。参照、SKU境界、登録201・不正400・重複409・照会200の例をBunで照合|[PR #19](https://github.com/watanabe-1/enterprise-flow-lab/pull/19)・[CI](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/51404054138)・[6b98e96](https://github.com/watanabe-1/enterprise-flow-lab/commit/6b98e96)|
|[M03 #12](https://github.com/watanabe-1/enterprise-flow-lab/issues/12)|確認済み|[登録](../adr/0008-product-create.md)。実HTTPで同じSKUを並行登録し201・409各1、DB1件。不正値の保存ゼロ|[PR #20](https://github.com/watanabe-1/enterprise-flow-lab/pull/20)・[CI](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/51405841549)・[7fe7154](https://github.com/watanabe-1/enterprise-flow-lab/commit/7fe7154)|
|[M04 #13](https://github.com/watanabe-1/enterprise-flow-lab/issues/13)|確認済み|[権限表](../adr/0009-catalog-security.md)。匿名401、全ロール参照可、参照者4ロールの登録403、管理者201。Keycloakに倉庫でログイン|[PR #21](https://github.com/watanabe-1/enterprise-flow-lab/pull/21)・[CI](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/51407885774)・[0332463](https://github.com/watanabe-1/enterprise-flow-lab/commit/0332463)|
|[M05 #14](https://github.com/watanabe-1/enterprise-flow-lab/issues/14)|確認済み|[監査](../adr/0010-product-history.md)。同一版からの編集は200・409各1、勝者の名称と履歴が一致。参照者の変更・廃止403、廃止後再利用409。監査失敗時は登録・変更・廃止がいずれもロールバック|[PR #29](https://github.com/watanabe-1/enterprise-flow-lab/pull/29)・[CI](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/51409867392)・[11719f4](https://github.com/watanabe-1/enterprise-flow-lab/commit/11719f4)|
|[M06 #15](https://github.com/watanabe-1/enterprise-flow-lab/issues/15)|確認済み|[画面実習](../development/products.md)。倉庫・管理者の2経路。誤形式、重複、訂正、二重クリック、検索、詳細、名称変更、廃止、再読込をChromiumで検証。履歴3件・版2を照合|[PR #30](https://github.com/watanabe-1/enterprise-flow-lab/pull/30)・[CI](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/51411987602)・[6edf360](https://github.com/watanabe-1/enterprise-flow-lab/commit/6edf360)|

## 共通条件の照合

|条件|判定|確認方法と結果|
|---|---|---|
|再現性|確認済み|M06のGitHub Actionsで新規チェックアウト・空DBから4サービスを起動。Windowsのefl-qualityではPhase 0のV1を保持しV2、V3を順に適用。停止・起動前後で5商品の各列、適用履歴、監査件数が一致。再起動時の追加移行なし。別途確認用の商品と履歴を挿入し、DB再起動後の内容一致を確認してその2行だけ片付けた|
|回帰|確認済み|倉庫権限でSQL・API・HTMLの初期5件を照合。Bunで空、503、タイムアウト、特殊文字と追跡区分を確認。Chromiumで再読込後も個品3件・数量2件|
|品質|確認済み|[共通検査](../development/quality.md)をWindowsとUbuntuで実行。Git規約3件、OpenAPIの内部参照・境界・応答例、Bun 4件、JUnit実DB 9件、Chromium 2件を確認。必須verifyの履歴は上表参照|
|セキュリティ|確認済み|下記の検出を評価。別オリジンからの画面経由POSTは403、同一オリジンの空オブジェクトは400。外部公開は保留|
|引き継ぎ|確認済み|[README](../../README.md)から設計、構築、操作、検証に到達できる。内部リンクを機械検査。移行判断は[Issue #31](https://github.com/watanabe-1/enterprise-flow-lab/issues/31)、後続課題は[バックログ](backlog.md)で追跡|

### 不具合と検証の限界

- M03の先行テストで登録未実装を検出。追加テストでは数値の商品名が文字列に変換され保存された。JSON変換の設定を修正し、400と保存ゼロを確認した。失敗時にも生成したSKUの後処理を行う。
- M06では画面の権限引数の不一致を型検査で検出し、サーバー側の取得と表示を分けた。ChromiumでEnterとEscape、390px幅のダイアログと横方向の収まりも確認。他ブラウザ、読み上げ機器、すべての通信切断タイミングは未検証。
- ローカルのJaCoCoは商品パッケージ47/48行、17/20分岐。ProductServiceは24/25行。監査INSERTが例外を投げず0件を返す防御分岐などは未検証。競合テストではタイミングにより事前の版照合かSQLの更新件数のどちらで拒否されるかが変わる。Bunはcatalog.tsxとinventory.tsx合算で行73.72%、関数62.50%。Playwrightでの操作はこの値に含まれない。
- 本人が選んだ規則をAIが実装・検証した。[実習ガイド](../curriculum/guide.md#p1)の理解度は未判定。SKU訂正時の旧伝票、同時登録、認可、監査失敗、二重送信を本人の言葉で説明してから学習記録を更新する。

## セキュリティと残課題

Gitleaksは架空の値を検出した後、Gitインデックスの検査で指摘ゼロ。ログイン・API検証用のファイルがGitの対象外であること、認証済みHTMLにトークンがないことを確認した。Bunのhigh以上の監査を通過。Mavenの更新通知とOS検査ではJava依存の全脆弱性を評価できない。

[Phase 0の評価](phase-0-review.md)を引き継ぎ、Trivyで実行イメージを検査した。数値はパッケージ単位の検出数。個々のHIGHの到達性は未確定で、外部配布・本番利用は保留する。

|イメージ|HIGH|CRITICAL|判断と対応|
|---|---:|---:|---|
|PostgreSQL 17.12 Alpine|3|0|BusyBox修正を含む17系の候補を比較する|
|Maven 3.9.11 Temurin 21|21|0|JDK 21を保持しUbuntuパッケージ更新後に再検査する|
|Node 24.24.0 Debian|11|1|[CVE-2023-45853](https://security-tracker.debian.org/tracker/CVE-2023-45853)は従来と同じzlib1g。対象のMiniZipを含まないという評価を維持し、検出は抑制しない|
|Keycloak 26.8.4|1|0|新規。[Red Hatの説明](https://access.redhat.com/security/cve/CVE-2026-91403)に従い、OpenJDKの検出とCA証明書を照合した|

Keycloakのjava-21-openjdk-headlessに対してTrivyは修正版を表示しなかった。イメージのパッケージ一覧から得たca-certificatesの版 `2026.2.92_v9.0.319-90.3.el9_8` は、[Red HatのRHEL 9向け修正情報](https://access.redhat.com/hydra/rest/securitydata/cve/CVE-2026-114406.json)にある版と一致した。緩和の根拠として記録し、検出自体は残す。

[セキュリティ方針](../../SECURITY.md)に従い、月次の最初の依存更新レビューと配布判断前に4イメージを再検査する。ローカルHTTP、開発用Keycloak、短命Cookieと検証用アカウントの制約は[ADR 0009](../adr/0009-catalog-security.md)に記載した。商品件数が増える前にサーバー側の絞り込みとページングへ移す。

## Phase 2への引き継ぎ

[Phase 2](../curriculum/guide.md#p2)は発注、分納、受注、同時引当、出荷を扱う。商品マスタは品番と個品・数量の区別を提供する。商品マスタだけで発注の承認者や伝票番号、在庫残数は決まらない。

|時点|後続Issue|未解決の場合の影響|
|---|---|---|
|Phase 2着手前|[採番 #22](https://github.com/watanabe-1/enterprise-flow-lab/issues/22)|再送で伝票が増え、入荷予定を二重に作る恐れ|
|Phase 2着手前|[承認と組織・利用者 #23](https://github.com/watanabe-1/enterprise-flow-lab/issues/23)|商品管理者の権限だけでは発注の本人承認を防げない|
|Phase 2着手前|[操作履歴と廃止条件 #24](https://github.com/watanabe-1/enterprise-flow-lab/issues/24)|在庫・未完了発注がある品番を廃止した場合の処理が未決|
|発注・受注実装前|[取引先 #25](https://github.com/watanabe-1/enterprise-flow-lab/issues/25)|停止した取引先の選択や過去伝票の参照に影響|
|入荷・格納実装前|[倉庫・棚番 #26](https://github.com/watanabe-1/enterprise-flow-lab/issues/26)|検収待ちと引当可能な在庫を区別できない|
|納期計算前|[営業日 #27](https://github.com/watanabe-1/enterprise-flow-lab/issues/27)|休日時の納期、検収日の判定が不統一になる|
|会計連携前|[通貨・税・勘定科目 #28](https://github.com/watanabe-1/enterprise-flow-lab/issues/28)|仕入・売上の金額と計上時期を再現できない|

各Issueの成果物と完了条件を確認してから該当する業務を実装する。次の本人課題は「発注要求がタイムアウトして同じ依頼を再送したとき、どの情報で同じ依頼だと判断するか」。
