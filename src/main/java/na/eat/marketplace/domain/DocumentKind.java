package na.eat.marketplace.domain;

/** What a seller uploaded for verification. */
public enum DocumentKind {
    ID_DOCUMENT("ID or passport"),
    KITCHEN_PHOTO("Kitchen or stall photo"),
    HEALTH_CERTIFICATE("Health certificate");

    private final String label;

    DocumentKind(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
