# aipet

手机版和电脑版都能用的 AI 桌宠（Live2D）：安卓悬浮窗 + Windows 透明置顶窗口，共享同一套核心页面。

## 功能

- Live2D 桌宠：拖动、缩放、点她出台词和表情、半身/全身切换，位置/大小/模型自动记住
- AI 聊天：OpenAI 兼容接口（预设 DeepSeek / OpenAI / 通义 / Kimi / 自定义），流式回复，情绪标签联动表情，说话时嘴部开合，对话记忆，TTS 朗读开关
- 人设可编辑：多个人设保存/切换，可绑定到模型；默认人设为蜘蛛女侠 Arachne
- 模型管理：导入 Live2D 模型 zip（自动定位 model3.json 并校验引用文件），列表切换/删除，导入只存本地
- 电脑版系统托盘：显示/隐藏、聊天、模型管理、设置、开机自启

## AI 设置

点桌宠右侧「设」按钮：选服务商（自动填接口地址和模型名）→ 填 API Key → 保存 → 点「聊」对话。
API Key 只存本地（安卓 SharedPreferences / 电脑 `%APPDATA%/aipet/config.json`），请求只发往你填写的接口。没填 Key 时桌宠本体和台词照常可用。

## 目录

- `android/` 安卓版（悬浮窗前台服务 + WebView，纯 Java 手工打包，见 android/README.md）
- `desktop/` Windows 电脑版（Electron，见 desktop/README.md）
- `shared/` 双端共享核心页面源头（index.html，双端各复制一份）

## 注意：仓库不含模型文件

本仓库不包含任何 Live2D 模型文件和第三方 JS 库，构建前需自备：

- 模型：放 `android/assets/models/<目录>/` 和 `desktop/core/models/<目录>/`（每套含 .model3.json、.moc3、贴图等），或运行时在应用内导入 zip
- 第三方库：PixiJS、pixi-live2d-display、Live2D Cubism Core 放 `android/assets/lib/` 和 `desktop/core/lib/`（Cubism Core 按 Live2D 官方许可自行下载）
- 安卓签名密钥自备 debug.keystore（不进仓库）
