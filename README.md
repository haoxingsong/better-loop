# BetterLoop

> 一个 Java 17 + JavaFX 的每日自我反思桌面应用：记录每天「做得好的 / 做得差的 / 明天要改进的」，
> 第二天确认昨天的改进项是否落实，用标签统计和图表看清自己的模式，形成一个可以持续运转的改进闭环。

BetterLoop 不使用云服务：所有记录保存在本机 SQLite 数据库中，不配置 AI 时全部功能离线可用。

## 安装（Windows）

到 [Releases](https://github.com/haoxingsong/better-loop/releases/latest) 下载 `BetterLoop-<版本>.msi`，双击安装即可。
安装包按 **per-user 方式安装**（默认装到 `%LOCALAPPDATA%\BetterLoop`），不需要管理员权限，也不会写系统目录；安装时可以自己选目录，装完会创建开始菜单项和桌面快捷方式，可在「设置 → 应用」里卸载。
数据始终放在当前用户目录 `~/.betterloop`，升级和卸载都不会动它。

## 自动更新

应用内置了基于 GitHub Releases 的更新器：

- 每次启动时会静默检查一次（可在「设置 → 版本与更新」里关掉「启动时自动检查更新」）。
- 发现新版本时弹窗提示，三个按钮：**立即更新** / **稍后提醒** / **跳过此版本**（跳过的版本会记在本地，之后不再提示，除非点「立即检查更新」）。
- 点「立即更新」后显示下载进度，下载完成做 SHA-256 校验（与 GitHub 附件 digest 比对），校验通过再调用 `msiexec` 静默安装（per-user 安装，不需要管理员权限），安装完成后重新打开应用即是新版本。下载走断点续传，网络中断会从断点继续，不会从头再来。
- 安装包优先选 `.msi`，没有 msi 时回退到 `.jar`。手工检查入口在「设置 → 版本与更新 → 立即检查更新」。

## 功能特性

- **今日工作台**：三类记录分开录入，每条可打多个标签，一天可以记多条；可以选择过去日期补记。
- **改进闭环**：昨天及更早提出、尚未确认的改进项自动进入「昨日改进待确认」，逐条选择 成功 / 部分成功 / 失败 并写备注。
- **历史记录**：按日期区间、关键词、标签、类型筛选；双击即可编辑，删除有二次确认。
- **统计分析**：近一周 / 近一月 / 自定义区间，按标签聚合，输出高频问题标签（同标签 ≥3 次）、高频做得好内容、改进成功率、顽固问题清单（连续 ≥3 天失败，或 ≥3 天未确认），并配趋势折线图、类型饼图、标签柱状图。
- **xlsx 导入导出**：一键生成导入模板，导入时逐行校验、非法行跳过并汇总原因、重复数据自动跳过；导出格式与模板一致，可用于备份和迁移。
- **设置**：标签增删（预置 7 个 + 自定义）、AI 配置与连接测试、版本与更新（当前版本、自动检查开关、立即检查更新）、数据库位置展示。
- **AI 深度分析（可选）**：配置任意 OpenAI 兼容接口（如 DeepSeek）后，统计页可把所选时间段的记录交给模型，生成问题本质、好习惯模式、具体改进建议。

## 界面截图

![今日工作台](docs/screenshots/today.png)

![历史记录](docs/screenshots/history.png)

![统计分析](docs/screenshots/stats.png)

![导入导出](docs/screenshots/import-export.png)

![设置](docs/screenshots/settings.png)

> 截图由项目内的 `UiPreview` 工具渲染生成（`src/test/java/com/betterloop/ui/UiPreview.java`），示例数据为演示用假数据。

## 快速开始

环境要求：

- JDK 17（Temurin / Oracle 均可）
- Maven 3.8+

```bash
git clone git@github.com:haoxingsong/better-loop.git
cd better-loop
mvn javafx:run
```

首次启动会在用户目录创建数据文件：

| 内容 | 路径 |
| --- | --- |
| 数据库 | `~/.betterloop/betterloop.db` |
| AI 配置 | `~/.betterloop/config.properties` |

两者都在 `.gitignore` 中，不会进入仓库。

## 使用流程

1. **今天**：在今日工作台录入做得好的、做得差的、明天要改进的，勾选标签后点「添加记录」。
2. **第二天**：打开应用，「昨日改进待确认」会列出昨天的改进项，逐条选择结果并确认，形成闭环。
3. **回看**：历史页筛出某段时间的记录，双击修改，或删除记错的内容。
4. **复盘**：统计页选「近一周」，看高频问题标签、顽固问题、成功率曲线。
5. **备份**：导入导出页导出 xlsx；换电脑时先导入模板，再把备份文件导入即可还原。

## xlsx 导入导出

### 模板列

| 列 | 是否必填 | 说明 |
| --- | --- | --- |
| 日期 | 必填 | `yyyy-MM-dd`，也兼容 `yyyy/M/d`、`yyyy.M.d`、日期格式单元格 |
| 类型 | 必填 | `做得好` / `做得差` / `明日改进` |
| 内容 | 必填 | 一条记录一行 |
| 标签 | 可空 | 多个标签用逗号分隔，`，`、`、`、`;` 也可以 |
| 改进结果 | 可空 | 只对「明日改进」有效：`成功` / `部分成功` / `失败` |

模板文件里另有一张「填写说明」工作表说明规则。

### 导入规则

- 逐行校验：日期、类型、内容、改进结果任一无法识别，该行跳过，并在「处理结果」里列出「第 N 行：原因」。
- 重复判断：同日期 + 同类型 + 同内容视为重复，直接跳过（不会覆盖已确认的改进结果）。
- 合法的「改进结果」会在入库时一并写入，确认日期记为记录日期次日。

### 导出规则

- 导出所选区间的全部记录，列顺序与模板完全一致，可直接回导。
- 「改进结果」列导出当前确认状态。

## AI 深度分析（可选）

1. 打开「设置」页，勾选「启用 AI 深度分析」。
2. 填写 Base URL、API Key、模型名，例如 DeepSeek：

   | 配置项 | 示例值 |
   | --- | --- |
   | Base URL | `https://api.deepseek.com/v1` |
   | 模型名 | `deepseek-chat` |
   | API Key | `sk-...` |

3. 点「测试连接」确认可用，然后保存配置。
4. 回到统计页，右上角「AI 深度分析」按钮会变为可点；点击前会弹窗确认「记录内容将发送给第三方 API」。

说明：

- 未配置或关闭开关时按钮置灰，基础统计不受影响，也不会有任何联网请求。
- Base URL 会自动补全为 `/chat/completions`；也支持直接填完整的 `.../v1/chat/completions`。
- 网络失败、Key 无效、超时都会给出中文提示，不影响录入与统计。
- API Key 只写入本机 `~/.betterloop/config.properties`，不会写入代码，也不会提交到 Git。

## 打包

```bash
mvn clean package
```

产物：

- `target/betterloop.jar`：普通 jar（需要自行提供 JavaFX 依赖）。
- `target/betterloop-1.1.0-all.jar`：包含 JavaFX、SQLite、POI 的 fat jar，可直接运行：

```bash
java -jar target/betterloop-1.1.0-all.jar
```

fat jar 的入口是 `com.betterloop.Launcher`，因此不依赖模块路径也能启动 JavaFX。

### 打 MSI 安装包

需要 JDK 17 自带的 `jpackage` 和 WiX 3.x（把 WiX 的 `candle.exe` / `light.exe` 目录加到 `PATH` 即可，不需要安装）：

```powershell
# 1. 先把 fat jar 放进只含安装内容的目录
Remove-Item target\jpackage-input -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory target\jpackage-input | Out-Null
Copy-Item target\betterloop-1.1.0-all.jar target\jpackage-input\

# 2. 打 MSI（per-user 安装 + 目录选择 + 开始菜单 + 桌面快捷方式）
jpackage --type msi --name BetterLoop --app-version 1.1.0 `
  --input target\jpackage-input --main-jar betterloop-1.1.0-all.jar `
  --main-class com.betterloop.Launcher --dest target\installer `
  --vendor haoxingsong --description "BetterLoop - daily self-reflection journal" `
  --win-per-user-install --win-dir-chooser --win-menu --win-shortcut --win-menu-group BetterLoop `
  --java-options "-Dfile.encoding=UTF-8"
```

产物是 `target/installer/BetterLoop-1.1.0.msi`。版本号取自 `pom.xml`，同一版本重复打包会被 MSI 认定为同一产品，改版本请先改 `pom.xml`。

只想要免安装目录（绿色版）时把 `--type msi` 换成 `--type app-image`，产物在 `target/jpackage-image/`。

## 测试

```bash
mvn test
```

当前 37 个用例，覆盖：

- 数据层：CRUD、标签级联、重复判定、筛选、未确认改进项查询。
- 统计聚合：标签聚合、高频问题、成功率与占比、每日趋势补齐 0、顽固问题（连续失败 / 长期未确认）、成功率时间序列、高频内容。
- xlsx：模板列头、合法行解析、非法行报错文案、导出→导入往返一致、导入写库与重复跳过。
- 端到端：录入三类条目 → 次日确认 → 一周统计 → 导出 → 清空 → 导入还原。
- 设置：默认值、保存读取、Key 掩码、接口地址补全、提示词内容、更新相关字段。
- 更新：版本号解析与比较、release JSON 解析、安装包选择（msi 优先）、版本新旧判断、下载与断点续传、digest 校验失败、HTTP 错误码。

## 项目结构

```
betterloop
├── pom.xml
├── src/main/java/com/betterloop
│   ├── BetterLoopApp.java          # JavaFX 入口
│   ├── Launcher.java               # fat jar 启动类
│   ├── AppContext.java             # 数据库、仓储、服务装配
│   ├── AppVersion.java             # 当前版本号（读 build.properties）
│   ├── update/                     # 版本解析、GitHub Releases 检查/下载/安装
│   ├── model/                      # Entry / EntryType / Tag / ImprovementCheck / Settings
│   ├── db/                         # Database + 三个仓储（SQLite）
│   ├── service/                    # 统计聚合 / xlsx / 导入 / AI / 设置
│   └── ui/                         # 今日、历史、统计、导入导出、设置、更新弹窗、公共组件
├── src/main/resources/style.css
├── src/test/java/com/betterloop    # 单元测试 + 端到端测试 + 界面预览工具
└── docs/screenshots                # README 截图
```

## 数据库表

| 表 | 说明 |
| --- | --- |
| `entry` | 记录：日期、类型、内容、创建时间，唯一索引为（日期 + 类型 + 内容） |
| `entry_tag` | 记录与标签的多对多关系 |
| `tag` | 标签，`preset` 标记是否为预置标签 |
| `improvement_check` | 改进确认：关联改进项、确认日期、结果、备注，每条改进项只有一条最新确认 |

## 设计说明

- **为什么用 `ImprovementCheck` 独立成表**：确认结果会变化（先记「待确认」再改），单独成表可以保留确认日期，也方便统计成功率随时间的变化。
- **顽固问题的判定**：同一改进项（忽略多余空白）连续 ≥3 天确认失败，或提出后 ≥3 天仍未确认，就会出现在统计页的顽固问题清单里。
- **统计数据口径**：成功率按「区间内提出的改进项 + 其已确认结果」计算；成功率时间序列按「确认日期」聚合，只显示当天有确认记录的日子。

## 已知限制

- 单机单用户，没有多端同步；换机请用 xlsx 导出/导入或复制 `~/.betterloop/betterloop.db`。
- AI 分析是同步的一次性请求，不支持流式输出，超长区间会自动截断到 300 条记录。
- JavaFX 17 的图表样式跟随系统主题，深色模式下观感会略有差异。

## License

本项目未附带开源许可证，默认保留所有权利。
