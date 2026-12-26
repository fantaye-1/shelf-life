package com.shelflife.web;

/** The calling store's trial has ended or its subscription was cancelled. Answered with 402. */
public class StoreClosedException extends RuntimeException {

    public StoreClosedException(String message) {
        super(message);
    }
}
