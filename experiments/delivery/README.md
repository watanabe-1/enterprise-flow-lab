# 配備候補を作り、検査した実体を追跡する

[Phase 8の目標](../../docs/requirements/phase-8-goal.md)と[本人の予測欄](../../docs/curriculum/delivery.md)を確認する。対象はAPIと画面。通常環境、認証基盤とDBを更新しない。

## 配備を伴わない検査

リポジトリのルートで実行する。Phase 7と同じLinux amd64コンテナ環境、ローカルDocker、Git、tar、aqua管理のNode.jsとBunを使う。Docker Desktop 29.10.1で検証。イメージの保存領域と作業用の一時領域を確保する。

~~~sh
git status --short
git rev-parse HEAD
node --test experiments/delivery/evidence.test.mjs
node experiments/delivery/prepare.mjs
~~~

対象はHEADに記録されたファイル。未コミットの修正はイメージに入らない。検証対象の変更があればコミットを確認してから実行する。初回は依存と検査用DBを取得する。実行前にDockerの接続先が個人PCであることを確認する。

1. [ビルド処理](artifacts.mjs)がGitのコミットを一度だけ決定し、指定されたファイルをアーカイブして[既存のDockerfile](../redeploy/Dockerfile)に渡す。イメージにはコミットのタグとリビジョンラベルを付ける。ホストの認証ファイルやビルド結果を持ち込まない。
2. Linux amd64のマニフェストを指定して保存する。保存ファイル内のマニフェストとDocker側のダイジェストを照合し、そこから設定IDをたどる。イメージ名だけで一致を判定しない。
3. [共通のTrivy検査](../../scripts/security.mjs)には保存したイメージのディレクトリを読み取り専用で渡す。OSのHIGHとCRITICALを調べる。アプリ依存を含むすべての脆弱性の検査を代替しない。
4. [照合処理](evidence.mjs)でTrivyが報告したイメージID、リビジョン、APIと画面の組合せを照合する。検査不能と検出0件を区別する。一時ファイルは処理終了時に片付け、手元のイメージは保持する。

`Inspected only` は検査処理が完了したことを示す。配備や外部配布の許可を意味しない。失敗したらどの実体でどの照合が失敗したかを確認し、同じコミットから再検証する。既存の検出は[セキュリティ方針](../../SECURITY.md)に基づいて判断する。

## Phase 7との比較

`node experiments/delivery/compare.mjs` は上記の候補作成と検査に続けて、ローカルの `efl-p7-backend:local` と `efl-p7-frontend:local` を同じ手順で検査する。[比較処理](compare.mjs)は重大度、脆弱性ID、パッケージ名、導入版を1組としてサービス別に追加・解消件数を表示する。同じ項目が重複する場合は出現回数も区別する。

`Migration tree changed` はPhase 7の統合コミットと候補のFlywayディレクトリのGitツリー比較。旧イメージはコミットラベルを持たないため、ファイルの比較だけでは稼働版の同一性や実DBの状態を保証できない。比較用の旧イメージを上書きせず、稼働中のID照合は別途行う。比較の実行ではクラスタを変更しない。

## 追跡する記録

|観測箇所|識別情報|判定|
|---|---|---|
|Git|コミット|候補のAPIと画面が同じ版|
|Docker・保存ファイル|対象CPUのマニフェストダイジェスト|タグの参照先と保存した対象が一致|
|保存ファイル・Trivy|イメージ設定ID|検査結果が対象の実体と一致|
|Kubernetes|実行中のコンテナのイメージID|Phase 7で使用したkindの実体と比較。別のランタイムではID形式を再検証する|

別環境を検討する場合は[Harbor・Argo CDと代替CIの比較](../../docs/operations/delivery-tools.md)を参照する。
