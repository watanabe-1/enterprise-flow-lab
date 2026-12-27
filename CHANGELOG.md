# 変更履歴

## 未リリース

- [#107](docs/requirements/phase-20-maintenance.md) 実行環境を更新し、依存JAR・OSの検査と期限付き判定を追加。

- [Phase 17〜20](docs/specifications/production.md)で検証時の監視・並行準備、USD建ての契約と決済、製造指図と製品原価を追加。V21〜V25を適用。[検証と旧版への切替条件](docs/requirements/phase-17-20-review.md)を参照。

- [Phase 16 災害復旧・総合演習](experiments/recovery/README.md)を追加。専用の別DBサーバーで期末資料を復元し、退避後の支払を照合する。[課題 #100](https://github.com/watanabe-1/enterprise-flow-lab/issues/100)・[検証記録](docs/requirements/phase-16-review.md)。通常環境への移行なし。

- [PR #99](https://github.com/watanabe-1/enterprise-flow-lab/pull/99)で[国内取引の予定日と決算](docs/requirements/phase-11-15-review.md)を追加。倉庫の予定変更、経理の請求書・支払予定、全額返金、年次繰越を扱う。V18〜V20を適用する。[旧版に戻す際の注意](docs/development/domestic-cycle.md#変更を取り消すとき)を参照。

### 追加

- [出荷実績の測定と復元](experiments/performance/README.md)を追加し、補充判断の実績集計を物流の読取専用照会に移した。APIとDB定義の変更なし。[PR #94](https://github.com/watanabe-1/enterprise-flow-lab/pull/94)と[課題 #92・#93 の検証記録](docs/requirements/phase-9-10-review.md)を参照。
- [配備候補の検査](experiments/delivery/README.md)を追加。APIと画面のGitコミット、保存イメージ、Trivyの検査対象を照合する。通常起動やDBに変更はない。専用kindで配備失敗を検出したらAPIと画面を旧版に戻す（#86〜#88）。[実装PR #90](https://github.com/watanabe-1/enterprise-flow-lab/pull/90)と[移行レビュー](docs/requirements/phase-8-review.md)を参照。

- [再配備の基準測定](experiments/redeploy/README.md)と専用kind環境での復旧試験を追加（#79〜#82）。検証環境のAPIと画面を再作成する。通常起動とDB移行は変更せず、検証構成は共通検査で戻せる。[実装PR #84](https://github.com/watanabe-1/enterprise-flow-lab/pull/84)と[移行レビュー](docs/requirements/phase-7-review.md)を参照。
- [補充提案とKPI](docs/development/replenishment.md)を追加（#72〜#75）。28日間の出荷履歴で発注点と提案量を試算し、翌期間の実績と比較。粗利の参照は経理に限定する。[実装PR #77](https://github.com/watanabe-1/enterprise-flow-lab/pull/77)と[移行レビュー](docs/requirements/phase-6-review.md)を参照。

- [出荷速報の比較実験](experiments/shipments/README.md)を追加（#64〜#67）。V17で新規出荷をOutboxに記録。検証時にKafkaで順不同・重複・中断再送を再現し、BeamとFlinkで出荷ファイルと比較する。検証用DBとトピックを実行ごとに保持する。[実装PR #69](https://github.com/watanabe-1/enterprise-flow-lab/pull/69)と[移行レビュー](docs/requirements/phase-5-review.md)を参照。

- [月締めと再開](docs/development/closing.md)を追加（#57〜#60）。Flyway V12〜V16で仕訳の固定、日次集計、照合と承認履歴を保存。経理と管理者で確定月のCSVを取得できる。[実装PR #62](https://github.com/watanabe-1/enterprise-flow-lab/pull/62)と[移行レビュー](docs/requirements/phase-4-review.md)を参照。

- [物流から会計まで](docs/development/accounting.md)を追加。V11で単価・仕訳・消込と集計ビューを作成。単価なしの旧取引を数量演習として保持する（#28、#50〜#53）。[実装PR #55](https://github.com/watanabe-1/enterprise-flow-lab/pull/55)と[移行レビュー](docs/requirements/phase-3-review.md)を参照。

- [実装PR #48](https://github.com/watanabe-1/enterprise-flow-lab/pull/48)と[移行レビュー](docs/requirements/phase-2-5-review.md)。[Phase 2.5の棚卸](docs/development/stock-counts.md)で欠品報告、受注を維持する再引当、臨時・循環棚卸、原因別の差異承認を追加（#43〜#46）。Flyway V9・V10で調査と元伝票を保存する。

- [実装PR #41](https://github.com/watanabe-1/enterprise-flow-lab/pull/41)で[Phase 2の入出庫](docs/development/logistics.md)を追加。取引先 #25、棚番 #26、分納 #37、引当 #38、出荷・返品 #39、廃止品の残処理 #33 を対象にFlyway V6〜V8を追加。

- [実装PR #35](https://github.com/watanabe-1/enterprise-flow-lab/pull/35)（#22、#23、#24）で[発注申請](docs/development/requests.md)の再送、同一組織の別人による承認、伝票履歴と廃止時の制御を追加。既存環境は認証ファイル追加とコンテナ再作成が必要。Flyway V4・V5で購買テーブルと担当者を追加する。

- [Phase 1](docs/requirements/phase-1-review.md)で商品検索・登録・名称変更・廃止、Keycloakの認証と権限分離、版による競合検出と監査を追加。V2・V3を自動適用する。旧環境は起動前に[SKUの事前確認](docs/adr/0008-product-create.md)と[認証情報の生成](docs/development/local.md#ログイン)を行う。商品APIの利用にはBearerトークンが必要。

- [初期構築](https://github.com/watanabe-1/enterprise-flow-lab/commit/0e49ebc)で架空商品5件の一覧、参照API、DB初期化とCIを追加した。認証は未導入で、個人PCでの利用を想定する。
- [Phase 0の移行条件](docs/requirements/phase-0-goal.md)を定義した。業務データの移行は不要。
- [共通検査](docs/development/quality.md)に整形、内部リンク、単体・Chromiumテスト、カバレッジ、秘密情報とイメージの検査を追加した。通常開発とは別に検証用のポートとDBを使用する。
