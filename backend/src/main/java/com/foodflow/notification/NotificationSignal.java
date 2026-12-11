package com.foodflow.notification;

import java.util.Set;
import java.util.UUID;

public record NotificationSignal(Set<UUID> recipients) { }
