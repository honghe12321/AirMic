# 第三方软件

- [Oboe 1.11.2](https://github.com/google/oboe/blob/main/LICENSE)、AndroidX、Compose、Kotlin 和协程采用 Apache 2.0。Android NDK 运行库的声明见 APK 的 assets/licenses/NDK-NOTICE.txt。
- Bouncy Castle bcprov-jdk18on 1.79 用于 J-PAKE 和 HKDF。许可证从该版本 JAR 提取，见 BOUNCY-CASTLE.txt。
- [Xiph libopus 1.6.1](https://opus-codec.org/downloads/) 随仓库提供未修改的官方源码归档。SHA-256 为 6ffcb593207be92584df15b32466ed64bbec99109f007c82205f0194572411a1，CMake 配置阶段校验。三条款 BSD 声明见 COPYING，构建后也随 APK 分发。
- JUnit 4.13.2 仅限测试，EPL 1.0。AndroidX Test Runner 使用 Apache 2.0。
- 许可证文件随统一应用的 [assets/licenses](../engine/src/main/assets/licenses) 打包。依赖版本集中在 gradle/libs.versions.toml。
