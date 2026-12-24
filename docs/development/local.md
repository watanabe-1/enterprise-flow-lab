# 開発・障害切り分け

## Compose

通常の手動確認と[自動検査](quality.md)は別のComposeプロジェクトで行う。自動検査は通常開発のDBを変更しない。

|目的|操作・確認先|
|---|---|
|通常起動と停止|[READMEの起動手順](../../README.md#起動)|
|変更後のビルド、DB更新、ログ|この節の再検証とFlywayの手順|
|開発サーバー|[Dev Containers](#dev-containers)|
|整形・テスト・監査|[共通の操作](quality.md#共通の操作)|
|依存更新と復旧|[ツール管理](tool-versions.md)、[変更判断例](releases.md)|

ルートで初回のみ `node scripts/init.mjs` を実行する。既存.envは上書きしない。Nodeがない場合のPowerShellは次のとおり。

```powershell
docker run --rm --mount "type=bind,source=$($PWD.Path),target=/work" -w /work node:24.24.0-bookworm-slim node scripts/init.mjs
```

`docker compose up -d db` でDBのみ、末尾に backend を指定するとAPIまで起動。全体の操作は[README](../../README.md)。DBポートはホストに公開しない。

```sh
docker compose ps
docker compose logs --tail 100 backend frontend
docker compose exec db psql -U flow -d flow -c "select * from product order by sku"
docker compose exec db psql -U flow -d flow -c "select version, success from flyway_schema_history"
```

- 初回はレジストリ、Maven Central、npmレジストリへの接続が必要。失敗時は最初に停止したサービスのログとポート競合を確認。既存ボリュームのパスワードは.env再生成では変わらない。元の値を復元する。ボリューム削除はデータを失うので行わない。
- ソース変更後の再検証は `docker compose up -d --build --force-recreate --wait --wait-timeout 1200 backend frontend` と `node scripts/smoke.mjs`。開発DBでは有効品の一覧を照合する。初期5件の固定検査は検証専用DBで行う。
- 画面に取得失敗が出たらAPIを直接照会し、続いてDBの件数と履歴を調べる。停止時の練習は `docker compose stop backend`、画面再読込、`docker compose start backend` の順。再起動でverifyが再実行される。
- Flywayはバックエンドの起動で実行する。変更は新しい版のSQLに追加し、空DBと既存DBで履歴を照合する。チェックサム不一致では適用時の原本とGit差分を確認し、履歴の強制修復を避ける。
- ブラウザ起動に失敗したらcompose.yamlのPlaywrightイメージとfrontend/package.jsonの版を確認する。更新は同時に行い、依存固定後に `node scripts/verify.mjs integration` を再実行する。
- 開発時に通常のポートが使用中なら.envにAPI_PORTとWEB_PORTを指定する。Windowsでは疎通スクリプトを `node --env-file=.env scripts/smoke.mjs` で起動し、同じポート指定を読み込ませる。

## ログイン

購買の追加アカウントと既存環境への反映は[発注申請の操作手順](requests.md)に従う。

Phase 0から移行するときは起動前に `node scripts/auth-init.mjs` を実行する。新規の `node scripts/init.mjs` でも同じファイルが作られる。既存の値は上書きしない。Keycloakは127.0.0.1の8180番を使う。画面は必ず http://127.0.0.1:3000 から開く。ポートを変える場合はWEB_PORTとWEB_ORIGIN、AUTH_PORTとAUTH_ORIGINを対で変更する。

ログイン名は[権限表](../adr/0009-catalog-security.md)を参照する。本人がローカルのエディタで .env.login の対応する値を参照する。例として倉庫はwarehouseとLOGIN_WAREHOUSE、管理者はadminとLOGIN_ADMINを組み合わせる。値をログやチャットに貼らない。認証期限は15分。期限切れ時は再ログインする。APIをブラウザから直接開くと401となる。認証付き照合は `node scripts/smoke.mjs` で行う。

## Dev Containers

.envと認証ファイル準備後に通常のComposeをdownし、VS CodeのDev Containersで Reopen in Container を実行。db、keycloak と workspace を使う。ポート3000、8080を転送。ワークスペース内の別ターミナルで実行する。

```sh
cd /workspace/backend
mvn -B -ntp clean verify
mvn spring-boot:run
```

```sh
cd /workspace/frontend
bun install --frozen-lockfile
bun run dev
```

起動後に /workspace で `node scripts/smoke.mjs`。通常のComposeではAPI_URLがbackendを指し、開発コンテナでは同じコンテナのlocalhostに接続する。コンテナはローカル開発用のroot実行。Linuxでは生成物の所有者に注意する。
