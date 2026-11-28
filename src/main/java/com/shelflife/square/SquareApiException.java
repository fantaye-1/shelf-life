package com.shelflife.square;

/** A Square call failed. The message is safe to log: it never contains the access token. */
public class SquareApiException extends RuntimeException {

    public SquareApiException(String message, Throwable cause) {
        super(message, cause);
    }

    public SquareApiException(String message) {
        super(message);
    }
}
