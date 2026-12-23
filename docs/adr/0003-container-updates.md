# ADR 0003　Dockerイメージの定期更新

2026-12-24　採用。[GitHub上の更新PR](https://github.com/watanabe-1/enterprise-flow-lab/pull/4)で検出と互換性検査を確認。

## 背景と判断

当初はNode.jsとMavenのイメージ参照がComposeとDev Containerで重複していた。[ADR 0004](0004-bun.md)でNode.jsとBunを共通のビルドステージに移し、Mavenは引き続き両方で指定する。一方だけを更新すると、開発環境とCIで異なるツールを使うことになる。

[Dependabot設定](../../.github/dependabot.yml)で docker-compose と docker を同じ[複数エコシステムのグループ](https://docs.github.com/en/code-security/dependabot/working-with-dependabot/configuring-multi-ecosystem-updates)に入れる。週次の更新候補をまとめ、GitHub ActionsはPRの検証を担当する。更新専用のcronや追加の認証情報は用意しない。自動マージは設定しない。

## 代案と影響

- 個別PRにすると失敗原因を分離しやすい一方、同じイメージを2ファイルで同時に変更しにくい。グループ化によりPostgreSQLの更新も同居し得る。複数更新で失敗した場合はイメージごとに切り分ける。
- Renovateも候補。aquaなどへの対象拡大時に再検討する。同じファイルに複数の更新ツールを使わない。
- [ADR 0002](0002-tool-version-management.md)のホストCLI管理はaquaを採用。Docker DesktopやホストのJava・Node.jsを更新する仕組みは含めない。

[運用手順](../development/tool-versions.md#dockerイメージの定期更新)に従って初回PRと更新後の動作を確認する。
