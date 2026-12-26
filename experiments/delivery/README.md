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

## 専用kindで配備と復元を試す

[判定の理由](../../docs/adr/0021-delivery.md)と[予測欄](../../docs/curriculum/delivery.md)を先に読む。通常環境は変更しない。専用環境は単独で使い、実習中は倉庫の更新を止める。DB変更や旧版が不明な環境には適用しない。

1. 検証したいコミットの作業ツリーをクリーンにする。Phase 7の統合コミットを参照できる履歴が必要。対象コミットで[共通検査](../../docs/development/quality.md)を実施し、失敗した場合は手順を止める。検証用Composeは `node scripts/verify.mjs down` で終了する。別環境でのCI成功をローカル候補の検査で代替しない。
2. [Phase 7の専用クラスタ手順](../redeploy/README.md)に従い、旧版イメージをDockerとノードに保持する。新規環境ではPhase 7の統合版から旧版を用意する。過去の版情報がない場合に現在の候補を旧版のタグで代用しない。専用ノードを作成済みなら再作成は不要。
3. 専用PowerShellで次を実行する。通常のDocker接続を使い、既定のKubernetes設定を変更しない。稼働中ならstartを省く。APIサーバーが起動してから各Podを確認し、4サービスのReadyを待つ。ホストのChromeとfrontendのBun依存も必要。

~~~powershell
$env:KUBECONFIG = Join-Path $HOME '.kube/efl-p7.yaml'
docker start efl-p7-control-plane
kubectl --context kind-efl-p7 -n efl-p7 get pods,pvc
kubectl --context kind-efl-p7 -n efl-p7 wait --for=condition=Ready pod --all --timeout=200s
node experiments/redeploy/browser.mjs
git status --short
node experiments/delivery/drill.mjs
$LASTEXITCODE
~~~

### 合否の読み方

[演習スクリプト](drill.mjs)は次の順で進む。実行中にGitの版や専用環境を変更しない。

- **配備前**　旧版と候補を検査し、旧版と稼働中のIDを照合する。検査結果のコピーに重大検出、検査欠落、DB移行変更を別々に注入する。すべて拒否され、PodのUIDとDeploymentの世代が変わらないことを確認する。実際のDB変更や脆弱な部品の追加は行わない。
- **正常系**　検査した保存ファイルをノードに直接読み込む。APIと画面を変更し、両方の稼働ID、SQL・API・HTML、再認証、Chromeでの照会を確認する。`HEALTHY candidate` の後、演習用に一度旧版へ戻し、1回目の `RESTORED` を記録する。
- **異常系**　候補を再配備する際に画面のAPI接続先だけを誤ったループバック宛先にする。Readyでも倉庫の照会が失敗することを検出し、両イメージと接続先を旧版に復元する。各Deploymentの待機上限は120秒、ホストからの到達確認は45秒。復元時間は復元開始からChromeの再照合終了まで。
- **判定**　異常系で2回目の `RESTORED` と `WAREHOUSE_UNAVAILABLE`、終了コード1を一緒に確認する。失敗候補が配備失敗として終了した証拠になる。終了コード1だけで復元成功と判断しない。照合中の例外や復元失敗を握りつぶさない。

### 復元できないとき

旧版のID不一致、無効な接続先、復元時の例外、実行端末の強制終了では自動復元を前提にしない。倉庫では更新を保留し、専用の接続先で `kubectl --context kind-efl-p7 -n efl-p7 get deployments,pods,pvc` とイベントを確認する。旧版の出所・両ID・DBの移行状態を再確認し、データやSecretを保持する。旧版の設定とイメージが揃っている場合に限り、Phase 7の `node experiments/redeploy/deploy.mjs` で設定を再適用し、稼働ID、元の保存データとの一致、認証付きの照会を確認してから再開する。以前の記録が不足していれば再開を保留する。実習終了時は専用ノードだけを `docker stop --timeout 180 efl-p7-control-plane` で止める。
