# 変更手順

個人開発でも1つの業務判断を1つのレビュー単位にする。教材・データは創作し、社内資料や秘密情報を持ち込まない。運用の背景は[ADR 0005](docs/adr/0005-github-flow.md)を参照。

## 最初の設定

[aquaの導入](docs/development/tool-versions.md)後、リポジトリのルートで以下を実行する。既存のGitフックがある場合は先に内容を確認して統合する。

```sh
aqua install
git config --local core.hooksPath .githooks
node --test scripts/git-policy.test.mjs
```

## ブランチとコミット

ラベル、マイルストーン、依存更新のレビューとリリースは[Issueからリリースまで](docs/development/releases.md)を参照する。

1. mainを最新にし、Issue単位で `種類/短い英語名` を作る。英小文字・数字・ハイフンを使う。Issue番号があれば先頭に付ける。
2. 手書きのコミットとPRタイトルは `種類(範囲): 要約` 形式で100文字以内。範囲は省略可。日本語の要約を推奨する。破壊的変更ではコロンの直前に `!` を付け、本文に移行手順を書く。
3. 種類は feat（機能）、fix（修正）、docs（文書）、test（テスト）、refactor（内部改善）、perf（性能）、build（依存・ビルド）、ci（自動化）、style（整形）、chore（保守）、revert（取消）。例は `feat(catalog): 商品の検索条件を追加`。Dependabot自身の自動生成ブランチとPRタイトルは例外。
4. mainへの直接Pushはしない。PRの差分を自分でレビューし、最新版への追随、verify成功、コメント解決を確認してSquashマージ。マージ後はリモートの作業ブランチが削除される。mainの誤変更は履歴を書き換えず、取消用PRで戻す。

以下はM01を始める場合の例。公開する前にステージした差分と送信先を確認する。

```sh
git switch main
git pull --ff-only
git switch -c docs/m01-sku-rules
# 仕様を編集した後
git add docs/specifications/catalog.md
git diff --cached
git commit -m "docs(catalog): SKUの変更条件を定義"
git push -u origin HEAD
gh pr create --base main --title "docs(catalog): SKUの変更条件を定義"
gh pr checks --watch
```

CI変更時は `actionlint`、`ghalint run`、`pinact run --fix=false --no-api`、`zizmor --offline .github/workflows` を実行する。後者2つのオフライン検査ではリモートのタグや最新の勧告を確認できない。

## Issueに書くこと

- 業務上の目的、前提知識、対象と対象外、未決事項
- 入力例、期待する状態遷移、在庫・金額・権限への影響
- 実装手順、本人が考える問い、成果物、テストで判定できる完了条件

[候補](docs/requirements/backlog.md)から選び、最初に期待値を手計算する。仕様とテストを先に書き、実装との差を確認する。重要な選択はdocs/adrに背景・代案・採否・再検討条件を残す。

## フロントエンド

frontendで `bun install --frozen-lockfile`、`bun run typecheck`、`bun run build` を実行する。追加は `bun add --exact <名前>@<版>`、削除は `bun remove <名前>`。package.jsonとbun.lockを確認し、`bun pm untrusted` で停止したスクリプトの必要性を調べる。一括で信頼せず、[npmの例外条件](docs/adr/0004-bun.md)を参照する。

## レビュー前

ステージした変更について [品質基準](docs/development/quality.md) に従い `node scripts/verify.mjs` を実行する。秘密情報の検査対象はGitのインデックス。OSの検出内容は [セキュリティ方針](SECURITY.md) に沿って評価する。

1. [開発ガイド](docs/development/local.md)に従って再ビルドし、結合テスト、型検査、疎通を確認。対象に応じて境界、重複、並行更新、再実行、復旧を試す。
2. API・DB・教材の例と動作を突き合わせ、技術台帳に検証結果を記録。性能比較では架空データ1万→10万→100万→任意で1,000万件の順に進む。資源上限を先に決め、環境・分布・計画・時間・CPU・メモリを変更前後で記録する。
3. git status と git diff、追加ファイルを確認。秘密情報、生成物、無関係な整形がないか点検する。レビューには目的、実行コマンドと結果、未検証点、戻し方、学んだことを添える。

後続の業務教材には目的・用語、正常と例外のフロー、状態とER・シーケンス図、画面・API・テーブル、会計と他領域への影響、非機能要件、テスト・演習・確認問題、出典を含める。技術教材は課題・仕組み・代案・実装例・制約・確認方法・業務利用例をセットにする。
