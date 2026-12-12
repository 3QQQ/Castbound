# Castbound SDK Java 示例

把本体和此附属的构建 JAR 放入实例的 `mods/`。这个独立工程使用本地 Maven 仓库的 `dev.forgebound:forgebound-api:1.5.0` 编译，版本由 `gradle.properties` 中的 `forgebound_api_version` 指定。解压 SDK 后可以从本目录用 Wrapper 构建。指向其他 SDK 仓库时传入 `-PforgeboundSdkRepo=<绝对路径>`。

用本体铜镐头和紫水晶碎片合成勘测镐头。用它、工具杆和绑定件装配勘测镐。实际挖掘会触发急迫，近战会给存活目标施加发光。用 `/forgebound_sdk_sample` 读取 API 版本、当前预设及镐头耐久。
