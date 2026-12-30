package com.eatzy.communication.push;

import java.time.Duration;

/** One notification. A later one with the same id takes the place of the first on the phone. */
public record PushNews(PushApp app, String id, String title, String body, String url, Duration usefulFor) {}
