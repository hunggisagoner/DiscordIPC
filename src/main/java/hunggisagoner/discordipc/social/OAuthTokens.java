package hunggisagoner.discordipc.social;

/** OAuth2 token pair as stored on disk. {@code expires_at} is epoch seconds. */
public class OAuthTokens {
    public String access_token;
    public String refresh_token;
    public String scope;
    public long expires_at;

    public boolean expiresWithin(long seconds) {
        return System.currentTimeMillis() / 1000 + seconds >= expires_at;
    }
}
