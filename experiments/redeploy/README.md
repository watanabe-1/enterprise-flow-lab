# 倉庫照会を続けながら再配備する

[目標](../../docs/requirements/phase-7-goal.md)と[本人の予測欄](../../docs/curriculum/redeployment.md)を先に確認する。ここでは単一のAPIと画面を入れ替える際に起きる照会失敗を測る。初期5商品の架空データを使い、出荷の更新はしない。

## Composeによる基準測定

[共通検査](../../docs/development/quality.md)が完了した状態から開始する。ローカルDockerとComposeの `!reset` に対応する版が必要。別の検査や端末操作と同時実行しない。PowerShellでは専用のターミナルでリポジトリのルートから実行する。

~~~powershell
node --test experiments/redeploy/check.test.mjs
docker build -f experiments/redeploy/Dockerfile --target backend -t efl-p7-backend:local .
docker build -f experiments/redeploy/Dockerfile --target frontend -t efl-p7-frontend:local .
node scripts/verify.mjs
$env:COMPOSE_PROJECT_NAME = 'efl-quality'
node experiments/redeploy/compose.mjs
~~~

各行が成功したら次に進む。既存の検証用DB・認証を保持し、検証用のAPIと画面だけを作り直す。通常環境は対象外。検証DBに追加商品があれば中断して環境を確認する。データを消して合わせない。

- [Dockerfile](Dockerfile)の入力は許可したソースと依存定義だけ。起動時にMavenやBunを再実行せず、ビルド済みの成果物を非rootで起動する。アプリのビルドと実DB試験を分けるため、イメージ作成だけでは試験完了にならない。
- [測定処理](compose.mjs)は再配備前に[読み取り専用SQL](snapshot.sql)でDB識別子と表別の照合値を取得する。行を並べ替えて比較するため物理配置には依存しない。小規模演習専用でシーケンスやDB外の状態は対象外。
- 初回の切替後、同じイメージで再度入れ替える。倉庫権限で画面のPH-001を確認し、応答ごとに500ミリ秒待つ。1.5秒超の応答や商品がない画面は失敗に数える。待ち時間が変わるため失敗回数から停止秒数は算出しない。
- 直前に作ったAPIのID、プロジェクト、イメージを照合してから、そのコンテナ内のJavaに終了要求を送る。2分以内に応答断、再起動1回、応答回復を観測する。再起動の契機はプロセス終了。終了せず固まったプロセスの検出はこの試験では扱わない。
- 各段階で新しい認証情報を取得し、[SQL・API・HTMLの照合](check.mjs)と401・403の検査を行う。HTTPの応答だけでは業務再開を判定しない。

## ローカルクラスタの事前検査

[設計判断](../../docs/adr/0020-local-redeployment.md)を確認する。次の2行は接続先を変更せずに実行できる。

~~~sh
kubectl kustomize experiments/redeploy
bun test experiments/redeploy/manifest.test.mjs
~~~

[kustomization.yaml](kustomization.yaml)は名前空間efl-p7を指定し、DB・認証・API・画面のDeploymentとServiceを各4個、DBの永続ボリューム要求を1個生成する。[kind.yaml](kind.yaml)は専用ノード向けの設定。ホスト側は画面33000、認証38180、API 38080を使い、DBは転送しない。

実行には専用名前空間、4イメージの事前ロード、[Realm定義](../../auth/flow-realm.json)を格納したConfigMap `flow-realm`、専用Secret `database` の `password` と `realm-credentials` の各LOGIN・VERIFY変数が必要。通常環境の値は流用しない。既存クラスタへの適用は行わない。事前検査はAPIサーバーの受付やPodの実行を検証しない。

## 専用クラスタの作成

[ADR 0020](../../docs/adr/0020-local-redeployment.md)の構成を使う。Docker DesktopのLinuxコンテナ、PowerShell 7.7.1、aqua、kubectl 1.36.1で確認した。Windows PowerShell 5.1ではバイナリのパイプを使わない。上記の2つのビルドを済ませ、検証用Composeを終了して新しいターミナルで開始する。通常環境は起動したままでよい。個人PCに限定し、共有Docker、リモート接続、既存クラスタは使わない。

~~~powershell
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$env:KIND_EXPERIMENTAL_PROVIDER = 'docker'
$env:KUBECONFIG = Join-Path $HOME '.kube/efl-p7.yaml'
if ($env:DOCKER_HOST -or $env:DOCKER_CONTEXT -or (docker context inspect --format '{{.Endpoints.docker.Host}}') -notmatch '^npipe:') { throw 'ローカルDockerを確認' }
if ((Test-Path $env:KUBECONFIG) -or (docker ps -a --filter name=efl-p7-control-plane -q)) { throw '新規作成を中止。既存環境を確認' }
aqua exec -- kind version
$image = 'kindest/node:v1.36.4@sha256:099e049362a1526b2db71494e1947aae99bd16290d7c895f2b7ea312e3cbfaed'
docker pull $image
aqua exec -- kind create cluster --name efl-p7 --config experiments/redeploy/kind.yaml --kubeconfig $env:KUBECONFIG --image $image --wait 180s --retain
kubectl --context kind-efl-p7 get nodes
~~~

ノード名efl-p7-control-planeがReadyであることを確認する。kindの標準ロードが他アーキテクチャの不足で失敗した環境に合わせ、手元のLinux amd64のイメージだけを取り込む。コンテナの実行に必要な情報を持つ専用KUBECONFIGは表示・共有・コミットしない。

~~~powershell
docker build --pull --platform linux/amd64 -t efl-p7-postgres:17.12-local containers/postgres
docker pull --platform linux/amd64 quay.io/keycloak/keycloak:26.8.4
foreach ($img in 'efl-p7-postgres:17.12-local','quay.io/keycloak/keycloak:26.8.4','efl-p7-backend:local','efl-p7-frontend:local') {
  docker image save --platform=linux/amd64 $img | docker exec -i efl-p7-control-plane ctr -n k8s.io images import --platform linux/amd64 -
}
docker exec efl-p7-control-plane crictl images
node experiments/redeploy/deploy.mjs
node experiments/redeploy/drill.mjs
node experiments/redeploy/browser.mjs
~~~

[配備処理](cluster.mjs)は専用設定ファイルとコンテキスト、ローカルの転送ポートとノード名を検査する。初回に認証情報をランダム生成し、標準入力から専用Secretに渡す。DBの永続領域があるのにSecretがなければ中断する。APIサーバーで事前検証した後、配備し、各Deploymentを最長240秒待つ。既存のRealm設定とSecretは上書きしない。

[再配備試験](drill.mjs)は倉庫の画面を繰り返し取得し、入替前後のPod UIDの変化とイメージIDの一致を確認する。入替後にホストから最大45秒間の疎通検査を行い、401・403、5商品とDBを照合する。続いて専用APIのJava子プロセスだけを一時停止する。2分以内の照会失敗、Ready解除、同じPodでの再起動1回、監視失敗による停止イベント、再度の照合を確認する。初期化・停止時刻やネットワークにより値は変わる。[画面試験](browser.mjs)はホストのChromeをPlaywrightから起動し、専用倉庫アカウントでログインと再読込を行う。事前にfrontendで `bun install --frozen-lockfile` を実行する。

## 専用クラスタの障害調査・停止

- `kubectl --context kind-efl-p7 -n efl-p7 get pods,pvc` と `kubectl --context kind-efl-p7 -n efl-p7 get events --sort-by=.metadata.creationTimestamp` で配備先・監視失敗・再起動数を照合する。応答しなければ更新を止める。配備の失敗時はイメージ、Serviceの宛先、DBと認証の順に調べる。
- 障害試験中の中断時は自動復旧を確認する。回復しなければ、専用の接続先と対象Podを確認して `kubectl --context kind-efl-p7 -n efl-p7 rollout restart deployment/backend` を行い、配備完了後に試験を再実行する。DBの消去やSecretの再生成は行わない。
- 終了時は `docker stop --timeout 180 efl-p7-control-plane` で専用ノードを停止し、コンテナ・ボリューム・設定を保持する。再開は同じ専用KUBECONFIGとプロバイダを指定し、`docker start efl-p7-control-plane` の後でノード名、ポートとReadyを再確認する。停止に約92秒を要した例がある。再開時はDBログで停止・回復状態を確認し、倉庫照会と保存データを照合する。再開時に転送先が変わった場合は接続確認を優先し、既定のクラスタへ切り替えない。クラスタの破棄と再作成はこの手順に含めない。

## 異常時と終了

照合できない間は対象の倉庫操作を保留する。処理中だった伝票番号、最後の成功時刻、最初の失敗、復旧後の状態を記録する。更新の結果が不明なら元伝票と履歴を確認するまで再送しない。照合不一致時はDBを保持し、復旧判定を保留する。

Compose検証用ターミナルで `docker compose ps` を使い、対象名がefl-qualityであることを確認する。必要なら `node scripts/verify.mjs down` で検証環境だけを終了する。ボリュームを残す。通常の検証構成へ戻すには `node scripts/verify.mjs integration` を実行する。作業後は専用ターミナルを閉じる。
