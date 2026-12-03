# HolyFake Client (Fabric 1.21.11)
Client-side TAB overlay prototype for AllianceGroup. Players must install Fabric Loader + Fabric API and this mod.
Build: `./gradlew build`; output in `build/libs/HolyFakeClient-0.1.0.jar`.
This first version displays a custom panel and the client-known online player names. It does not yet read server-side ranks, economy, kills or custom plugin data; that requires a plugin-to-client payload protocol.