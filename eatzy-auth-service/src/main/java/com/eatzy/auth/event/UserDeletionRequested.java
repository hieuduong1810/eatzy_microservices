package com.eatzy.auth.event;

/** Synchronous, local lifecycle hook; never sent to Kafka. */
public record UserDeletionRequested(Long userId) {}
