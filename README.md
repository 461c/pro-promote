# 提示词工坊

基于 Jetpack Compose 和 Material 3 的安卓提示词优化工具。输入提示词后选择需要修改的句子，输入修改要求，调用兼容 OpenAI Chat Completions 的接口生成结果。结果可复制、继续修改或重新开始。

在设置中填写 HTTPS API 基础地址（例如 `https://api.openai.com/v1`）、API 密钥和模型名称。密钥仅保存在设备私有存储中，不随应用备份；提示词和所选句子会发送至配置的服务提供商。请使用可信服务。应用支持 Android 8.0 及以上。

GitHub Actions 在推送、拉取请求和手动运行时构建调试 APK，可从 Actions 运行记录的产物中下载。调试 APK 使用调试签名，不适合直接上架。

本地构建需要 JDK 17、Android SDK 35 与 Gradle 8.9：`gradle :app:assembleDebug`。
