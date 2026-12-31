# 绝缘子巡检图像检测与复核管理系统

数据库课程设计的 Windows 桌面应用。JavaFX WebView 加载本机 Spring Boot 服务，Oracle 保存原图记录、检测轮次、逐框复核意见和审计事件。默认离线模式可以测试整套业务流程，一张本地 JPG 就足够。

## 启动桌面端

需要 Windows、JDK 21、Maven 3.9 和一个可连接的 Oracle 项目库。本次联调使用 Oracle 26ai Free 的 `FREEPDB1`。

1. 首次安装时，以专用测试 schema `INSULATOR_APP` 登录 SQL*Plus，从仓库根目录依次执行 `@db/01_ddl.sql`、`@db/02_view.sql`、`@db/03_plsql.sql`、`@db/04_seed_base.sql`。`04` 结束时会退出 SQL*Plus；重新连接后依次执行 `@db/07_account_withdrawal.sql` 和 `@db/08_inspector_box.sql`。随后执行 `@db/09_admin_review.sql`，使管理员也能提交正式复核。已有数据库按缺失版本依次执行 08、09，无需重新建表。巡检员补框按检测轮次和用户单独保存，复核员或管理员采纳后可作为补录框提交。
2. 在仓库根目录打开 PowerShell，设置连接地址和项目账号。启动器会在需要时构建项目，并在终端隐藏输入数据库口令。
3. 新装公开版第一次运行加 `-SetupAdmin`，按提示为桌面账号 `admin` 设置自己的登录密码。它只启用初始的锁定账号。已有可用账号时直接运行最后一行。

旧库升级到本版时，在已完成 08 的项目库执行 `@db/09_model_map50.sql`。新库的 01 已包含此精度设置。旧训练缺少最佳权重指标时，启用工具会读取对应的 `best.pt`。保存到四位小数的历史值只能根据对应权重或原始记录恢复。

```powershell
$env:DB_URL = 'jdbc:oracle:thin:@//localhost:1521/FREEPDB1'
$env:DB_USERNAME = 'INSULATOR_APP'
$env:APP_FILE_ROOT = Join-Path $env:USERPROFILE 'insulator-data'
.\tools\start-desktop.ps1 -SetupAdmin  # 新装首次使用
```

```powershell
.\tools\start-desktop.ps1             # 日常启动
```

如果已有可用账号并已在当前终端设置了三个数据库环境变量，也可以直接运行下面两条命令。

```powershell
mvn clean package
java -cp "desktop/target/desktop-1.0.0.jar;desktop/target/dist/*" com.insulator.desktop.DesktopMain
```

## 用一张图片走完整流程

| 步骤 | 桌面端操作 |
|---|---|
| 准备账号和模型 | 用管理员登录，在「用户管理」创建复核员。在「模型版本」登记模型编号 `YOLO26N-SMOKE`、版本 `smoke-1`、输入尺寸 `1280`。SHA-256 使用下方清单中的 `weightSha256`，登记后启用该模型。 |
| 上传图片 | 在「巡检任务」打开草稿任务并开始巡检，在资源管理器选中一张 JPG（例如 640×480）并按 Ctrl+C，回到任务页点「粘贴已复制的图片文件」→「上传所选图片」。记下表中的图片 ID。页面也提供「桌面选择文件」入口。 |
| 检测 | 桌面端发现数据目录中的 `model/yolo26n-insulator.onnx` 或 `selected-onnx.txt` 时自动使用 ONNX 推理，并校验已启用版本的权重。需要离线演示时显式设置 `VISUAL_ENGINE=offline`，按下方示例准备该图的 JSON。 |
| 复核与归档 | 换复核员登录，在「复核队列」打开该图，保留示例框并提交「存在绝缘子串」。再用管理员或巡检员归档任务。管理员可在「操作审计」查看记录。 |

[单类流程验证模型与 SHA-256 清单](artifacts/smoke-singleclass/versions.json)

在另一个 PowerShell 窗口执行以下示例，将 `12` 换成实际图片 ID。若启动应用时自定义了数据目录，这里使用同一路径。

```powershell
$imageId = 12
$offline = Join-Path $env:USERPROFILE 'insulator-data\offline'
New-Item -ItemType Directory -Force -Path $offline | Out-Null
'[{"classCode":"STRING","score":0.91,"x1":20,"y1":20,"x2":140,"y2":100,"estShedCnt":null}]' |
  Set-Content -LiteralPath (Join-Path $offline "$imageId.json") -Encoding ascii
```

文件内容为 `[]` 时可以测试零候选框与人工补框；缺少文件会触发重试。要测试 Java CPU 在线推理，在项目根目录复制单类 ONNX 到运行目录，保持启用版本的哈希与该文件一致，设置引擎并重启应用。

```powershell
$env:APP_FILE_ROOT = Join-Path $env:USERPROFILE 'insulator-data'
$modelDir = Join-Path $env:APP_FILE_ROOT 'model'
New-Item -ItemType Directory -Force -Path $modelDir | Out-Null
Copy-Item artifacts\smoke-singleclass\*.onnx (Join-Path $modelDir 'yolo26n-insulator.onnx')
$env:VISUAL_ENGINE = 'onnx'
.\tools\start-desktop.ps1
```

单类示例权重仅训练了 1 轮，用于验证模型加载、坐标还原和结果入库。正式数据训练和精度评估尚待完成。COCO 80 类 D0 权重仅供运行环境自检。模型使用 Ultralytics YOLO26 导出。[Ultralytics 代码与许可证](https://github.com/ultralytics/ultralytics)

## 训练数据与检查

### 从桌面训练并调用模型

1. 按下方说明恢复数据图片。在已安装 PyTorch 的 Python 环境执行 `python -m pip install -r python/requirements.txt`。启动桌面前，在同一 PowerShell 设置 `$env:TRAINING_PYTHON = (Get-Command python).Source`。已有预训练权重时，将 `TRAINING_WEIGHTS` 设置为本机 `yolo26n.pt` 的绝对路径。
2. 通过 `tools/start-desktop.ps1` 启动，用管理员打开「模型训练与版本」，填写轮数并开始训练。1 轮可检查流程，页面显示当前批次、验证指标和最佳权重路径。
3. 保持桌面运行，在同一个 Python 环境中运行 `.\tools\use-latest-training.ps1`。如果训练用的 Python 已在系统 PATH 中，也可双击 `tools/使用最近训练的模型.cmd`。输入桌面管理员密码，核对轮数，输入 `Y`。工具会导出最近一次已完成训练的权重，校验 ONNX 并登记、启用该版本。
4. 在 ONNX 模式下，已登记的版本可在「模型训练与版本」直接启用。新发起的检测使用新版本，已经排队的检测沿用提交时的权重。首次从离线演示切换时，先清除显式离线配置（`Remove-Item Env:VISUAL_ENGINE -ErrorAction SilentlyContinue`），再用 `tools/start-desktop.ps1` 重启。进入任务详情，点「检测」或「重新检测」。

启用时系统会核对 ONNX 文件哈希、输入尺寸和单类输出。手动登记的文件可按 `model/<完整 SHA-256>.onnx` 存入应用数据目录。训练页分别显示最佳权重的最终验证结果和末轮训练结果，登记版本使用前者。

仓库提供 `python/dataset/data.yaml`、逐图 `manifest.json` 和 600 份整串标签。600 张原图在本地交付包中齐全。公开仓库从 CPLID 作者仓库获取原图，以清单 SHA-256 恢复既定分组：420 张训练、120 张验证、60 张测试，共 1,073 个整串框。248 张合成图仅在清单中标为演示用。[CPLID 项目](https://github.com/InsulatorData/InsulatorDataSet) · [下载匹配的上游 ZIP](https://github.com/InsulatorData/InsulatorDataSet/archive/1f6349f619237344d49905090ecf2704505394a4.zip)

```powershell
python tools/restore_dataset_images.py 'D:\Downloads\CPLID.zip'
mvn clean package
node --test server/src/test/js/canvas.test.cjs
$env:PYTHONPATH = (Resolve-Path python).Path
python -m unittest discover -s python/tests -v
```

恢复图片的命令只依赖 Python 标准库；数据准备测试需要 Pillow。Oracle 回归入口为 `db/test_review_flow.sql`。`db/05_seed_review.sql` 需要可用复核员及至少一个待复核轮次。原版 `db/99_demo_reset.sql` 会清空演示数据，并因内嵌的 `04` 提前退出，请勿用作首次安装入口。

[数据库架构及分工](docs/) · [甲乙合并与验证记录](docs/交付日志.md)
