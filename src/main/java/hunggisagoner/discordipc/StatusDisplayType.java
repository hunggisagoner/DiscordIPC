package hunggisagoner.discordipc;

/** Which field Discord shows in the member list line ("Playing X" / state / details). */
public enum StatusDisplayType {
    NAME(0), STATE(1), DETAILS(2);

    public final int id;

    StatusDisplayType(int id) { this.id = id; }
}
