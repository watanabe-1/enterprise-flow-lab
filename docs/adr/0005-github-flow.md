# ADR 0005　個人開発のGitHub運用

2026-12-24 採用。具体的な手順は[変更手順](../../CONTRIBUTING.md)にまとめる。

- [GitHub Flow](https://docs.github.com/en/get-started/using-github/github-flow)を採用する。常設はmainのみ。並行して複数のリリースを保守する必要が生じたらリリースブランチを再検討する。
- 1つの学習課題を短命なブランチで進め、PR本文に目的・判断理由・手計算・テスト結果を残す。Squashマージ後の履歴を1行で追えるよう、PRタイトルと手書きのコミットに[Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/)のサブセットを使う。
- 初回投入後のmainには[ブランチ保護](https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/managing-protected-branches/about-protected-branches)を適用する。管理者にもPR経由、最新mainに対するverify成功、会話解決、線形履歴を要求する。削除と強制Pushは禁止。1人で自己承認できないため必須承認数は0。共同開発時は1名以上を検討する。
- ブランチ・タイトルはPRのオープン、更新、編集時にCIで検査する。ローカルフックは早期発見用。GitHubへの投稿権限をCIに付与せず、reviewdogは必要に応じてローカルで利用する。外部PRに対しても読み取り権限でテストする。
- コードと自作教材にMITを適用する。第三者のライブラリ、CLI、イメージは各提供元の条件に従う。
