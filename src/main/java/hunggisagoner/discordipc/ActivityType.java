package hunggisagoner.discordipc;

/** Activity types accepted by Discord for rich presence ("Playing", "Listening to", ...). */
public enum ActivityType {
    PLAYING(0), LISTENING(2), WATCHING(3), COMPETING(5);

    public final int id;

    ActivityType(int id) { this.id = id; }
}
