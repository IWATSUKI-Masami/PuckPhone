# PuckPhone

[English](README.md) | **日本語**

XREAL AURA（Android XR グラス）のコンピュートパックを、擬似的に「スマホ」として使うアプリ。
パックに絵柄を印刷したフィルムラベル（エーワン 31023、キレイにはがせるツヤ消しフィルム）を貼り、
AURA の OS の画像追跡でパックを追って、その面にスマホの画面を重ねる（校正は要らない）。操作はパックのトラックパッドで行う。

デモ動画：https://youtu.be/vyUWZKZ6S4s

> **試作の段階**です。デモアプリ 5 本と SDK のサンプル（Android 版）は AURA 実機で動いています。
> Unity 版の SDK も、パック・空間・フタの画面、タッチ、傾き、飛び出し、空間への 3D の表示を実機で確かめました（2026-12-22）。
> XREAL や Google の公式のものではありません。

## 使ってみる

1. `docs/PuckPhone_Film_A4.pdf` の 4 ページ目（星空柄）を**実寸（100%）**で印刷し、パックのトラックパッド面に貼る（試すだけなら普通紙でよい）。
2. 下の「ビルド」のとおりに `host` と `demoapp`（または `sample`）をビルドし、AURA に入れる。
3. アプリを、それぞれのアイコン（迷路なら「パック迷路」）から開く。裏で PuckPhone が起動するので、許可を求められたら許可する。
   パックを見ると、そのアプリの画面が重なる。小さな帯の「Close」でアプリを終え、元の空間に戻る。
   PuckPhone 自体を開くと、「Next app」で全部のアプリを順に切り替えられる。

## 対応アプリを作る（SDK 0.2）

| | 場所 | 入れ方 |
|---|---|---|
| Android 版（Kotlin） | [sdk/README.ja.md](sdk/README.ja.md)、サンプルは `sample` | ソースから `./gradlew :sdk:publishToMavenLocal` |
| Unity 版（Unity 6.6） | [unity/jp.smdlab.puckphone/README.ja.md](unity/jp.smdlab.puckphone/README.ja.md)、サンプル「Ball Tray」付き | Package Manager の **Install package from git URL** に `https://github.com/IWATSUKI-Masami/PuckPhone.git?path=/unity/jp.smdlab.puckphone` |

**画面を渡す相手の確認**：PuckPhone の対応アプリは、PuckPhone 本体に頼まれて画面を渡す。SDK 0.2.1 からは、頼んできたのが
PuckPhone 本体かどうかを確かめ、ほかのアプリには画面を渡さず、操作も受け付けない。古い SDK で作ったアプリは、ビルドし直すと有効になる。
確かめているのはアプリの ID（パッケージ名）なので、PuckPhone が入っていない AURA に、同じ ID を名乗る偽物が入っている場合は見分けられない。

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
| `demoapp` | `jp.smdlab.puckphone.demo` | 対応アプリのデモ5本（パック迷路・メモ・動画・アルバム・手帳型ケース）。`SurfaceControlViewHost` でホストのパネルに UI を描く。ふつうのスマホで試せるプレビュー（ランチャーの「PuckPhone Demo」）付き |
| `sdk` | —（ライブラリ） | 対応アプリを作るための SDK。`PuckPhoneAppService` を継承し、`createScreen` で画面を返すだけでよい。ホストとの通信の取り決めもここにあり、`host` も使う。使い方は [sdk/README.ja.md](sdk/README.ja.md) |
| `sample` | `jp.smdlab.puckphone.sample` | SDK の最小のサンプル（水準器：傾き・タッチ・空間の画面） |
| `unity/` | `jp.smdlab.puckphone`（Unity パッケージ） | Unity 版の SDK。Gradle のビルドには含まれない |

### 対応アプリとの通信

ホストは対応アプリのサービスに `Messenger` で接続し、次のメッセージをやりとりする（`PuckPhoneProtocol.kt`）。

| メッセージ | 向き | 中身 |
|---|---|---|
| `MSG_ATTACH` | ホスト → アプリ | `SurfaceView` のホストトークン、ディスプレイ ID、幅・高さ（px）、役割（パック用 / 空間用） |
| `MSG_SURFACE_PACKAGE` | アプリ → ホスト | `SurfacePackage`（ホストは `setChildSurfacePackage` で表示） |
| `MSG_TOUCH` | ホスト → アプリ | トラックパッドのタッチを画面の px に直した `MotionEvent` |
| `MSG_DETACH` | ホスト → アプリ | 画面がなくなった |
| `MSG_GRAVITY` | ホスト → アプリ | パックから見た重力（x 右・y 画面の下・z 画面の手前、m/s²）。今はパック本体のセンサーから送る。将来はマーカー追跡の姿勢から送る |
| `MSG_FOLD` | ホスト → アプリ | 手帳型ケースのフタの開き角度（180° 平ら、0° 閉じる）。フタの画面を持つアプリにだけ送る |
| `MSG_CLOSE` | アプリ → ホスト | 利用者がアプリを終えた。PuckPhone を閉じる |

アプリのアイコンは、ホストの画面をアクション `jp.smdlab.puckphone.OPEN` で起動し、サービスの名前（コンポーネント名）を
`jp.smdlab.puckphone.extra.SERVICE` に入れて渡す。ホストはそのアプリだけを出す。SDK の `PuckPhoneLauncherActivity` がこれを行う。

### ホストの帯と試験用のボタン

ふだん出るのは小さな帯だけで、アプリ名、「Space here」（空間の画面を目の前に呼ぶ）、「Tools」、「Close」が並ぶ。
PuckPhone 自体のアイコンから開いたときは、「Next app」と「My patterns」も出る。試験用のボタン（Capture、Sway、Fold、Film、
Follow puck、Assist など）とログは「Tools」で出し入れする。

## 検証すること（host の帯と「Tools」のボタン）

1. **トラックパッド**：「Capture (phone)」／「Capture (main)」で pointer capture。指が黄色い丸で出て、座標がログに出るか
2. **パネルの移動**：パネルが毎フレーム左右に揺れるか（「Sway」で止める）
3. **対応アプリの埋め込み**：迷路の画面がパネルに出て、トラックパッドでなぞると壁が引けるか。「Next app」でメモに切り替わり、キーが打てるか。ログの `tilt:` で、パックに重力センサーがあるか、軸の向きが合っているか
4. **手帳型ケースの 2 画面**：「Next app」で「手帳型ケースの 2 画面」にし、「Fold」を押すたびにフタが 180 → 120 → 90 → 30 → 0° と動くか。
   フタの画面がパックの左に、蝶番を軸に回って出るか。開き具合で表示が変わるか（下の「フタの画面」）
5. **`ActivityPanelEntity`**：「Embed clock」で、時計アプリを自分の Full Space のパネル内に開けるか。
   開ければ、上の制約を回避できる可能性がある（比較用に「Launch clock」はふつうの起動）

### 画面を2枚渡す（パック用と空間用）

対応アプリは、パックに出す画面のほかに、空間に大きく出す画面をもう1枚持てる（メモでは、打った文章を空間に大きく出す）。

- 空間用の画面を持つアプリは、サービスの meta-data `jp.smdlab.puckphone.SPACE_SCREEN` に大きさを書く（例：`1280x720`）。
- ホストはそれを読み、空間のパネル（1600 px = 1 m）をその大きさにして表示する。持たないアプリでは隠す。
- `MSG_ATTACH`・`MSG_SURFACE_PACKAGE`・`MSG_DETACH` には役割（`ROLE_PUCK` / `ROLE_SPACE`）が付く。タッチはパック用の画面へ、傾きは両方へ送る。
- アプリ側は `PuckPhoneApp` の `createScreen`（パック用）と `createSpaceScreen`（空間用）を実装する。同じオブジェクトが2枚を作るので、状態を共有できる。
- 指の位置の見せ方は meta-data `jp.smdlab.puckphone.POINTER` で選ぶ。書かなければ host が黄色い輪を出す。`none` は何も出さない（傾けて遊ぶ迷路）。
  `hover` は輪を出さず、`ACTION_HOVER_MOVE`／`ACTION_HOVER_EXIT` を `MSG_TOUCH` で送る（メモは、押すと入るキーを光らせる）。
- 押下はパッドのクリックを優先し、指先の高さは補助に使う（`PressFilter`、`FingerCursor.Press`）。高さは場所によって数 mm 深く読まれるので、
  絶対値だけでなく、直前からの上がり下がりで判定する。
  境目はフィルムごとに違う（ArUco は −4 mm、絵柄は +1 mm より低く、直前の一番高いところから 4 mm 以上下がったとき）。絵柄では触れた指が浅く
  （−1 mm 前後に）読まれ、ArUco の境目のままだとキーボードやボタンが反応しなかった。合わせ直すときはログの
  「パッドのクリック：指の高さ」と「押さずに離れた」を見る。
  指を置いたままの間に、システムのタッチと指先の判定が別々に届いても 1 回と数える。

### フタの画面（手帳型ケース、3 枚目）

手帳型ケースのフタの内側に、もう 1 枚の画面を出せる（開くとパックの左に見開きの 2 画面）。

- フタの画面を持つアプリは、meta-data `jp.smdlab.puckphone.COVER_SCREEN` に大きさを書く（例：`600x1300`、パックの画面と同じ px/mm）。
  役割は `ROLE_COVER`。アプリ側は `createCoverScreen` を実装し、`onFold` で開き角度を受け取る。
- ホストはフタのパネルをパックの画面パネルの子にし、左の長辺（蝶番）を軸に `180 − 開き角度` だけ回して置く（`Folio.coverPose`）。
  15° 未満では隠す。蝶番が左の長辺なので、そのままでは 90° でフタを真横から見ることになる。そこで、開いた本を覗き込むように、
  パック全体を開き角度の半分だけ回して持つ（`Folio.holdTurnDeg`）。
- **開き角度は、フタの絵柄（テラゾー柄）か ArUco のフィルム（ID 88～95）がパックと一緒に見えれば、そこから読む**。
  見えないときは「Fold」ボタンで動かせる（180 → 120 → 90 → 30 → 0°、毎秒 120°）。

## デモアプリの中身（実機なしで単体テスト済み）

`demoapp` には、実機がなくても PC で確かめられる部分を先に入れている（`./gradlew.sh testDebugUnitTest`。demoapp 80 件、host 173 件、sdk 18 件、sample 5 件）。画面は、ふつうの Android スマホにデモアプリだけを入れると試せる（スマホの傾きが重力の代わり）。

| パッケージ | 中身 |
|---|---|
| `demo.maze` | D「パック迷路」。完全迷路の生成（TekkyuAR の深さ優先探索を 2D に移植）、鉄球の 2D 物理（転がり抵抗・静止・跳ね返り・すり抜け防止）、パックの傾き（パック座標の重力）から盤面の加速度への変換、指で引く一時的な壁、ゴールとタイム |
| `demo.keyboard` | A「親指キーボード」。スマホと同じ QWERTY 配置、指を離した位置でキーを確定（2本の親指を別々に追う）、ローマ字→ひらがな変換、メモの文字の編集 |
| `demo.video` | F「動画プレーヤーのリモコン」。空間に大画面の動画、パックにリモコン（シークバー、⏮ −10 ▶ +10 ⏭、なぞって細かく送るパッド、音量、チャプター）。動画は端末内のもの（AURA の画面録画など）。読む許可は、ランチャーの「PuckPhone Demo」を開いたときに求める |
| `demo.folio` | 「手帳型ケースの 2 画面」。料理の手順書（肉じゃが）。**平らに開く**と、フタ（左ページ）に材料と手順の一覧（いまの手順に印）、パック（右ページ）にいまの手順と ◀ 前へ / 次へ ▶。**半開き**（25〜145°）だと、フタに手順を大きく、パックは大きな 2 つのボタン。**閉じる**と何も出さない（黒は透けて見えない）。境目では 5° の余裕を持たせて、ちらつかない。プレビューでは 2 画面を横に並べ、スライダーで開き角度を変える |
| `demo.album` | C「飛び出すアルバム」。パックに写真と 3D モデルの一覧。3D はタップでパックの画面の上に立つ（ホストが glTF を SceneCore で表示し、パックの画面パネルの子にする）。上にはじくと、写真は空間の画面へ飛び出し、3D は空間で大きくなる（パックのすぐ上に出すときは 18 cm まで、「Space here」で離れた所に出すときは 50 cm）。下にはじくと戻る。写真は端末内のもの（READ_MEDIA_IMAGES）、3D は `assets/models/*.glb`（試し用の家は `tools/make_house_glb.py` で作る、200 kB まで） |

## パックの追跡（「Film」ボタンで切り替え）

| | 絵柄（既定） | ArUco |
|---|---|---|
| フィルム | 星空柄・テラゾー柄（`docs/PuckPhone_Film_A4.pdf` の 4・5 ページ目）。どちらを貼っても見分けるが、両方見えるときは星空柄をパックとする（貼り替えたら「Follow puck」を 2 回押す） | 同 1〜3 ページ目、裏面、手帳型のフタ |
| 追う仕組み | OS の画像追跡（Jetpack XR の `AugmentedImage`、`PatternTracker.kt`） | アプリがカメラ映像から OpenCV で探す（`PuckTracker.kt`） |
| 校正（AuraCalib、指・手での位置合わせ） | **要らない** | 要る |
| 許可 | `SCENE_UNDERSTANDING_COARSE`、`HEAD_TRACKING` | `CAMERA`、`HEAD_TRACKING` |
| 使えないもの | 裏面 | なし |
| 「Assist」ボタン | 先読み＋ジャイロの向き（既定）→ なし → 先読みだけ | 撮影時刻とジャイロの補助 |

絵柄を既定にしたのは、机に置いて比べた 4 種類のフィルムで、位置と傾きのばらつきが一番小さかったため（2026-12-22。
このとき使った試験用の追跡アプリでは、枠と絵柄が目で見てほぼ一致した）。

AURA を装着して見た範囲では（2026-12-22）、動かすと少し遅れて付いてきて、止めるとほぼぴったり重なり、絵柄がだいぶ隠れても追従した。
隠れた割合ごとの精度は測っていない。

**パックが見えなくなったとき**（`PuckScreenPlace.kt`）は、画面を約 1 秒その場に薄く残す。それでも見えなければ、目の前 55 cm ほど、
視線の少し下に、少し大きくして浮かべる。浮かべた画面は空間に止まり、しばらく別の方を見たときだけ付いてくる。パックがまた見えると、
滑らかにパックの上へ戻る。空間の画面は、最後の場所に残る。
起動した直後は、パックを見つけるまで（最長 3 秒）何も出さない。

遅れは先読みで減らしている（`PoseLead.kt`、70 ms）。手に持って動かした 75 秒の記録
（2026-12-22）では、OS の位置はパックのジャイロより約 90 ms 遅れて届き、更新は毎秒 28 回ほど（描画は 72 回）だった。
その記録で計算すると、90 ms 遅れのとき、動いている間のずれは平均 14.1 mm から 5.9 mm、
傾きのずれは 5.9° から 3.3°、急に止めたときのずれは 6.0 mm から 4.9 mm に減る（70 ms の先読み）。止まっている間は変わらない。
画面に出るまでの遅れは測れておらず、含めていない。装着して 70 ms・100 ms・なしを順に比べ、70 ms が一番自然だった
（このときの記録では、OS の位置の遅れは約 70 ms）。

**面の向きはパックのジャイロから出す**（`GyroFacing.kt`）。動かしている間に、OS の返す面の向きが 1〜4 秒ほど大きく（最大 80° 以上）
間違うことがあるため。OS の向きは、ジャイロの基準が世界のどちら向きかを決めるのにだけ使い、重力と 8° より合わないものは捨てる。
上の 2 回の記録で再生すると、重力とのずれは最大 74° から 3.6° に減り、OS の向きが正しい間の差は中央値 0.9〜1.4° だった。
AURA を装着して動かしても、向きの間違いは見えなくなった（2026-12-22、紙に印刷した星空柄）。
フィルムがパックに貼られていない・上下を逆に貼ったときなど、ジャイロと合わない状態が続くと、OS の向きに戻る（最長 6 秒）。

指で押す判定には、先読みしない位置を使う。測り直すときは `tools/pose_lag.py`（手順は先頭のコメント）。

**見つからないときは、画像追跡を使うほかのアプリ（ImageTrack など）を完全に終了する。** 裏に残っていたときに見つからないことが
続き、終了させると見つかった（どちらのアプリの登録も OS に残るためらしいが、原因はまだ確定していない）。

星空柄とテラゾー柄の画像は `docs/film_patterns/*.png` をそのままアプリに入れている（柄を作り直したら、印刷もビルドもやり直す）。

### 好きな画像を絵柄にする（「My patterns」ボタン、またはアプリ一覧の「PuckPhone の絵柄」）

1. 画像を選ぶ（ほかのアプリの「共有」からも送れる）。大きさと位置を合わせると、追いやすさが ◎・△・× と直し方で出る。
2. 名前を付けて「登録」（4 枚まで。× でも登録できるが、登録済みの絵柄とそっくりなものは登録できない）。
3. 「印刷用 PDF」で「ダウンロード」に保存し、実寸（100 %）で印刷して、TOP を上にしてパックに貼る。
4. PuckPhone に戻る。別のフィルムから貼り替えたときは「Follow puck」を 2 回押す。

登録した絵柄はパック用で、手帳型のフタはテラゾー柄のまま。画像は端末の中だけに保存し、外へは送らない。

判定（`PatternQuality.kt`）は画像だけから見た目安。模様が面全体にあるか、同じ模様の繰り返し、上下対称、細かすぎ、明暗の差を調べる。
境目は、30 種類の絵柄を合成した撮影（18 条件）で SIFT の特徴点で探し、見つかった割合と比べて決めた。
OS の画像追跡は別の仕組みなので、結果が違うことがある（AURA 実機では、普通に登録したテラゾー柄の画像を、組み込みの柄を外した版で追えることを確認。写真など、ほかの画像は未確認）。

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
- 3ページ目（指を置く印付き）：2ページ目の四隅と真ん中のマーカー（ID 50・52・60・68・70）を、番号 1〜5 の印（円と十字）に置き換えたもの。
  手の追跡の指先を物差しにして、パックの追跡のずれを測る・直すため（手順は `docs/device-test-2026-12-21.md` の 4-10 と付録）。
  十字はパッドの面の中心から (±17.5, ±52.5) mm と (0, 0) mm。残りの 16 個で追跡する
- PDF を 300 dpi の画像にして OpenCV で読み、全マーカーが正しい ID と寸法で見つかることを確かめてある（3ページ目は印をマーカーと取り違えないことも）
- 4〜5ページ目（オリジナル柄、ArUco なし）：製品版の保護フィルムに向けた試し刷り。**星空柄**（黒地に白い点ときらめき）と
  **テラゾー柄**（白地に濃い色の欠片）。柄は `tools/film_patterns.py` が作り、3サイズとも同じ柄の中央を切り出している。
  柄そのものを SIFT の特徴点で基準画像（`docs/film_patterns/*.png`）と照合して見つける（`tools/match_film.py`）
- 合成した撮影条件での比較（`python tools/match_film.py simulate`。640×480、傾き最大 35°、ぼかしとノイズ、親指で一部を隠す、
  フィルムの見かけの高さ 300〜110 px。210 px が約 40 cm）：ArUco と星空柄は全 24 条件で見つかり、四隅の誤差は 1 px 前後。
  テラゾー柄は 1 条件で見失い、遠いときの誤差が最大 6 px。この比較（SIFT）での本命は星空柄。
  AURA の OS の画像追跡では、2 つの柄の差は小さい（上の「パックの追跡」）
  動きのぶれ、照明、フィルムの反射は合成に入っていないので、実機で録った映像で
  `python tools/match_film.py video <録画> starry` のように比べる

### 裏面のフィルム（試作）

`docs/PuckPhone_Film_Back_A4.pdf`（`python tools/make_puck_film.py back docs/PuckPhone_Film_Back_A4.pdf`）。
パックを裏返しても追えるか、裏から 3D を眺められるかを試すための柄。将来は「両面を追跡できるケース」にする想定。

- **24 mm を 2×4（ID 80〜87）**。裏はトラックパッドが無く指で隠れないので、表より大きくした。ID で表と裏を区別できる
- 裏面の寸法はまだ測っていないので、外形は3サイズ（60×133、63×138、66×143 mm、角の丸み 8 mm）。点線で切る。
  下の短い帯（63×60 mm、ID 80〜83）は切る前に試す用
- 「TOP ^」を表のフィルムの TOP と同じ端に向け、裏面の中央にまっすぐ貼る（ケーブルの差し込み口はふさがない）。
  表と裏を 1 つの物体として扱うには、**パックの厚みと、各フィルムが縁からどれだけ離れて貼られているか**を測っておく
- 合成画像での比較（`match_film.py simulate` の "back"、外形は中サイズ 63×138 mm）：全条件で見つかり、
  姿勢の誤差は表の ArUco とほぼ同じ（210 px で中央値 1.3 mm、0.4°）
- 実機の録画は `python tools/match_film.py video <録画> back` で比べる。表と裏をつないだ追跡（両面の柄の位置関係を使う）はまだ無い

### 絵柄の見開き（パック＋手帳型のフタ）

`docs/PuckPhone_Film_Spread_A4.pdf`（`python tools/make_puck_film.py spread docs/PuckPhone_Film_Spread_A4.pdf`）。A4 1 枚に、
左からパック（星空柄、58×131 mm）、パックの予備、フタの内側（テラゾー柄、60×133 mm）を並べた。TOP を同じ端にそろえて貼る。
星空柄とテラゾー柄が両方見えると、テラゾー柄からフタの開き角度を読み、フタの画面がそれに合わせて動く（フタの画面を持つアプリだけ。
デモでは「手帳型ケースの 2 画面」）。2 枚の縦の向きが 25° より違うときは使わない。フタの画面の位置は、蝶番と角度から計算する
（柄の位置そのものではない）。フタが見えないときは最後の角度のままで、「Fold」ボタンでも動かせる。

### 手帳型ケースのフタ（試作）

`docs/PuckPhone_Film_Folio_A4.pdf`（`python tools/make_puck_film.py folio docs/PuckPhone_Film_Folio_A4.pdf`）。
フタを開くとパックの左に 2 枚目の画面ができる手帳型ケースを、厚紙で試すための柄。

- フタの内側：**24 mm を 2×4（ID 88〜95）**、外形は裏面フィルムと同じ3サイズ。フタの外側には裏面フィルム（ID 80〜87）を貼る
  （閉じたときに外を向くので、閉じても追える）
- 作り方：厚紙（1 mm ほど、パックの裏と同じ大きさ）の片面にフタ内側、もう片面に裏面フィルムを、TOP を同じ端にそろえて貼る。
  パックの**左の長辺**にテープで蝶番のように留める（本のように、パックが右のページ）。閉じたとき内側の柄がパックの表を向くこと。
  パックの厚みぶんの隙間をあけて留めると平らに閉じる
- 開き角度 ＝ 180° −（表のフィルムとフタの法線の角度）。平らに開くと 180°、閉じると 0°。
  `python tools/match_film.py folio <録画> <lens.json>` が 5 フレームごとの角度を CSV に書く
- 合成画像での確認（`python tools/match_film.py simulate-folio`。開いた本を覗き込む向き、または少しパック寄りから。傾きを 4 通り）：
  **90〜180° では両方見つかり、角度の誤差は中央値 0.4〜1.3°、最大 3°**。60° では半分ほどで見失い、30° では内側が斜めすぎて見えない。
  「閉じる」は角度ではなく、内側が見えなくなり外側（裏面フィルム）が見えることで判定する

## 追跡の補助（撮影の時刻・ジャイロ・重力）

ArUco のときだけ働く。画像を撮ってから表示するまでのずれを、撮影時刻の頭の姿勢と、パックの向きのセンサーで減らす（向きだけ。位置は補えない）。
「Assist」ボタンで切り替えて比べる。しくみと実機での確かめ方は `docs/device-test-gyro.md`。実機の記録では、回しているときの
向きのずれが 7.8° → 0.9° に減る計算（2026-12-22）。目での見比べはまだ。

## カメラの校正と撮影（ArUco での追跡の精度を決める）

重ね合わせの精度には、校正が2つ要る。①カメラのレンズ（焦点距離・中心・歪み）。②カメラと目の位置関係。
①がずれると、追跡が完璧でもパックの距離や傾きを誤る。歪みは視野の端で大きくなる。
②は光学透過なので要る（TekkyuAR の指先で角を触る校正と同じ問題）。

①と撮影は、独立したアプリ [AuraCalib](https://github.com/IWATSUKI-Masami/AuraCalib)で行う。結果は AURA 上のどのアプリからも
`content://jp.smdlab.auracalib.lens/camera` で読める（PuckPhone も TekkyuAR も同じ値を使う）。手順と読み方は AuraCalib の README。

フィルムの比較（PC）：AuraCalib の「生画像の録画」で撮り、校正結果と一緒に取り込む。

```powershell
& $adb pull /sdcard/Android/data/jp.smdlab.auracalib/files/captures
& $adb pull /sdcard/Android/data/jp.smdlab.auracalib/files/lens.json
python tools/match_film.py frames captures/<フィルムの撮影> starry lens.json
python tools/match_film.py frames captures/<フィルムの撮影> aruco  lens.json
```

- `match_film.py frames`：見つかった割合、再投影の誤差、距離、**1枚ごとの姿勢の跳び**（静止の撮影ではこれが画面の揺れ）を出し、
  1枚ごとの値を `track_<柄>.csv` に書く。撮り方は、①パックを 40 cm ほど先で 10 秒ほど静止、②ふつうに操作するように動かす
  （視野の端、遠く、親指で隠す、を含める）。ArUco と星空柄を同じように撮る
- 視野の端で静止させた合成画像では、歪みを入れると誤差 0.37 px、揺れ 0.25°。歪みを無視すると、
  誤差が 0.84 px、距離が 36 mm、揺れが約 2 倍に悪化した（校正の効果）

## ビルド

JDK 17 以降と Android SDK（platform 36）が要る。Android Studio でこのフォルダを開くか、環境変数 `JAVA_HOME` と `ANDROID_HOME` を設定して：

```bash
./gradlew assembleDebug                         # Windows の PowerShell では .\gradlew assembleDebug
```

Android Studio がなくても、Windows に Unity 6000.6.11f1 があれば、同梱の JDK 17・Android SDK・Gradle 9.3.1 を使える
（そのため Android Gradle Plugin は Unity と同じ 9.1.1）。`local.properties` の `sdk.dir` に Unity の SDK を書き（Git 管理外）、Git Bash で：

```bash
./gradlew.sh assembleDebug                      # Unity 同梱の JDK と Gradle で実行する（gradlew.sh の中身を参照）
./gradlew.sh :demoapp:testDebugUnitTest         # 単体テスト
./gradlew.sh :host:testDebugUnitTest            # host の単体テスト
```

```powershell
$adb = "C:\Program Files\Unity\Hub\Editor\6000.6.11f1\Editor\Data\PlaybackEngines\AndroidPlayer\SDK\platform-tools\adb.exe"
& $adb install -r demoapp\build\outputs\apk\debug\demoapp-debug.apk
& $adb install -r host\build\outputs\apk\debug\host-debug.apk
& $adb shell am start -n jp.smdlab.puckphone.host/.MainActivity
& $adb logcat -s PuckPhone PuckPhoneSdk PuckPhoneDemo
```

## 関連と謝辞

- [AuraCalib](https://github.com/IWATSUKI-Masami/AuraCalib)：AURA のカメラの校正アプリ（ArUco 方式のときだけ使う）
- 画像追跡の実装は、株式会社OnePlanet 徳山禎男さんの技術記事
  [XREAL AURA × Android XR](https://1planet.co.jp/tech-blog/xreal-aura-android-xr-oneplanet-2612-22) を参考にした

## ライセンス

| 対象 | ライセンス | 商用利用 |
|---|---|---|
| 本体（`host`） | [PolyForm Noncommercial 1.0.0](host/LICENSE.md)（[説明と追加の許可](host/NOTICE.md)） | 不可。対応アプリの開発・試験・展示に使うのは、営利のアプリでもよい |
| SDK（`sdk`、`unity`）、デモ、サンプル、そのほか | [MIT](LICENSE) | 可 |
| フィルムの絵柄（星空柄・テラゾー柄） | [CC BY-NC 4.0 と追加の許可](LICENSE-PATTERNS.md) | 販売は不可 |

本体の商用利用や、絵柄を使った製品の希望は、Issue で相談してください。
