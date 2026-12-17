package na.eat.marketplace.domain;

public enum StatementStatus {
    DUE("Due"),
    PAID("Paid"),
    WAIVED("Waived");

    private final String label;

    StatementStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
