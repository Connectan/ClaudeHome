# Lumen（Claude Home 省電力版）

**省電力を最優先**にした Android ランチャーです（パッケージ `com.connectan.claudehome`）。

## 方針
- Google Play Services / Firebase / 広告 / 解析 SDK なし。INTERNET 権限なし
- 定期タイマー・WakeLock なし（常駐は スカイライト のイベント駆動サービス2つだけ）。待機中のホームは再描画ゼロ
- アニメーションは操作したときだけ。システムのアニメーション設定が 0 なら即切り替え
- アイコンは一度だけ生成してキャッシュ。ライブ壁紙は使わず、システム壁紙をそのまま表示
- 有機EL 向けの純黒テーマ、背景ブラーのオン/オフ
- release ビルドは R8 ＋ Baseline Profile

詳しいルールは [CLAUDE.md](CLAUDE.md) にあります。

## 言語
英語・日本語・簡体字中国語・繁体字中国語・韓国語・スペイン語・フランス語・ドイツ語・ブラジルポルトガル語・ロシア語に対応させています（文字列は `res/values-*/strings.xml`。Nothing 版のアプリ名などは `src/nothing/res/values-*/names.xml`）。設定 → 「言語」で、端末の言語とは別にアプリの言語を選べます（Android 13 以降は端末の「アプリの言語」設定とも連動）。文字列を足すときは全言語に同じキーを入れてください。

## 横向き・半分の画面

高さの低い画面（横向き、分割表示の半分）では、ホームの1ページを上下半分ずつに分け、幅が足りれば2つ並べる（`ui/Panes.kt`）。サイドカードも半分の1枚で、分割しない。保存するレイアウトは縦向きのまま。

## スカイライト
音楽・動画の再生中、Google マップの案内中、ライトやテザリング（Nothing 版は Glyph Toy も）の使用中に、カメラの位置に表示します（画面が消えている間と AOD では出しません）。
- 閉じている間はいちばん優先の1件だけを表示し、ほかは「+N」で数を示します
- タップすると、使用中のものが一覧で開きます。音楽だけのときは、アプリの再生ウィジェットに広がります
- マスコットは一覧の中にも居られ、タップで呼んだり戻したりできます
- 端から内側へスワイプで隠し、同じ場所の横スワイプで戻します
- マップの案内中は、曲がる方向と距離、残りの道のりを表示します

位置・幅・太さは設定で調整できます。ユーザー補助（重ね表示）と通知へのアクセスの許可が必要です。画面内容は読みません。読む通知はマップの案内だけです。

## アイコン
テーマ色（単色）がオンのとき、単色アイコンを持たないアプリも自動で色を揃えます（`icons/MonoArt.kt`）。

## PayPay とユーザー補助（任意）
PayPay はユーザー補助がオンだと使えません。次の権限を adb で付けると、PayPay を開くときに**すべてのユーザー補助**をオフにし、ホームに戻ると元に戻します（`island/AppGuard.kt`）。付けなければ何もしません。

```bash
adb shell pm grant com.connectan.claudehome android.permission.WRITE_SECURE_SETTINGS
```

Nothing 版は ID の末尾に `.nothing` を付けてください。この権限は端末の保護された設定を書き換えられるものです。PayPay から別のアプリに直接移った場合は、ホームに戻るまでオフのままです。

## マスコットと壁紙

- このランチャーにはClawdを同封しており、Clawdは設定のスカイライトでオンにする（初期値オフ）ことができます。
- 同梱の壁紙は `assets/wallpapers/`（`ui/Wallpapers.kt`）

## 構成
```
app/src/main/java/io/github/connectan/lumen/
  data/    アプリ一覧・配置・設定
  icons/   アイコンの形・描画・キャッシュ
  search/  アプリ検索
  ui/      ホーム・ドロワー・フォルダ・メニュー・設定画面
  system/  触覚フィードバックなど
```

## ビルド
```
gradlew assembleRelease
```

## 版は2つ

| 版 | ID | バージョン | 違い |
|---|---|---|---|
| Claude Home | `com.connectan.claudehome` | 3.4 | 標準版 |
| Claude Home Feat.Nothing | `com.connectan.claudehome.nothing` | 1.4 | Glyph風アイコン、コラボ壁紙、起動中の Glyph Toy をスカイライトに表示 |

ビルド: `./gradlew assembleLocalStandardRelease assembleLocalNothingRelease`

Nothing版の Glyph Toy 表示には、adb で次の付与が必要となる場合があります。

```bash
adb shell pm grant com.connectan.claudehome.nothing android.permission.DUMP
adb shell pm grant com.connectan.claudehome.nothing android.permission.PACKAGE_USAGE_STATS
adb shell appops set com.connectan.claudehome.nothing GET_USAGE_STATS allow
```
