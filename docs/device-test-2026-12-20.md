# 実機テストの手順（2026-12-20、大学で）

目的は、企画の核心が成り立つかを確かめることと、PC で落ち着いて調べるための映像を持ち帰ること。
時間が足りなくなったら、**★ の付いた項目を優先**する。

## 0. 持っていくもの・前の晩にすること

- [ ] AURA（グラスとパック）、USB ケーブル、PC（adb・Python・OpenCV が入ったもの）
- [ ] 印刷物。すべて**実寸（100%）、ページに合わせない**。印刷したら 100 mm の目盛りを定規で確かめる
  - レンズ校正のボード `../AuraSandbox/Docs/TekkyuAR_LensBoard_7x5_33mm.pdf`（普通紙で可）。**平らな板（段ボールや下敷き）に貼る**
  - フィルム `docs/PuckPhone_Film_A4.pdf` を、エーワン 31023 に印刷する（レーザー）
    - 1ページ目は ArUco 21 mm。2ページ目は ArUco 15 mm
    - 3ページ目は星空柄。4ページ目はテラゾー柄
  - 裏面フィルム（試作）`docs/PuckPhone_Film_Back_A4.pdf` も、エーワン 31023 に印刷する（ArUco 24 mm、ID 80〜87、外形 3 サイズ）
  - 手帳型のフタ（試作、時間があれば）`docs/PuckPhone_Film_Folio_A4.pdf`（ID 88〜95）。**厚紙 1 枚とセロハンテープ**も持っていく
- [ ] 巻尺（校正の確認で、ボードまでの距離を測る）と定規（パックの寸法を測る）
- [ ] 3つの APK をビルドしておく
  - `PuckPhone`：`./gradlew.sh assembleDebug`（host と demoapp）
  - `AuraCalib`：`./gradlew.sh assembleDebug`
- [ ] AURA の開発者向けオプションと USB デバッグがオンになっていること

## 1. 準備（10分）

```powershell
$adb = "C:\Program Files\Unity\Hub\Editor\6000.6.11f1\Editor\Data\PlaybackEngines\AndroidPlayer\SDK\platform-tools\adb.exe"
& $adb devices                                   # Android_XR_Puck が出ること
cd C:\Users\iwatsuki\Documents\UnityProjects\ProjectAura
& $adb install -r AuraCalib\app\build\outputs\apk\debug\app-debug.apk
& $adb install -r PuckPhone\demoapp\build\outputs\apk\debug\demoapp-debug.apk
& $adb install -r PuckPhone\host\build\outputs\apk\debug\host-debug.apk
# 許可のダイアログはグラスで押しにくいので、先に許可しておく
& $adb shell pm grant jp.smdlab.auracalib android.permission.CAMERA
& $adb shell pm grant jp.smdlab.auracalib android.permission.HEAD_TRACKING
& $adb shell pm grant jp.smdlab.puckphone.demo android.permission.READ_MEDIA_IMAGES
& $adb shell pm grant jp.smdlab.puckphone.demo android.permission.READ_MEDIA_VIDEO
```

- ログは別のウィンドウで流しておく：`& $adb logcat -s AuraCalib PuckPhone PuckPhoneDemo`

## 2. ★ カメラのレンズ校正（AuraCalib、15分）

1. 「AURA カメラ校正」を開く：`& $adb shell am start -n jp.smdlab.auracalib/.MainActivity`
2. 「カメラ情報」を押す。カメラが自分の校正値を持っているかがわかる（ログに「カメラ自身の校正値あり」か）
3. 「始める」を押す。ボードの板を持ち、**橙の枠に青い枠を重ねて止める**
   - 合うと緑になり、帯が伸びる。0.7 秒止めるとシャッター音とフラッシュで採用され、次へ進む
   - 頭は止めて、ボードの方を動かす。届かない位置は「この位置を飛ばす」
4. 15か所が終わると自動で計算する。ログの**誤差（rms）を記録する**。0.6 px 未満なら良好。悪ければもう一度「始める」
5. 記録する
   - [ ] rms：　　　px
   - [ ] fx / fy：
   - [ ] 画角：
   - [ ] カメラ自身の値の有無：
   - [ ] 歪み補正を切れたか（ログに「切れない」と出なかったか）
6. 「確認」を押して、校正が合っているかを確かめる（押すたびに 補正あり → 補正なし → 終わり）
   - [ ] 補正ありの線画で、ドア枠や机の縁が、視野の端まで白い補助線と平行にまっすぐか
   - [ ] ボードを 50 cm くらいに置き、巻尺の距離と画面の距離：巻尺　　　mm ／ 画面　　　mm（差が 2% 以内なら焦点距離は良い）
   - [ ] ボードの橙のマス目が、実物に重なるか。ずれ：中央　　　px ／ 隅　　　px（1 px 未満なら良い）
   - [ ] 補正なしでの「歪みを無視すると」のずれ：　　　px

7. 「目の位置合わせ」（時間があれば。10 分）。許可が出ないときは `& $adb shell pm grant jp.smdlab.auracalib android.permission.HEAD_TRACKING`
   - ボードを壁に貼り、50 cm〜1 m 離れて立つ。画面上の指示どおり、ボードを見たまま頭の向きと位置を変えて止める（16 回）
   - [ ] 頭の追跡が動いたか（ログに「頭の追跡を開始」。「頭の位置が取れていない」のままでないか）
   - [ ] カメラの位置：右　　cm、上　　cm、後ろ　　cm
   - [ ] ボードの位置のばらつき：　　mm、　　°（5 mm 未満なら良好）

うまく動かないときは、「生画像の録画」を押してボードをあちこちで1〜2分見せ、PC で計算する（README の「PC で」）。

## 3. ★ フィルムの追跡の比べ（AuraCalib の録画、20分）

パックにフィルムを当てて撮る。貼る前に、まずテープで仮止めして比べる。
1枚ずつ「生画像の録画」で始め、もう一度押して止める。**撮った順番と中身をメモする**（フォルダ名は日時）。

| 順 | フィルム | 撮り方 | 時間 |
|---|---|---|---|
| 1 | ArUco 21 mm（1ページ目） | 40 cm 先で静止 | 10 秒 |
| 2 | 同上 | ふつうに操作するように動かす。視野の端、遠く、親指で隠す、も入れる | 30 秒 |
| 3 | 星空柄（3ページ目） | 静止 | 10 秒 |
| 4 | 同上 | 動かす | 30 秒 |
| 5 | 裏面フィルム（試作） | 裏面に当て、パックを**ゆっくり裏返す**（表 → 縁 → 裏 → 表）。裏のまま回して下や横からも見る | 30 秒 |
| 6 | 手帳型のフタ（時間があれば） | 表のフィルムを貼ったパックの左にフタを留め、開いた本を覗くように持ってゆっくり開け閉めする（平ら → 90° → 閉じる） | 30 秒 |
| 7 | テラゾー柄、ArUco 15 mm | 時間があれば同じように | |

- 撮ったら、合う外形サイズ（56×129 / 58×131 / 60×133 mm）を実物に当てて決め、本命を貼る
- 光の反射が気になる角度があれば、メモする（フィルム表面のつや）
- 裏面フィルム：合う外形サイズ（60×133 / 63×138 / 66×143 mm）を決めて裏に貼る。**TOP ^ は表のフィルムの TOP と同じ端**、
  中央にまっすぐ、ケーブルの差し込み口はふさがない
- 表と裏をつなぐための寸法を定規で測る（表と裏を 1 つの物体として追うのに使う）
  - [ ] パックの外形：幅　　　mm × 高さ　　　mm × 厚み　　　mm、角の丸み　　　mm
  - [ ] 裏面の平らな部分の寸法：　　　mm ×　　　mm
  - [ ] 表のフィルムの縁から、パックの縁まで：上　　　左　　　mm ／ 裏のフィルム：上　　　左　　　mm
  - [ ] ケーブルの差し込み口・ボタンの位置（どの面のどの端か）：
  - [ ] 裏返す途中、表も裏も見えなくなる角度はあったか：

## 4. ★ PuckPhone の核心（host、30分）

```powershell
& $adb shell am start -n jp.smdlab.puckphone.host/.MainActivity
```

それぞれ、結果を記録する（○ / × / 気づいたこと）。

1. [ ] **トラックパッド**：「Capture (phone)」と「Capture (main)」で pointer capture する。指が黄色い丸で出て、座標がログに出るか。
   絶対座標か、2本指か、パッドの端まで届くか
2. [ ] **パネルの移動**：パネルが毎フレーム左右に揺れるか（「Sway」で止める）
3. [ ] **対応アプリの埋め込み**：迷路の画面がパネルに出るか。なぞると壁が引けるか。「Next app」でメモ、動画、アルバムへ切り替わるか
4. [ ] **重力センサー**：ログの `tilt:`。パックにセンサーがあるか。パックを傾けると、迷路の鉄球が傾けた方へ転がるか（軸の向き）
5. [ ] **メモ（A）**：親指でキーが打てるか。空間の画面に文字が出るか
6. [ ] **動画（F）**：端末内の動画（画面録画など）が空間で再生されるか。パックのリモコンが効くか
7. [ ] **アルバム（C）**：パックの上に家の 3D が立つか（向き、高さ、大きさ）。上にはじいて、写真が空間へ飛び出すか
8. [ ] **手帳型の 2 画面**：「Next app」で「手帳型ケースの 2 画面」。「Fold」を押すたびにフタが動き（180 → 120 → 90 → 30 → 0°）、
   左に料理の手順書が出るか。平らでは一覧、半開きでは手順が大きく、閉じると消えるか。パッドの下の段で前へ / 次へ
9. [ ] **`ActivityPanelEntity`**：「Embed clock」で、時計アプリが自分のパネルの中に開くか（「Launch clock」と比べる）

## 5. 持ち帰り（10分）

```powershell
cd C:\Users\iwatsuki\Documents\UnityProjects\ProjectAura
& $adb pull /sdcard/Android/data/jp.smdlab.auracalib/files AuraCalib-device
& $adb logcat -d > device-log-20261220.txt
```

PC で（家に帰ってから）：

```powershell
cd PuckPhone
python tools/match_film.py frames ..\AuraCalib-device\captures\<撮影1> aruco  ..\AuraCalib-device\lens.json
python tools/match_film.py frames ..\AuraCalib-device\captures\<撮影3> starry ..\AuraCalib-device\lens.json
python tools/match_film.py frames ..\AuraCalib-device\captures\<撮影5> back   ..\AuraCalib-device\lens.json
python tools/match_film.py folio  <撮影6 を動画にしたもの> ..\AuraCalib-device\lens.json
```

- 見つかった割合、再投影の誤差、静止のときの揺れ（mm と °）を、ArUco と星空柄で比べる
- 裏面（撮影5）は、裏返す途中のどこで見失うかを見る（表は `aruco` で同じ録画を読むと、表から裏への引き継ぎが分かる）

## このテストのあとに決めること

- フィルムの本命（ArUco 21 mm か 15 mm か、星空柄でいけるか）と外形サイズ
- パックの画面をフィルムに重ねる追跡を、どの方式で作るか（TekkyuAR の ArucoBoxTracker を移すか、柄の照合か）
- 目とカメラの位置合わせ（手順 2 の 7）の結果が使えるか
- 裏面フィルム：裏返しても追えるか。両面の追跡（ケース）に進むか
- 手帳型：開き角度が取れるか。フタを 2 枚目の画面にするデモを作るか
- 核心の項目に × があれば、企画書とデモの範囲をどう直すか
