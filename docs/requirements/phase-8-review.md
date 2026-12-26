# Phase 8 移行レビュー

**Phase 9への移行は保留。** [目標](phase-8-goal.md)のうち、候補の作成と検査をローカルで確認した。本人は[専用kindでの判定と自動復元](../adr/0021-delivery.md)を選択した。以下の試験条件はAIが設定した。

## 2026年12月26日の実測

[Phase 7の実績](phase-7-review.md)から引き継いだ2イメージと、[2ccc52b](https://github.com/watanabe-1/enterprise-flow-lab/commit/2ccc52baf4460aca51d646b5515fcf4023279815)のアプリソースを使って再構築した候補を照合した。今回はイメージに版情報を付ける実験であり、業務ロジックは同じ。

|条件|証拠|
|---|---|
|旧版の識別|linux/amd64の保存ファイルを展開し、APIの設定ID先頭12桁は `7e53a4fd1e48`、画面は `53f3fedb6a34`。Trivyの報告と一致|
|候補の識別|[検査コマンド](../../experiments/delivery/README.md)でAPIのマニフェスト `5453f4461ee9`、設定ID `a7526f1ba57b`。画面は `a07c0d6b5282`、`5b543b78ee3a`。2回のビルドで設定IDとリビジョンが一致。プログラムは完全なIDを比較する|
|異常系|[単体試験](../../experiments/delivery/evidence.test.mjs)4件成功。同数の検出内容の変更を識別。別の実体の検査結果、OS報告の欠落、不正な検出項目、コミットやタグの取り違え、稼働IDの相違を拒否|
|旧版との差|[4イメージの比較](../../experiments/delivery/compare.mjs)でAPI・画面ともOS検出の追加0件、解消0件。移行ファイルのGitツリーは双方とも `0680e2ea1aba` で始まり完全なIDが一致。実DBの照合は配備時に行う|
|共通検査|ローカルで `node scripts/verify.mjs` を実施。PostgreSQL・認証・API・HTMLの5商品、Chromium、会計・物流、月締め、出荷速報、補充判断を確認。検証用Composeはボリュームを保持して終了|
|配備と復元|実クラスタでの配備前拒否、候補反映、配備後の障害と旧版への復元、再認証後の5商品・権限・26表の照合は未検証。実測後に判定する|

## リスクと再確認

Trivy 0.77.0で旧版・候補ともAPIはHIGHとCRITICALの合計21件、画面は12件。件数だけでは同じ検出内容とは判断できない。共通検査の5イメージではHIGH 36件、CRITICAL 1件。外部配布を保留し、[セキュリティ方針](../../SECURITY.md)に従い次回月次更新時とイメージ変更時に修正版と利用経路を確認する。検査不能時は更新を止め、旧版を保持して対象のコミットと実体を再確認する。[HarborとArgo CD](../operations/delivery-tools.md)の実機検証は未実施。

## 次の本人課題（未回答）

DB変更を伴う場合に何が戻せないか。[予測欄](../curriculum/delivery.md)に自分の判断と根拠を記録する。前段の問いも未回答。
