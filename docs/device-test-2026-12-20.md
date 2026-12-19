# 実機テストの手順（2026-12-20、大学で）

目的は 2 つ。**企画の核心が AURA で成り立つかを確かめること**と、**PC で落ち着いて調べるための録画と寸法を持ち帰ること**。
★ が必須（約 1 時間 40 分）。時間が余れば「6. 時間があれば」へ進む。

| 順 | 内容 | 時間 |
|---|---|---|
| 1 | 準備（インストールと許可） | 10 分 |
| 2 | ★ PuckPhone の核心（host） | 30 分 |
| 3 | ★ カメラのレンズ校正と確認（AuraCalib） | 20 分 |
| 4 | ★ フィルムの追跡の比べ（録画）とパックの寸法 | 30 分 |
| 5 | ★ 持ち帰り | 10 分 |
| 6 | 時間があれば：目の位置合わせ、裏面フィルム、手帳型のフタ、ほかの柄 | 各 10 分 |

## 0. 持っていくもの

- [ ] AURA（グラスとパック）、USB ケーブル、PC（adb・Python・OpenCV が入ったもの）
- [ ] 3 つの APK（ビルド済み：PuckPhone の host と demoapp、AuraCalib）
- [ ] AURA の開発者向けオプションと USB デバッグがオンになっていること
- [ ] 巻尺（ボードまでの距離）、定規（パックの寸法）、カッター、セロハンテープ、メモ（この手順書）
- [ ] 印刷物。すべて**実寸（100%）、ページに合わせない**。印刷したら 100 mm の目盛りを定規で確かめる

| 印刷物 | ファイル | 用紙 | 手順 |
|---|---|---|---|
| レンズ校正のボード | `../AuraSandbox/Docs/TekkyuAR_LensBoard_7x5_33mm.pdf` | 普通紙。**ケントボードに貼って平らに** | 3 |
| パックの表のフィルム（4 ページ：ArUco 21 mm / 15 mm、星空柄、テラゾー柄） | `docs/PuckPhone_Film_A4.pdf` | エーワン 31023 | 4 |
| 裏面フィルム（ID 80〜87） | `docs/PuckPhone_Film_Back_A4.pdf` | エーワン 31023。**手帳型も作るなら 2 枚** | 6 |
| 手帳型のフタの内側（ID 88〜95） | `docs/PuckPhone_Film_Folio_A4.pdf` | エーワン 31023。**ケントボードに貼る** | 6 |

## 1. 準備（10 分）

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

## 2. ★ PuckPhone の核心（host、30 分）

ここが成り立たないと企画の前提が変わるので、最初に確かめる。

```powershell
& $adb shell am start -n jp.smdlab.puckphone.host/.MainActivity
```

結果を ○ / × / 気づいたこと で記録する。

1. [ ] **トラックパッド**：「Capture (phone)」と「Capture (main)」で pointer capture する。指が黄色い丸で出て、座標がログに出るか。
   絶対座標か、2 本指か、パッドの端まで届くか
2. [ ] **パネルの移動**：パネルが毎フレーム左右に揺れるか（「Sway」で止める）
3. [ ] **対応アプリの埋め込み**：迷路の画面がパネルに出るか。なぞると壁が引けるか。「Next app」でほかのアプリへ切り替わるか
4. [ ] **重力センサー**：ログの `tilt:`。パックにセンサーがあるか。パックを傾けると、迷路の鉄球が傾けた方へ転がるか（軸の向き）
5. [ ] **メモ（A）**：親指でキーが打てるか。空間の画面に文字が出るか
6. [ ] **動画（F）**：端末内の動画（画面録画など）が空間で再生されるか。パックのリモコンが効くか
7. [ ] **アルバム（C）**：パックの上に家の 3D が立つか（向き、高さ、大きさ）。上にはじいて、写真が空間へ飛び出すか
8. [ ] **手帳型の 2 画面**：「Next app」で「手帳型ケースの 2 画面」。「Fold」を押すたびにフタが動くか（180 → 120 → 90 → 30 → 0°）。
   左に料理の手順書が出て、平らでは一覧、半開きでは手順が大きく、閉じると消えるか。パッドの下の段で前へ / 次へ
9. [ ] **`ActivityPanelEntity`**：「Embed clock」で、時計アプリが自分のパネルの中に開くか（「Launch clock」と比べる）

## 3. ★ カメラのレンズ校正と確認（AuraCalib、20 分）

1. 「AURA カメラ校正」を開く：`& $adb shell am start -n jp.smdlab.auracalib/.MainActivity`
2. 「カメラ情報」を押す。カメラが自分の校正値を持っているかがわかる（ログに「カメラ自身の校正値あり」か）
3. 「始める」を押す。ボードを持ち、**橙の枠に青い枠を重ねて止める**
   - 合うと緑になり、帯が伸びる。0.7 秒止めるとシャッター音とフラッシュで採用され、次へ進む
   - 頭は止めて、ボードの方を動かす。届かない位置は「この位置を飛ばす」
4. 15 か所が終わると自動で計算する。ログの誤差（rms）が 0.6 px 未満なら良好。悪ければもう一度「始める」
   - [ ] rms：　　　px　　fx / fy：　　　　　画角：
   - [ ] カメラ自身の値の有無：　　　　歪み補正を切れたか（ログに「切れない」と出なかったか）：
5. 「確認」を押して、校正が合っているかを確かめる（押すたびに 補正あり → 補正なし → 終わり）
   - [ ] 補正ありの線画で、ドア枠や机の縁が、視野の端まで白い補助線と平行にまっすぐか
   - [ ] ボードを 50 cm くらいに置き、巻尺の距離と画面の距離：巻尺　　　mm ／ 画面　　　mm（差が 2% 以内なら焦点距離は良い）
   - [ ] ボードの橙のマス目が実物に重なるか。ずれ：中央　　　px ／ 隅　　　px（1 px 未満なら良い）
   - [ ] 補正なしでの「歪みを無視すると」のずれ：　　　px

うまく動かないときは、「生画像の録画」を押してボードをあちこちで 1〜2 分見せ、PC で計算する（AuraCalib の README の「PC で」）。

## 4. ★ フィルムの追跡の比べとパックの寸法（30 分）

フィルムはまずテープで仮止めして撮り、比べてから本命を貼る。
AuraCalib の「生画像の録画」で始め、もう一度押して止める。**撮った順番と中身をメモする**（フォルダ名は日時）。

| 撮影 | フィルム | 撮り方 | 長さ | フォルダ名（メモ） |
|---|---|---|---|---|
| 1 | ArUco 21 mm（表 1 ページ目） | 40 cm 先で静止 | 10s | |
| 2 | 同上 | ふつうに操作するように動かす。視野の端、遠く、親指で隠す、も入れる | 30s | |
| 3 | 星空柄（表 3 ページ目） | 静止 | 10s | |
| 4 | 同上 | 動かす | 30s | |

- 合う外形サイズ（56×129 / 58×131 / 60×133 mm）を実物に当てて決め、本命を貼る
- 光の反射が気になる角度があれば、メモする（フィルム表面のつや）
- パックの寸法を定規で測る（表と裏を 1 つの物体として追うのに使う）
  - [ ] 外形：幅　　　mm × 高さ　　　mm × 厚み　　　mm、角の丸み　　　mm
  - [ ] 裏面の平らな部分：　　　mm ×　　　mm
  - [ ] 表のフィルムの縁からパックの縁まで：上　　　mm、左　　　mm
  - [ ] ケーブルの差し込み口・ボタンの位置（どの面のどの端か）：

## 5. ★ 持ち帰り（10 分）

```powershell
cd C:\Users\iwatsuki\Documents\UnityProjects\ProjectAura
& $adb pull /sdcard/Android/data/jp.smdlab.auracalib/files AuraCalib-device
& $adb logcat -d > device-log-20261220.txt
```

6 をやったときも、最後にもう一度この 2 行を実行する。

## 6. 時間があれば（各 10 分）

1. **目の位置合わせ**（AuraCalib の「目の位置合わせ」）
   - ボードを壁に貼り、50 cm〜1 m 離れて立つ。画面の指示どおり、ボードを見たまま頭の向きと位置を変えて止める（16 回）
   - [ ] 頭の追跡が動いたか（ログに「頭の追跡を開始」。「頭の位置が取れていない」のままでないか）
   - [ ] カメラの位置：右　　cm、上　　cm、後ろ　　cm　　ボードの位置のばらつき：　　mm、　　°（5 mm 未満なら良好）
2. **裏面フィルム**（撮影 5）：合う外形サイズ（60×133 / 63×138 / 66×143 mm）を選び、裏に当てる。
   **TOP ^ は表のフィルムの TOP と同じ端**、中央にまっすぐ、ケーブルの差し込み口はふさがない。
   パックを**ゆっくり裏返す**（表 → 縁 → 裏 → 表）。裏のまま回して下や横からも見る（30 秒）
   - [ ] 裏のフィルムの縁からパックの縁まで：上　　　mm、左　　　mm
   - [ ] 裏返す途中、表も裏も見えなくなる角度はあったか：
3. **手帳型のフタ**（撮影 6）：ケントボードをパックの裏の大きさに切る。片面にフタの内側（ID 88〜95）、もう片面に裏面フィルムを、
   TOP をそろえて貼る。パックの**左の長辺**に、パックの厚みぶんの隙間をあけてテープで留める（本のように、パックが右のページ）。
   開いた本を覗き込むように持って、ゆっくり開け閉めする（平ら → 90° → 閉じる、30 秒）
4. **ほかの柄**（撮影 7〜）：テラゾー柄、ArUco 15 mm を撮影 1〜4 と同じように

## PC で（家に帰ってから）

```powershell
cd C:\Users\iwatsuki\Documents\UnityProjects\ProjectAura\PuckPhone
$cap = "..\AuraCalib-device\captures"; $lens = "..\AuraCalib-device\lens.json"
python tools/match_film.py frames $cap\<撮影1> aruco  $lens
python tools/match_film.py frames $cap\<撮影3> starry $lens
python tools/match_film.py frames $cap\<撮影5> back   $lens
python tools/match_film.py folio  $cap\<撮影6> $lens
```

- 見つかった割合、再投影の誤差、静止のときの揺れ（mm と °）を、ArUco と星空柄で比べる
- 裏面（撮影 5）は、裏返す途中のどこで見失うかを見る（同じ録画を `aruco` でも読むと、表から裏への引き継ぎが分かる）
- 手帳型（撮影 6）は、開き角度が 90〜180° で滑らかに取れているかを見る（`track_folio.csv`）

## このテストのあとに決めること

- 核心（2）に × があれば、企画書とデモの範囲をどう直すか
- フィルムの本命（ArUco 21 mm か 15 mm か、星空柄でいけるか）と外形サイズ
- パックの画面をフィルムに重ねる追跡を、どの方式で作るか（TekkyuAR の ArucoBoxTracker を移すか、柄の照合か）
- 目とカメラの位置合わせの結果が使えるか
- 裏面：裏返しても追えるか。両面の追跡（ケース）に進むか
- 手帳型：開き角度が取れるか。host の「Fold」ボタンを、追跡した実際の角度に置き換えるか
