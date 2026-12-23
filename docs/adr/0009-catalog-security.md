# ADR 0009 商品マスタの認証と権限分離

[業務要件](../requirements/product.md)で更新責任を管理者に集約した。本人が決めた操作範囲を、画面と商品APIの両方に反映する。未認証の業務APIは401、認証済みで権限が足りない場合は403。APIは権限のない処理をDB操作前に拒否する。

|担当|ログイン名|一覧・詳細・廃止品照会|登録・名称変更・廃止|
|---|---|---|---|
|購買|purchasing|可|不可|
|倉庫|warehouse|可|不可|
|販売|sales|可|不可|
|経理|accounting|可|不可|
|管理者|admin|可|可|

## 選択と理由

[Keycloak](https://github.com/keycloak/keycloak)で利用者の本人確認とロール付与、[Spring Security](https://github.com/spring-projects/spring-security)でAPIの操作判定を行う。両者はApache 2.0で、ローカル実習で有料サービスを使わない。BootのBOMと[公式コンテナ](https://www.keycloak.org/getting-started/getting-started-docker)を使い、バージョン更新時は起動・5ロールの操作・ログインを再検査する。独自のパスワード保存や画面だけの認可は採用しない。

1. ブラウザはNext.jsからKeycloakへ遷移する。認可コードと[PKCE](https://www.rfc-editor.org/rfc/rfc9700.html)を使い、コールバックでstateを照合する。認証情報をフォームごと商品APIに渡さない。
2. Next.jsはコードを交換し、ローカル限定のHttpOnly・SameSite=LaxのCookieに短命のアクセストークンを保存する。再ログイン時は資格情報を再入力する。ログアウトはアプリのCookieを消す。発行済みトークン自体の即時失効や全サービスのログアウトは行わない。
3. 商品APIはCookieを受理せずBearerのみを使う。[発行元、署名、有効期限、宛先](https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html)を検査し、catalog_rolesを操作に対応させる。公開する /health はプロセスの応答のみを示す。DB・商品照合は認証付きで別に行う。
4. 自動テストでは画面の実ログインに加え、ロールごとに分けたサービスアカウントでAPIを直接呼ぶ。認可の境界は[実HTTPテスト](../../backend/src/test/java/lab/flow/catalog/ProductWriteTest.java)で検証する。

## 制約と再検討

[Realmのインポート](https://www.keycloak.org/server/importExport)でローカルの架空利用者を作る。DBのパスワードを流用せずログイン用と検証用を独立生成する。検証用管理者も更新できるので環境ファイル、ターミナル、コンテナへのアクセスを管理する。start-dev、HTTP、固定ロール、非永続の認証環境は個人PCのループバック限定。外部公開前にTLS、Secure Cookie、秘密管理、失効、監査主体の永続性、検証用クライアントの除外を再設計する。認証障害時は書き込みを止め、設定を復元して再起動する。認可を外した状態での運用は行わない。

本人の問いは「ログインに成功した倉庫担当者が新規商品を登録できないとき、認証と認可のどちらを調べるか」。
