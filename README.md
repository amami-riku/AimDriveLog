# AimDriveLog

Aim Drive Manager の新バージョン。車の運行記録(GPSの走行ルート付き)・整備記録・給油記録をスマホで管理する Android アプリです。

## できること

- **運行の記録**: Powerボタンで運行開始・終了を記録。日時・現在地の緯度経度・住所・天気・気温を自動で入れ、名称は同じ住所で前回使ったものを初期値にします。ODOは1桁ずつドラムで変更(繰り上がり・繰り下がりあり)。
- **走行ルート**: 運行中は位置情報を記録します。充電中は1秒ごと(高精度)、バッテリー駆動中は5秒ごと(バランス)で、充電状態が変わるとその場で切り替えます。終了ODOの初期値は「開始ODO+走った直線距離の合計」です。
- **運行履歴**: カレンダー(運行した日は黄色い枠)→ その日の一覧 → 編集・削除・KML共有・走行レポート。
- **整備記録・給油記録**: 洗車・オイル交換・タイヤ交換・バッテリー交換・その他の整備、給油(金額は自動計算)。整備記録メニューの「履歴一覧」で、整備と給油の記録を新しい順にまとめて表示(年と項目で絞り込み、タップで編集)。
- **給油・交換の目安**: メイン画面の ODO の上に、ガソリン・オイル・タイヤ・バッテリーのアイコンを表示。前回の記録からの走行距離か期間(ガソリンは距離だけ)が目安に達すると、黒からオレンジ色に変わります。タップすると内訳を表示。目安は設定で変更でき、「標準値を入れる」で標準の値に戻せます。
- **車両**: 最大5台。車両画像(JPG/PNG透過)、Android Auto との紐づけ。車両を消すと関連する記録も消えます。
- **背景**: 時間帯・天気・都道府県・道路・車を重ねた動く背景。テイスト(リアル/ポップ/モダン/ファンシー/なし)は左右スワイプか設定で切り替え。道路の向き・表示・位置・傾きも設定できます。起動時とテイストの切り替え時は、現在地・天気と画像がそろってからフェードインで表示します。
- **データのエクスポート**: 運行・整備・給油記録を CSV(UTF-8 BOM付き)または Excel(xlsx)、走行ルートを KML(21件以上は ZIP)で書き出し、共有シート(Quick Share・Gmail・ドライブ・LINE など)で送れます。「未エクスポートの記録だけ」をオンにすると、前回までに書き出していない記録だけを書き出せます(送り損ねたら「前回分を戻す」でやり直し)。
- **運行終了後の自動エクスポート**: 設定でオンにすると、運行終了記録の保存後に運行記録の CSV と走行レポートを、選んだフォルダ(Google ドライブも可)へ自動で書き出します。オフライン中は未送信として残し、ネットにつながったら自動で再送します。
- **走行レポート**: 運行1件を、地理院タイルの地図に経路を描いた1枚のJPG(1080×1440)にして共有。地図が取れないときは「地図なしで作る」もできます。

仕様は `docs/機能詳細/` (データのエクスポート)と、Google ドライブの「F_機能詳細」フォルダの仕様書にあります。

## スマホへのインストール

### 1. APK を手に入れる

いずれかの方法で `AimDriveLog.apk` をスマホに入れます。

- **GitHub のリリースから(おすすめ)**: `main` にマージされるたびに、[リリース「latest」](../../releases/tag/latest) に最新の APK が置かれます。スマホのブラウザで GitHub にログインしてこのページを開き、`AimDriveLog.apk` をタップしてダウンロードします。
- **Actions の成果物から**: どのブランチでも push のたびに [Actions](../../actions) の「APKをビルド」が走り、実行結果のページの「Artifacts」に `AimDriveLog-apk`(zip)が付きます。PC でダウンロードして展開し、中の APK をスマホに送ります(Quick Share や Google ドライブなど)。
- **Google ドライブから**: Claude が作った APK は「AimDriveLog/apk」フォルダに置いています。スマホのドライブアプリでタップすればインストール画面に進めます。

### 2. インストールする

1. ダウンロードした APK をタップします。
2. 「この提供元のアプリを許可」を求められたら、ブラウザ(またはドライブ・ファイルアプリ)に許可を出します。
   (設定 → アプリ → 特別なアプリアクセス → 不明なアプリのインストール)
3. 「インストール」を押します。Play プロテクトの確認が出たら「詳細」→「インストールする」を選びます。
4. 初回起動で「位置情報」と「通知」の許可を求めます。運行中の記録には位置情報が必須です。「アプリの使用中のみ」で動きます(運行中は通知を出して記録を続けます)。

### 3. 更新する

新しい APK を同じ手順でインストールすると、記録を残したまま上書きされます。APK はリポジトリ内の固定の鍵(`app/signing/sideload.jks`)で署名しているので、どこでビルドしても上書きできます。

> 注意: 固定の鍵はこのプライベートリポジトリの中だけで使う前提です。Google Play で配布する場合は、別の鍵を作って GitHub の Secrets に置いてください。

## APK の作り方

### GitHub Actions(自動)

`.github/workflows/build-apk.yml` が push・PR のたびに次を行います。

1. JDK 17 と Gradle を用意
2. `./gradlew testDebugUnitTest assembleRelease`(単体テスト+APK作成)
3. APK を成果物 `AimDriveLog-apk` として保存
4. `main` のときは、リリース `latest` を作り直して `AimDriveLog.apk` を置く

ビルドに失敗したときは、Kotlin のエラーが Actions の注釈(Annotations)に出ます。

### 手元の PC で作る

1. [Android Studio](https://developer.android.com/studio) をインストールし、このリポジトリを開きます(SDK は自動で入ります)。
2. メニューの Build → Build App Bundle(s) / APK(s) → Build APK(s)、またはターミナルで:

   ```sh
   ./gradlew assembleRelease
   ```

3. `app/build/outputs/apk/release/app-release.apk` ができます。USB でつないだスマホに直接入れるなら `./gradlew installRelease` でも構いません。

## 技術メモ

| 項目 | 内容 |
|---|---|
| 言語・UI | Kotlin、Jetpack Compose(Material 3) |
| 背景 | アプリ内の WebView で `assets/web/stage.html` を表示(画面イメージと同じ重ね方・アニメーション・クロスフェード) |
| データ | Room(SQLite)。車両・運行・走行ルート・整備・給油。車両を消すと関連記録も外部キーで削除 |
| 位置情報 | Google Play services の Fused Location。運行中は位置情報タイプの前景サービス |
| 住所 | Android 標準の Geocoder(APIキー不要) |
| 天気・気温 | [Open-Meteo](https://open-meteo.com/)(APIキー不要) |
| 地図 | 国土地理院の地理院タイル(標準・淡色・写真)。取得したタイルはキャッシュに保存 |
| エクスポート | CSV・xlsx・KML・ZIP は自前で書き出し(Apache POI は不使用)。`cacheDir/exports/` に作り FileProvider で共有 |
| Android Auto | `androidx.car.app` の CarConnection で接続を検知。紐づけた車両は Powerボタンだけで運行開始 |
| 対応 | Android 8.0(API 26)以上。縦画面は上下、横画面(折りたたみの展開など)は左右に分割 |

### フォルダ

```
app/src/main/java/jp/aimdrive/log/
  data/        データベース(Entities, Database)と設定(Prefs)
  location/    現在地・住所・天気(Ambient)、運行中の位置記録(DriveTrackingService)
  ui/          画面(MainScreen, DriveScreens, RecordScreens, ExportScreens, StageView)
  export/      CSV/xlsx(Tables)、KML、Exporter(共有)、走行レポート(Report)
app/src/main/assets/web/   背景素材(SVG/WebP)とボタン画像、stage.html
```

素材は Google ドライブの `app_assets/`(アプリ用に縮小済み)から取り込んでいます。リアルの都道府県写真は `assets/web/pref/real/<県コード>_<連番2桁>.webp` を置くだけで増やせます(表示のたびに登録済みの中からランダムに1枚)。写真がない県は白地図を表示します。

### まだのこと

- 運行中に流れる白線の向きを設定で変える(今は奥へ流れる向き固定)
- 道路の向き「正面」「横」(素材はあり)を設定で選べるようにする(今は左向き・右向きのみ)
