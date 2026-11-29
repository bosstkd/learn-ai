package com.learnai.auth;

public record AuthResponse(String token, UserView user) {

    public record UserView(String id, String email) {
    }
}
