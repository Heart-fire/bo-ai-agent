package com.xinhuo.boaiagent.policy.auth;

import java.util.UUID;

public record AuthUser(UUID id, String username, String passwordHash) { }
