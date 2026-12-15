package example;

import hunggisagoner.discordipc.*;

import java.time.Instant;

public class Main {
    public static void main(String[] args) throws InterruptedException {
        DiscordIPC.addListener(new IPCListener() {
            @Override public void onReady(IPCUser user) { System.out.println("Logged in as " + user.displayName()); }
            @Override public void onActivityJoin(String secret) { System.out.println("Join requested: " + JoinSecret.decode("demo", secret)); }
            @Override public void onActivityJoinRequest(IPCUser who) {
                System.out.println(who.displayName() + " asks to join - accepting");
                DiscordIPC.respondToJoinRequest(who.id, true);
            }
            @Override public void onDisconnect(int code, String message) { System.out.println("Disconnected: " + message); }
        });

        if (!DiscordIPC.start(932987954815696957L, () -> {})) {
            System.out.println("Discord is not running");
            return;
        }

        DiscordIPC.setActivity(new RichPresence()
            .setDetails("Monkey!!!")
            .setState("yes")
            .setLargeImage("a", "Large image")
            .setSmallImage("b", "Small image")
            .setStart(Instant.now().getEpochSecond())
            .setParty("party-1", 1, 4)
            .setSecrets(JoinSecret.encode("demo", "127.0.0.1:25565"), null, null)
            .addButton("Website", "https://example.com"));

        Thread.sleep(30_000);
        DiscordIPC.stop();
    }
}
