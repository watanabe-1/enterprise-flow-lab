# ADR 0006　商品照会の検証方法

Phase 0で採用。対象は架空商品5件の参照。表示を変更しても在庫・会計の更新は発生しない。誤って障害を空在庫と解釈しないよう、取得失敗と0件を区別する。

- PrettierとJavaプラグインをBunで固定し、Java・TS・CSS・JSを同じコマンドで整える。Bunの開発依存が増えるが、Java専用のSpotlessやgoogle-java-formatとWeb専用のOxfmtを別々に設定する手間を抑える。型検査と既存のActions検査を併用。独自の禁止規則が必要になるまでCheckstyle、PMD、SpotBugs、Oxlint、ESLint、Biomeの追加は見送る。
- SQLはFlywayとPostgreSQLで、POMはMavenで、Composeはconfigとビルドで解釈を確認する。既適用のSQLは書き換えない。SQLFluff、Hadolint、ShellCheck・shfmtは対象が増えた段階で再検討。Markdownは相対リンクを先に検査し、表記統一が必要になった時にmarkdownlintを比較する。
- Bun TestとReactの静的レンダリングで0件とエラーの表示を分ける。Reactのサーバー側取得処理にブラウザの通信モックは届かないため、単体で応答を差し替え、PlaywrightのChromiumで正常時の実通信と再読み込みを確認する。Vitest・Mockitoを追加しない。Composeの実DBと実HTTPを再利用し、Testcontainers・MockMvcによる二重構成を避ける。JaCoCoとBunのカバレッジは未検証箇所の発見に使う。
- 依存更新のたびにCLIとブラウザの対応を確認する。追加ツールは開発・テスト専用とし配布しない。[Prettier](https://prettier.io/docs/cli)はMIT、[Javaプラグイン](https://github.com/jhipster/prettier-java)・[Playwright](https://playwright.dev/docs/docker)はApache-2.0、[JaCoCo](https://www.jacoco.org/jacoco/trunk/doc/maven.html)はEPL-2.0。
