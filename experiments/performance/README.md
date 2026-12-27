# 出荷実績の測定と復元

[目標](../../docs/requirements/phase-9-10-goal.md)と[設計判断](../../docs/adr/0022-shipment-totals.md)に沿い、補充判断の実績欄だけを再現する。[通常画面の実習](../../docs/development/replenishment.md)とは環境を分ける。

## 本人の予測欄

実行前に記録する。索引の効果が小さくなる期間と理由、復元後に合計だけを比べた場合に見逃す異常、別配備にする条件は未回答。

## 手順

DockerのLinuxコンテナ、cgroup v2、Node.js 24を使う。ルートで[共通の結合検査](../../docs/development/quality.md)を先に実行して efl-quality_maven-user にPostgreSQL JDBC 42.7.15を用意する。版更新時は[実行スクリプト](run.mjs)のパスも見直す。測定中は他の負荷を避ける。

```sh
node experiments/performance/run.mjs
```

DBは2 CPU・1 GiB、Javaとk6は各1 CPU・512 MiB、Javaヒープ上限128 MiB。ポート公開なしの専用ネットワーク名前空間でループバックだけを使う。認証省略はこの隔離DBに限る。通常のComposeには接続しない。

1. 規模ごとにPostgreSQL 17.12を新設。実表から集計に必要な列と行IDだけを模した合成データで、伝票制約や残高の再現はしない。IDを100で割った余りを4月1日からの経過日とし、5の倍数が出荷2個。200の倍数がE01、残りがW01で、抽出日は両倉庫が同数になる。日付と操作には相関がある。
2. [業務と共通のSQL](../../backend/src/main/resources/inventory/shipments.sql)で2024年4月1日分を照合。計画を出力し、[Java 21の測定用HTTP](Probe.java)を[k6](load.js)の2仮想ユーザーで計40回呼ぶ。出荷限定の業務日索引を作り再測定。応答の誤りや5秒のタイムアウトは失敗とする。
3. pg_dumpのカスタム形式から同じサーバーの空の別DB restored へ復元。ID順の全列COPYのSHA-256と両倉庫の数量を確認する。不一致なら再開を保留し、元DBとダンプを保持して出力されたDB IDのログを調べる。復元先の上書きはせず、新規環境で再試行する。

終了時にJavaとDBを停止し、DBのコンテナ・匿名ボリュームとダンプを保持する。再実行のたびに保存領域が増える。強制中断時は出力のIDと docker ps を照合し、今回のJava、DBの順に docker stop で停止する。データ削除は自動化しない。外部バックアップ、サーバー喪失、フェイルオーバーは未検証。

[公式のDocker実行手順](https://grafana.com/docs/k6/latest/set-up/install-k6/)と[ライセンス・保守元](https://github.com/grafana/k6)を確認。Grafana k6 OSS 1.6.1（AGPL-3.0）をダイジェスト固定でローカル実行する。クラウドの契約・料金は不要。利用報告を無効にし、イメージは再配布しない。月次に[リリース](https://github.com/grafana/k6/releases)と修正情報を確認する。

[測定結果と判定](../../docs/requirements/phase-9-10-review.md)
