# ADR 0002　開発ツールのバージョン管理

**採用（2026-12-24）**　対象は Phase 0 の開発環境。[運用手順](../development/tool-versions.md)と[Bun採用の判断](0004-bun.md)を参照。

## 背景

Compose と Dev Container は Node.js 24.24.0 を指定する。一方、初期化・疎通確認スクリプトはホストと GitHub Actions ランナーの node を使う。導入前に確認した Windows の Node.js は 26.14.0、aqua は 2.66.6。現状でも疎通は成功したが、どのバージョンで検証したかが環境に依存する。Java と Maven はすでにコンテナで完結する。

参考にした rpc4next の [aqua 設定](https://github.com/watanabe-1/rpc4next/blob/070cea3149305d6eec638c3474e6881bf5eeac64/aqua/aqua.yaml)と[テスト設定](https://github.com/watanabe-1/rpc4next/blob/070cea3149305d6eec638c3474e6881bf5eeac64/.github/workflows/node-test.yml)は、開発用の固定版と互換性試験用の複数バージョンを分けている。本アプリの当面の目標は、開発とCIで同じ1系列を再現すること。

## 採用方針

- ホストとCIのNode.js・Bunをリポジトリ単位でaquaに宣言する。個人のグローバル設定は変更しない。追加CLIは実際に検査や開発で使う時点で登録する。
- アプリの実行環境は共有DockerfileとComposeを基準とし、aquaとの重複指定はCIで照合する。
- Java・Maven・PostgreSQLは引き続きコンテナ管理。Javaの言語レベルはPOMに残す。アプリ依存の更新はBunとMavenに任せる。
- 複数ランタイムの試験、Bun移行、Renovateの自動更新・自動マージは別の判断とする。

## 代案と見直し条件

|案|利点|費用・採用条件|
|---|---|---|
|aquaとComposeを併用|既存のaquaを活用でき、今のnodeコマンドを保てる|aqua自体の導入、OS別チェックサム、版の照合が増える|
|Composeに集約|ホストのNode.jsとaquaを省ける|初期化は.env作成前に実行し、疎通スクリプトは接続先のlocalhostを見直す。ホストCLIを増やさない場合の有力案|
|[mise](https://mise.jdx.dev/getting-started.html)に集約|ホストで複数言語のランタイムをまとめて切り替えられる|導入手順と検証対象が増える。ホスト上で複数JDKを使い分ける段階で再比較|

aquaで対象OSの配布物を検証できない場合や、管理対象が少なく保守負担が上回る場合はCompose集約を再検討する。採用後は仕組みや責任範囲を変える場合に新しいADRを作る。通常のパッチ更新は設定差分と検証記録で追う。
