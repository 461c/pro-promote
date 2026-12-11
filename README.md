# 提示词工坊

基于 Jetpack Compose 和 Material 3 的中文安卓应用。直接在卡片中写下想法，AI 首先扩充提示词并按语义分句；选择要修改的句子、填写要求后生成完整结果。结果可以复制、继续修改或清空重来，并可从历史中查看。

在设置中填写 HTTPS API 基础地址（例如 `https://api.openai.com/v1`）、API 密钥和模型名称，服务须兼容 OpenAI Chat Completions 接口。密钥与历史记录仅保存在设备私有存储中，不随应用备份。应用会将输入内容、所选句子和修改要求发送给配置的服务提供商，请使用可信服务。应用支持 Android 8.0 及以上。

GitHub Actions 在推送、拉取请求和手动运行时构建调试 APK，可从 Actions 运行记录的产物中下载。调试 APK 使用调试签名，不适合直接上架。本地构建需要 JDK 17、Android SDK 35 与 Gradle 8.9：`gradle :app:assembleDebug`。
