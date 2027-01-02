package com.shelflife.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A controller (or one of its methods) that a closed store can still call, such as its own
 * subscription, so the web app can say why the store is closed and how to reopen it. Every other
 * {@link CurrentMerchant} call from a closed store answers 402.
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface OpenToClosedStores {
}
