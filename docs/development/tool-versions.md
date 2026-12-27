# ツールのバージョン管理と更新

[ホストのCLI管理](../adr/0002-tool-version-management.md)・[Docker更新](../adr/0003-container-updates.md)・[Bun採用](../adr/0004-bun.md)を参照。初回の5ジョブは実行済み。[更新の判断例](releases.md)も確認する。

## ローカルの準備

通常のCompose起動ではBunをコンテナに同梱する。ホストでも開発する場合は[aqua](https://aquaproj.github.io/)を導入し、aquaのbinをPATHの先頭に置く。今回の検証版は2.66.7。Windows x64とLinux x64のチェックサムを収録している。ほかの環境ではDev Containerを使うか、対象を確認してチェックサムを追加する。

```sh
# ルートで実行。最初にaqua/aqua.yamlとチェックサムを確認
aqua install
node --version
bun --version
# READMEの手順で.envを作成した後
node scripts/check-images.mjs
```

PowerShellでは `Get-Command node,bun` で解決先を確認する。バージョンはDockerfileのタグと揃える。CIでもaqua-installerで両CLIを準備する。Java・Maven・PostgreSQLはDockerで管理する。

## aquaで管理するCLI

[rpc4nextの構成](https://github.com/watanabe-1/rpc4next/blob/070cea3149305d6eec638c3474e6881bf5eeac64/aqua/aqua.yaml)の9ツールに、Phase 7でkindを追加。Node.jsはDockerと同じ24系、標準レジストリは既存の版を維持した。正確な指定は[aqua.yaml](../../aqua/aqua.yaml)を参照。チェックサムは当プロジェクトで生成した。

|ツール|用途|CIでの利用|
|---|---|---|
|Node.js・Bun|スクリプト、依存管理、画面ビルド|使用|
|kind|[ローカルKubernetes](../../experiments/redeploy/README.md)の作成。Apache-2.0、ノードはダイジェストで固定|ローカル|
|gh|リポジトリ・PR・CI管理|ローカル|
|Codex CLI|仕様調査・開発支援|ローカル、認証・利用条件は別途確認|
|actionlint|ワークフローの構文・式検査|使用|
|ghalint|ジョブの権限やタイムアウト検査|使用|
|zizmor|Actionsの安全性検査|オフライン|
|pinact|外部アクションのコミットSHA固定確認|オフライン|
|reviewdog|静的解析結果の表示・レビュー支援|ローカル、PRへの自動投稿なし|

追加7ツールについて、GitHubのライセンス表示はCodex CLIがApache-2.0、ほか6件がMIT。バイナリの再配布はしない。CIでは利用する6ツールだけを指定する。

## 週次の更新対象

[Dependabot設定](../../.github/dependabot.yml)をデフォルトブランチに追加すると初回確認が始まる。通常更新は日本時間の毎週月曜9時を指定し、メジャー更新を除外する。GitHub上で5種類のジョブを確認する。自動マージは設定していない。

|更新対象|設定の原本|レビュー項目|
|---|---|---|
|docker-compose と docker（同一PR）|compose.yaml、.devcontainer/Dockerfile、containers/postgres/Dockerfile、experiments/shipments/broker/Dockerfile、experiments/redeploy/Dockerfile|Kafkaはブローカーとクライアントの相互運用・OS更新を再検証。PostgreSQLの移行要否、MavenとJDK、Node.js・Bunとaquaの同期|
|bun|frontend/package.json と bun.lock|Next.jsとReactの互換性、依存スクリプト、ロック差分|
|maven|backend/pom.xml、experiments/shipments/pom.xml|Spring Boot親POM、MyBatis、Flyway、実DBテスト。KafkaクライアントはComposeのブローカーと比較し、BeamとFlinkは実行試験で互換性を確認|
|github-actions|.github/workflows|アクションの変更点、権限、ランナーとの互換性|

CIではBunの高深刻度以上の監査、型検査、ビルド、実DBテストと疎通を実施する。定期PRと脆弱性通知は別に扱う。aqua本体の入力値と標準レジストリのrefは月次で手動確認する。Renovateとの重複運用は行わない。

## Dockerイメージの定期更新

[再配備演習](../../experiments/redeploy/README.md)の efl-p7-* はローカル専用のため、Dockerの自動更新では無視する。公式ベースは各Dockerfileで追跡し、再ビルド後にマニフェストを検査する。複合タグの判定には限界がある。DBメジャー移行はバックアップ・別環境での復元を伴う個別課題とする。同じタグの再公開を追跡するにはダイジェスト固定を検討する。

Node.js・Bunのイメージ変更時はDependabotがaquaの指定を更新しない。バージョンがずれたPRはCIが失敗する。PRの作業ブランチでDockerfileの変更を確認したうえで次を実行する。

```sh
node scripts/sync-aqua.mjs
# aqua/aqua.yaml と aqua/aqua-checksums.json の差分をレビュー
aqua install
node scripts/check-images.mjs
```

同期は現在の2ツール専用。aqua更新時は未使用のチェックサムも整理する。両ファイルを同じ変更に含める。通常の開発で検証エラーを回避するためにチェックサムを更新しない。

```sh
docker compose -p efl-quality --profile test pull keycloak e2e
docker compose -p efl-quality --profile stream build --pull --no-cache db backend frontend broker
docker compose -p efl-quality -f compose.yaml -f .devcontainer/compose.yaml build --pull --no-cache workspace
node scripts/verify.mjs
```

[共通手順](quality.md)で検証環境を準備してから実行する。再配備演習も[専用手順](../../experiments/redeploy/README.md)のビルドに --pull --no-cache を付ける。既存DBの検証と空DBのCI結果を照合し、手動でマージする。問題があれば対象設定を前版に戻して再検証する。DB変更を伴う場合は事前に検証した復元手順を使う。

Playwrightはfrontendの開発依存とcompose.yaml内のブラウザ用イメージを同じ版で更新する。片方だけの更新はcheck-images.mjsで止まる。GitleaksとTrivyの版はscripts/security.mjsにあり、月次の手動点検に含める。検査の範囲と結果は[保守記録](../requirements/phase-20-maintenance.md)を参照する。
