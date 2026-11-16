# Third-party components

English | [Русский](NOTICE.ru.md)

The Subsplit code is distributed under the MIT license (the LICENSE file). The APK includes
components with their own licenses:

| Component | How it is used | License |
| --- | --- | --- |
| [Xray-core](https://github.com/XTLS/Xray-core) | The unmodified binary `libxray.so`, run as a separate process to check servers. Downloaded by the `scripts/fetch-xray.sh` script from the official releases | MPL-2.0; source code: https://github.com/XTLS/Xray-core |
| AndroidX, Jetpack Compose, Material 3, WorkManager | App libraries | Apache-2.0 |
| Kotlin, kotlinx.coroutines | Language and libraries | Apache-2.0 |

For tests only (not part of the APK): JUnit 4 (EPL-1.0), org.json (Public Domain).

Data the app downloads at run time and does not contain: the list of Russian networks
from [Loyalsoldier/geoip](https://github.com/Loyalsoldier/geoip) (CC-BY-SA-4.0).

The geo files (`geosite.dat`, `geoip.dat`) are not part of the app. The service catalog and the rules use category
names from [Chocolate4U/Iran-v2ray-rules](https://github.com/Chocolate4U/Iran-v2ray-rules) (GPL-3.0); the files themselves
are downloaded by v2rayNG.

Compatibility with v2rayNG (the routing rule format, the `v2rayng://` scheme, the shape of a Custom profile)
was implemented from scratch based on the observed formats; no v2rayNG code (GPL-3.0) was copied into the project.
The built-in profile template repeats the default values of the v2rayNG settings.
