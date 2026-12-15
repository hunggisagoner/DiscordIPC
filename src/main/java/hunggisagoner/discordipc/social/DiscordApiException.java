package hunggisagoner.discordipc.social;

/** Thrown when Discord's HTTP API answers with an error status. */
public class DiscordApiException extends Exception {
    public final int status;
    public final int code;

    public DiscordApiException(int status, int code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public boolean isUnauthorized() { return status == 401; }
}
