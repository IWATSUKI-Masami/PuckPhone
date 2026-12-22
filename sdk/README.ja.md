# PuckPhone SDK（Kotlin / Android）

[English](README.md) | **日本語**

XREAL AURA のパックの上に画面を出すアプリ（PuckPhone の対応アプリ）を作るためのライブラリです。
ふつうの Android の `View` を返すだけで、PuckPhone（ホスト）がパックの表面と空間に表示し、タッチと傾きを届けます。
XR の知識も、XR 用のライブラリも要りません。

- 必要なもの：JDK 17 以降、Android SDK（platform 36）、minSdk 34、compileSdk 36 以上、Kotlin、AURA に入れた PuckPhone（`host`）
- 最小のサンプル：[`../sample`](../sample)（水準器）。全機能の例：[`../demoapp`](../demoapp)

## 1. ライブラリを入れる

同じ PC で使うなら、このリポジトリで一度だけ発行します。

```bash
./gradlew :sdk:publishToMavenLocal
```

使う側のプロジェクト：

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories { mavenLocal(); google(); mavenCentral() }
}
// app/build.gradle.kts
dependencies { implementation("jp.smdlab.puckphone:sdk:0.2.0") }
```

ファイルで渡すなら、`./gradlew :sdk:assembleRelease` でできる `sdk/build/outputs/aar/sdk-release.aar` を
`app/libs/` に置き、`implementation(files("libs/sdk-release.aar"))` と書きます。

## 2. アプリを書く

```kotlin
class HelloApp : PuckPhoneApp {
    override fun createScreen(context: Context): View =
        Button(context).apply {
            text = "押して"
            setOnClickListener { text = "押された！" }
        }
}

class HelloAppService : PuckPhoneAppService() {
    override val app = HelloApp()   // Context が要るなら by lazy { HelloApp(this) }
}
```

## 3. マニフェストに登録する

```xml
<service
    android:name=".HelloAppService"
    android:exported="true"
    android:label="こんにちは">
    <intent-filter>
        <action android:name="jp.smdlab.puckphone.PHONE_APP" />
    </intent-filter>
</service>
```

`label` がホストに出る名前です。

アプリのアイコンも付けます。押すと裏で PuckPhone が起動し、このアプリだけがパックに出ます。
PuckPhone が入っていなければ、必要だという案内が出ます。

```xml
<activity
    android:name="jp.smdlab.puckphone.sdk.PuckPhoneLauncherActivity"
    android:exported="true"
    android:label="こんにちは">
    <intent-filter>
        <action android:name="android.intent.action.MAIN" />
        <category android:name="android.intent.category.LAUNCHER" />
    </intent-filter>
</activity>
```

APK を AURA に入れて、アイコンを押してください。PuckPhone の帯の「Close」で終わります。アプリの側から `PuckHost.closeApp()` で終えることもできます。
1 つの APK に対応アプリがいくつもあるときは、アプリごとに `activity-alias` を作り、メタデータ `jp.smdlab.puckphone.SERVICE` に
サービスのクラス名を書きます（例：[デモのマニフェスト](../demoapp/src/main/AndroidManifest.xml)）。
PuckPhone 自体のアイコンから開くと、「Next app」で入っているアプリを順に切り替えられます。

## できること

| したいこと | 書き方 |
|---|---|
| パックの画面（幅 540 px の縦長） | `createScreen` で `View` を返す |
| タッチ（パックの画面だけ） | ふつうの `View` のタッチ処理。`onTouchEvent`、`setOnClickListener` など |
| 傾き | 画面の `View`（中に入れた子の `View` でもよい）に `GravityListener` を実装する |
| 空間の大きな画面 | `createSpaceScreen` で `View` を返し、メタデータ `SPACE_SCREEN` に大きさを書く |
| 空間の画面をパックから飛び出させる | `PuckHost.popOut()` |
| 3D モデル（glb、200,000 バイトまで） | `PuckHost.showModel()`、画面上の位置を決めるなら `putModel()` / `moveModel()` |
| 手帳型ケースのフタの画面 | `createCoverScreen` とメタデータ `COVER_SCREEN`。開き角度は `onFold` |
| アプリの中から終える | `PuckHost.closeApp()` |
| 終了時の片付け | `close()` |

`PuckHost` は `onHost` で受け取ります。パックの画面が消えると `null` が渡るので、持ち続けないでください。
`createScreen` の中ではまだ届いていません（画面を出したあとに届きます）。

3D モデルの制限（超えるとホストのログに出るだけで、表示されません）：`showModel` の大きさは 0.01〜3 m。
`putModel` / `moveModel` は同時に 8 個まで、名前は 1〜64 文字、位置は ±8192 px まで。

サービスに書けるメタデータ（名前の前に `jp.smdlab.puckphone.` を付ける）：

| 名前 | 値 | 意味 |
|---|---|---|
| `SPACE_SCREEN` | `1280x720` など | 空間の画面の大きさ（px）。なければ空間の画面は出ない |
| `COVER_SCREEN` | `600x1300` など | フタの画面の大きさ（px）。なければ出ない |
| `POINTER` | `none` / `hover` | 指の位置の輪を出さない／アプリが自分で出す（ホバーのイベントが届く）。なければホストが輪を出す |

## 傾きの向き

`onGravity(x, y, z)` は、パックの画面から見た重力（m/s²）です。x は右、y は**画面の下**、z は画面から手前が正です。
机に平らに置くと `(0, 0, -9.81)`、立てて持つと `(0, 9.81, 0)` になります。
Android の重力センサーとは符号が違うので、そのままゲームの重力として使えます。

## AURA なしで試す

`PuckPhonePreviewActivity` を継承した画面を作り、ランチャーに出すと、ふつうの Android スマホ（Android 14 以上）で動きます。
スマホの傾きがパックの傾きの代わりになります。

```kotlin
class PreviewActivity : PuckPhonePreviewActivity() {
    override val apps = listOf(Entry("こんにちは") { HelloApp() })
}
```

マニフェストではこの画面に `android:screenOrientation="portrait"` を付けてください。横向きにすると傾きの向きがずれます。
画面の大きさ（px）と、3D・空間への表示は再現しません。大きさは AURA で確かめてください。

## 注意

- 透過型のグラスなので、黒や暗い色は透けて見えます。明るい背景を使ってください。
- 画面はサービスから作られ、`Activity` はありません。ダイアログ、権限の確認、ソフトキーボードは使えません。
  権限は、別に用意した `Activity`（プレビュー画面など）で先に取っておきます。
- Jetpack Compose の画面（`ComposeView`）は試していません。`Activity` がないので、そのままでは動かない見込みです。
- アプリを閉じるか、別のアプリに切り替えると、サービスは終わります。残したいデータは自分で保存してください。
- 同じ画面が作り直されることがあります。`createScreen` などは毎回新しい `View` を返し、アプリの状態は `View` ではなく `PuckPhoneApp` に持たせてください。
- SDK は、画面を頼んできた相手が本当に PuckPhone 本体かどうかを、まだ確かめていません。サービスは `exported` なので、AURA に悪意のあるアプリが入っていると、PuckPhone のふりをして、アプリの画面を表示させたり、操作したりできてしまいます。パスワードや個人的なメモなどを扱うアプリは、この確認が入るまで作らないことをお勧めします。

## ライセンス

SDK は [MIT](../LICENSE) なので、有料のアプリにも組み込めます。PuckPhone 本体（`host`）は[商用不可の別のライセンス](../host/NOTICE.md)ですが、
対応アプリの開発・試験・展示に使うのは、営利のアプリでもかまいません。
