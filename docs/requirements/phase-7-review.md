# Phase 7 移行レビュー

**Phase 8「変更を安全に届ける」の実習を開始できる。** [目標](phase-7-goal.md)で定めた同じ版への入替、監視による再起動、倉庫の再認証と保存データの照合を確認した。再配備中に商品を照会できない時間があるため、倉庫は確認が終わるまで更新を見合わせる。

[判定課題 #83](https://github.com/watanabe-1/enterprise-flow-lab/issues/83)で[実装PR #84](https://github.com/watanabe-1/enterprise-flow-lab/pull/84)、[統合コミット](https://github.com/watanabe-1/enterprise-flow-lab/commit/aad440ddbbd2626c2f4828e278efd890be756205)、[必須CI](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/51909252457)を照合した。差分レビューで、通常環境の起動や認可、Flywayに変更がなく、配備用の認証情報と接続設定がGitに含まれていないことを確認した。共通検査はローカルとCI、専用ノードの操作はローカルで実施した。

## 本人の判断とAIの作業

本人はDocker DesktopのLinux VM上の専用kind、認証とDBを含む4サービス、障害時の更新保留と再照合、PRによる統合を選択。AIが[前段の結果](phase-6-review.md)を確認し、5件の再生成を見逃さないようDB識別子と表別の照合を追加した。[測定方法](../../experiments/redeploy/README.md)を参照。

## 2026年12月26日の記録

|条件|結果|
|---|---|
|準備と隔離|Docker DesktopのLinux VM、WSL2カーネル6.18.58.1、x86_64、Bash 5.2.21。APIと画面はUID 10001と1000。通常環境名を指定した試験は開始前に拒否|
|構成の事前検査|Docker 29.10.1、Compose 5.8.1、kubectl 1.36.1で[構成案](../adr/0020-local-redeployment.md)を確認。Kustomizeが9リソースを生成し、Bunで構成試験3件成功。誤ったKUBECONFIGは配備前に拒否。専用クラスタで9リソースのサーバー側検証も成功|
|商品照会|通常環境と検証用Composeで5商品（個品3、数量2）のSKU・名称・追跡区分をSQL、実HTTP、HTMLで照合。未認証401、倉庫による登録403。重複SKU、誤表示、DBの再初期化、仕訳変更を検出する単体試験2件成功|
|同じ版の再配備|検証用ComposeでDBのコンテナを維持し、APIと画面のIDが両方変化。14.225秒の観測中、倉庫からの照会24回中13回でPH-001を表示できず。無停止ではない|
|障害と再開|APIコンテナ内でJavaに終了要求。死活確認失敗9回、再起動1回、4.853秒で応答回復を観測。再認証後に5商品、DB識別子と26表が一致。通常環境は4サービスが正常。検証環境はボリュームを残して終了|
|共通検査|既存の契約、型、単体、PostgreSQL、認証、Chromium、物流、会計、月締め、速報、補充、イメージのOS検査を実行。検証用Composeでは再配備後のHTMLを照合。従来構成と専用kindではブラウザーでのログインも確認|

## 専用クラスタでの実測

- [#79 実行先](https://github.com/watanabe-1/enterprise-flow-lab/issues/79)と[#80 Compose](https://github.com/watanabe-1/enterprise-flow-lab/issues/80)の条件を上表に記録した。通常環境の4サービスは稼働を維持した。
- [#81 配備](https://github.com/watanabe-1/enterprise-flow-lab/issues/81)でkind v0.33.0とKubernetes v1.36.4を使用。全プラットフォームの一括ロードは手元にないダイジェストで失敗し、linux/amd64だけを転送した。初回にDB接続拒否でAPIが1回再起動したため起動前に最大90秒の接続待ちを追加した。
- [#82 再配備と復旧](https://github.com/watanabe-1/enterprise-flow-lab/issues/82)で[試験](../../experiments/redeploy/drill.mjs)を実施。初期試験では入替中の画面13回が成功しても直後のAPIがタイムアウトした。ホストから最大45秒の到達確認を追加し、失敗回数と待機時間を分けた。
- 最終試験ではAPIと画面のPod UIDが双方変わり、各イメージIDは同一。入替の6.810秒間で照会10回中1回が失敗。入替後の到達確認は2回目、2.229秒で成功。無停止の保証はない。
- Javaを一時停止してから8.630秒でReady解除を観測。倉庫照会は21回失敗し、同じPodで1回再起動して22.123秒で照会回復。Killingイベントで監視失敗が再起動の原因と確認した。前回は18.119秒で回復。単一ノードの2回の観測で、業務上の復旧時間の保証には使えない。
- 入替前後と障害復旧後に再認証し、401・403と5商品のSQL・API・HTML一致を確認。DBのPodとDB識別子、在庫・仕訳・履歴を含む26表は一致。[Chrome 159でのログイン試験](../../experiments/redeploy/browser.mjs)でも再読込後に5商品と参照専用表示を確認した。

### 専用ノードを停止して再開する

60秒の待機では終了コード137、OOMKilledはfalse。180秒に延ばした再試験では91.955秒で終了コード130。再開時にPostgreSQLログの `database system was shut down` と接続受付、4つのPodのReady、停止前後のDB識別子・26表と5商品の一致を確認した。ノードの終了コード0は確認できていない。次回のノード更新時に停止時間と終了コードを再確認する。ノード削除、データ破棄は行わない。

## 残課題と復旧

実際の出荷処理中の障害、複数ノード、別VM、Podman、OpenShiftと災害復旧は未検証。旧版への切り戻しは[Phase 8](../curriculum/guide.md#p8)で扱う。専用環境の異常時は[調査手順](../../experiments/redeploy/README.md#専用クラスタの障害調査停止)に従う。

Trivyによる既存5イメージのOS検出はHIGH 36件、CRITICAL 1件。前段同様に外部配布を保留し、次回月次更新とイメージ変更時に再確認する。配備用に組み立てたイメージも別途Trivy 0.77.0でOSを検査し、APIはHIGH 21件、画面はHIGH 11件とCRITICAL 1件。アプリからの利用経路は未評価。障害時は[停止と復旧手順](../../experiments/redeploy/README.md#異常時と終了)に従う。

## 次の本人課題（未回答）

[実習の予測欄](../curriculum/redeployment.md)に記録する。readinessとlivenessをどう分けるか。前段の出荷ゼロに関する問いも未回答。学習状況は本人の申告時に更新する。
