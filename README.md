# PuckPhone

XREAL AURA（Android XR グラス）のコンピュートパックを、擬似的に「スマホ」として使うアプリ。
パックに ArUco マーカーを印刷したフィルムラベル（エーワン 31023、キレイにはがせるツヤ消しフィルム）を貼り、
グラスのカメラでパックを追跡して、その面にスマホの画面を重ねる。操作はパックのトラックパッドで行う。

> 現在は **検証用（spike）** の段階。下の「検証すること」を AURA 実機で確かめてから本実装に進む。

## 構想

- **ホーム画面**：AURA にインストールされたアプリの一覧を、スマホのホーム画面としてパックの上に出す
- **ふつうのアプリ**：ホーム画面から起動すると、ふつうに空間（Home Space）に開く
- **PuckPhone 対応アプリ**：決まったサービス（`jp.smdlab.puckphone.PHONE_APP`）を持つアプリは、
  画面（Activity）を開かずに、パックの上でスマホアプリとして動く
- **トラックパッド**：パックのトラックパッド（`IQS9150`、約 58×131mm、絶対座標のマルチタッチ）を
  pointer capture で受け取り、パック上の画面に 1:1 で対応させる

### 分かっている制約（2026-12-19、AURA 実機で確認）

全空間を使うアプリ（Full Space）から別のアプリを起動すると、そのアプリは Home Space に開き、
起動元は非表示（`visible=false`）になる。パックに画面を貼り付けて追いかけるには Full Space が必要なので、
ふつうのアプリを開いている間はパックの画面が消える。対応アプリはサービスとして描くので、この制約を受けない。

## 構成

| モジュール | パッケージ | 中身 |
|---|---|---|
| `host` | `jp.smdlab.puckphone.host` | ホストアプリ。Jetpack XR SceneCore 1.0.1 で Full Space に入り、パックの比率のパネルを出す |
| `demoapp` | `jp.smdlab.puckphone.demo` | 対応アプリの最小例（カウンター）。`SurfaceControlViewHost` でホストのパネルに UI を描く |

### 対応アプリとの通信（spike 版）

ホストは対応アプリのサービスに `Messenger` で接続し、次のメッセージをやりとりする（`PuckPhoneProtocol.kt`）。

| メッセージ | 向き | 中身 |
|---|---|---|
| `MSG_ATTACH` | ホスト → アプリ | `SurfaceView` のホストトークン、ディスプレイ ID、幅・高さ（px） |
| `MSG_SURFACE_PACKAGE` | アプリ → ホスト | `SurfacePackage`（ホストは `setChildSurfacePackage` で表示） |
| `MSG_TOUCH` | ホスト → アプリ | トラックパッドのタッチを画面の px に直した `MotionEvent` |
| `MSG_DETACH` | ホスト → アプリ | 画面がなくなった |

## 検証すること（host の画面のボタン）

1. **トラックパッド**：「Capture (phone)」／「Capture (main)」で pointer capture。指が黄色い丸で出て、座標がログに出るか
2. **パネルの移動**：パネルが毎フレーム左右に揺れるか（「Sway」で止める）
3. **対応アプリの埋め込み**：青いカウンター画面がパネルに出て、トラックパッドで「+1」が押せるか
4. **`ActivityPanelEntity`**：「Embed clock」で、時計アプリを自分の Full Space のパネル内に開けるか。
   開ければ、上の制約を回避できる可能性がある（比較用に「Launch clock」はふつうの起動）

## ビルド

Android Studio は不要。Unity 6000.6.11f1 に同梱の JDK 17・Android SDK（platform 36）・Gradle 9.3.1 を使う
（そのため Android Gradle Plugin は Unity と同じ 9.1.1）。`local.properties` の `sdk.dir` に Unity の SDK を書く（Git 管理外）。

```bash
U="/c/Program Files/Unity/Hub/Editor/6000.6.11f1/Editor/Data/PlaybackEngines/AndroidPlayer"
export JAVA_HOME="$U/OpenJDK"
"$JAVA_HOME/bin/java" -cp "$U/Tools/gradle/lib/gradle-launcher-9.3.1.jar" org.gradle.launcher.GradleMain assembleDebug
```

```powershell
$adb = "C:\Program Files\Unity\Hub\Editor\6000.6.11f1\Editor\Data\PlaybackEngines\AndroidPlayer\SDK\platform-tools\adb.exe"
& $adb install -r demoapp\build\outputs\apk\debug\demoapp-debug.apk
& $adb install -r host\build\outputs\apk\debug\host-debug.apk
& $adb shell am start -n jp.smdlab.puckphone.host/.MainActivity
& $adb logcat -s PuckPhone PuckPhoneDemo
```

## 関連

- [AuraSandbox](https://github.com/IWATSUKI-Masami/AuraSandbox)：AURA 向け Unity 検証プロジェクト。
  TekkyuAR の ArUco 追跡（マーカーシートの生成、レンズの測定、カメラの取り付け位置の校正）を、パックの追跡に流用する予定
