# Lumen（Claude Home 省電力版）

**省電力を最優先**にした Android ランチャーです（パッケージ `io.github.connectan.lumen`）。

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
音楽・動画の再生中と Google マップの案内中だけ、カメラの位置に表示します（画面が消えている間と AOD では出しません）。
- 再生中は波形が動きます
- タップすると、スカイライトがそのままアプリの再生ウィジェットに広がります（ウィジェットのないアプリは操作カード）。ウィジェットかカードをもう一度押すとアプリが開き、外側のタップで閉じます
- 一時停止すると20秒ほどで消えます（アプリを閉じたあとに残る再生情報は表示しません）
- 端から内側へスワイプで隠し、同じ場所の横スワイプで戻します（判定はスカイライトより少し広め）
- マップの案内中は、曲がる方向と距離、残りの道のりを表示します

位置・幅・太さは設定で調整できます。ユーザー補助（重ね表示）と通知へのアクセスの許可が必要です。画面内容は読みません。読む通知はマップの案内だけです。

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

## 版は2つ（Beta3.0 / Feat.Nothing Beta1.0）

| 版 | ID | バージョン | 違い |
|---|---|---|---|
| Claude Home | `io.github.connectan.lumen` | Beta3.0(Open1.0) | 標準版 |
| Claude Home Feat.Nothing | `io.github.connectan.lumen.nothing` | Beta1.0 | Glyph風アイコン、コラボ壁紙、起動中の Glyph Toy をスカイライトに表示 |

ビルド: `./gradlew assembleLocalStandardRelease assembleLocalNothingRelease`

Nothing版の Glyph Toy 表示には、adb で次の付与が必要となる場合があります。

```bash
adb shell pm grant io.github.connectan.lumen.nothing android.permission.DUMP
adb shell pm grant io.github.connectan.lumen.nothing android.permission.PACKAGE_USAGE_STATS
adb shell appops set io.github.connectan.lumen.nothing GET_USAGE_STATS allow
```
