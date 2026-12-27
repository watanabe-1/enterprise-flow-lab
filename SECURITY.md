# セキュリティ方針

## Phase 20.5 の判定

[前回](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52072546075)はOSにHIGH 36件、CRITICAL 1件。[現行基準](scripts/operations.mjs)では重大を全件拒否する。高は[保守記録](docs/requirements/phase-20-maintenance.md)の2件に限り2027年1月4日まで学習用に許容する。版・対象・修正情報の変化、重複、期限切れ、検査不能でCIを停止する。外部配布は保留する。Dependabotのアラートとセキュリティ更新PRを有効化。通知先は各自のGitHub設定に従う。

対象はmainの学習用コード。架空データとループバック接続を前提とする。[認証用Keycloak](docs/adr/0009-catalog-security.md)、商品・発注申請API、開発用DBユーザー、root実行のコンテナを外部へ公開しない。.env.login、.env.verify、.env.purchase-login、.env.purchase-verify は認証情報を含むため共有しない。Composeの展開設定も表示せず、構文確認は config --quiet を使う。

## 報告

GitHubの[非公開の脆弱性報告窓口](https://github.com/watanabe-1/enterprise-flow-lab/security/advisories/new)で、対象コミット、影響、架空データでの最小再現、緩和策を伝える。実データや認証情報は含めない。公開Issue・PRには脆弱性の詳細を書かない。

## 開発者の確認

- .envは各環境で生成し、Git・ログ・画像・教材に含めない。漏えい時は利用停止・失効とローテーションを先に行い、影響範囲とログを確認する。履歴変更は所有者と調整する。
- GitHub Actionsはcontentsの読み取りのみ。外部ActionはコミットSHA固定、checkoutの資格情報保持は無効。外部PRに秘密を渡さない。GitHubのSecret Scanning・Push Protectionと、Gitleaksによるインデックス検査を併用する。送信前にステージ内容、未送信の各コミット、送信先を確認する。秘密を含む疑いがあれば送信しない。CIのfastは送信後にチェックアウトした版を検査する。未送信の変更と過去履歴はこの検査の対象外。
- Gitleaksは実行時に組み立てた架空文字列で検出終了コードを先に検証し、実スキャンは伏字で行う。検査不能と検出を区別し、どちらでもCIを停止する。誤検知の抑制は対象と理由を限定してレビューする。
- Bunの高以上の勧告はCIで止める。依存更新は[定期確認](docs/development/tool-versions.md)と手動レビューを組み合わせる。Mavenの更新通知は脆弱性監査を代替しない。GitHubのアラートと上流の告知をレビューする。Dependabotのセキュリティ更新PRは通常の版更新とは別設定。
- Trivyは結合試験で使った停止済みを含むdb、backend、frontend、keycloak、検証専用brokerのイメージを一時ファイルに保存し、OSパッケージのHIGH・CRITICALを報告する。DockerソケットやDBボリュームをスキャナーに渡さない。別途、API・出荷演習のテスト用を含む解決済み依存JARを検査する。開発ツール用イメージとMavenプラグインは対象外。スキャン失敗はCI失敗。検出件数は別途レビューする。
- 重大な検出は優先してバージョン、到達可能性、修正版を確認する。到達可能な重大問題や判断不能な問題は配布を保留する。HIGHは更新候補と影響を記録し、未修正なら緩和策と次回確認時期を残す。修正後は同じ検査と回帰試験を再実行する。コード・教材のMITと外部依存のライセンスを分け、配布前に推移依存・同梱物と通知条件を再確認する。
