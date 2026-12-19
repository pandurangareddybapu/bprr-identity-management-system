package tech.bprr.iam.provisioning.connector;

/** Target-system failure. {@code retryable} distinguishes transient from permanent errors. */
public class ConnectorException extends RuntimeException {

    private final boolean retryable;

    public ConnectorException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    public ConnectorException(String message, boolean retryable) {
        this(message, retryable, null);
    }

    public boolean retryable() {
        return retryable;
    }
}
