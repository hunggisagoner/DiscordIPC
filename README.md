# Discord IPC 1.0 (PresenceCraft fork)

Pure Java 17 library for talking to a locally running Discord client without JNI, plus a small
HTTP-based "social layer". Fork of [MeteorDevelopment/discord-ipc](https://github.com/MeteorDevelopment/discord-ipc).

## Gradle (GitHub Packages)

Add GitHub Packages as a repository. Set `GITHUB_ACTOR` to your GitHub username and
`GITHUB_TOKEN` to a personal access token with `read:packages` access.

```groovy
repositories {
    maven {
        url = uri("https://maven.pkg.github.com/hunggisagoner/DiscordIPC")
        credentials {
            username = System.getenv("GITHUB_ACTOR")
            password = System.getenv("GITHUB_TOKEN")
        }
    }
}
dependencies {
    implementation "com.github.hunggisagoner:discord-ipc:1.0"
    implementation "com.google.code.gson:gson:2.10.1" // not bundled
}
```

The `publish` workflow publishes to GitHub Packages when a `v*` tag is pushed.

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
