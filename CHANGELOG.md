# 変更履歴

## 未リリース

### 追加

- [Phase 1](docs/requirements/phase-1-review.md)で商品検索・登録・名称変更・廃止、Keycloakの認証と権限分離、版による競合検出と監査を追加。V2・V3を自動適用する。旧環境は起動前に[SKUの事前確認](docs/adr/0008-product-create.md)と[認証情報の生成](docs/development/local.md#ログイン)を行う。商品APIの利用にはBearerトークンが必要。

- [初期構築](https://github.com/watanabe-1/enterprise-flow-lab/commit/0e49ebc)で架空商品5件の一覧、参照API、DB初期化とCIを追加した。認証は未導入で、個人PCでの利用を想定する。
- [Phase 0の移行条件](docs/requirements/phase-0-goal.md)を定義した。業務データの移行は不要。
- [共通検査](docs/development/quality.md)に整形、内部リンク、単体・Chromiumテスト、カバレッジ、秘密情報とイメージの検査を追加した。通常開発とは別に検証用のポートとDBを使用する。
