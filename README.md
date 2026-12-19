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
| `demoapp` | `jp.smdlab.puckphone.demo` | 対応アプリのデモ2本（パック迷路・メモ）。`SurfaceControlViewHost` でホストのパネルに UI を描く。対応アプリは `PuckPhoneAppService` を継承し、`createScreen` で画面を返すだけでよい。ふつうのスマホで試せるプレビュー（ランチャーの「PuckPhone Demo」）付き |

### 対応アプリとの通信（spike 版）

ホストは対応アプリのサービスに `Messenger` で接続し、次のメッセージをやりとりする（`PuckPhoneProtocol.kt`）。

| メッセージ | 向き | 中身 |
|---|---|---|
| `MSG_ATTACH` | ホスト → アプリ | `SurfaceView` のホストトークン、ディスプレイ ID、幅・高さ（px）、役割（パック用 / 空間用） |
| `MSG_SURFACE_PACKAGE` | アプリ → ホスト | `SurfacePackage`（ホストは `setChildSurfacePackage` で表示） |
| `MSG_TOUCH` | ホスト → アプリ | トラックパッドのタッチを画面の px に直した `MotionEvent` |
| `MSG_DETACH` | ホスト → アプリ | 画面がなくなった |
| `MSG_GRAVITY` | ホスト → アプリ | パックから見た重力（x 右・y 画面の下・z 画面の手前、m/s²）。今はパック本体のセンサーから送る。将来はマーカー追跡の姿勢から送る |

## 検証すること（host の画面のボタン）

1. **トラックパッド**：「Capture (phone)」／「Capture (main)」で pointer capture。指が黄色い丸で出て、座標がログに出るか
2. **パネルの移動**：パネルが毎フレーム左右に揺れるか（「Sway」で止める）
3. **対応アプリの埋め込み**：迷路の画面がパネルに出て、トラックパッドでなぞると壁が引けるか。「Next app」でメモに切り替わり、キーが打てるか。ログの `tilt:` で、パックに重力センサーがあるか、軸の向きが合っているか
4. **`ActivityPanelEntity`**：「Embed clock」で、時計アプリを自分の Full Space のパネル内に開けるか。
   開ければ、上の制約を回避できる可能性がある（比較用に「Launch clock」はふつうの起動）

### 画面を2枚渡す（パック用と空間用）

対応アプリは、パックに出す画面のほかに、空間に大きく出す画面をもう1枚持てる（メモでは、打った文章を空間に大きく出す）。

- 空間用の画面を持つアプリは、サービスの meta-data `jp.smdlab.puckphone.SPACE_SCREEN` に大きさを書く（例：`1280x720`）。
- ホストはそれを読み、空間のパネル（1600 px = 1 m）をその大きさにして表示する。持たないアプリでは隠す。
- `MSG_ATTACH`・`MSG_SURFACE_PACKAGE`・`MSG_DETACH` には役割（`ROLE_PUCK` / `ROLE_SPACE`）が付く。タッチはパック用の画面へ、傾きは両方へ送る。
- アプリ側は `PuckPhoneApp` の `createScreen`（パック用）と `createSpaceScreen`（空間用）を実装する。同じオブジェクトが2枚を作るので、状態を共有できる。

## デモアプリの中身（実機なしで単体テスト済み）

`demoapp` には、実機がなくても PC で確かめられる部分を先に入れている（`./gradlew.sh :demoapp:testDebugUnitTest`、78 件）。画面は、ふつうの Android スマホにデモアプリだけを入れると試せる（スマホの傾きが重力の代わり）。

| パッケージ | 中身 |
|---|---|
| `demo.maze` | D「パック迷路」。完全迷路の生成（TekkyuAR の深さ優先探索を 2D に移植）、鉄球の 2D 物理（転がり抵抗・静止・跳ね返り・すり抜け防止）、パックの傾き（パック座標の重力）から盤面の加速度への変換、指で引く一時的な壁、ゴールとタイム |
| `demo.keyboard` | A「親指キーボード」。スマホと同じ QWERTY 配置、指を離した位置でキーを確定（2本の親指を別々に追う）、ローマ字→ひらがな変換、メモの文字の編集 |
| `demo.video` | F「動画プレーヤーのリモコン」。空間に大画面の動画、パックにリモコン（シークバー、⏮ −10 ▶ +10 ⏭、なぞって細かく送るパッド、音量、チャプター）。動画は端末内のもの（AURA の画面録画など）。読む許可は、ランチャーの「PuckPhone Demo」を開いたときに求める |
| `demo.album` | C「飛び出すアルバム」。パックに写真と 3D モデルの一覧。3D はタップでパックの画面の上に立つ（ホストが glTF を SceneCore で表示し、パックの画面パネルの子にする）。上にはじくと、写真は空間の画面へ飛び出し、3D は空間で大きくなる。下にはじくと戻る。写真は端末内のもの（READ_MEDIA_IMAGES）、3D は `assets/models/*.glb`（試し用の家は `tools/make_house_glb.py` で作る、200 kB まで） |

## パックに貼るフィルム（マーカー）

`docs/PuckPhone_Film_A4.pdf`（`python tools/make_puck_film.py docs/PuckPhone_Film_A4.pdf` で作り直せる）。
エーワン 31023（再剥離フィルムラベル、レーザー）に**実寸（100%）で印刷**し、100 mm の目盛りを定規で確かめる。

- 面いっぱいに、できるだけ大きく多く敷き詰める。親指で数個隠れても残りで追え、見えている全部の角から姿勢を解ける（ボード）。
  黒が多いほど、光学透過で重ねた画面も見やすい。マーカーどうしの間とフィルムの縁までは、検出に要る白を 1 モジュール空ける
- 辞書は ArUco **4x4_100**。先頭 50 個は 4x4_50 と同じなので、1 つの検出器で TekkyuAR の箱（ID 0〜23）も読める。ID は重ならない。
  ID は「TOP ^」を上にして、左から右、上から下の順
- 1ページ目（本命）：**21 mm を 2×5（ID 24〜33）**。外形は3サイズ（56×129、58×131、60×133 mm、角の丸み 6 mm）。点線で切る。
  どれも合わなければ、面の幅・高さ・角の丸みを測って直す。下の短い帯（58×54 mm、ID 24〜27）は、切る前に追跡だけ試す用
- 2ページ目（小さく多く）：**15 mm を 3×7（ID 50〜70）**を同じ3サイズで。指で隠れにくい代わりに、パックを目に少し近づける必要がある
- PDF を 300 dpi の画像にして OpenCV で読み、全マーカーが正しい ID と寸法で見つかることを確かめてある
- 3〜4ページ目（オリジナル柄、ArUco なし）：製品版の保護フィルムに向けた試し刷り。**星空柄**（黒地に白い点ときらめき）と
  **テラゾー柄**（白地に濃い色の欠片）。柄は `tools/film_patterns.py` が作り、3サイズとも同じ柄の中央を切り出している。
  柄そのものを SIFT の特徴点で基準画像（`docs/film_patterns/*.png`）と照合して見つける（`tools/match_film.py`）
- 合成した撮影条件での比較（`python tools/match_film.py simulate`。640×480、傾き最大 35°、ぼかしとノイズ、親指で一部を隠す、
  フィルムの見かけの高さ 300〜110 px。210 px が約 40 cm）：ArUco と星空柄は全 24 条件で見つかり、四隅の誤差は 1 px 前後。
  テラゾー柄は 1 条件で見失い、遠いときの誤差が最大 6 px。**本命の柄は星空柄**。
  動きのぶれ、照明、フィルムの反射は合成に入っていないので、実機で録った映像で
  `python tools/match_film.py video <録画> starry` のように比べる

## カメラの校正と撮影（追跡の精度を決める）

重ね合わせの精度には、校正が2つ要る。①カメラのレンズ（焦点距離・中心・歪み）。②カメラと目の位置関係。
①がずれると、追跡が完璧でもパックの距離や傾きを誤る。歪みは視野の端で大きくなる。
②は光学透過なので要る（TekkyuAR の指先で角を触る校正と同じ問題）。ここでは①と、フィルム比較用の撮影を扱う。

host の画面のボタン（初回はカメラの許可を求める。ダイアログが押せなければ `adb shell pm grant jp.smdlab.puckphone.host android.permission.CAMERA`）：

- **Camera info**：カメラが自分で持つ校正値（`LENS_INTRINSIC_CALIBRATION`、`LENS_DISTORTION`、カメラの位置）をログに出し、
  `captures/camera_info.json` に書く。値があれば、自分で測った値と比べる基準になる
- **Camera rec**：押すたびに開始と停止が切り替わる。グラスのカメラの**生画像**（1280×720、カメラ側の歪み補正はオフ）を、
  0.2 秒ごとに JPEG で `captures/<日時>/` に保存する（最大 1500 枚）。カメラが作った全フレームの露出・ISO・ピント・歪み補正の有無は `results.csv` に残り、
  `frames.csv` の時刻で突き合わせられる（歪み補正を切れないカメラなら、ログにそう出る）。
  画面録画はずれて合成されたパススルー映像なので、校正と比較には使わない

実機での手順（1回の撮影ごとに Camera rec を押して止める）：

1. **レンズ**：TekkyuAR のボード `AuraSandbox/Docs/TekkyuAR_LensBoard_7x5_33mm.pdf` を実寸で印刷し、平らな板に貼る。
   視野の**四隅と縁**を含むあちこちで、いろいろな向きに傾けて、1か所ごとに少し止める（1〜2分）
2. **フィルム（静止）**：フィルムを貼ったパックを手で持ち、40 cm ほど先で 10 秒ほど止める。手の震えと追跡の揺れを測る
3. **フィルム（動き）**：ふつうに操作するように動かす。視野の端、遠く、親指で隠す、を含める。ArUco と星空柄を同じように撮る

PC で（`adb pull /sdcard/Android/data/jp.smdlab.puckphone.host/files/captures`）：

```powershell
python tools/calibrate_lens.py captures/<レンズの撮影>                         # lens.json と undistorted.jpg
python tools/match_film.py frames captures/<フィルムの撮影> starry captures/<レンズの撮影>/lens.json
python tools/match_film.py frames captures/<フィルムの撮影> aruco  captures/<レンズの撮影>/lens.json
```

- `calibrate_lens.py`：誤差（rms、0.5 px 未満が目安）、画角、歪み、視野の 3×3 の区画ごとの角の数（端も 0 でないこと）を出す。
  `camera_info.json` があれば、カメラ自身の値を撮った画像の大きさに直して並べる。
  `simulate` で、歪みのある合成画像 40 枚から、焦点距離と中心を誤差 1.2 px 以内で求め直せることを確かめてある
- `match_film.py frames`：見つかった割合、再投影の誤差、距離、**1枚ごとの姿勢の跳び**（静止の撮影ではこれが画面の揺れ）を出し、
  1枚ごとの値を `track_<柄>.csv` に書く。視野の端で静止させた合成画像では、歪みを入れると誤差 0.37 px、揺れ 0.25°。
  歪みを無視すると、誤差が 0.84 px、距離が 36 mm、揺れが約 2 倍に悪化した（校正の効果）

## ビルド

Android Studio は不要。Unity 6000.6.11f1 に同梱の JDK 17・Android SDK（platform 36）・Gradle 9.3.1 を使う
（そのため Android Gradle Plugin は Unity と同じ 9.1.1）。`local.properties` の `sdk.dir` に Unity の SDK を書く（Git 管理外）。

```bash
./gradlew.sh assembleDebug                      # Unity 同梱の JDK と Gradle で実行する（gradlew.sh の中身を参照）
./gradlew.sh :demoapp:testDebugUnitTest         # 単体テスト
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
