package jc121f1.model.instance.api.request;

/** The legacy endpoint requests all visible rows. V1 supplies its validated cursor and page size. */
public record ListInstanceRequest(String after, Integer limit) {
    public ListInstanceRequest() {
        this(null, null);
    }
}
