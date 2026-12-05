[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](https://opensource.org/licenses/Apache-2.0)
[![GitHub release](https://img.shields.io/github/release/k-tamura/easybuggy4sb.svg)](https://github.com/k-tamura/easybuggy4sb/releases/latest)

EasyBuggy Boot :four_leaf_clover:
=

EasyBuggy Bootは、Spring Bootで開発されたEasyBuggyのクローンです。[EasyBuggy](https://github.com/k-tamura/easybuggy)は、[メモリリーク、デッドロック、JVMクラッシュ、SQLインジェクションなど](https://github.com/k-tamura/easybuggy4sb/wiki)、バグや脆弱性の動作を理解するためにつくられたバグだらけのWebアプリケーションです。

![EasyBuggyBootGo](https://github.com/user-attachments/assets/70ce9fa2-7bc0-45a8-b554-4d75d0ab69b0)

:clock4: クイックスタート (Docker Compose)
-
Keycloak、MySQL、攻撃者のアプリと連携して起動する場合

    $ echo HOST=192.168.1.35 > .env # EasyBuggy Bootを実行するサーバーのIPアドレスを指定してください
    $ echo TZ=Asia/Tokyo >> .env # コンテナーの時刻のずれを無くすために追加してください
    $ docker compose up

以下にアクセス

    https://192.168.1.35

（自己署名証明書を使用しているため、ブラウザーにセキュリティ警告が表示されます。HTTPでアクセスするとHTTPSにリダイレクトされます。）

:clock4: クイックスタート
-
EasyBuggy Boot単独で起動する場合（`docker compose up`より攻撃できる脆弱性が減ります）

    $ docker run --rm -p 443:443 tamura246/easybuggy-boot

または

    $ mvn spring-boot:run

( または[JVMオプション](https://github.com/k-tamura/easybuggy4sb/blob/master/pom.xml#L188-L223)付きで ``` java -jar ROOT.war ``` か任意のサーブレットコンテナに ROOT.war をデプロイ。 )

:warning: **Java 8が必要です。Java 9以降では動作しません。**

以下にアクセス

    https://localhost
  
停止するには:

  <kbd>CTRL</kbd>+<kbd>C</kbd>を押してください
  

:clock4: 詳細は
-
   
[wikiページ](https://github.com/k-tamura/easybuggy4sb/wiki)を参照下さい。

:clock4: Dockerコンテナーの構成
-

Docker Composeで起動すると、以下のコンテナーが起動します。

<img width="1139" height="945" alt="Env_ja" src="https://github.com/user-attachments/assets/a7e8968e-7019-47bf-a43e-6f4335e90fa4" />

## 📕 書籍『脆弱性を攻撃してみよう！』

2026/12/3発売 ― 全654ページ／ PDF版（フルカラー）・紙版（モノクロ）

- 📦 **Amazon（紙版）**：https://www.amazon.co.jp/dp/B0HRXFKMYH
- 🛒 **Booth（PDF版）**：https://ktamura.booth.pm/items/9240982
  - PDF版は購入後も最新版（書籍の誤りを修正した版）をダウンロードできます。

## 解説している脆弱性攻撃手法

<table border="0">
<tr>
<td valign="top">
<b>基礎編</b>
 
- クロスサイトスクリプティング（XSS）
- SQLインジェクション
- コードインジェクション
- OSコマンドインジェクション
- 式言語インジェクション
- クリックジャッキング
- ローカルファイルインクルージョン（LFI）
- サーバーサイドリクエストフォージェリー（SSRF）
- メールヘッダーインジェクション
- XMLエンティティー展開（XEE）
- XML外部エンティティー参照（XXE）
- 機密情報の公開
- ピボッティング
- DoS攻撃
- プロンプトインジェクション
- システムプロンプト漏洩
- 課金枯渇攻撃
</td>
<td valign="top">
<b>認証編</b>
 
- LDAPインジェクション
- セッション固定攻撃
- セッションハイジャック
- クロスサイトリクエストフォージェリー（CSRF）
- 中間者攻撃（MITM）
- ユーザー列挙攻撃
- CAPTCHA突破
- 辞書攻撃
- ブルートフォース攻撃
- ジョーアカウント攻撃
- リバースブルートフォース攻撃
- パスワードリスト攻撃
- オープンリダイレクト
- 認可コードの横取り
- 認可コードインジェクション
- OpenID ConnectにおけるCSRF
- パストラバーサル
- 不適切な直接オブジェクト参照（IDOR）

</td>
</tr>
</table>
