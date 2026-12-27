package io.noron.settings;

public class WebhookDeliveryException extends RuntimeException {

    private final String errorCode;

    public WebhookDeliveryException(String errorCode) {
        super(errorCode);
        this.errorCode = errorCode;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
