# 変更履歴

## 未リリース

### 追加

- [初期構築](https://github.com/watanabe-1/enterprise-flow-lab/commit/0e49ebc)で架空商品5件の一覧、参照API、DB初期化とCIを追加した。認証は未導入で、個人PCでの利用を想定する。
- [Phase 0の移行条件](docs/requirements/phase-0-goal.md)を定義した。業務データの移行は不要。
- [共通検査](docs/development/quality.md)に整形、内部リンク、単体・Chromiumテスト、カバレッジ、秘密情報とイメージの検査を追加した。通常開発とは別に検証用のポートとDBを使用する。
