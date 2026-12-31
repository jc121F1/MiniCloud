package jc121f1.services.instance.quota;

public final class QuotaExceededException extends RuntimeException {
    public static final String MESSAGE = "Account instance, CPU or memory quota exceeded";

    public QuotaExceededException() {
        super(MESSAGE);
    }
}
