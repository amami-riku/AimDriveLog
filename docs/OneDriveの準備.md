# OneDrive 接続の準備(最初の1回だけ)

アプリから OneDrive に保存するには、Microsoft の管理画面にアプリを登録し、発行された ID をアプリに入れます。画面の表記は変わることがあります。

## 1. Azure アカウントを用意する

[Microsoft Entra 管理センター](https://entra.microsoft.com) にサインインします。まだ Azure アカウントがなければ [Azure の無料アカウント](https://azure.microsoft.com/pricing/purchase-options/azure-account) を作ります(カード登録を求められることがあります)。

## 2. アプリを登録する

1. 「Entra ID」→「アプリの登録」→「新規登録」を開きます。
2. 名前に `AimDriveLog` と入れます(OneDrive のフォルダ名に使われます)。
3. サポートされているアカウントの種類は、**個人用アカウントのみ**(Personal accounts only)を選びます。
4. リダイレクト URI は空のまま「登録」を押します。
5. 概要に出る **アプリケーション (クライアント) ID** を控えます。

## 3. 戻り先を登録する

1. 登録したアプリの「認証」→「プラットフォームを追加」→「モバイル アプリケーションとデスクトップ アプリケーション」を選びます。
2. カスタム リダイレクト URI に `jp.aimdrive.log://onedrive-auth` を入れて保存します。

クライアント シークレットは作りません。

## 4. ID をアプリに入れる

`gradle.properties` の `onedriveClientId=` のあとに、控えた ID を書いてビルドします。この ID は秘密の値ではありません。

## 5. スマホで接続する

設定 →「運行終了後に自動でエクスポート」→ 出力先「OneDrive」→「接続」を押し、使う Microsoft アカウントでサインインします。
