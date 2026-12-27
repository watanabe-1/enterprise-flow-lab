# セキュリティ方針

## Phase 17 で追加した検証時の判定

[比較元](https://github.com/watanabe-1/enterprise-flow-lab/actions/runs/52063360838)のHIGHはDB 3、API 21、画面11、認証1、ブローカー0。サービス別に上回れば警告し、修正版と影響を確認する。同数での入れ替わりは一覧で確認する。CRITICALは画面の既知の1件だけをパッケージ・版・識別子・修正版未提示まで[完全一致で区別](scripts/operations.mjs)する。これも配布保留の対象。増加、別の重大検出、既知の重大検出への修正版提示は全イメージの集計後に検証を止める。外部公開を避け、月次更新時またはイメージ変更時の早い方でベースイメージを再評価する。検査合格だけでは配布を許可しない。

対象はmainの学習用コード。架空データとループバック接続を前提とする。[認証用Keycloak](docs/adr/0009-catalog-security.md)、商品・発注申請API、開発用DBユーザー、root実行のコンテナを外部へ公開しない。.env.login、.env.verify、.env.purchase-login、.env.purchase-verify は認証情報を含むため共有しない。Composeの展開設定も表示せず、構文確認は config --quiet を使う。

## 報告

GitHubの[非公開の脆弱性報告窓口](https://github.com/watanabe-1/enterprise-flow-lab/security/advisories/new)で、対象コミット、影響、架空データでの最小再現、緩和策を伝える。実データや認証情報は含めない。公開Issue・PRには脆弱性の詳細を書かない。

## 開発者の確認

- .envは各環境で生成し、Git・ログ・画像・教材に含めない。漏えい時は利用停止・失効とローテーションを先に行い、影響範囲とログを確認する。履歴変更は所有者と調整する。
- GitHub Actionsはcontentsの読み取りのみ。外部ActionはコミットSHA固定、checkoutの資格情報保持は無効。外部PRに秘密を渡さない。GitHubのSecret Scanning・Push Protectionと、Gitleaksによるインデックス検査を併用する。ローカルではgit add後にfastを行う。未ステージの内容・過去履歴はこのローカル検査の対象外。
- Gitleaksは実行時に組み立てた架空文字列で検出終了コードを先に検証し、実スキャンは伏字で行う。検査不能と検出を区別し、どちらでもCIを停止する。誤検知の抑制は対象と理由を限定してレビューする。
- Bunの高以上の勧告はCIで止める。依存更新は[定期確認](docs/development/tool-versions.md)と手動レビューを組み合わせる。Mavenの更新通知は脆弱性監査を代替しない。GitHubのアラートと上流の告知をレビューする。Dependabotのセキュリティ更新PRは通常の版更新とは別設定。
- Trivyは稼働中のdb、backend、frontend、keycloak、検証専用brokerのイメージを一時ファイルに保存し、OSパッケージのHIGH・CRITICALを報告する。DockerソケットやDBボリュームをスキャナーに渡さない。起動後にマウントしたライブラリや開発ツール用イメージは対象外。スキャン失敗はCI失敗。検出件数は別途レビューする。
- 重大な検出は優先してバージョン、到達可能性、修正版を確認する。到達可能な重大問題や判断不能な問題は配布を保留する。HIGHは更新候補と影響を記録し、未修正なら緩和策と次回確認時期を残す。修正後は同じ検査と回帰試験を再実行する。コード・教材のMITと外部依存のライセンスを分け、配布前に推移依存・同梱物と通知条件を再確認する。
