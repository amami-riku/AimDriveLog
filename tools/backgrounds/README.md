# 背景素材の生成スクリプト

- `make_roads.py`: 道路レイヤー(4方向 × pop / fancy / modern / real)を作る。カメラ・道路の幾何の元。
- `make_road_real_anim.py`: リアル道路の白線アニメ用素材を作る(`make_roads.py` と同じフォルダに置いて実行)。
  `python3 make_road_real_anim.py <road_real_*.png(2400×1600)のフォルダ> <出力フォルダ> [left right side front]`
  - `road_real_<向き>_clean.png`: 焼き込みの中央破線を、0.35m 横の路面を遠近を合わせて写し取って消したもの
  - `road_real_<向き>_run.svg`: 中央破線だけのアニメ SVG
  - アプリ用の 1800×1200 WebP(q85)への変換は make_app_assets.py と同じ。
