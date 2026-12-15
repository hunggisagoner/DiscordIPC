# Discord IPC 1.0 (PresenceCraft fork)

Pure Java 17 library for talking to a locally running Discord client without JNI, plus a small
HTTP-based "social layer". Fork of [MeteorDevelopment/discord-ipc](https://github.com/MeteorDevelopment/discord-ipc).

## Gradle (JitPack)

```groovy
repositories {
    maven { url = uri("https://jitpack.io") }
}
dependencies {
    implementation "com.github.hunggisagoner:DiscordIPC:v1.0"
    implementation "com.google.code.gson:gson:2.10.1" // not bundled
}
```

JitPack builds the library when a version tag is requested. See the [v1.0 build](https://jitpack.io/#hunggisagoner/DiscordIPC/v1.0).

## Usage
See `example/src/main/java/example/Main.java`. Social layer:
```java
var social = new SocialClient(APP_ID, Path.of("tokens.json"), SocialClient.Config.defaults());
social.login(url -> System.out.println("Open: " + url)).join();
social.joinLobby("my-secret", null, null).join();
social.sendMessage("hello").join();
```
Register `http://127.0.0.1:53682/callback` under OAuth2 → Redirects and enable *Public Client* for your app.

## Credits
- IPC library: fork of [MeteorDevelopment/discord-ipc](https://github.com/MeteorDevelopment/discord-ipc) (MIT).
- Not affiliated with Mojang, Microsoft or Discord.
