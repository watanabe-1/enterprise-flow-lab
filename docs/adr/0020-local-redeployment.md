# ADR 0020 倉庫照会の停止を隔離して測る

**2026年12月26日。Composeで基準測定済み。本人の選択によりkindを採用。**

通常の開発環境を稼働させたまま同じアプリを入れ替え、倉庫の端末から商品を照会できるか調べる。[認証と権限](0009-catalog-security.md)は維持する。物と金銭を動かす操作は計画しない。

## 比較の条件

- Composeでは `efl-quality` に限定し、検証済みの成果物を起動する。ビルド時間が照会失敗の測定に混ざらず、通常起動のテストも維持できる。単一コンテナを停止して入れ替える間の影響は[実測](../requirements/phase-7-review.md)を参照。
- Kubernetes案ではAPIと画面に同じローカルイメージを使用する。各1レプリカに対し更新時に最大1つ増やす。[Deployment](https://kubernetes.io/docs/concepts/workloads/controllers/deployment/)が更新完了しても倉庫権限での再照合は省かない。DBと認証はアプリの更新対象に含めない。PostgreSQLは単一の永続ボリュームを使う。ノード喪失やクラスタ削除からの復旧は保証しない。
- 独立したLinux VMとPodmanを追加すればホストの権限差を試せるが、ゲストOSの保守と追加メモリが必要。現在のDocker DesktopのLinux VMは16論理CPU、約7.4 GiB。検証用Composeとクラスタは同時に動かさない。OpenShift固有の制約は未検証。

## ツールと境界

[公式kind](https://github.com/kubernetes-sigs/kind)はApache 2.0。ローカル実習で有料サービスは不要。[v0.33.0のリリース](https://github.com/kubernetes-sigs/kind/releases/tag/v0.33.0)にあるノードv1.36.4とDocker Desktop付属kubectl v1.36.1を選定した。[バージョン差の制約](https://kubernetes.io/releases/version-skew-policy/)を更新時にも照合する。クラスタ作成には特権コンテナが必要で、作成先は個人PCに限定する。

[ポート転送](https://kind.sigs.k8s.io/docs/user/configuration/#extra-port-mappings)はループバックに限定する。NodePortは専用ノードの中からも到達できるため共有クラスタでは使わない。専用の接続設定、名前空間、認証情報を分離する。Keycloakは[監視用のポート](https://www.keycloak.org/observability/health)をホスト公開しない。コンテナの版は[Compose](../../compose.yaml)と[開発環境](../../.devcontainer/Dockerfile)に合わせて更新時に検査する。

## 再検討の条件

配備先の変更、資源不足、DB移行、セッション維持、無停止要件が発生したら再検討する。リリースの可否と旧版への復元はPhase 8で扱う。
