# Phase 8 移行レビュー

**Phase 9「性能と耐障害性を測る」の実習を開始できる。** [目標](phase-8-goal.md)の配備前拒否と配備後の自動復元を実測し、旧版で倉庫照会を再開できた。[判定課題 #89](https://github.com/watanabe-1/enterprise-flow-lab/issues/89)で[実装PR #90](https://github.com/watanabe-1/enterprise-flow-lab/pull/90)、[必須CI](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/51945422969)、[統合コミット](https://github.com/watanabe-1/enterprise-flow-lab/commit/59922bfea31fd5aad65fb2168c637b5ebf563ea9)を確認した。

本人は[専用kindでの判定と自動復元](../adr/0021-delivery.md)を選択した。AIが試験条件の設定、実装、検証、差分レビューと教材更新を担当。共通検査はローカルとCIで実施した。専用ノードへの配備試験は下記の作業コミットでローカル実施し、その後の文書変更とSquashマージを経たため、統合コミットのイメージIDとは区別する。

## 2026年12月26日の実測

[Phase 7の実績](phase-7-review.md)から引き継いだ2イメージと、[2ccc52b](https://github.com/watanabe-1/enterprise-flow-lab/commit/2ccc52baf4460aca51d646b5515fcf4023279815)のアプリソースを使って再構築した候補を照合した。今回はイメージに版情報を付ける実験であり、業務ロジックは同じ。

|条件|証拠|
|---|---|
|旧版の識別|linux/amd64の保存ファイルを展開し、APIの設定ID先頭12桁は `7e53a4fd1e48`、画面は `53f3fedb6a34`。Trivyの報告と一致|
|候補の識別|[検査コマンド](../../experiments/delivery/README.md)でAPIのマニフェスト `5453f4461ee9`、設定ID `a7526f1ba57b`。画面は `a07c0d6b5282`、`5b543b78ee3a`。2回のビルドで設定IDとリビジョンが一致。プログラムは完全なIDを比較する|
|異常系|[単体試験](../../experiments/delivery/evidence.test.mjs)4件成功。同数の検出内容の変更を識別。別の実体の検査結果、OS報告の欠落、不正な検出項目、コミットやタグの取り違え、稼働IDの相違を拒否|
|旧版との差|[4イメージの比較](../../experiments/delivery/compare.mjs)でAPI・画面ともOS検出の追加0件、解消0件。移行ファイルのGitツリーは双方とも `0680e2ea1aba` で始まり完全なIDが一致。実DBは後述の配備試験で照合した|
|共通検査|ローカルで `node scripts/verify.mjs` を実施。PostgreSQL・認証・API・HTMLの5商品、Chromium、会計・物流、月締め、出荷速報、補充判断を確認。検証用Composeはボリュームを保持して終了|

## 専用kindでの配備と復元

[判定と復元の試験](../../experiments/delivery/pipeline.test.mjs)2件で配備前・配備途中・業務照合と復元自体の失敗を区別した。[実クラスタ試験](../../experiments/delivery/drill.mjs)では[作業コミット 2b6d26f](https://github.com/watanabe-1/enterprise-flow-lab/commit/2b6d26f3611c02fc42b3c60ee9e941c64e626dbe)からビルドした。両イメージの業務コードはPhase 7と同じで、Gitの版情報と配備設定を変える実習。以下の時間は個人PCでの1回の観測値で、停止時間の保証には使わない。

|課題|判定と証拠|
|---|---|
|[#86 成果物の追跡](https://github.com/watanabe-1/enterprise-flow-lab/issues/86)|APIのマニフェスト `ff62eaa2936d`、設定ID `f598cce2e9d7`。画面は `1183a42a6f7d`、`04eace19beed`。検査した保存ファイルをノードに取り込み、ノードとPodで設定IDが一致。重大検出の追加と解消は両方とも0件|
|[#87 配備前の拒否](https://github.com/watanabe-1/enterprise-flow-lab/issues/87)|検査結果のコピーに新規CRITICAL、検査欠落、移行変更を個別に注入し3件とも拒否。APIと画面のPod UID・Deployment世代は変化なし。実際の脆弱性やDB変更は加えていない|
|[#88 正常候補](https://github.com/watanabe-1/enterprise-flow-lab/issues/88)|旧版の照合後に両方を入れ替え、18.095秒で倉庫照会まで合格。次の試験に備え16.822秒で旧版に戻した|
|#88 失敗候補|同じ候補で画面のAPI接続先を `http://127.0.0.1:18081` に変更。両PodともReadyでも認証付き画面でPH-001を表示できず、接続エラーを検出。旧版のAPI `7e53a4fd1e48`、画面 `53f3fedb6a34`、接続先 `http://backend:8080` に自動復元。復元開始から再照合終了まで25.536秒。失敗版は `WAREHOUSE_UNAVAILABLE`、終了コード1|
|#88 業務再開|再認証、SQL・API・HTMLで初期5商品、未認証401、倉庫登録403を確認。Chromeでログインと再読込、参照専用表示を確認。実習前後のDB識別子と26表の照合値が一致|

[復旧手順](../../experiments/delivery/README.md#復元できないとき)に従い、復元自体が失敗したら倉庫の更新を保留する。強制終了からの自動再開、並行配備、DBを変更するリリース、複数ノードでの保証は対象外。今回の実測はGitHub Actionsから配備せず、専用kindで実施した。

専用ノードは旧版への復元を再確認した後、データを保持して停止した。終了コード130、OOMKilledはfalse。[前段の確認事項](phase-7-review.md#専用ノードを停止して再開する)として次回のノード更新時に再確認する。通常環境はSQL・API・HTMLの5商品、401・403と照会前後の26表一致を再確認した。

## リスクと再確認

Trivy 0.77.0で旧版・候補ともAPIはHIGHとCRITICALの合計21件、画面は12件。件数だけでは同じ検出内容とは判断できない。共通検査の5イメージではHIGH 36件、CRITICAL 1件。外部配布を保留し、[セキュリティ方針](../../SECURITY.md)に従い次回月次更新時とイメージ変更時に修正版と利用経路を確認する。検査不能時は更新を止め、旧版を保持して対象のコミットと実体を再確認する。[HarborとArgo CD](../operations/delivery-tools.md)の実機検証は未実施。

## 次の本人課題（未回答）

DB変更を伴う場合に何が戻せないか。[予測欄](../curriculum/delivery.md)に自分の判断と根拠を記録する。前段の問いも未回答。
