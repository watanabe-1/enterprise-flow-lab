# 変更を届ける経路の比較

[Phase 8の目標](../requirements/phase-8-goal.md)に沿って、どの版を検査し、どの版が動いたかを確認する。下記は別環境での導入計画。外部へのイメージ送信、公開レジストリ、実際のクラスタへの適用をこの手順だけで許可しない。

|役割|今の実習で確認すること|導入先と追加の運用|
|---|---|---|
|継続的インテグレーション|Gitの版と共通検査の成否を結び付ける|GitHub Actionsは読み取り専用。GitLab CI/CD、Jenkins、Concourseへ移すときは同じ検査コマンド、終了コード、実行者と成果物を比較する|
|イメージ管理|検査対象と配備対象の一致、直前の正常版の保持|Harborでプロジェクト権限、保持期限、バックアップ、証明書を管理する|
|配備と復元|稼働イメージのID、倉庫照会、旧版への復元結果を確認する|Argo CDでGitの期待状態とクラスタの差を検出する。誤った期待状態が再反映されないよう同期方針を決める|

## Harborの導入手順案

1. [前提条件](https://goharbor.io/docs/main/install-config/installation-prereqs/)で容量とポートを確認する。単体構成のメモリ目安は最小4 GB、推奨8 GB。これはHelm構成の保証値ではない。Docker Desktopは全体約7.4 GiBで通常環境と共有しているため、専用の検証先を用意し、先に資源上限を決める。
2. [Harborのリリース](https://github.com/goharbor/harbor/releases)と[公式Helmチャート](https://github.com/goharbor/harbor-helm)の対応を確認する。アプリ版とチャート版を個別に固定し、検証用の名前空間、内部DNS、TLS、永続領域、管理者の初期資格情報を準備する。秘密値をGitや引数に含めない。Helmでテンプレートを生成し、公開経路、要求権限、ストレージをレビューしてから隔離環境に適用する。
3. [非公開プロジェクト](https://goharbor.io/docs/main/working-with-projects/create-projects/)を作り、CIには書込み、配備先には読取りだけを許す別のアカウントを用意する。匿名取得を拒否できること、無断で旧版を上書きできないことを試す。復元用の正常版は削除対象から除く。
4. 送信が許可された検証用イメージで、ビルド元、検査したイメージ、レジストリのダイジェスト、取得後の実体を照合する。CPU別のマニフェストと複数CPUをまとめたインデックスのダイジェストを混同しない。

## Argo CDの導入手順案

1. [公式の開始手順](https://argo-cd.readthedocs.io/en/latest/getting_started/)と[版別配布物](https://github.com/argoproj/argo-cd/releases)から対象クラスタと互換な版を選ぶ。固定版のマニフェストに含まれるCRDと権限を確認し、検証専用クラスタに管理用の名前空間を用意する。実習用サービスと管理用サービスの公開先を分ける。
2. AppProjectで参照元リポジトリと配備可能な名前空間を限定する。読取り専用Git接続を用意し、Applicationの対象をAPIと画面のみに絞る。Phase 7の一括設定はDBと認証も含むためそのまま同期しない。自動削除は許可せず、まず手動同期で差分を確認する。
3. Gitに検査済みのダイジェストを記録する。同期後に稼働版、倉庫の再認証、商品照会を検査する。Readyや同期完了と、倉庫の業務再開の記録は別に残す。
4. 障害時には[自動同期の設定](https://argo-cd.readthedocs.io/en/latest/user-guide/auto_sync/)を確認する。直前の正常版を指す変更をGitに記録し、同期後も失敗版が再適用されないことを確認する。連続同期するコントローラーと手動の配備処理で同じDeploymentを同時に変更しない。

## 採用前の確認

[Harbor](https://github.com/goharbor/harbor)と[Argo CD](https://github.com/argoproj/argo-cd)の本体はApache-2.0。提供されるイメージの同梱物は個別に確認する。運用にはストレージ、更新、監視と保守の負担がある。実機導入前に公式の保守対象版、セキュリティ修正、Kubernetesとの互換性、利用条件と費用を再確認する。
