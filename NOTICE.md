# 第三方数据与组件声明

本应用源码以 MIT 许可证开源。随应用打包的过滤规则数据与第三方组件遵循各自的许可：

| 数据 / 组件 | 来源 | 许可 |
| --- | --- | --- |
| EasyList、EasyList China（广告过滤规则） | https://easylist.to / https://github.com/cjx82630/cjxlist | 以各自仓库声明为准（CC BY-SA 3.0 / GPL 等） |
| Phishing Army / OpenPhish（恶意网址列表） | https://github.com/mitchellkrogza/Phishing-Database 所列数据源 | 以各自仓库声明为准 |
| AndroidX、Jetpack Compose、Kotlin、kotlinx.coroutines、kotlinx.serialization | Google / JetBrains | Apache-2.0 |
| OkHttp | Square | Apache-2.0 |
| Android Media3 | Google | Apache-2.0 |

规则文件由 `tools/build_rules.py` 在构建前生成，可通过重新运行该脚本更新。
