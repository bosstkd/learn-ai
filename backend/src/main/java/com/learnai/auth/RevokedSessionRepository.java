package com.learnai.auth;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface RevokedSessionRepository extends MongoRepository<RevokedSession, String> {
}
