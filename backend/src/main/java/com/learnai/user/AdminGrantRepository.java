package com.learnai.user;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface AdminGrantRepository extends MongoRepository<AdminGrant, String> {
}
