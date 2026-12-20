<p align="center">
  <b>BYD Assistant NG</b>
</p>

<h1 align="center">BYD Assistant NG 中文版</h1>
<p align="center"><b>面向比亚迪 BYD DiLink 车机的免提语音助手</b></p>
<p align="center">
  <b><a href="README.md">简体中文</a></b> •
  <a href="README_EN.md">English</a> •
  <a href="README.ar.md">العربية</a> •
  <a href="README.ru.md">Русский</a> •
  <a href="README.pl.md">Polski</a>
</p>
<p align="center">
  <a href="#快速开始">快速开始</a> •
  <a href="#功能特性">功能特性</a> •
  <a href="#api-接入">API 接入</a> •
  <a href="#安全与限制">安全与限制</a> •
  <a href="#隐私说明">隐私说明</a> •
  <a href="#项目结构">项目结构</a>
</p>

---

> 💡 **完全免费、开源的比亚迪 DiLink 车机语音助手。**
> 按下方向盘麦克风按键即可自然对话，支持 **Gemini 兼容 API**、**OpenAI 兼容 API** 和 **豆包实时语音 WebSocket** 三种接入方式；界面与回复均支持简体中文，也保留英文、阿拉伯语、俄语、波兰语和印尼语。
>
> **本项目不内置任何 API 密钥或中转服务**：请自行在设置中填写 API 请求地址和对应的 API KEY。所有语音与行车数据默认仅保存在本机，不包含统计或追踪代码。

> [!IMPORTANT]
> **非官方项目声明**
> 本项目是独立的社区项目，与比亚迪（BYD）、Google、OpenAI 或火山引擎均无关联，也未获得其认可或支持。“BYD”“DiLink”“Gemini”“OpenAI”“豆包”等名称与商标归各自所有者所有。
> 请自行承担使用风险，尤其在使用车辆控制功能前阅读 [安全与限制](#安全与限制)。

> 🙏 本项目最初衍生自 [Assistant](https://github.com/kangrio/Assistant)（作者 [@kangrio](https://github.com/kangrio)），并基于上游 [BYD Assistant NG](https://github.com/3freet/BYD-Assistant-NG)（作者 [jkabuaufa-tech](https://github.com/jkabuaufa-tech)、[3freet](https://github.com/3freet)）进行本地化与功能增强；原始许可说明保留在 [NOTICE.md](NOTICE.md)。

---

<a id="界面预览"></a>
## 📸 界面预览

| 日间模式 | 夜间模式 |
| --- | --- |
| ![首次引导，日间模式](docs/images/zh-CN/light/01-onboarding.png) | ![首次引导，夜间模式](docs/images/zh-CN/dark/01-onboarding.png) |
| ![首页，日间模式](docs/images/zh-CN/light/02-home.png) | ![首页，夜间模式](docs/images/zh-CN/dark/02-home.png) |
| ![助手设置，日间模式](docs/images/zh-CN/light/03-assistant-settings.png) | ![助手设置，夜间模式](docs/images/zh-CN/dark/03-assistant-settings.png) |
| ![API 格式选择，日间模式](docs/images/zh-CN/light/04-api-formats.png) | ![API 格式选择，夜间模式](docs/images/zh-CN/dark/04-api-formats.png) |
| ![API 配置，日间模式](docs/images/zh-CN/light/05-api-settings.png) | ![API 配置，夜间模式](docs/images/zh-CN/dark/05-api-settings.png) |

---

<a id="本版特点"></a>
## 🇨🇳 本版特点

- **完整简体中文本地化**：界面、状态横幅、错误提示、引导流程、关于页面及 54 条车辆控制命令的横幅标签均已汉化。
- **多语言支持**：界面支持简体中文、English、العربية、Русский、Polski、Bahasa Indonesia；阿拉伯语支持完整 RTL 布局。
- **可配置 API 接入**：不再固定单一服务，可在设置或首次引导中配置：
  - Gemini 兼容 API（默认）
  - OpenAI 兼容 API（Chat Completions + 语音转写 + 语音合成）
  - 豆包实时语音 WebSocket（Seeduplex 全双工协议）
- **中文回复能力**：助手的回复语言新增“中文”，支持固定中文回复、自动语种判断（汉字识别）、中文 TTS 与中文应用名匹配。
- **百度搜索**：网页搜索由 Google Search grounding 改为 `web_search` 工具，向 **百度搜索** 发起查询并读取结果；需要模型具备工具调用能力。
- **安全加固**：
  - 驾驶模式请求默认硬禁用，与发动机指令同级，不向模型声明、设置页隐藏、车机 helper 拒绝执行；
  - 打开后备箱必须在 **P 档**，档位无法读取时同样拒绝发送；
  - 发动机、变速箱、电机、制动、ADAS、雷达、安全与电源域继续保持硬阻止。
- **工具调用统一**：Gemini Live、Gemini 经典流程、OpenAI 兼容流程及豆包实时语音共用同一套车辆功能分发器（车控、导航、应用、媒体、百度搜索等）。
- **同步上游 1.4.0 更新**：新增“不依赖 BYD 自启动开关启动”和“重新运行设置”，版本号升级至 1.4.0。

---

<a id="功能特性"></a>
## ✨ 功能特性

### 语音对话

- 支持 Gemini Live 实时对话：开口即说，可随时插话打断。
- 支持经典单轮对话：录音 → 识别/转写 → 模型回答 → 语音播报。
- 支持 **豆包端到端实时语音大模型（Seeduplex）**：16 kHz PCM 上行、24 kHz PCM 下行、静音保活、工具调用结果回传。
- 状态横幅显示“正在聆听 / 正在思考 / 正在说话 / 正在百度搜索”等实时状态。
- 支持“上车问候”：车辆唤醒、驾驶员入座并关门后主动问好并播报时间与车外温度（OpenAI 兼容格式使用经典流程时不启用）。
- 语音通道：回复与提示音走车机原生语音通道，支持对话时压低音乐、音量跟随座舱噪声调整、主驾头枕扬声器输出（视车型支持）。
- 记忆功能：短期记忆保留最近对话十分钟；长期记忆可保存您主动要求记住的信息（地址、称呼、偏好等），均仅保存在本机。

### 启动与重新配置

- **不依赖 BYD 自启动开关启动**（默认关闭；可在“设置 → 车辆”或首次引导的自启动步骤开启）：开启后，车机重启、应用更新后以及每次车辆通电时，助手都会自行启动。应用会增加一个不读取屏幕事件的无障碍服务，并通过 ADB 运行一个仅等待车辆通电的轻量辅助进程，同时将自身加入电池优化白名单。详见 [background-start.md](docs/byd-internals/background-start.md)。
- **重新运行设置**：可在“设置 → 应用 → 重新运行设置”重新进入引导流程，当前选项会保留；API 密钥输入留空即可保留已保存的密钥，其他内容未修改则保持不变。

### 车辆控制与车机功能

- **空调**：开关、温度、风速、出风方向、空气来源、通风、压缩机制冷、自动模式、前挡风玻璃除霜、后窗除霜。
- **车窗与遮阳帘**：主驾/副驾/左后/右后车窗开关与位置控制、遮阳帘控制。
- **座椅与方向盘**：主驾/副驾座椅加热、通风、按摩，后排座椅加热/通风，方向盘加热。
- **舒适与灯光**：后备厢、氛围灯颜色与亮度、动态色彩、后视镜自动折叠与倒车下翻、车厢顶灯、冰箱模式与温度、音量与媒体静音等。
- **行车记录仪**：开始/停止录像、拍照、保存紧急片段、录音开关、碰撞灵敏度。
- **导航与媒体**：语音导航、收藏地点、按名称打开/关闭已安装应用、播放/暂停/上一首/下一首、按搜索词播放音乐或视频、播放 Spotify / YouTube 收藏与播放列表。
- **只读查询**：胎压、车内外温度、空气质量。
- **副驾屏与仪表盘**：副驾屏应用打开/关闭、返回主页、背光与亮度控制；实验性仪表盘投屏功能。
- **车外扬声器**（实验性，默认关闭）：向车外播报或播放提示音；实时麦克风广播功能。

> 不支持的车辆功能：**天窗**出于安全原因不提供控制；**驾驶模式切换**在本版本中默认硬禁用。

### 网页搜索

- 在“设置 → 助手 → 网页搜索”中开启后，助手会调用 `web_search` 工具查询当前信息（新闻、天气、比分、价格、营业时间等）。
- 查询内容是发送到 **百度搜索（baidu.com）**，不再使用 Google Search grounding。
- 搜索结果由应用解析后交给模型总结；默认关闭。

### 多语言

- **应用语言**与**助手回复语言**是两套独立设置。
- 应用语言：系统默认、简体中文、English、العربية、Русский、Polski、Bahasa Indonesia。
- 回复语言：自动、English、العربية、Русский、Polski、Bahasa Indonesia、中文。
- 中文回复支持：固定中文强约束提示词、自动语种判断、TTS 使用 `zh-CN` 区域设置、中文应用名称匹配（如“打开微信”）。

---

<a id="api-接入"></a>
## 🔌 API 接入

在首次引导页面或“设置 → 助手”中配置 API。API 密钥会使用 Android Keystore 加密保存在本机。

| API 格式 | 默认请求地址 | 鉴权/密钥 | 默认模型 | 说明 |
| --- | --- | --- | --- | --- |
| **Gemini 兼容** | `https://generativelanguage.googleapis.com/v1beta` | Gemini API Key（`x-goog-api-key`） | 实时：`gemini-3.8-live`；经典：`gemini-3.6-flash` | 支持 Gemini Live WebSocket 与经典 REST，默认选项 |
| **OpenAI 兼容** | `https://api.openai.com/v1` | API Key（`Authorization: Bearer`） | 默认 `gpt-4o-mini`，可自定义 | 使用 `/audio/transcriptions`、`/chat/completions`、`/audio/speech` |
| **豆包实时语音 WS** | `wss://openspeech.bytedance.com/api/v3/duplex/realtime/dialogue` | 新控制台 `X-Api-Key`；旧控制台 App ID + Access Token | 默认 `1.2.6.1`，可自定义 | Seeduplex 全双工 WebSocket，16 kHz PCM 输入 / 24 kHz PCM 输出 |

### 填写说明

- **API 请求地址**：支持带或不带 `https://`，自动处理末尾斜杠、粘贴完整端点路径等情况；各格式的地址规范化规则见设置页提示。
- **API 密钥**：支持任意 OpenAI/Gemini 兼容服务的密钥；豆包旧控制台将 Access Token 填入密钥栏，App ID 填入可选 App ID 栏。
- **模型名称**：OpenAI 格式与豆包格式显示模型输入框；Gemini 格式使用内置固定模型。
- **音色 ID**（豆包）：默认 `zh_female_vv_jupiter_bigtts`，可按控制台音色列表修改。
- **OpenAI 格式限制**：使用经典单轮流程，不使用 Gemini Live 实时会话，因此“上车问候”等 Live 专属能力不启用；服务端需支持 `/audio/transcriptions` 与 `/audio/speech`（且语音合成需能返回 `pcm` 格式），否则语音输入/播报会失败。
- **豆包格式说明**：实现依据火山引擎 Seeduplex 全双工协议文档；工具调用通过 `response.function_call_arguments.done` 与 `conversation.item.create` 回传实现，支持车控、导航、媒体和百度搜索等工具。实际可用性以您的豆包控制台权限、模型和接口版本为准。
- **Gemini 格式说明**：网页搜索已改为应用侧的百度搜索工具，不再使用 Gemini 的 Google Search grounding。

---

<a id="快速开始"></a>
## 🚀 快速开始

### 环境要求

- 比亚迪 DiLink 车机（`arm64-v8a`，Android 10 及以上）。
- 已开启车机的 **ADB 调试**（USB 调试/无线调试）；首次连接时请在车机弹窗中允许调试。
- 可用的网络连接，以及对应 API 服务的请求地址和 API KEY。
- 若使用车辆控制：需要应用通过本机 ADB 启动车辆 helper 进程（`BYD Assistant NG` 会在需要时自动拉起）。

### 安装与首次设置

1. 从项目 Releases 页面获取 APK，通过 U 盘或 `adb install -r --user 0` 安装到车机。
2. 打开应用并完成首次引导：
   - 授予麦克风权限（建议选择“使用应用时允许”）；
   - 选择 **应用语言**（可选简体中文）；
   - 选择 **API 格式**，填写对应的 **API 请求地址** 与 **API KEY**（豆包格式另填模型/音色/旧控制台 App ID）；
   - 配置方向盘按键并开启无障碍服务。
   完成首次引导后，可在“设置 → 应用 → 重新运行设置”重新走一遍流程，未修改的内容会保留。
3. 在 BYD 车机的 **自启动设置** 中关闭本应用的开关，让车机能够自行启动应用（详见设置页“打开自启动设置”）。如不想改动该开关，可在引导的自启动步骤或“设置 → 车辆”中开启 **不依赖 BYD 自启动开关启动**（默认关闭，需要 ADB 调试）。
4. 车辆控制默认开启；如只需要语音对话，可在“设置 → 车辆 → 车辆控制”中关闭。所有实验性功能默认关闭，需逐个阅读提示后手动开启。

### 构建

需要 JDK 21 与 Android SDK：

```bash
./gradlew assembleDebug          # 构建调试版（与正式版并存，包名带 .dev）
./gradlew testDebugUnitTest      # 运行单元测试
./gradlew lintRelease            # Lint 检查
```

可选参数：

- `-Passistant.updateRepo=owner/repo` 或环境变量 `ASSISTANT_UPDATE_REPO`：指定检查更新的 GitHub 仓库；未配置时应用不检查更新。
- 正式签名密钥放在 `app/signing.properties`（不要提交到版本库）。

---

<a id="安全与限制"></a>
## 🛡️ 安全与限制

车辆控制涉及真实车辆动作，请仅在安全环境下使用，并确认车辆是否执行了指令。

- **硬阻止域**：发动机、变速箱、电机、制动、ADAS、雷达、安全、电源等影响驾驶安全的域不会出现在命令列表中、不会作为工具暴露给模型，且会在分发时再次强制拒绝。
- **驾驶模式请求**：本版本默认与发动机指令同级禁用（`DriveModeControl.REQUESTS_ENABLED = false`）：不向模型声明 `set_drive_mode`、设置页不显示开关、车机 helper 直接拒绝 `drivemode` 命令。
- **后备箱**：只有“打开后备箱”要求车辆处于 **P 档**；读取档位方式为 `BYDAutoGearboxDevice.getGearboxAutoModeType()`（1=P, 2=R, 3=N, 4=D），不可用时尝试车机原生服务。档位为 R/N/D 或无法读取时，命令不会发送。关闭/停止后备箱不要求 P 档。
- **天窗**：出于安全原因不提供控制。
- **实验性功能**（默认关闭，需二次确认）：车外扬声器、实时麦克风广播、仪表盘投屏。仪表盘内容位于驾驶员视野内，请仅在驻车时使用；这些功能基于单车型验证，可能在车机软件更新后失效。
- **实时语音协议差异**：Gemini Live 使用 `BidiGenerateContent`；豆包使用 Seeduplex JSON WebSocket 协议；OpenAI 兼容格式采用经典单轮与非实时语音链路。不同服务的模型和接口能力不同，请以实际测试为准。
- **档位与车控读取**：需要在真实车机上验证；若车型不提供档位读取接口或权限，后备箱打开将按安全策略拒绝。
- **不依赖 BYD 自启动开关启动**（默认关闭，二次确认）：会额外增加一个不读取屏幕、不处理事件的无障碍服务，一个仅以 shell 身份可调用的空数据 ContentProvider，以及通过 ADB 运行、只读取车辆电源状态的 `PowerWatch` 辅助进程；应用会加入电池优化白名单，关闭该选项时移除。详见 [background-start.md](docs/byd-internals/background-start.md)。

---

<a id="隐私说明"></a>
## 🔒 隐私说明

- 您说的话会发送到您配置的 API 服务（Gemini、OpenAI 兼容服务或豆包/火山引擎）以生成回复。
- 开启**网页搜索**时，您提出的搜索问题会发送到百度搜索（baidu.com）。
- 检查更新时应用会访问 GitHub  Releases API；可在“设置 → 应用”中关闭自动检查。
- 语音通道的座舱噪声自适应功能会在对话期间读取麦克风音量等级，但不会录音、存储或上传该音频。
- API 密钥使用 Android Keystore 加密保存在设备本地。
- 应用日志默认仅保存在本机；分享或保存前会默认隐藏您说的话、请求内容、地点、歌曲名、密钥、邮箱、电话号码和网络地址（可手动关闭隐藏以查看完整日志）。
- 记忆内容仅保存在本机，并在下一次对话时作为指令的一部分发送给所选 API 服务，以便助手使用。

---

<a id="项目结构"></a>
## 🗂️ 项目结构

| 路径 | 说明 |
| --- | --- |
| `app/src/main/java/.../gemini/` | API 地址与协议选择、Gemini Live/经典 REST、OpenAI 兼容客户端、豆包实时 WebSocket 与协议编解码、百度搜索工具、会话与提示词 |
| `audio/` | 麦克风与扬声器 I/O、语音端点检测、打断检测、车外扬声器、语音通道、OpenAI TTS 播放 |
| `vehicle/` | 车辆命令注册表（`resources/vehicle_commands.json`）、安全门禁、车辆 helper 进程、档位读取与 P 档条件、驾驶模式安全控制 |
| `memory/` | 短期/长期记忆及对应工具 |
| `service/` | 方向盘按键无障碍服务与状态横幅 |
| `apps/`、`media/`、`navigation/` | 打开/关闭应用、媒体播放与导航工具 |
| `passenger/`、`cluster/` | 副驾屏与实验性仪表盘功能 |
| `data/` | 偏好设置、加密凭证与多语言辅助 |
| `ui/` | Compose 界面：首页、设置、引导页、日志与更新 |
| `res/values*/strings.xml` | 6 种语言字符串：英文、简体中文、阿拉伯语、俄语、波兰语、印尼语 |
| `docs/` | 架构说明、内部研究与开发文档（主要英文） |

---

## 🧪 测试与开发

```bash
./gradlew testDebugUnitTest
```

单元测试覆盖多语言字符串键与占位符一致性、API 地址规范化与协议编解码、OpenAI/豆包工具调用、车辆命令注册与安全限制、档位 P 档判定等。

贡献代码前请阅读 [CONTRIBUTING.md](CONTRIBUTING.md)；涉及车辆底层功能时请阅读 [docs/byd-internals/README.md](docs/byd-internals/README.md)，并优先在驻车状态验证。

---

<a id="致谢与许可"></a>
## 🙏 致谢与许可

- 项目最初衍生自 [Assistant](https://github.com/kangrio/Assistant)（[@kangrio](https://github.com/kangrio)），原始版权与许可声明见 [NOTICE.md](NOTICE.md)。
- 上游 [BYD Assistant NG](https://github.com/3freet/BYD-Assistant-NG) 项目作者：[jkabuaufa-tech](https://github.com/jkabuaufa-tech)、[3freet](https://github.com/3freet)，感谢他们的开源工作。
- 本项目采用 **GNU General Public License v3** 许可，详见 [LICENSE](LICENSE)。
- 本项目与比亚迪、Google、OpenAI、火山引擎均无关联；相关名称与商标归各自所有者所有。

使用本项目即表示您理解并同意：**车辆控制功能风险由使用者自行承担**，请遵守当地法律法规并在安全条件下使用。
